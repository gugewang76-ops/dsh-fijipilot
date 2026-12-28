package lens;
import ij.ImageJ;
import ij.gui.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;
public final class VisionDesktopTest {
    static Desk d;static Path root;static int count,initial;
    static void ok(boolean b,String msg){count++;if(!b)throw new AssertionError(msg+"  "+d.phase.getText()+" / "+d.vision.info.getText());}
    static void ui(Runnable r)throws Exception{SwingUtilities.invokeAndWait(r);}
    static void idle()throws Exception{
        for(int k=0;k<400;k++){
            Thread.sleep(50);boolean[] done={false};ui(()->done[0]=!d.vision.busy&&!d.flow.busy);
            if(done[0])return;
        }throw new AssertionError("timeout");
    }
    static void click(String b){d.buttons.get(b).doClick(1);}
    static void shot(String name)throws Exception{
        ui(()->d.toFront());Thread.sleep(400);
        ImageIO.write(new Robot().createScreenCapture(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize())),"png",root.resolve(name+".png").toFile());
    }
    static void saveCompare()throws Exception{
        SwingUtilities.invokeLater(()->click("vCompare"));
        for(int k=0;k<40;k++){
            Thread.sleep(120);boolean[] shown={false};
            ui(()->{for(Window w:d.getOwnedWindows())if(w instanceof JDialog&&w.isShowing())shown[0]=true;});
            if(!shown[0])continue;
            Thread.sleep(350);
            ui(()->{for(Window w:d.getOwnedWindows())if(w instanceof JDialog&&w.isShowing()){
                try{BufferedImage pic=new BufferedImage(w.getWidth(),w.getHeight(),BufferedImage.TYPE_INT_RGB);
                Graphics2D g=pic.createGraphics();w.paint(g);g.dispose();ImageIO.write(pic,"png",root.resolve("compare.png").toFile());}
                catch(Exception e){throw new AssertionError(e);}finally{w.dispose();}
            }});
            return;
        }throw new AssertionError("missing comparison");
    }
    public static void main(String[] argv){
        try{
            root=Paths.get(argv[0]);new ImageJ(ImageJ.STANDALONE);
            ui(()->{
                d=new Desk();d.setVisible(true);d.tabs.setSelectedComponent(d.vision.page);
                click("tissue");ok(d.a.p.channel==2&&d.a.p.structureChannel==1,"paired demo");
                d.tabs.setSelectedComponent(d.flow.page);click("fRec");ok(d.flow.recording,"record");
                d.tabs.setSelectedComponent(d.vision.page);click("vAll");ok(d.vision.busy,"background worker");
            });idle();
            ui(()->{
                VisionPanel.Draft v=d.vision.draft;ok(v!=null&&v.size()>1000,"foreground");
                initial=v.size();
                ok(v.selected.get(60*540+266)&&v.recipe.channel==1,"debris identified");
                ok(d.a.regions.isEmpty()&&d.a.vision==null,"unconfirmed draft");
                d.work.setRoi(new PointRoi(266,60));click("vKeep");
                ok(v.size()<initial&&v.size()>500,"object retention");
                click("vUndo");ok(v.size()==initial,"undo retention");
                d.work.setRoi(new OvalRoi(242,36,48,48));click("vMinus");ok(!v.selected.get(60*540+266),"manual rejection");
                ok(d.vision.rounds()==0,"no automatic training");
                click("export");ok(d.phase.getText().contains("候选")&&d.vision.draft==v,"uncommitted draft guard");
                click("vLearn");ok(d.vision.busy,"train");
            });idle();
            ui(()->{
                ok(d.vision.rounds()==1&&d.vision.trained.model.negatives()>0,"negative sample learned");
                ok(d.vision.trained.model.positives()==0,"no inferred labels");
                ok(d.vision.draft.size()<initial,"after training");
                try{
                    Path file=root.resolve("demo.fpmodel");d.vision.trained.save(file);
                    ok(VisionRecipe.decode(VisionRecipe.read(file,1100000)).code().equals(d.vision.trained.code()),"model file");
                }catch(Exception e){throw new AssertionError(e);}
            });
            shot("vision");saveCompare();
            ui(()->{
                VisionPanel.Draft v=d.vision.draft;
                d.work.setRoi(new OvalRoi(182,163,12,12));click("vPlus");
                ok(v.selected.get(169*540+188)&&!v.selected.get(60*540+266),"edits survive learning");
                click("vUndo");ok(v.edit.minus.isEmpty()&&v.edit.plus.isEmpty(),"no resubmission");
                click("vApply");ok(d.vision.draft==null&&d.a.vision!=null&&d.a.locked.contains(0),"accepted");
                ok(d.a.p.channel==2&&d.a.result.summary.get("structureChannel").equals("1"),"source and target");
                ok(d.a.src.getRoi()==null,"original");
                d.minimum.setText("12");click("capture");
                d.tabs.setSelectedComponent(d.flow.page);click("fRec");
                ok(!d.flow.recording,"stop record");
                String code=d.flow.plan.code();
                ok(code.contains("VISION ")&&code.contains("CHECK")&&code.contains("FILTER 12")&&code.endsWith("MEASURE\n"),"recorded step sequence");
                try{d.flow.plan.save(root.resolve("recorded.fpflow"));}catch(Exception e){throw new AssertionError(e);}
            });
            shot("flow");
            ui(()->{
                d.bind(VisualDemo.make(23),d.a.p.copy());d.tabs.setSelectedComponent(d.flow.page);
                click("fRestart");
            });idle();
            ui(()->{
                ok(d.a.program!=null&&d.a.hold.contains("复核"),"replay pause");
                ok(d.a.vision!=null&&d.a.vision.model.rounds()==1,"pinned learned model");
                d.tabs.setSelectedComponent(d.flow.page);click("fContinue");
            });idle();
            ui(()->{
                ok(d.a.stages.size()==1&&d.a.position==d.flow.size(),"replay complete");
                ok(d.a.p.minArea==12,"final filter");
                click("vRevert");ok(d.vision.rounds()==0&&d.a.vision.model.rounds()==1,"independent rollback");
                d.tabs.setSelectedComponent(d.vision.page);
                d.work.setRoi(new OvalRoi(10,8,240,210));click("vScope");
            });idle();
            ui(()->{
                VisionPanel.Draft v=d.vision.draft;BitSet copy=(BitSet)v.selected.clone();copy.andNot(v.scope);
                ok(copy.isEmpty()&&v.size()>100,"ellipse clipping");
                click("vClear");ok(d.vision.draft==null,"clear");
                click("vAll");d.work.setRoi(2,5,17,13);
            });idle();
            ui(()->{ok(d.vision.draft==null&&d.work.getRoi()!=null,"stale job");d.shutdown();});
            System.out.println("VisionDesktopTest "+count+" passed");System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
