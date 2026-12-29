package lens;
import ij.*;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;

public final class CompactDesktopTest{
    static void ready()throws Exception{
        for(int j=0;j<260;j++){
            Thread.sleep(60);boolean[] done={false};ui(()->done[0]=!d.personal.busy);
            if(done[0])return;
        }
        throw new AssertionError("compact mode timed out");
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(()->{
                d=new Desk();d.setVisible(true);
                ImagePlus img=CompactNucleiTest.grid(0,false);img.show();d.bind(img,d.fresh(false));
                click("labHome");d.personal.route.setSelectedIndex(6);
                d.personal.rim.setSelectedIndex(2);
                ok(!d.personal.cell.isEnabled()&&d.personal.rim.isShowing(),"wrong inputs");
            });
            shot("compact-options");
            ui(()->{click("labRun");ok(d.personal.busy,"did not launch");});ready();
            ui(()->{
                ok(d.a.cellPlan!=null&&d.a.cellPlan.compact&&d.a.p.channel==2&&d.a.result.rows.size()>20,"no compact preview");
                ok(d.tabs.getSelectedComponent()==d.inspector.page&&d.buttons.get("qcMiss").isEnabled(),"no review");
                click("qcMiss");
                ok(d.inspector.inset.isVisible()&&d.inspector.guide.getText().contains("绿为测量")&&
                    !d.inspector.guide.getText().contains("胞质"),"incorrect overlay");
            });
            shot("compact-check");
            ui(()->{
                int num=d.a.result.suspects.size();d.inspector.density.setSelectedIndex(1);
                ok(d.a.result.suspects.size()==num&&d.inspector.density.isShowing(),"lost candidates");
                d.inspector.density.setSelectedIndex(0);
            });
            ui(()->{
                int n=d.a.result.rows.size();
                click("qcInclude");ok(d.a.result.rows.size()==n+1,"missing count");
                click("qcUndo");ok(d.a.result.rows.size()==n,"undo");
                click("qcNext");click("qcExclude");ok(!d.a.cellEdits.isEmpty(),"no reject");
                click("qcUndo");ok(d.a.cellEdits.isEmpty(),"undo reject");
                click("labOpen");click("labFlow");ok(d.flow.plan.code().contains("CELLS 1 1 true 0 compact2\nCHECK\nMEASURE"),"flow");
                click("labHome");d.personal.rim.setSelectedIndex(8);click("labRun");ok(d.personal.busy,"wide launch");
            });ready();
            ui(()->{
                boolean conflict=false;
                for(int i=0;i<d.a.result.suspects.size();i++){
                    click("qcMiss");
                    CellCheck c=CellCheck.lookup(d.a,d.inspector.focus);
                    if(c!=null&&c.rimConflict){conflict=true;break;}
                }
                ok(conflict&&d.buttons.get("qcInclude").getText().contains("重分"),"missed conflict");
            });
            shot("compact-conflict");
            ui(()->{
                int total=d.a.result.rows.size();
                ExperimentDesktopTest.confirm("qcInclude");
                ok(d.a.result.rows.size()==total+1&&d.a.result.summary.containsKey("reallocatedRimPixels"),"no remeasurement");
                click("qcUndo");ok(d.a.result.rows.size()==total,"undo rim");
                ImagePlus mono=CompactNucleiTest.grid(1,true);mono.show();d.bind(mono,d.fresh(false));
                click("labHome");d.personal.route.setSelectedIndex(6);d.personal.rim.setSelectedIndex(0);
                d.personal.measure.setText("1");click("labRun");ok(d.personal.busy,"no single analysis");
            });ready();
            ui(()->{
                ok(d.a.cellPlan!=null&&"compact0".equals(d.a.cellPlan.method)&&d.a.p.channel==1,"single channel");
                click("qcNext");ok(d.inspector.guide.getText().contains("核与测量同通道"),"single legend");
                click("labOpen");d.personal.route.setSelectedIndex(0);
                ok(d.personal.cell.isEnabled()&&!d.personal.rim.isShowing(),"reset to standard");
            });
            System.out.println("CompactDesktopTest OK "+count);System.exit(0);
        }catch(Throwable failure){failure.printStackTrace();System.exit(1);}
    }
}
