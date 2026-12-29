package lens;
import ij.*;
import java.awt.*;
import java.nio.file.*;
import javax.swing.*;
import static lens.BlotLanesDesktopTest.*;

public final class BlotBalanceDesktopTest {
    static BlotBalanceDialog openBalance()throws Exception{
        BlotBalanceDialog[] found={null};
        SwingUtilities.invokeLater(()->panel.buttons.get("balance").doClick(0));
        await(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof BlotBalanceDialog){
                found[0]=(BlotBalanceDialog)w;return true;
            }
            return false;
        });
        return found[0];
    }
    static void confirmBackground(BlotBalanceDialog d,boolean yes)throws Exception{
        SwingUtilities.invokeLater(()->d.use.doClick(0));
        await(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof JDialog&&"核定本框背景".equals(((JDialog)w).getTitle())){
                JOptionPane pane=findPane(w);
                if(pane!=null&&pane.getMessage().toString().contains("修改可撤销")){
                    pane.setValue(yes?JOptionPane.YES_OPTION:JOptionPane.NO_OPTION);return true;
                }
            }
            return false;
        });
        if(yes)await(()->!d.isShowing());
    }
    static void run(Path root)throws Exception{
        WholeBlot.Analysis data=BlotBalanceTest.prepared(16,true);
        SwingUtilities.invokeAndWait(()->{
            source=data.plane;source.show();source.setRoi(3,5,12,12);
            WholeBlotPanel.open(null);
            for(Frame w:Frame.getFrames())if(w instanceof WholeBlotPanel)panel=(WholeBlotPanel)w;
        });
        await(()->panel!=null&&panel.result!=null&&!panel.busy&&panel.work!=null);
        SwingUtilities.invokeAndWait(()->{
            panel.result=data;panel.work.getProcessor().resetMinAndMax();
            panel.render(1,0);
        });
        BlotBalanceDialog d=openBalance();
        SwingUtilities.invokeAndWait(()->{
            need(d.table.getRowCount()==3&&!d.use.isEnabled(),"default room");
            d.gap.setValue(2);
            need(d.options.get(2).value.net==8600&&d.use.isEnabled(),"prediction");
            need(d.status.getText().contains("预览未写入")&&!d.status.getText().contains("已单独核定"),"premature confirmation");
            picture(d.getRootPane(),root,"balance.png");
            d.dispose();
        });
        await(()->panel.isEnabled());
        SwingUtilities.invokeAndWait(()->need(panel.result.rows.get(1).include&&panel.result.rows.get(1).bands.get(0).background==null,"cancel"));
        BlotBalanceDialog change=openBalance();
        SwingUtilities.invokeAndWait(()->change.gap.setValue(2));
        confirmBackground(change,false);
        SwingUtilities.invokeAndWait(()->need(change.isShowing()&&panel.result.rows.get(1).include,"cancel confirmation"));
        confirmBackground(change,true);
        SwingUtilities.invokeAndWait(()->{
            WholeBlot.Row r=panel.result.rows.get(1);
            need(!r.include&&r.bands.get(0).lowerBackground!=null,"pair applied");
            need(WholeBlotQuant.measure(panel.result,1,0).net==8600,"net");
            panel.buttons.get("reset").doClick(0);
            need(r.bands.get(0).lowerBackground==null&&r.bands.get(0).background==null,"reset");
            panel.buttons.get("undo").doClick(0);
            need(panel.result.rows.get(1).bands.get(0).lowerBackground!=null,"restore pair");
            panel.work.setRoi(2,41,12,10);
        });
        BlotBalanceDialog manual=openBalance();
        SwingUtilities.invokeAndWait(()->need(manual.table.getSelectedRow()==3&&manual.use.isEnabled(),"drawn"));
        confirmBackground(manual,true);
        SwingUtilities.invokeAndWait(()->{
            WholeBlot.Band b=panel.result.rows.get(1).bands.get(0);
            need(b.lowerBackground==null&&b.background.equals(new Rectangle(2,41,12,10)),"manual");
            panel.buttons.get("undo").doClick(0);panel.buttons.get("undo").doClick(0);
            need(panel.result.rows.get(1).bands.get(0).background==null&&panel.result.rows.get(1).include,"full undo");
            need(source.getRoi().getBounds().equals(new Rectangle(3,5,12,12)),"source");
            panel.dispose();source.changes=false;source.close();
        });
        WholeBlot.Analysis contrast=BlotBalanceTest.contrast(8,true);
        SwingUtilities.invokeAndWait(()->{
            source=contrast.plane;source.show();
            WholeBlotPanel.open(null);
            for(Frame w:Frame.getFrames())if(w.isShowing()&&w instanceof WholeBlotPanel)panel=(WholeBlotPanel)w;
        });
        await(()->panel!=null&&panel.result!=null&&!panel.busy&&panel.work!=null);
        SwingUtilities.invokeAndWait(()->{
            panel.result=contrast;panel.work.getProcessor().resetMinAndMax();
            panel.render(0,0);
        });
        BlotBalanceDialog side=openBalance();
        SwingUtilities.invokeAndWait(()->{
            need(side.table.getRowCount()==5&&side.table.getSelectedRow()==2,"extra choices");
            side.table.setRowSelectionInterval(4,4);
            need(side.use.isEnabled()&&side.status.getText().contains("仅一侧为正"),"opposite effects");
            picture(side.getRootPane(),root,"contrast.png");
        });
        confirmBackground(side,true);
        SwingUtilities.invokeAndWait(()->{
            WholeBlot.Row r=panel.result.rows.get(0);
            need(!r.include&&r.bands.get(0).reviewedSide==1,"explicit side");
            panel.buttons.get("undo").doClick(0);
            need(panel.result.rows.get(0).include&&panel.result.rows.get(0).bands.get(0).reviewedSide==0,"undo side");
            panel.dispose();source.changes=false;source.close();
        });
        System.out.println("BlotBalanceDesktopTest OK "+checks);
    }
    public static void main(String[] args){
        try{new ImageJ(ImageJ.STANDALONE);run(Paths.get(args[0]));System.exit(0);}
        catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
