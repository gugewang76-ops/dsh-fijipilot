package lens;

import ij.gui.*;
import ij.process.*;
import java.util.*;
import static lens.ExperimentTest.*;

/** Deterministic, fully synthetic input. No user or study image is required. */
public final class PointContourTest {
    static Analysis scene()throws Exception{
        Analysis a=CellReviewTest.scene();
        for(int y=0;y<100;y++)for(int x=0;x<144;x++){
            double r=Math.min(Math.hypot(x-38,y-48),Math.hypot(x-85,y-48));
            a.cellOutput.bodyImage.set(x,y,(int)(70+(.22+.16*Math.sin(y*11.5+x*66.))*10000*Math.exp(-r*r/198)));
            a.cellOutput.nuclearImage.set(x,y,(int)(7+4000*Math.exp(-r*r/66)));
        }
        // Keep the native channels synchronized with this synthetic detector fixture.
        a.src.getStack().setPixels(a.cellOutput.nuclearImage.getPixelsCopy(),1);
        a.src.getStack().setPixels(a.cellOutput.bodyImage.getPixelsCopy(),2);
        return a;
    }
    static Analysis trialScene()throws Exception{
        Analysis a=scene();
        // Use proposed outlines on the scale of the two synthetic objects.
        for(int item=0;item<2;item++){
            CellCheck q=a.cellOutput.checks.get(item);
            ArrayList<Integer> indices=new ArrayList<>();
            for(int k=0;k<14400;k++)if(Math.hypot(k%144-q.x,k/144-q.y)<17){
                indices.add(k);if(q.id>0)a.cellOutput.labels[k]=q.id;
            }
            if(q.id==0)a.cellOutput.checks.set(item,new CellCheck(q.x,q.y,new double[17],q.rank,0,
                indices.stream().mapToInt(k->k).toArray(),true,q.reason));
        }
        a.compute();return a;
    }
    static PointRoi points(int x1,int x2){return new PointRoi(new int[]{x1,x2},new int[]{48,48},2);}
    static void rejectNoise(boolean tissue)throws Exception{
        Random rng=new Random(87145);
        Analysis a=scene();a.cellOutput.summary.put("seedAlgorithm",tissue?"FP-Tissue-2":"FP-Culture-1");
        for(int mode=0;mode<5;mode++){
            for(int i=0;i<14400;i++)for(ImageProcessor ip:new ImageProcessor[]{a.cellOutput.bodyImage,a.cellOutput.nuclearImage}){
                int x=i%144,y=i/144;
                ip.set(i,mode==0?0:mode==1?65535:mode==2?500+x*60+y*85:mode==3?3000+rng.nextInt(2000):i%21==0?4600:3500);
            }
            CellMap model=PointContour.network(a);
            for(int x:new int[]{85,125,18,58})reject(()->PointContour.prepare(a,new PointRoi(x,50),model));
        }
    }
    public static void main(String[] args)throws Exception{
        tests=0;Analysis a=trialScene();
        check(PointContour.supported(a)&&PointContour.editable(a),"point unavailable");
        CellMap m=PointContour.network(a);
        check(m.nx==72&&m.ny==50,"normalized plane dimensions");
        int[] raw=new int[14400];for(int k=0;k<raw.length;k++)raw[k]=a.gray.getProcessor().get(k);
        Result before=a.result;
        CellCheck left=a.cellOutput.checks.get(0),right=a.cellOutput.checks.get(1);
        reject(()->OutlineTrial.preview(a,null,m));
        reject(()->PointContour.prepare(a,new PointRoi(38,48),m,right));
        PointContour trial=OutlineTrial.preview(a,right,m);
        check(trial.preset&&trial.target==right&&trial.agreement>.20&&trial.describe().contains("试画"),"automatic anchor");
        check(a.result==before&&!a.hasFeedback()&&trial.oldCount==right.missed.length,"trial committed");
        long rawCandidate=0;for(int k:right.missed)rawCandidate+=raw[k];
        long rawEdit=0;for(int y=45;y<51;y++)for(int x=82;x<88;x++)rawEdit+=raw[y*144+x];
        String message=trial.readout(new Roi(82,45,6,6));
        check(trial.oldRaw==rawCandidate&&message.contains("积分 "+rawCandidate)&&message.contains("36 px")&&message.contains("积分 "+rawEdit),"incorrect preview readout");
        check(trial.readout(null).contains("没有")&&trial.readout(new Roi(-1,2,3,4)).contains("越界"),"bad trial readout");
        trial.commit(a,(Roi)trial.roi.clone());
        check("1".equals(a.result.summary.get("anchorAccepted"))&&a.cellEdits.get(0).preset==1,"trial audit");
        CellReviewTest.verify(a);
        a.undo();reject(()->trial.commit(a,trial.roi));
        PointContour changed=OutlineTrial.preview(a,left,m);
        check(changed.target==left&&changed.oldCount==Integer.parseInt(a.result.rows.get(0).get("pixels"))&&changed.oldRaw==Long.parseLong(a.result.rows.get(0).get("rawSum")),"target stats");
        changed.commit(a,new OvalRoi(24,34,28,28));
        check("1".equals(a.result.summary.get("anchorAdjusted"))&&a.cellEdits.get(0).preset==2&&a.result.boundaryReview.get(0).contains("手改疑点试画"),"edited trial audit");
        CellReviewTest.verify(a);a.undo();
        check(!a.result.summary.containsKey("anchorAdjusted")&&a.cellEdits.isEmpty(),"stale anchor audit");before=a.result;
        PointRoi choose=points(85,38);
        PointContour p=PointContour.prepare(a,choose,m);
        check(p.avoided==1&&p.roi.contains(85,48)&&!p.roi.contains(38,48),"wrong anchor");
        check(p.target!=null&&p.target.id==0&&p.count>64,"missing target");
        check(a.result==before&&!a.hasFeedback()&&a.result.rows.size()==1,"preview edited results");
        reject(()->p.commit(a,new Roi(8,8,4,4)));
        reject(()->p.commit(a,new Roi(34,22,70,50)));
        reject(()->p.commit(a,new Roi(42,22,70,50)));
        check(a.result==before&&a.cellEdits.isEmpty(),"failed commit modified results");
        p.commit(a,new OvalRoi(71,34,28,28));
        check(a.result.rows.size()==2&&a.cellEdits.get(0).prompted&&a.cellEdits.get(0).pixels.length!=p.count,"ignored manual change");
        check("1".equals(a.result.summary.get("pointAssisted"))&&a.result.boundaryReview.get(0).contains("point_assisted"),"no audit");
        check(a.cellEdits.get(0).preset==10&&"1".equals(a.result.summary.get("clickAdjusted"))&&a.result.boundaryReview.get(0).contains("手改点选"),"missing redrawn record");
        CellReviewTest.verify(a);
        reject(()->p.commit(a,p.roi));
        reject(()->PointContour.prepare(a,choose,m));
        a.undo();check(a.result.rows.size()==1&&a.cellEdits.isEmpty()&&!a.result.summary.containsKey("pointAssisted"),"undo");
        reject(()->p.commit(a,p.roi));
        PointContour q=PointContour.prepare(a,points(38,85),m);
        check(q.target.id==1&&q.target.pending,"wrong contour");
        q.commit(a,(Roi)q.roi.clone());
        check(a.result.rows.size()==1&&a.cellEdits.get(0).choice==2&&a.cellEdits.get(0).pixels.length==q.count,"replacement");
        check(a.cellEdits.get(0).preset==9&&"1".equals(a.result.summary.get("clickAccepted"))&&!a.result.summary.containsKey("boxAccepted"),"point accepted");
        CellReviewTest.verify(a);a.undo();
        a.cellOutput.checks.remove(1);a.compute();
        PointContour added=PointContour.prepare(a,new PointRoi(85,48),m);
        check(added.target==null,"spurious review origin");added.commit(a,added.roi);
        check(a.cellEdits.get(0).choice==3&&a.result.rows.size()==2,"point addition");
        check(a.cellEdits.get(0).preset==9&&a.result.boundaryReview.get(0).contains("采纳点选补入"),"addition acceptance");
        CellReviewTest.verify(a);a.undo();
        reject(()->PointContour.prepare(a,points(85,89),m));
        reject(()->PointContour.prepare(a,points(85,152),m));
        reject(()->PointContour.prepare(a,points(10,120),m));
        reject(()->PointContour.prepare(a,null,m));
        reject(()->PointContour.prepare(a,new PointRoi(new int[8],new int[8],8),m));
        reject(()->CellMap.forPoint(new FloatProcessor(12,12),new FloatProcessor(12,12),true));
        reject(()->CellMap.forPoint(new ByteProcessor(12,12),new ByteProcessor(11,12),false));
        a.cellOutput.summary.put("seedAlgorithm","FP-Seed-1");
        check(!PointContour.supported(a),"route not enforced");
        reject(()->PointContour.prepare(a,choose,m));
        for(int k=0;k<raw.length;k++)if(raw[k]!=a.gray.getProcessor().get(k))throw new AssertionError("raw changed");
        rejectNoise(true);rejectNoise(false);
        System.out.println("PointContourTest OK "+tests);
    }
}
