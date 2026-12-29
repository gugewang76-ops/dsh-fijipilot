package lens;

import ij.ImageJ;
import java.awt.*;
import java.nio.file.*;
import javax.swing.*;
import static lens.BlotLanesDesktopTest.*;
import static lens.BlotNearbyTest.*;

public class BlotNearbyDesktopTest {
    static void press(String k){
        JButton b=panel.buttons.get(k);
        need(b!=null&&b.isEnabled()&&b.isShowing(),k+" not usable");b.doClick(0);
    }
    static void trial(Path root)throws Exception{
        checks=0;
        SwingUtilities.invokeAndWait(()->{
            source=plane(8,true,1);source.show();source.setRoi(3,5,12,12);
            WholeBlotPanel.open(null);
            for(Frame w:Frame.getFrames())if(w instanceof WholeBlotPanel)panel=(WholeBlotPanel)w;
        });
        await(()->panel!=null&&panel.result!=null&&!panel.busy&&panel.work!=null);
        SwingUtilities.invokeAndWait(()->{
            need(panel.result.dark,"dark plane");
            panel.result.rows.clear();panel.render(-1,0);
            panel.work.setRoi(AREA);panel.lanes.setText("6");panel.excluded.setText("");
            press("grid");
            WholeBlotGrid g=panel.grid;
            need(g!=null&&g.index==0,"nearby lane");
            WholeBlotGrid.Slot s=g.slots[0];int n=panel.work.getOverlay().size();
            press("near");
            need(g.todo()==6&&s.chosen==null&&s.nearby.box.equals(panel.progress.strip.trial),"draft only");
            need(panel.feedback.getText().contains("近峰框净积分")&&panel.feedback.getText().contains("差异较大"),"two integrals and review");
            need(panel.work.getOverlay().size()==n+2&&panel.buttons.get("near").getText().equals("回常规框"),"both shoulders");
            press("estimate");panel.checkTrial();
            need(panel.progress.strip.trialLane==0&&panel.progress.strip.trialBackground==s.nearby&&panel.work.getOverlay().size()==n+2,"repeat on same lane");
            panel.validate();
            need(panel.progress.getHeight()>180&&panel.progress.table.getWidth()>300&&panel.buttons.get("near").getWidth()>28,"layout after validation");
            picture(panel.getContentPane(),root,"near-review.png");
            press("near");
            need(s.candidate.equals(panel.work.getRoi().getBounds())&&panel.progress.strip.trial==null,"restore");
            press("near");press("move");
            need(g.index==1&&g.todo()==6&&panel.progress.strip.trial==null&&panel.progress.strip.trialBackground==null&&panel.work.getOverlay().size()==n,"leave uncommitted");
            press("near");
            panel.work.setRoi(translate(g.slots[1].nearby.box));
            panel.checkTrial();
            need(panel.progress.strip.trial==null&&panel.feedback.getText().contains("常规背景"),"invalidate trial");
            press("estimate");press("accept");
            need(!g.slots[1].usedNearby&&g.todo()==5&&g.index==2,"manual adjustment");
            panel.progress.table.setRowSelectionInterval(0,0);
            press("near");press("accept");
            need(s.usedNearby&&s.chosen.equals(s.nearby.box)&&g.todo()==4&&!g.owner.rows.iterator().hasNext(),"pending approval");
            panel.progress.table.setRowSelectionInterval(0,0);
            need(panel.buttons.get("near").getText().equals("回常规框")&&panel.work.getOverlay().size()==n+2,"revisit confirmed");
            press("near");press("accept");need(!s.usedNearby&&s.chosen.equals(s.candidate),"replace paired choice");
            panel.progress.table.setRowSelectionInterval(0,0);press("near");press("accept");
            for(int i=0;i<4;i++)press("skip");
            need(g.todo()==0&&g.kept()==2&&panel.buttons.get("finish").isEnabled(),"explicit stages");
        });
        confirm();
        SwingUtilities.invokeAndWait(()->{
            need(panel.result.rows.size()==1&&!panel.result.rows.get(0).include,"no auto inclusion");
            WholeBlot.Row row=panel.result.rows.get(0);
            need(row.bands.get(0).lowerBackground!=null&&row.bands.get(1).lowerBackground==null,"only the approved background");
            need(panel.events.stream().filter(x->x.startsWith("核定近峰")).count()==1,"audit");
            press("undo");
            need(panel.result.rows.isEmpty()&&source.getRoi().getBounds().equals(new Rectangle(3,5,12,12)),"undo and original");
            panel.work.setRoi(AREA);panel.lanes.setText("6");press("grid");press("near");press("stop");
            need(panel.grid==null&&panel.result.rows.isEmpty(),"cancel");
            panel.dispose();source.changes=false;source.close();
        });
        System.out.println("BlotNearbyDesktopTest OK "+checks);
    }
    public static void main(String[] args){
        try{new ImageJ(ImageJ.STANDALONE);trial(Paths.get(args[0]));System.exit(0);}
        catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
