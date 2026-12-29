package lens;
import ij.*;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;

public final class ExactDesktopTest{
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ImagePlus im=ExactPlanesTest.stack();im.killRoi();
            ui(()->{
                d=new Desk();d.setVisible(true);im.show();im.setPosition(2,2,1);
                click("labHome");ExperimentDesktopTest.confirm("labExact");
                ok(d.personal.busy,"copy not started");
            });CompactDesktopTest.ready();
            ui(()->{
                ok(im.getWindow()!=null&&im.getBitDepth()==32&&im.getT()==1&&im.getZ()==2,"original changed");
                ok(d.a!=null&&d.a.src!=im&&d.a.p.expectedBits==16&&d.a.p.channel==2&&d.tabs.getSelectedComponent()==d.personal.page,"copy not bound");
                ok("2".equals(d.a.result.summary.get("originalZ")),"no audit");
                d.personal.route.setSelectedIndex(6);click("labRun");ok(d.personal.busy,"no analysis");
            });CompactDesktopTest.ready();
            ui(()->ok(d.a.cellPlan!=null&&d.a.cellPlan.compact&&d.a.result.rows.size()>20&&"32".equals(d.a.result.summary.get("originalBits")),"no instance source"));
            shot("exact-instance");
            ui(()->{
                WindowManager.setCurrentWindow(im.getWindow());
                im.getStack().getProcessor(im.getStackIndex(1,2,1)).setf(3,.5f);
                ExperimentDesktopTest.confirm("labExact");
            });CompactDesktopTest.ready();
            ui(()->ok(d.a.cellPlan!=null&&d.a.cellPlan.compact&&!im.isLocked()&&d.phase.getText().contains("0.5"),"failed copy replaced analysis"));
            System.out.println("ExactDesktopTest OK "+count);System.exit(0);
        }catch(Throwable failure){failure.printStackTrace();System.exit(1);}
    }
}
