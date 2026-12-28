package lens;
import ij.*;
import ij.gui.*;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;

/** ImageJ UI transactions, with a real processor, EDT and the bundled model. */
public final class PointDesktopTest {
    static void waitPoint()throws Exception{
        for(int n=0;n<240;n++){
            Thread.sleep(50);boolean[] done={false};
            ui(()->done[0]=!d.inspector.busy);
            if(done[0])return;
        }
        throw new AssertionError("point timeout");
    }
    static void start(){d.work.setRoi(PointContourTest.points(85,38));click("qcPoint");}
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            Analysis a=PointContourTest.trialScene();
            ui(()->{
                d=new Desk();d.setVisible(true);a.src.show();d.view(a);click("countQC");
                ok(d.inspector.page==d.tabs.getSelectedComponent()&&d.buttons.get("qcPoint").isEnabled(),"unavailable");
                click("qcPoint");ok(!d.inspector.pending()&&!d.inspector.busy&&d.work.getRoi()==null,"no click");
                ok(!d.buttons.get("qcTrial").isEnabled(),"should select a pin");
                click("qcMiss");ok(d.buttons.get("qcTrial").isEnabled(),"no proposal for focus");
                click("qcTrial");
            });waitPoint();
            ui(()->{
                ok(d.inspector.pending()&&((PointContour)d.inspector.preview).preset&&!d.a.hasFeedback(),"not trial");
                click("qcCancel");ok(!d.inspector.pending()&&!d.a.hasFeedback(),"cancel trial");
                click("qcTrial");
            });waitPoint();
            ui(()->{
                ok(d.inspector.pending(),"no second trial");
                click("qcUse");ok(d.a.result.rows.size()==2&&d.a.cellEdits.get(0).preset==1,"commit trial");
                click("qcUndo");ok(!d.a.hasFeedback(),"undo trial");
                start();ok(d.inspector.busy,"worker");
                d.work.setRoi(new PointRoi(84,49));
            });waitPoint();
            ui(()->{
                ok(!d.inspector.pending()&&d.work.getRoi().getBounds().x==84,"stale completion");
                start();
            });waitPoint();
            ui(()->{
                ok(d.inspector.pending()&&d.work.getRoi().isArea()&&!d.a.hasFeedback(),"not a preview");
                try{
                    java.util.Map<String,String> cmd=new java.util.HashMap<>();cmd.put("revision",Integer.toString(d.revision));
                    cmd.put("action","showCountReview");
                    String reply=d.remote(cmd);
                    ok(reply.contains("\"pointDraft\":true")&&reply.contains("\"pointAvailable\":true"),"remote return");
                    cmd.put("action","showPersonal");cmd.put("revision",Integer.toString(d.revision));
                    try{d.remote(cmd);throw new AssertionError("draft overwritten");}catch(IllegalStateException expected){ok(d.inspector.pending(),"rejected redirect");}
                }catch(Exception bad){throw new IllegalStateException(bad);}
                click("undo");ok(d.inspector.pending()&&d.a.result.rows.size()==1,"bypassed draft");
                click("qcRetry");ok(d.work.getRoi().getPolygon().npoints==2&&!d.inspector.pending(),"lost prior points");
                click("qcPoint");
            });waitPoint();
            ui(()->{
                ok(d.inspector.pending(),"retry");
                click("qcCancel");
                ok(!d.inspector.pending()&&d.work.getRoi()==null&&!a.hasFeedback(),"cancelled draft");
                start();
            });waitPoint();
            ui(()->{
                ok(d.inspector.pending(),"preview");
                d.work.setRoi(new Roi(1,2,8,8));click("qcUse");
                ok(d.inspector.pending()&&!a.hasFeedback(),"wrong manual ROI");
                d.work.setRoi(new OvalRoi(74,37,22,22));click("qcUse");
                ok(!d.inspector.pending()&&a.cellEdits.size()==1&&a.cellEdits.get(0).prompted&&a.result.rows.size()==2,"manual correction");
                ok(d.work.getRoi()==null&&a.result.rows.get(1).get("cellReview").equals("point_assisted"),"not recorded");
                click("qcUndo");ok(!a.hasFeedback()&&a.result.rows.size()==1,"undo point");
                d.work.setRoi(new PointRoi(3,3));click("qcPoint");
            });waitPoint();
            ui(()->{
                ok(!d.inspector.pending()&&d.work.getRoi() instanceof PointRoi&&!a.hasFeedback(),"unexpected background");
                start();
            });waitPoint();
            ui(()->{
                ok(d.inspector.pending(),"preview after refusal");
                d.closeWork();click("qcCancel");
                ok(!d.inspector.pending(),"cannot discard after image close");
            });
            Analysis touches=PointSplitTest.field();
            ui(()->{
                d.view(touches);click("countQC");d.work.setRoi(PointContourTest.points(38,85));click("qcDual");
            });waitPoint();
            ui(()->{
                ok(d.inspector.preview instanceof PointSplit&&d.work.getRoi()==null&&touches.result.rows.size()==1,"split changed preview count");
                ok(d.buttons.get("qcUse").getText().equals("采纳试分"),"bad split label");
                click("qcRetry");ok(d.work.getRoi() instanceof PointRoi&&!d.inspector.pending(),"two positive clicks not returned");
                click("qcDual");
            });waitPoint();
            ui(()->{
                d.work.setRoi(new Line(24,6,24,92));click("qcUse");
                ok(d.inspector.pending()&&touches.result.rows.size()==1,"bad manual split");
                d.work.setRoi(new Line(59,6,59,92));click("qcUse");
                ok(!d.inspector.pending()&&touches.result.rows.size()==2&&touches.result.boundaryReview.get(0).contains("two_point_redraw"),"missing split review");
                click("qcUndo");ok(touches.result.rows.size()==1,"manual split undo");
                d.work.setRoi(PointContourTest.points(85,38));click("qcDual");
            });waitPoint();
            ui(()->{
                d.inspector.mark.setSelected(false);click("qcUse");
                ok(d.inspector.mark.isSelected()&&touches.result.rows.size()==1,"committed while marks hidden");
                d.work.setHideOverlay(true);click("qcUse");
                ok(!d.work.getHideOverlay()&&touches.result.rows.size()==1,"committed while overlay hidden");
                click("qcUse");
                ok(touches.result.rows.size()==2&&touches.instanceEdits.size()==1,"accepted split");
                click("qcUndo");ok(!touches.hasFeedback(),"undo split did not clear history");
                d.shutdown();
            });
            System.out.println("PointDesktopTest OK "+count);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.err.println(d==null?"":d.phase.getText());System.exit(1);}
    }
}
