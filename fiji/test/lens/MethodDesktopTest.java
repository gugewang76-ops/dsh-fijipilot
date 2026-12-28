package lens;
import ij.*;
import java.nio.file.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static lens.VisionDesktopTest.*;

public final class MethodDesktopTest {
    static MethodTrial.Window dialog;
    static void open()throws Exception{
        dialog=null;ui(()->{click("qcMethods");ok(d.inspector.busy,"not running");});
        for(int i=0;i<250;i++){
            Thread.sleep(50);
            ui(()->{for(Window w:d.getOwnedWindows())if(w instanceof MethodTrial.Window&&w.isShowing())dialog=(MethodTrial.Window)w;});
            if(dialog!=null)return;
        }
        throw new AssertionError("comparison missing "+d.phase.getText());
    }
    static void closeTrial(boolean use)throws Exception{
        ui(()->{if(use)dialog.apply.doClick(0);else dialog.close.doClick(0);});
        for(int j=0;j<80;j++){
            Thread.sleep(20);boolean[] done={false};ui(()->done[0]=!d.inspector.busy);
            if(done[0])return;
        }
        throw new AssertionError("dialog stuck");
    }
    static void save(){
        try{
            BufferedImage image=new BufferedImage(dialog.getWidth(),dialog.getHeight(),BufferedImage.TYPE_INT_RGB);
            Graphics2D g=image.createGraphics();dialog.paint(g);g.dispose();
            ImageIO.write(image,"png",root.resolve("methods.png").toFile());
        }catch(Exception e){throw new AssertionError(e);}
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ImagePlus im=MethodTrialTest.synthetic();
            Analysis start=MethodTrialTest.run(im,"broad");
            ui(()->{d=new Desk();d.setVisible(true);im.show();d.view(start);click("countQC");});
            open();
            ui(()->{
                ok(!dialog.chosen&&dialog.apply.isEnabled(),"premature application");
                dialog.channel.setSelectedIndex(2);dialog.next.doClick(1);ok(dialog.index==1,"next");
                dialog.back.doClick(1);ok(dialog.index==0,"back");save();
            });
            closeTrial(false);
            ui(()->ok(d.a==start&&d.a.survey==null,"view changed results"));
            open();Analysis pick=dialog.trial.other;closeTrial(true);
            ui(()->{ok(d.a==pick&&d.a!=start,"new preview missing");d.a.survey=new FieldSurvey(d.a);d.a.survey.checks.toggle(d.a.result,1);});
            open();ui(()->ok(!dialog.apply.isEnabled(),"overwrites user marks"));closeTrial(false);
            ui(()->ok(d.a==pick&&d.a.survey.checks.contains(1),"lost marks"));
            System.out.println("MethodDesktopTest OK "+count);System.exit(0);
        }catch(Throwable failure){failure.printStackTrace();System.exit(1);}
    }
}
