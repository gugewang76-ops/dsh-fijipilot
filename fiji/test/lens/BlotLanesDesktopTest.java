package lens;

import ij.ImageJ;
import ij.ImagePlus;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.Collections;
import javax.imageio.ImageIO;
import javax.swing.*;
import static lens.BlotLanes.Role.*;

/** Actual modal dialog, table edits, cancellation, review, commit and undo. */
public final class BlotLanesDesktopTest {
    static int checks;
    static WholeBlotPanel panel;
    static ImagePlus source;
    static void need(boolean ok,String why){
        checks++;if(!ok)throw new AssertionError(why+(panel==null?"":" "+panel.feedback.getText()));
    }
    static void await(java.util.function.BooleanSupplier ready)throws Exception{
        for(int i=0;i<400;i++){
            boolean[] yes={false};SwingUtilities.invokeAndWait(()->yes[0]=ready.getAsBoolean());
            if(yes[0])return;Thread.sleep(45);
        }
        throw new AssertionError("UI timeout "+panel.feedback.getText());
    }
    static BlotLaneDialog open()throws Exception{
        BlotLaneDialog[] found={null};
        SwingUtilities.invokeLater(()->panel.buttons.get("map").doClick(0));
        await(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof BlotLaneDialog){
                found[0]=(BlotLaneDialog)w;return true;
            }
            return false;
        });
        return found[0];
    }
    static JOptionPane findPane(Component c){
        if(c instanceof JOptionPane)return (JOptionPane)c;
        if(c instanceof Container)for(Component child:((Container)c).getComponents()){
            JOptionPane found=findPane(child);if(found!=null)return found;
        }
        return null;
    }
    static void confirm()throws Exception{
        SwingUtilities.invokeLater(()->panel.buttons.get("finish").doClick(0));
        await(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof JDialog&&"像析".equals(((JDialog)w).getTitle())){
                JOptionPane pane=findPane(w);
                if(pane!=null&&pane.getOptionType()==JOptionPane.YES_NO_OPTION&&pane.getMessage().toString().contains("所有行需重新勾选")){
                    pane.setValue(JOptionPane.YES_OPTION);return true;
                }
                throw new AssertionError("unexpected confirmation");
            }
            return false;
        });
        await(()->panel.grid==null);
    }
    static void picture(Component c,Path dir,String file){
        BufferedImage im=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=im.createGraphics();c.printAll(g);g.dispose();
        try{ImageIO.write(im,"png",dir.resolve(file).toFile());}
        catch(Exception ex){throw new AssertionError(ex);}
    }
    static void run(Path root)throws Exception{
        WholeBlot.Analysis data=BlotTargetTest.setup();
        Rectangle area=new Rectangle(14,15,288,92);
        SwingUtilities.invokeAndWait(()->{
            source=data.plane;source.show();source.setRoi(3,5,12,12);
            WholeBlotPanel.open(null);
            for(Frame w:Frame.getFrames())if(w instanceof WholeBlotPanel)panel=(WholeBlotPanel)w;
        });
        await(()->panel!=null&&panel.result!=null&&!panel.busy&&panel.work!=null);
        SwingUtilities.invokeAndWait(()->{
            panel.result.rows.clear();panel.result.rows.addAll(data.snapshot());
            panel.render(1,0);
            panel.work.setRoi(area);
            panel.lanes.setText("6");panel.excluded.setText("5");
        });
        BlotLaneDialog d=open();
        SwingUtilities.invokeAndWait(()->{
            need(d.roles[4]==EXCLUDED&&d.modes.getItemCount()==3,"preselection");
            need(d.reference.getSelectedIndex()==2,"initial row");
            d.reference.setSelectedIndex(0);
            need(d.grid.replace<0&&d.modes.getItemCount()==1&&d.message.getText().contains("重叠"),"missing conflict");
            need(d.strip.collisions[0]>=0&&d.table.getValueAt(0,3).toString().contains("重叠"),"collision not visible");
            d.reference.setSelectedIndex(1);
            need(d.grid.replace==0&&d.modes.getSelectedItem()==BlotTarget.Mode.FOLLOW&&d.strip.hint.first==0,"follow reserve");
            need(d.strip.collisions[0]==-1&&d.strip.hint.box(1).y==35,"reserve");
            d.reference.setSelectedIndex(2);
            need(d.grid.replace==1&&d.strip.hint.box(1).y==71&&d.roles[4]==EXCLUDED,"follow stronger");
            d.table.setRowSelectionInterval(1,3);d.multi.setSelectedItem(QUALITY);d.applyMany();
            d.modes.setSelectedItem(BlotTarget.Mode.DOUBLET);
            need(d.start.isEnabled(),"valid staging");
            d.dispose();
        });
        await(()->panel.isEnabled()&&panel.grid==null);
        SwingUtilities.invokeAndWait(()->{
            need(panel.result.rows.size()==3&&panel.work.getRoi().getBounds().equals(area)&&panel.excluded.getText().equals("5"),"staging leaked");
        });
        BlotLaneDialog v=open();
        SwingUtilities.invokeAndWait(()->{
            need(v.roles[1]==SAMPLE&&v.modes.getSelectedIndex()==0,"cancel did not clear");
            v.table.setRowSelectionInterval(0,5);v.multi.setSelectedItem(EMPTY);v.applyMany();
            need(!v.start.isEnabled(),"all omitted");
            v.importSheet(BlotLanes.simple(6,"4"));
            v.model.setValueAt(MARKER,3,1);v.model.setValueAt(DISPLAY,5,1);
            v.model.setValueAt("=1+2",0,2);need(!v.start.isEnabled(),"unsafe name");
            v.model.setValueAt("Q1",0,2);v.model.setValueAt(EMPTY,0,1);need(!v.start.isEnabled(),"named sample");
            v.model.setValueAt(SAMPLE,0,1);
            v.model.setValueAt("Q2",1,2);
            v.modes.setSelectedItem(BlotTarget.Mode.DOUBLET);
            need(v.start.isEnabled()&&v.strip.hint.pair(),"doublet choice");
            need(v.table.editCellAt(2,2),"code editor");
            ((JTextField)v.table.getEditorComponent()).setText("Q3");
            v.table.getCellEditor().stopCellEditing();
            v.strip.dispatchEvent(new MouseEvent(v.strip,MouseEvent.MOUSE_PRESSED,0,0,v.strip.getWidth()*3/4,66,1,false));
            need(v.table.getSelectedRow()==4&&v.sheet().code(3).equals("Q3"),"click/typing");
            picture(v.getRootPane(),root,"sheet.png");
            v.start.doClick(0);
        });
        await(()->panel.grid!=null);
        SwingUtilities.invokeAndWait(()->{
            need(panel.grid.todo()==4&&!panel.buttons.get("map").isEnabled(),"review did not start");
            need(!panel.groups.isCellEditable(0,0),"locked table");
            need(panel.progress!=null&&!panel.rows.isShowing()&&!panel.bands.isShowing(),"stale measured tables");
            need(panel.progress.table.isShowing()&&!panel.buttons.get("finish").isEnabled(),"active summary");
            panel.progress.table.setRowSelectionInterval(3,3);
            need(panel.grid.index!=3&&panel.feedback.getText().contains("已按上样表排除"),"excluded jump");
            panel.progress.table.setRowSelectionInterval(4,4);
            need(panel.grid.index==4&&panel.work.getRoi().getBounds().equals(panel.grid.slots[4].candidate),"jump");
            panel.buttons.get("estimate").doClick(0);
            need(panel.feedback.getText().contains("试算"),"estimate");
            need(panel.progress.strip.trial!=null&&panel.progress.note.getText().contains("原始积分"),"trial values");
            Rectangle draw=panel.work.getRoi().getBounds();draw.y--;draw.height+=2;
            panel.work.setRoi(draw);panel.checkTrial();
            need(panel.progress.strip.trial==null&&panel.feedback.getText().contains("已清除")&&!panel.pixelText.getText().contains("灰度"),"stale trial");
        });
        SwingUtilities.invokeLater(()->panel.buttons.get("move").doClick(0));
        await(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof JDialog){
                JOptionPane pane=findPane(w);
                if(pane!=null&&String.valueOf(pane.getMessage()).contains("放弃本次改画")){
                    pane.setValue(JOptionPane.NO_OPTION);return true;
                }
            }
            return false;
        });
        SwingUtilities.invokeAndWait(()->{
            need(panel.grid.index==4&&panel.work.getRoi().getBounds().height==50,"unconfirmed frame lost");
            for(int i=0;i<4;i++)panel.buttons.get("accept").doClick(0);
            need(panel.grid.slots[4].chosen.height==50&&panel.buttons.get("finish").isEnabled(),"accepted manual frame");
            need(panel.grid.todo()==0&&panel.result.rows.size()==3,"not staged");
        });
        confirm();
        SwingUtilities.invokeAndWait(()->{
            WholeBlot.Row r=panel.result.rows.get(0);
            need(panel.progress==null&&panel.rows.isShowing()&&panel.bands.isShowing(),"restore tables");
            need(r.doublet()&&r.bands.size()==4&&r.bands.get(3).gridLane==5&&r.sample(3).equals("Q3"),"placement");
            need(panel.excluded.getText().equals("4,6")&&!r.include&&!panel.result.rows.get(1).include,"selection");
            r.include=true;
            try{
                Path dir=WholeBlotStore.export(root,panel.result,"sheet",1,1,Collections.emptyList());
                need(Files.readAllLines(dir.resolve("bands.csv")).size()==5,"ledger");
            }catch(Exception e){throw new AssertionError(e);}
            panel.buttons.get("undo").doClick(0);
            need(panel.result.rows.size()==3&&panel.result.rows.get(0).reserve,"undo");
            need(source.getRoi().getBounds().equals(new Rectangle(3,5,12,12)),"original ROI");
            panel.rows.setRowSelectionInterval(0,0);panel.work.setRoi(area);panel.lanes.setText("6");
        });
        BlotLaneDialog single=open();
        SwingUtilities.invokeAndWait(()->{
            single.reference.setSelectedIndex(2);single.start.doClick(0);
        });
        await(()->panel.grid!=null);
        SwingUtilities.invokeAndWait(()->{
            need(panel.work.getRoi().getBounds().y==71&&panel.grid.replace==1,"single row");
            panel.buttons.get("stop").doClick(0);
            need(panel.result.rows.size()==3&&panel.grid==null&&panel.buttons.get("map").isEnabled(),"stop");
            source.changes=false;panel.dispose();source.close();
        });
        System.out.println("BlotLanesDesktopTest OK "+checks);
    }
    public static void main(String[] args){
        try{new ImageJ(ImageJ.STANDALONE);run(Paths.get(args[0]));System.exit(0);}
        catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
