package lens;

import ij.*;
import ij.gui.*;
import ij.process.*;
import java.awt.Rectangle;
import java.util.*;
import static lens.ExperimentTest.*;
import static lens.BoxContourTest.circle;

public final class BoxFringeTest {
    static final int w=144,y=48;
    static PointContour near(Analysis a,int x){
        return BoxContour.stage(a,new Rectangle(x-16,32,32,32),circle(x,y,11));
    }
    static void verify(Analysis a,ImagePlus first,int count,int avoided,String oldSum)throws Exception{
        check(a.result.rows.size()==count,"count");
        int id=(int)a.result.instances.getProcessor().getf(y*w+38);
        check(id>=1&&oldSum.equals(a.result.rows.get(id-1).get("rawSum")),"original raw");
        for(int p=0;p<first.getWidth()*first.getHeight();p++){
            if((first.getProcessor().getf(p)>0)!=(a.result.instances.getProcessor().getf(p)==id))
                throw new AssertionError("lost neighbour pixel "+p);
        }
        check((""+avoided).equals(a.result.summary.getOrDefault("boxAvoidedPixels","0")),"avoided");
        check((""+(count-1)).equals(a.result.summary.getOrDefault("boxBeside","0")),"added");
        CellAudit.verify(a.gray,a.result);
    }
    public static void main(String[] args)throws Exception{
        Analysis a=CellReviewTest.scene();
        ImagePlus first=a.result.instances.duplicate();
        String sum=a.result.rows.get(0).get("rawSum");
        reject(()->near(a,56)); // >10% of proposed object
        reject(()->near(a,57)); // <10% of proposal but >5% of neighbour
        check(!near(a,60).addingBeside(),"free proposal mislabelled");
        check(!near(a,38).addingBeside(),"normal redraw mislabelled");
        PointContour proposal=near(a,58);
        check(proposal.addingBeside()&&proposal.target==null&&!proposal.canKeep(),"association");
        check(proposal.count==355&&proposal.fringe.blocked.length==18,"pixels");
        check(proposal.fringe.neighbour(a,38,48)&&!proposal.fringe.neighbour(a,58,48),"wrong neighbour");
        check(proposal.describe().contains("确认后新增 1 个")&&proposal.readout(proposal.roi).contains("保留邻居 #1"),"preview");
        check(!a.hasFeedback()&&a.history.isEmpty()&&a.instanceModel==null,"preview mutated");
        Roi touch=new Roi(48,43,18,11);
        check(proposal.readout(touch).contains("无法补入"),"conflict not visible");
        reject(()->proposal.commit(a,touch));
        reject(()->proposal.commit(a,new Roi(51,43,48,12))); // covers a second omitted object
        reject(()->proposal.keepOriginal(a)); // not an implicit rejection of the old neighbour
        verify(a,first,1,0,sum);
        check(a.history.isEmpty()&&!a.hasFeedback(),"rejected transaction wrote history");
        a.survey=new FieldSurvey(a);
        a.survey.checks.toggle(a.result,1);
        reject(()->near(a,58));reject(()->proposal.commit(a,proposal.roi));
        a.survey.checks.toggle(a.result,1);
        proposal.commit(a,(Roi)proposal.roi.clone());
        verify(a,first,2,18,sum);
        check(a.cellEdits.get(0).preset==7&&a.cellEdits.get(0).spared==18,"source");
        check(a.result.boundaryReview.get(0).contains("初稿避让邻居 18 px"),"no audit");
        reject(()->near(a,58));reject(()->proposal.commit(a,proposal.roi));
        ObjectVotes memory=new ObjectVotes();memory.record(a.cellEdits);
        check(memory.bank.isEmpty(),"positive anchor fabricated");
        Analysis copy=CellReviewTest.scene();
        CellCheck.resume(copy,a.cellEdits);copy.compute();verify(copy,first,2,18,sum);
        a.undo();verify(a,first,1,0,sum);
        check(!a.hasFeedback()&&PixelGuard.same(first,a.result.instances),"undo");
        PointContour edit=near(a,59);edit.commit(a,new Roi(52,41,14,14));
        verify(a,first,2,9,sum);
        check(a.cellEdits.get(0).preset==8,"adjusted");
        a.undo();verify(a,first,1,0,sum);
        CellCheck.edit(a,a.cellOutput.checks.get(0),1,null);
        reject(()->near(a,58));
        a.undo();
        CellCheck.edit(a,a.cellOutput.checks.get(0),0,null);
        reject(()->near(a,58));
        a.undo();verify(a,first,1,0,sum);
        // Simulated stale image. Disallow even if the proposed pixels still look plausible.
        PointContour stale=near(a,59);
        a.src.getStack().getProcessor(1).set(2,700);
        reject(()->stale.commit(a,stale.roi));
        check(!a.hasFeedback(),"stale");
        System.out.println("BoxFringeTest OK "+tests);
    }
}
