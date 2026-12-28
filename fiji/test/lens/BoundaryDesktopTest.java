package lens;
import ij.*;
import ij.gui.*;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;
public class BoundaryDesktopTest{
    static void settle()throws Exception{
        for(int i=0;i<400;i++){Thread.sleep(50);boolean[] waiting={true};ui(()->waiting[0]=d.personal.busy||d.boundary.busy||d.flow.busy);if(!waiting[0])return;}
        throw new AssertionError("timeout");
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            boolean real=args.length>1;
            if(real){
                ui(()->{
                    d=new Desk();d.setVisible(true);ImagePlus im=IJ.openImage(args[1]);im.show();d.bind(im,d.fresh(false));
                    d.personal.weak.setSelected(true);click("labRun");
                });settle();
                ui(()->{click("advScan");});settle();
                ui(()->{if(d.boundary.remaining()==0)d.boundary.more.doClick();ok(d.a.result.rows.size()==67&&d.boundary.remaining()>0,"real cell scan");});shot("cell-advice");
                ui(()->{d.boundary.backdrop.setSelectedIndex(1);});shot("cell-nuclear");
                ui(()->{
                    int total=d.boundary.remaining();
                    click("advSkip");ok(d.boundary.remaining()==total-1&&!d.a.hasFeedback(),"skip");
                    click("advAgain");ok(d.boundary.remaining()==total,"revisit");
                    click("advCompare");click("advKeep");ok(d.a.result.rows.size()==67&&d.a.kept.size()==1,"keep");
                    click("advUndo");ok(d.a.kept.isEmpty()&&d.boundary.remaining()==total,"undo retention");
                    click("advCompare");click("advYes");ok(d.a.result.rows.size()==66&&d.a.instanceEdits.size()==1,"commit");
                    click("advUndo");ok(d.a.result.rows.size()==67&&d.boundary.remaining()==total,"undo suggestion");
                    click("advFlow");ok(d.flow.plan.code().contains("\nTRIAGE\nMEASURE"),"workflow");
                    click("fRestart");
                });settle();
                ui(()->{ok(d.boundary.visible()&&d.boundary.count(false)+d.boundary.count(true)>0&&d.a.result.rows.size()==67,"workflow pause");});
            }
            byte[] data=BoundaryTest.teach(false);
            ui(()->{
                if(!real){d=new Desk();d.setVisible(true);}
                Analysis a=InstanceLearnerTest.scene(80,false);a.src.show();d.view(a);
                click("labHome");d.personal.names.getEditor().setItem("分合窗口");click("labSelect");
                try{d.library.save(ShapeModel.key(a),null,data,"test");}catch(Exception e){throw new RuntimeException(e);}
                click("advPersonal");
            });settle();
            ui(()->{
                ok(d.boundary.remaining()==1&&d.a.result.rows.size()==2,"one personal proposal");
                ok(!d.boundary.compare&&!d.buttons.get("advYes").isEnabled()&&!d.buttons.get("advKeep").isEnabled(),"implicit reveal");
                ok(!d.boundary.line.getText().contains("合并")&&d.boundary.alternative.getText().equals("原图局部"),"anchoring");
                click("advYes");ok(d.a.result.rows.size()==2&&d.a.instanceEdits.isEmpty(),"hidden alternative applied");
                click("advCompare");
                ok(d.boundary.compare&&d.buttons.get("advYes").isEnabled()&&!d.a.hasFeedback(),"show alternative");
                click("advCompare");ok(!d.boundary.compare,"back to raw");
                d.boundary.direct.doClick();
                ok(d.boundary.compare&&d.boundary.direct.isSelected()&&!d.a.hasFeedback(),"direct mode");
                click("advKeep");ok(d.a.kept.size()==1&&d.a.result.rows.size()==2,"negative recorded");
                ExperimentDesktopTest.confirm("advTeach");
                try{ok(InstanceLearner.describe(d.library.read(ShapeModel.key(d.a))).contains("保留 1"),"learned rejection");}catch(Exception e){throw new RuntimeException(e);}
            });
            System.out.println("BoundaryDesktopTest PASS "+count);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}