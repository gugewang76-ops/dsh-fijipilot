package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.awt.Rectangle;
import java.util.Arrays;
import java.util.BitSet;
import static lens.ExperimentTest.*;

/** Generated masks with known targets. Does not need external images. */
public final class BoxContourTest {
    static BoxContour.Candidate circle(int cx,int cy,int rad){
        BitSet set=new BitSet();
        for(int y=0;y<100;y++)for(int x=0;x<144;x++)if((x-cx)*(x-cx)+(y-cy)*(y-cy)<rad*rad)set.set(y*144+x);
        return new BoxContour.Candidate(set.stream().toArray(),cy*144+cx);
    }
    static PointContour sample(Analysis a,boolean missed){
        int x=missed?85:38;
        return BoxContour.stage(a,new Rectangle(x-16,32,32,32),circle(x,48,11));
    }
    public static void main(String[] args)throws Exception{
        Analysis a=CellReviewTest.scene();
        check(BoxContour.supported(a),"not supported");
        Rectangle prompt=new Rectangle(22,32,32,32);
        BoxContour.rectangle(new Roi(prompt),144,100);
        reject(()->BoxContour.rectangle(new OvalRoi(22,32,32,32),144,100));
        reject(()->BoxContour.valid(new Rectangle(-1,0,32,32),144,100));
        reject(()->BoxContour.valid(new Rectangle(0,0,8,100),144,100));
        reject(()->BoxContour.valid(new Rectangle(0,0,145,32),600,400));
        CellMap net=BoxContour.network(a);
        float[] z=net.rectangle(prompt);
        check(z.length==6*96*96,"shape");
        Arrays.fill(z,0);
        reject(()->BoxContour.decode(z,prompt,144,100));
        for(int y=0;y<96;y++)for(int x=0;x<96;x++){
            int i=(96*y+x)*6;
            z[i]=Math.hypot(x-47.5,y-47.5)<6?5:-5;z[i+3]=5;
        }
        BoxContour.Candidate generated=BoxContour.decode(z,prompt,144,100);
        check(generated.pixels.length>350&&generated.pixels.length<550,"interpolation");
        check(Arrays.binarySearch(generated.pixels,generated.seed)>=0,"seed");
        z[3]=Float.NaN;
        reject(()->BoxContour.decode(z,prompt,144,100));
        reject(()->BoxContour.stage(a,prompt,circle(38,48,5)));
        PointContour draft=sample(a,false),omitted=sample(a,true);
        check(draft.target.id==1&&omitted.target.id==0,"target association");
        check(draft.retrySelection().getBounds().equals(prompt),"restore");
        ImagePlus initial=a.result.instances.duplicate();
        check(!a.hasFeedback()&&a.history.isEmpty(),"uncommitted edits");
        reject(()->draft.commit(a,new Roi(35,45,6,6)));
        check(PixelGuard.same(initial,a.result.instances)&&!a.hasFeedback(),"failed guard changed image");
        draft.commit(a,(Roi)draft.roi.clone());
        check(!PixelGuard.same(initial,a.result.instances)&&a.result.rows.size()==1,"replace");
        check("box_assisted".equals(a.result.rows.get(0).get("cellReview"))&&"10".equals(a.result.rows.get(0).get("reviewCode")),"wrong attribution");
        check(a.cellEdits.get(0).preset==7&&"1".equals(a.result.summary.get("boxAccepted")),"code");
        check(a.instanceModel==null,"inferred learning");
        CellAudit.verify(a.gray,a.result);
        reject(()->sample(a,false));reject(()->draft.commit(a,draft.roi));reject(()->omitted.keepOriginal(a));
        a.undo();check(PixelGuard.same(initial,a.result.instances)&&!a.hasFeedback(),"undo");
        sample(a,true).keepOriginal(a);
        check(a.cellEdits.get(0).choice==0&&a.cellEdits.get(0).preset==-4&&"1".equals(a.result.summary.get("draftDeclined")),"negative");
        check(PixelGuard.same(initial,a.result.instances),"decline altered measured pixels");
        reject(()->sample(a,true));
        sample(a,false).keepOriginal(a);
        check(a.cellEdits.get(1).choice==1&&"2".equals(a.result.summary.get("draftDeclined")),"positive");
        ObjectVotes votes=new ObjectVotes();votes.record(a.cellEdits);votes.record(a.cellEdits);
        check(votes.bank.size()==2&&!votes.bank.get(0).changed()&&!votes.bank.get(1).changed(),"duplicate or incorrect training");
        check(PixelGuard.same(initial,a.result.instances)&&a.instanceModel==null,"unexpected learning");
        a.undo();a.undo();
        PointContour m=sample(a,true);
        m.commit(a,new Roi(78,41,15,15));
        check(a.result.rows.size()==2&&a.cellEdits.get(0).preset==8&&"1".equals(a.result.summary.get("boxAdjusted")),"hand edit");
        CellAudit.verify(a.gray,a.result);
        a.undo();
        Analysis b=CellReviewTest.scene();PointContour u=sample(b,true);
        b.src.getStack().getProcessor(1).set(5,321);reject(()->u.commit(b,u.roi));reject(()->u.keepOriginal(b));
        check(!b.hasFeedback(),"stale assignment");
        System.out.println("BoxContourTest OK "+tests);
    }
}
