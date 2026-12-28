package lens;

import ij.*;
import ij.gui.Roi;
import java.awt.Rectangle;
import java.util.*;
import javax.swing.*;

public final class BlotLeadDesktopTest {
    static Desk desk;
    static WholeBlotPanel panel;
    static ImagePlus source,other;
    static int count;
    static void check(boolean b,String msg){
        count++;
        if(!b)throw new AssertionError(msg+" / "+panel.feedback.getText());
    }
    static void begin(){
        desk=new Desk();desk.setVisible(true);
        source=BlotLeadTest.image(true,true,true,false,1);source.show();
        desk.mode.setSelectedIndex(1);
        Params p=desk.fresh(true);p.lanes=6;p.rows=1;p.boxW=30;p.boxH=8;
        desk.bind(source,p);
        other=WholeBlotTest.synthetic(304,true);
        other.setTitle("unrelated membrane");other.show();
        WindowManager.setCurrentWindow(other.getWindow());
        WholeBlotPanel.open(desk);panel=desk.blotWindow;
    }
    static void verify(){
        check(panel.source==source,"front window leaked into scan");
        check(panel.result.rows.size()==1&&panel.result.leads.size()==2,"wrong leads");
        check(panel.buttons.get("lead").getText().equals("弱峰线索 2"),"missing label");
        WholeBlot.Row r=panel.result.rows.get(0);
        int size=r.bands.size();
        check(size==6&&!r.include,"auto approval");
        panel.buttons.get("lead").doClick();
        Roi first=panel.work.getRoi();
        check(first!=null&&panel.feedback.getText().contains("尚未加入"),"lead preview");
        Rectangle rect=first.getBounds();
        int n=Integer.parseInt(panel.lanes.getText());
        check(n==8&&panel.rows.getSelectedRow()==0,"wrong extension row");
        panel.work.setRoi(rect.x,rect.y,rect.width-2,rect.height);
        panel.perform("lead");
        check(panel.work.getRoi().getBounds().width==rect.width-2&&panel.feedback.getText().contains("手绘"),"overwrote edit");
        panel.work.setRoi(first);panel.perform("grid");
        check(panel.grid!=null&&panel.grid.todo()==n&&panel.grid.kept()==0&&panel.grid.replace==0,"grid setup");
        panel.perform("accept");
        check(panel.grid.kept()==1&&r.bands.size()==size,"grid temporary");
        panel.perform("stop");
        check(panel.work.getRoi()==null&&panel.grid==null&&r.bands.size()==size&&!r.include,"cancelled grid wrote results");
        panel.perform("lead");
        check(panel.rows.getSelectedRow()<0,"new row would replace current row");
        panel.perform("grid");
        check(panel.grid!=null&&panel.grid.replace<0&&panel.grid.kept()==0,"faint row stage");
        panel.perform("stop");
        check(source.getRoi()==null&&other.getRoi()==null&&source.getOverlay()==null&&other.getOverlay()==null,"source mutation");
        check(panel.result.rows.size()==1&&r.bands.size()==size&&!r.include,"preview leakage");
        panel.dispose();desk.shutdown();
    }
    public static void main(String[] args){
        try{
            new ImageJ(ImageJ.STANDALONE);
            SwingUtilities.invokeAndWait(BlotLeadDesktopTest::begin);
            for(int i=0;i<150;i++){
                boolean[] done={false};
                SwingUtilities.invokeAndWait(()->done[0]=!panel.busy);
                if(done[0])break;
                Thread.sleep(100);
            }
            SwingUtilities.invokeAndWait(BlotLeadDesktopTest::verify);
            System.out.println("BlotLeadDesktopTest PASS "+count);System.exit(0);
        }catch(Throwable ex){ex.printStackTrace();System.exit(1);}
    }
}
