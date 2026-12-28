package lens;
import ij.*;
import ij.gui.*;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;

public class ReviewDesktopTest {
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(()->{
                d=new Desk();d.setVisible(true);
                ImagePlus img=AutoReviewTest.blob();img.show();d.bind(img,AutoReviewTest.rules());
                ok(d.dense.isSelected(),"dense setting");click("countQC");
                ok(d.tabs.getSelectedComponent()==d.inspector.page,"review page");
                d.work.setRoi(new Line(65,32,65,102));click("qcSplit");
                ok(d.a.result.rows.size()==2,"manual split");
                d.work.setRoi(new Roi(58,57,13,12));click("qcMerge");
                ok(d.a.result.rows.size()==1,"manual merge");
                click("qcUndo");ok(d.a.result.rows.size()==2,"undo");
                click("qcUndo");ok(d.a.instanceEdits.isEmpty(),"reset");
                click("qcBack");d.splitTouching.doClick();ok(!d.dense.isSelected(),"disable dense");
                click("tissue");d.vision.modelBox.setSelectedIndex(4);click("vAll");
            });idle();
            ui(()->{
                VisionPanel v=d.vision;ok(v.draft!=null&&v.draft.recipe.mode==4,"automatic cells");
                ok(v.draft.audit!=null&&!v.draft.audit.zones.isEmpty(),"found uncertain tiles");
                click("vReview");ok(v.focus==0&&d.work.getRoi()==null,"non-destructive focus");
                d.work.setRoi(new Roi(266,50,8,8));click("vTarget");
                d.work.setRoi(new Roi(8,15,8,8));click("vBackground");click("vLearn");
            });idle();shot("auto-review");
            ui(()->{
                VisionPanel v=d.vision;ok(v.rounds()==1&&v.trained.mode==4,"learned");
                click("vApply");ok(d.a.vision!=null&&d.a.reviewInfo!=null,"accepted");
                Workflow w=Workflow.start(d.a);
                ok(w.code().contains("FP-AutoC-1")&&w.code().contains("CHECK"),"method and feedback recorded");
                d.tabs.setSelectedComponent(v.page);click("vReview");ok(d.work.getRoi()==null,"review after accept");
            });
            System.out.println("PASS ReviewDesktopTest "+count);System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
