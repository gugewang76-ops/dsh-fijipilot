package lens;
import ij.*;
import ij.gui.PointRoi;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;

public final class MembraneDesktopTest{
    static void open(){
        d=new Desk();d.setVisible(true);
        ImagePlus source=MembraneTest.scene(32,24,false);source.show();
        d.bind(source,d.fresh(false));click("labHome");
        d.personal.route.setSelectedIndex(13);
        ok(d.personal.scope.getText().contains("亮膜")&&!d.personal.cell.isEnabled()&&!d.personal.rim.isShowing(),"method");
        d.personal.nuc.setText("1");d.personal.measure.setText("2");d.personal.min.setText("0");click("labRun");
    }
    static void review()throws Exception{
        Analysis a=d.a;ImagePlus prior=a.result.instances.duplicate();
        PointRoi p=MembraneTest.firstDraft(a);
        ui(()->{
            ok(a.cellPlan.membrane&&a.p.channel==2&&p!=null&&d.tabs.getSelectedComponent()==d.inspector.page,"measurement");
            ok(d.buttons.get("qcPoint").isEnabled(),"point enabled");
            try{String state=d.remote(null);ok(state.contains("FP-Membrane-1")&&state.contains("raw_float32")&&state.contains("\"pointAvailable\":true"),"DSH summary");}
            catch(Exception e){throw new RuntimeException(e);}
            d.work.setRoi(p);click("qcPoint");
        });
        PointDesktopTest.waitPoint();shot("bright-rim-point");
        ui(()->{
            ok(d.inspector.pending()&&d.work.getRoi().isArea()&&PixelGuard.same(a.result.instances,prior),"draft");
            click("qcKeep");ok(a.cellEdits.size()==1,"explicit keep");click("qcUndo");
            ok(!a.hasFeedback()&&PixelGuard.same(prior,a.result.instances),"undo");
            CellContactsTest.fixture(a,true);d.refresh();click("advScan");
        });
        BoundaryDesktopTest.settle();shot("bright-rim-contact");
        ui(()->{
            ok(d.boundary.more.isSelected()&&d.boundary.remaining()==2,"disagreements");
            ok(!d.boundary.direct.isEnabled()&&!d.buttons.get("advYes").isEnabled(),"manual");
            click("advCompare");
            ok(!d.buttons.get("advYes").isEnabled()&&d.buttons.get("advDraw").isEnabled(),"only hand corrections");
            click("advSkip");ok(!a.hasFeedback()&&d.boundary.remaining()==1,"skip");
            click("advAgain");ok(d.boundary.remaining()==2,"return");
            click("advKeep");ok(a.kept.size()==1&&d.boundary.remaining()==1,"keep");
            click("advUndo");ok(!a.hasFeedback()&&d.boundary.remaining()==2,"undo keep");
            click("advFlow");ok(d.flow.plan.code().contains("CELLS 1 1 true 0 membrane\nTRIAGE\nMEASURE"),"review workflow");
        });
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(MembraneDesktopTest::open);CompactDesktopTest.ready();shot("bright-rim-review");
            review();
            ui(()->{
                ImagePlus raw=MembraneTest.scene(16,24,true);raw.show();
                d.bind(raw,d.fresh(false));new CellPlan(1,1,true,0,"membrane").run(d.a);d.refresh();
                ok(d.report.getText().contains("计数未定")&&!d.report.getText().contains("整细胞 0 个"),"unsafe count");
            });
            System.out.println("MembraneDesktopTest PASS "+count);System.exit(0);
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
}
