package lens;

import ij.*;
import ij.gui.Roi;
import java.awt.Rectangle;
import java.util.*;
import javax.swing.*;

public final class BlotFixDesktopTest {
    static WholeBlotPanel panel;
    static ImagePlus source;
    static int count;
    static void check(boolean b,String msg){
        count++;
        if(!b)throw new AssertionError(msg+" / "+panel.feedback.getText());
    }
    static void begin(){
        source=BlotLeadTest.image(true,true,true,false,1);source.show();
        panel=new WholeBlotPanel(null);panel.direction.setSelectedIndex(1);panel.perform("run");
    }
    static void click(String id){
        check(panel.buttons.get(id).isShowing()&&panel.buttons.get(id).isEnabled(),"disabled "+id);
        panel.buttons.get(id).doClick(0);
    }
    static void verify(){
        check(panel.result!=null&&!panel.result.spots.isEmpty(),"scan did not attach hints");
        int n=panel.result.rows.size();
        panel.work.setRoi(12,12,25,10);
        click("spot");check(panel.spot<0&&panel.work.getRoi().getBounds().x==12,"lost hand ROI");
        panel.work.deleteRoi();click("spot");
        check(panel.spot==0&&panel.work.getRoi()!=null&&panel.history.isEmpty(),"open");
        check(!panel.buttons.get("export").isEnabled()&&!panel.buttons.get("grid").isEnabled(),"overlap");
        Rectangle start=panel.work.getRoi().getBounds();
        click("spotNext");check(panel.spot>0,"next");click("spotBack");
        check(panel.work.getRoi().getBounds().equals(start),"back");
        click("spotIgnore");check(panel.spot>0&&panel.declinedSpots.get(0)&&panel.history.isEmpty(),"decline");
        click("spotExit");check(panel.spot<0&&panel.work.getRoi()==null&&panel.result.rows.size()==n,"exit");
        panel.result=BlotFixTest.layout();panel.declinedSpots.clear();panel.render(0,0);
        click("spot");check(panel.spot<0&&panel.feedback.getText().contains("恢复本图设置"),"settings guard");
        click("restore");click("spot");check(panel.spot==0&&panel.buttons.get("spotApply").getText().contains("替换"),"revise");
        panel.validate();
        check(panel.spotView.isShowing()&&panel.spotView.ready()&&panel.spotView.getHeight()>=160,"missing paired view");
        check(panel.spotView.area.equals(panel.work.getRoi().getBounds()),"wrong comparison");
        check(panel.pixels.isShowing()&&panel.pixels.ready(),"preview profile");
        panel.work.setRoi(106,42,29,9);
        panel.checkTrial();
        check(!panel.spotView.ready()&&panel.feedback.getText().contains("清除"),"stale readout");
        check(panel.spotAction.getText().contains("待重新")&&!panel.pixels.ready(),"moved rectangle");
        click("spotApply");check(panel.history.isEmpty()&&panel.feedback.getText().contains("再点确认"),"uninspected adoption");
        check(panel.spotView.ready()&&panel.spotView.area.width==29,"new trial missing");
        click("spotApply");check(!panel.spotView.ready()&&!panel.spotView.isVisible(),"preview retained after exit");
        check(panel.spot<0&&panel.history.size()==1&&panel.result.rows.get(0).bands.get(0).rect.width==29,"manual revision");
        check(!panel.pixels.isShowing()&&!panel.plot.isSelected(),"preferences not restored");
        panel.plot.doClick(0);
        click("spot");check(panel.spot==1,"adoption repeated");
        click("spotTrial");check(panel.feedback.getText().contains("试算")&&panel.history.size()==1,"peek");
        click("spotApply");check(panel.result.rows.size()==2&&panel.history.size()==2,"new band");
        check(panel.pixels.isShowing()&&panel.plot.isSelected(),"lost profile option");
        click("spot");check(panel.spot==2&&!panel.buttons.get("spotApply").isEnabled(),"cross lane");
        click("spotExit");click("undo");click("undo");
        check(panel.result.rows.size()==1&&panel.result.rows.get(0).bands.get(0).rect.width==36,"undo original");
        click("spot");panel.work.setRoi(106,43,28,8);click("spotExit");
        check(panel.work.getRoi()!=null&&panel.work.getRoi().getBounds().y==43,"exit lost hand edit");
        panel.work.deleteRoi();click("spot");int before=panel.work.getProcessor().get(0);
        panel.work.getProcessor().set(0,before+1);
        click("spotApply");check(panel.history.isEmpty()&&panel.feedback.getText().contains("改变"),"pixel drift");
        click("spotExit");check(source.getProcessor().get(0)==before&&source.getRoi()==null&&source.getOverlay()==null,"source changed");
        panel.dispose();source.close();
    }
    public static void main(String[] args){
        try{
            new ImageJ(ImageJ.STANDALONE);
            SwingUtilities.invokeAndWait(BlotFixDesktopTest::begin);
            for(int i=0;i<150;i++){
                boolean[] done={false};
                SwingUtilities.invokeAndWait(()->done[0]=!panel.busy);
                if(done[0])break;
                Thread.sleep(100);
            }
            SwingUtilities.invokeAndWait(BlotFixDesktopTest::verify);
            System.out.println("BlotFixDesktopTest PASS "+count);System.exit(0);
        }catch(Throwable ex){ex.printStackTrace();System.exit(1);}
    }
}
