package lens;
import ij.*;
import java.awt.Window;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;

/** Check that using the comparison updates both the displayed method and the replay configuration. */
public final class SectionDesktopTest {
    static MethodTrial.Window dialog;
    static void open()throws Exception{
        dialog=null;
        ui(()->{click("qcMarker");ok(d.inspector.busy,"scan did not start");});
        for(int i=0;i<250;i++){
            Thread.sleep(45);
            ui(()->{for(Window w:d.getOwnedWindows())if(w instanceof MethodTrial.Window&&w.isShowing())dialog=(MethodTrial.Window)w;});
            if(dialog!=null)return;
        }
        throw new AssertionError("no comparison");
    }
    static void finish(boolean apply)throws Exception{
        MethodDesktopTest.dialog=dialog;
        MethodDesktopTest.closeTrial(apply);
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(()->{
                d=new Desk();d.setVisible(true);
                ImagePlus img=CompactNucleiTest.grid(2,false);img.show();d.bind(img,d.fresh(false));
                click("labHome");d.personal.route.setSelectedIndex(8);d.personal.rim.setSelectedIndex(2);
                ok(!d.personal.cell.isEnabled()&&d.personal.rim.isShowing(),"cell channel should be off");
                click("labRun");
            });
            CompactDesktopTest.ready();
            ui(()->{
                ok(d.a.cellPlan!=null&&d.a.cellPlan.method.equals("section2"),"new method missing");
                ok(d.buttons.get("qcMarker").getText().equals("对照密集小核"),"misleading label");
                ok(!d.buttons.get("qcBox").isShowing(),"invalid mode");
            });
            Analysis start=d.a;
            open();
            ui(()->{
                ok(!dialog.canPick&&dialog.apply.isEnabled(),"premature single-object view");
                ok(dialog.trial.other.cellPlan.method.equals("compact2"),"wrong rim");
            });
            finish(false);ui(()->ok(d.a==start,"preview changed method"));
            open();finish(true);
            ui(()->{
                ok(d.a.cellPlan.method.equals("compact2")&&d.personal.route.getSelectedIndex()==6,"method synchronization");
                ok(d.buttons.get("qcMarker").getText().equals("对照切片亮核"),"wrong reverse method");
                ok(d.personal.rim.getSelectedIndex()==2,"rim lost");
            });
            open();finish(true);
            ui(()->{
                ok(d.a.cellPlan.method.equals("section2")&&d.personal.route.getSelectedIndex()==8,"return synchronization");
                ok(PixelGuard.same(d.a.result.instances,start.result.instances),"comparison changed mask");
                d.a.survey=new FieldSurvey(d.a);d.a.survey.checks.toggle(d.a.result,1);
            });
            open();ui(()->ok(!dialog.apply.isEnabled(),"user approval can be overwritten"));finish(false);
            ui(()->ok(d.a.survey.checks.contains(1),"previous review disappeared"));
            System.out.println("SectionDesktopTest OK "+count);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}
