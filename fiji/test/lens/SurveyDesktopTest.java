package lens;
import ij.*;
import ij.gui.*;
import javax.swing.*;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import static lens.VisionDesktopTest.*;

public final class SurveyDesktopTest {
    static SurveyWindow f;
    static void launch()throws Exception{
        f=null;SwingUtilities.invokeLater(()->click("qcSurvey"));
        for(int k=0;k<80;k++){
            Thread.sleep(60);
            ui(()->{for(Window w:d.getOwnedWindows())if(w instanceof SurveyWindow&&w.isShowing())f=(SurveyWindow)w;});
            if(f!=null)return;
        }
        throw new AssertionError("missing survey");
    }
    static void save(){
        try{
            BufferedImage image=new BufferedImage(f.getWidth(),f.getHeight(),BufferedImage.TYPE_INT_RGB);
            Graphics2D g=image.createGraphics();f.paint(g);g.dispose();
            ImageIO.write(image,"png",root.resolve("survey.png").toFile());
        }catch(Exception e){throw new AssertionError(e);}
    }
    static void select(Component z,int x,int y){z.dispatchEvent(new MouseEvent(z,MouseEvent.MOUSE_CLICKED,0,0,x,y,1,false));}
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            Analysis a=FieldSurveyTest.field(469,389);
            ui(()->{d=new Desk();d.setVisible(true);a.src.show();d.view(a);click("countQC");});launch();
            ui(()->{
                ok(f.s.total==6&&f.s.remaining()==6&&f.channel.getItemCount()==1,"survey begin");
                f.unchecked.doClick(1);ok(f.verify.isEnabled()&&f.s.checks.at(f.result,f.pick)==1,"locate label");
                f.verify.doClick(1);ok(f.s.checks.contains(1)&&f.s.remaining()==6,"explicit check");
                f.unchecked.doClick(1);ok(f.s.checks.at(f.result,f.pick)==2,"next unchecked");
                select(f.chart,1,1);
                f.accept.doClick(1);ok(f.s.position==1&&f.s.remaining()==5,"next");
                f.back.doClick(1);ok(f.s.position==0&&f.restore.isEnabled(),"restore");
                f.restore.doClick(1);ok(f.s.remaining()==6,"unmark");
                f.accept.doClick(1);f.next.doClick(1);ok(f.s.position==2&&f.s.remaining()==5,"skip");
                select(f.chart,1,1);ok(f.s.position==0,"minimap");
                f.dispose();
            });launch();
            ui(()->{
                ok(f.s.remaining()==5&&f.s.checks.contains(1)&&f.progress.getText().contains("已核定 1"),"lost progress");f.next.doClick(1);
                save();select(f.outlined,f.outlined.getWidth()/2,f.outlined.getHeight()/2);
                ok(f.pick!=null&&f.s.core(1).contains(f.pick)&&!f.accept.isEnabled(),"center");
                f.locate.doClick(1);
            });
            ui(()->{
                ok(d.work.getRoi() instanceof PointRoi&&d.work.getRoi().getBounds().getLocation().equals(f.send),"not sent");
                ok(!d.a.hasFeedback()&&a.survey.remaining()==5,"unintended edits");
                d.work.deleteRoi();
            });
            Analysis b=PointContourTest.trialScene();
            ui(()->{b.src.show();d.view(b);click("countQC");});launch();
            ui(()->{
                ok(f.s.total==1&&f.channel.getItemCount()==4&&f.s.view==3&&f.s.missed[0]==1,"channel views");
                f.channel.setSelectedIndex(2);f.accept.doClick(1);
                ok(f.s.view==2&&f.s.remaining()==0&&!f.next.isEnabled(),"all marked");
                f.dispose();
            });
            ui(()->{
                click("qcMiss");click("qcInclude");
                ok(b.survey.remaining()==1&&b.survey.missed[0]==0&&b.survey.status[0]==2,"reopen edited block");
            });
            System.out.println("SurveyDesktopTest OK "+count);System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
