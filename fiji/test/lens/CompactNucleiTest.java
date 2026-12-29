package lens;
import ij.*;
import ij.process.*;
import ij.gui.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class CompactNucleiTest {
    static ImagePlus grid(int shift,boolean single){
        int w=144,h=112;
        ShortProcessor nuclei=new ShortProcessor(w,h),signal=new ShortProcessor(w,h);
        Random rnd=new Random(1234+shift);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double dx=(x+15-shift)%15-7,dy=(y+15-shift)%15-7,d=Math.hypot(dx,dy);
            int index=(x+15-shift)/15+13*((y+15-shift)/15);
            double r=new double[]{4.2,5.4,2.4,3.5,4,2.1,5.7}[index%7];
            double amp=index%4==0?900:3150;
            nuclei.set(x,y,92+rnd.nextInt(100)+(int)(amp*Math.min(1,Math.max(0,(r+.8-d)/1.6))));
            signal.set(x,y,47000+((x*79+y*y)%9451));
        }
        if(single)return new ImagePlus("DAPI",nuclei);
        ImageStack stack=new ImageStack(w,h);
        stack.addSlice("DAPI",nuclei);stack.addSlice("IF",signal);
        ImagePlus im=new ImagePlus("Grid",stack);im.setDimensions(2,1,1);return im;
    }
    static Analysis plain(ImagePlus im){
        Params p=new Params();p.channel=im.getNChannels();p.threshold="fixed";
        p.low=0;p.high=im.getBitDepth()==8?255:65535;
        return new Analysis(im,p,null);
    }
    static Analysis run(ImagePlus im,int radius){
        Analysis a=plain(im);new CellPlan(1,1,true,0,"compact"+radius).run(a);
        return a;
    }
    static int verify(Analysis a)throws Exception{
        CellReviewTest.verify(a);CellAudit.verify(a.gray,a.result);
        int missed=0,w=a.gray.getWidth();BitSet all=new BitSet();
        for(CellCheck c:a.cellOutput.checks){
            check(CellCheck.point(a,new PointRoi(c.x,c.y))==c,"ambiguous origin");
            if(c.id!=0)continue;
            missed++;
            check(Arrays.binarySearch(c.missed,c.y*w+c.x)>=0,"anchor outside proposal");
            int last=-1;
            for(int k:c.missed){
                if(k<=last||all.get(k)||(!c.rimConflict&&a.cellOutput.labels[k]!=0)||a.cellOutput.nuclearCore.get(k))throw new AssertionError("overlap or duplicate");
                all.set(k);last=k;
            }
        }
        return missed;
    }
    static void testConflict(Analysis a)throws Exception{
        CellCheck conflict=a.cellOutput.checks.stream().filter(q->q.rimConflict).findFirst().orElseThrow(()->new AssertionError("expected overlapping halo"));
        int[] old=a.cellOutput.labels.clone();
        int w=a.gray.getWidth(),h=a.gray.getHeight(),total=a.result.rows.size();
        String detail=RimReview.detail(a,conflict);
        int[] region=RimReview.region(a,conflict);
        int[] expected=old.clone();BitSet all=(BitSet)a.cellOutput.nuclearCore.clone();
        int neighbour=0;
        for(int k:conflict.missed){expected[k]=total+1;all.set(k);}
        CompactNuclei.expand(w,h,expected,all,CompactNuclei.radius(a.cellPlan.method));
        int n=0;
        for(int i=0;i<expected.length;i++)if(expected[i]==total+1){
            if(region[n++]!=i)throw new AssertionError("local rim disagreement");
            if(old[i]>0)neighbour=old[i];
        }
        check(n==region.length&&neighbour>0&&detail.contains("重分")&&a.cellEdits.isEmpty(),"unsafe preview");
        int target=neighbour;
        CellCheck accepted=a.cellOutput.checks.stream().filter(q->q.id==target).findFirst().get();
        CellCheck.edit(a,accepted,1,null);
        reject(()->RimReview.detail(a,conflict));
        reject(()->CellCheck.edit(a,conflict,1,null));
        check(a.cellEdits.size()==1&&a.result.rows.size()==total,"locked neighbour changed");
        a.undo();
        CellCheck.edit(a,conflict,1,null);
        check(a.result.rows.size()==total+1&&"1".equals(a.result.summary.get("acceptedRimConflicts")),"missing reallocation");
        check(Arrays.equals(expected,CellCheck.labels(a.cellOutput,a.cellEdits)),"wrong adjustment");
        verify(a);
        a.undo();verify(a);
        check(a.cellEdits.isEmpty()&&Arrays.equals(old,a.cellOutput.labels)&&!a.result.summary.containsKey("acceptedRimConflicts"),"undo overlap");
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        reject(()->new CellPlan(1,1,true,0,"compact9"));
        reject(()->new CellPlan(1,2,true,0,"compact1"));
        reject(()->new CellPlan(1,1,true,0,"auto"));
        reject(()->new CompactNuclei(new FloatProcessor(64,64),0,1));
        reject(()->new CompactNuclei(new ByteProcessor(16,64),0,1));
        int[] ix=new int[35];ix[2*7+1]=2;ix[2*7+5]=1;
        BitSet b=new BitSet();b.set(15);b.set(19);
        CompactNuclei.expand(7,5,ix,b,2);
        check(ix[17]==2&&ix[16]==2&&ix[18]==1&&ix[0]==0&&ix[1]==2&&ix[15]==2&&ix[19]==1,"rim/tie");
        Analysis zero=run(new ImagePlus("blank",new ByteProcessor(55,55)),0);
        check(zero.result.rows.isEmpty()&&zero.result.warnings.size()>0,"flat image");verify(zero);
        ImagePlus im=grid(0,false);Analysis a=run(im,0),rim=run(im,2),single=run(grid(0,true),0);
        int n=a.result.rows.size();int m=verify(a),mr=verify(rim);
        System.out.println("Compact grid "+n+" + "+m+" / "+mr);
        check(n>20&&m>=1&&mr>=1,"no secondary examples");
        check(a.result.rows.size()==rim.result.rows.size()&&a.cellOutput.nuclearCore.equals(rim.cellOutput.nuclearCore),"rim changed nuclei");
        check(PixelGuard.same(a.result.instances,single.result.instances)&&!PixelGuard.same(a.gray,single.gray),"single-channel mismatch");
        check(!a.result.summary.containsKey("cellArea")&&!rim.result.summary.containsKey("bodyChannel")&&
            "nuclear_regions".equals(a.result.summary.get("instanceSeparation"))&&"2".equals(rim.result.summary.get("nuclearRimPx")),"semantics");
        int extra=0;
        for(int i=0;i<a.cellOutput.labels.length;i++){
            if(a.cellOutput.labels[i]>0&&rim.cellOutput.labels[i]!=a.cellOutput.labels[i])throw new AssertionError("core overwritten");
            if(a.cellOutput.labels[i]==0&&rim.cellOutput.labels[i]!=0)extra++;
        }
        check(extra>0,"rim missing");
        check(!ShapeModel.key(a).equals(ShapeModel.key(rim))&&!ShapeModel.key(a).equals(ShapeModel.key(single)),"feedback isolation");
        ReviewCrop crop=new ReviewCrop(rim,0,0,90);
        check(crop.captions[2].contains("轮廓")&&!crop.note.contains("胞质"),"wrong channels");
        MethodTrial trial=new MethodTrial(rim);
        check(PixelGuard.same(trial.other.result.instances,a.result.instances)&&trial.current==rim,"method contrast");
        CellCheck first=null,second=null,miss=null;
        for(CellCheck c:rim.cellOutput.checks){
            if(c.id==0)miss=c;else if(first==null)first=c;else second=c;
        }
        CellCheck.edit(rim,miss,1,null);
        check(rim.result.rows.size()==n+1,"omission not added");
        int included=(int)rim.result.instances.getProcessor().getf(miss.missed[0]);
        check(included>0&&Integer.parseInt(rim.result.rows.get(included-1).get("pixels"))==miss.missed.length,"wrong area");
        verify(rim);rim.undo();verify(rim);
        check(rim.result.rows.size()==n&&rim.cellEdits.isEmpty(),"undo");
        CellCheck.edit(rim,first,0,null);CellCheck.edit(rim,second,1,null);
        CellCheck.edit(rim,miss,1,null);verify(rim);
        check(rim.result.rows.size()==n,"include excluded wrong");
        byte[] data=InstanceLearner.feedback(null,rim);
        check(InstanceLearner.forField(data,rim).objects.bank.size()==3,"feedback lost");
        ShapeModel rank=new ShapeModel(ShapeModel.key(rim),UUID.randomUUID().toString(),data,true);
        reject(()->rank.run(a));
        Analysis fresh=run(grid(2,false),2);ImagePlus before=fresh.result.instances.duplicate();
        rank.run(fresh);check(PixelGuard.same(before,fresh.result.instances),"order changed masks");
        Workflow f=Workflow.start(rim);f.add("MEASURE");
        Path path=Paths.get(args[0],"compact.fpflow");f.save(path);
        Workflow saved=Workflow.load(path);Analysis replay=saved.begin(grid(2,false),false);
        check(!replay.hold.isEmpty()&&replay.needsReview&&replay.position==2&&replay.cellEdits.isEmpty(),"unsafe replay");
        check(PixelGuard.same(replay.result.instances,before)&&!PixelGuard.same(before,rim.result.instances),"coordinates copied");
        verify(replay);CellAuditTest.save(Paths.get(args[0]),replay);
        Analysis wide=run(grid(0,false),8);verify(wide);
        testConflict(wide);
        im.getStack().getProcessor(1).set(3,45678);
        reject(()->PixelGuard.check(a));
        System.out.println("CompactNucleiTest OK "+tests);
    }
}
