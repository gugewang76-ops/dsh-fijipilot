package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class PointSplitTest {
    static Analysis field()throws Exception{
        Analysis a=PointContourTest.scene();
        a.cellOutput.checks.remove(1);
        for(int y=0;y<100;y++)for(int x=0;x<144;x++){
            double r=Math.min(Math.hypot(x-38,y-48),Math.hypot(x-85,y-48));
            a.cellOutput.labels[y*144+x]=r<=25?1:0;
        }
        a.compute();return a;
    }
    static PointRoi pair(int u,int v){return PointContourTest.points(u,v);}
    static PointSplit preview(Analysis a,int u,int v){return PointSplit.prepare(a,pair(u,v),null,null);}
    static void checkShape(Analysis a,PointSplit d){
        int w=a.gray.getWidth(),n=w*a.gray.getHeight();
        BitSet seen=new BitSet();
        for(int k:d.parts.a){if(!d.roi.contains(k%w,k/w)||d.other.contains(k%w,k/w))throw new AssertionError("ROI A");seen.set(k);}
        for(int k:d.parts.b){if(!d.other.contains(k%w,k/w)||d.roi.contains(k%w,k/w)||seen.get(k))throw new AssertionError("ROI B");seen.set(k);}
        for(int k=0;k<n;k++)if((a.result.mask.getProcessor().get(k)>0)!=seen.get(k))throw new AssertionError("original lost");
        check(seen.cardinality()==d.parts.a.length+d.parts.b.length,"overlap");
        check(d.roi.contains(d.parts.anchor1%w,d.parts.anchor1/w)&&d.other.contains(d.parts.anchor2%w,d.parts.anchor2/w),"seed lost");
    }
    public static void main(String[] args)throws Exception{
        tests=0;Analysis a=field();Result before=a.result;
        reject(()->preview(a,38,39));reject(()->preview(a,38,142));
        reject(()->PointSplit.prepare(a,null,null,null));
        reject(()->PointSplit.prepare(a,new PointRoi(38,48),null,null));
        reject(()->PointSplit.prepare(a,new PointRoi(new int[]{34,42,85},new int[]{48,48,48},3),null,null));
        PointSplit q=preview(a,38,85),other=preview(a,85,38);
        check(a.result==before&&!a.hasFeedback()&&a.history.isEmpty(),"preview changed inputs");
        checkShape(a,q);checkShape(a,other);
        check(Arrays.equals(q.parts.a,other.parts.a)&&Arrays.equals(q.parts.b,other.parts.b),"point order matters");
        check(q.assisted,"network prior not used");
        reject(()->q.commit(a,new Roi(20,20,44,44)));
        reject(()->q.commit(a,new Line(23,12,23,92)));
        check(a.result==before&&a.history.isEmpty(),"failed cut changed result");
        String area=before.summary.get("positivePixels"),mean=before.summary.get("cellMean");
        q.commit(a,null);
        check(a.result.rows.size()==2&&a.instanceEdits.size()==1&&a.result.boundaryReview.get(0).contains("two_point_preview"),"missing edit");
        check(a.result.summary.get("positivePixels").equals(area)&&a.result.summary.get("cellMean").equals(mean),"changed intensity");
        CellAuditTest.groups(a,0,2,0);CellReviewTest.verify(a);
        reject(()->q.commit(a,null));
        reject(()->preview(a,38,85));
        byte[] bank=InstanceLearner.feedback(null,a);
        check(InstanceLearner.describe(bank).contains("分开 1 例"),"no learning");
        check(Arrays.equals(bank,InstanceLearner.feedback(bank,a)),"repeated example");
        a.compute();CellAuditTest.groups(a,0,2,0);
        a.undo();check(a.result.rows.size()==1&&a.instanceEdits.isEmpty(),"undo");
        reject(()->q.commit(a,null));
        PointSplit redraw=preview(a,38,85);
        redraw.commit(a,new Line(69,8,69,90));
        check(a.result.rows.size()==2&&a.result.boundaryReview.get(0).contains("two_point_redraw"),"manual line");
        CellAuditTest.groups(a,0,2,0);
        check(!Arrays.equals(q.parts.a,new int[0])&&Integer.parseInt(a.result.rows.get(0).get("pixels"))!=q.parts.a.length,"line ignored");
        a.undo();
        Analysis simple=new Analysis(AutoReviewTest.blob(),AutoReviewTest.rules(),null);
        PointSplit plain=PointSplit.prepare(simple,new PointRoi(new int[]{55,75},new int[]{65,65},2),null,null);
        checkShape(simple,plain);check(!plain.assisted,"incompatible model used");
        plain.commit(simple,null);check(simple.result.rows.size()==2,"geometry split");
        Analysis trained=InstanceLearnerTest.scene(60,true);
        byte[] t=BoundaryTest.teach(true);
        BoundaryAdvisor.Hint h=BoundaryAdvisor.review(trained,t).get(0);
        PointSplit fromHint=PointSplit.prepare(trained,new PointRoi(new int[]{48,72},new int[]{40,40},2),h,null);
        fromHint.commit(trained,null);
        check(trained.instanceEdits.get(0).original==h,"advice not linked");
        check(InstanceLearner.describe(InstanceLearner.feedback(t,trained)).contains("改画"),"redraw learning");
        System.out.println("PointSplitTest OK "+tests);
    }
}
