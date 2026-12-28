package lens;
import ij.*;
import java.nio.file.*;
import java.awt.Window;
import static lens.VisionDesktopTest.*;

public final class CompareDesktopTest {
    static CompareWindow window;
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            Analysis a=PointContourTest.scene();Result initial=a.result;
            ImagePlus ref=initial.instances.duplicate();
            ref.getProcessor().set(4,4,33);
            ui(()->{
                d=new Desk();d.setVisible(true);a.src.show();ref.show();d.view(a);click("countQC");
                ok(d.buttons.get("qcCompare").isEnabled(),"no comparison");
                CompareWindow.start(d.inspector,ref,false);
                ok(d.inspector.busy,"worker not started");
            });PointDesktopTest.waitPoint();
            ui(()->{
                for(Window w:d.getOwnedWindows())if(w instanceof CompareWindow&&w.isShowing())window=(CompareWindow)w;
                ok(window!=null,"missing window");
                ok(window.evidence.tp==1&&window.evidence.fn==1&&window.refs==1,"missing discrepancy");
                window.next.doClick();
                ok(window.display!=null&&window.display.getOverlay().size()==1&&window.status.getText().contains("#33"),"navigate");
                window.display.getProcessor().set(4,4,31);
                ok(window.evidence.difference.getProcessor().get(4,4)==4,"saved map changed");
                ok(d.work.getRoi()==null&&d.a.result==initial&&!a.hasFeedback(),"changed measurement");
                window.display.changes=false;window.display.close();window.previous.doClick();
                ok(window.display.getProcessor().get(4,4)==4,"stale difference view");
                window.display.close();window.dispose();d.shutdown();
            });
            System.out.println("CompareDesktopTest OK "+count);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.err.println(d==null?"":d.phase.getText());System.exit(1);}
    }
}
