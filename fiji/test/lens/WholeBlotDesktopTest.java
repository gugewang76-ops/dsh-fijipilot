package lens;

import ij.ImageJ;
import ij.ImagePlus;
import ij.gui.Roi;
import java.awt.*;
import java.util.Arrays;
import javax.swing.SwingUtilities;
import java.nio.file.Paths;

/** Exercises the unbound whole-membrane entry point in an isolated ImageJ desktop. */
public final class WholeBlotDesktopTest {
    static WholeBlotPanel panel;
    static ImagePlus source;
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg+" "+panel.feedback.getText());}
    public static void main(String[] args){
        try{
            new ImageJ(ImageJ.STANDALONE);
            SwingUtilities.invokeAndWait(()->{
                source=WholeBlotTest.synthetic(304,true);source.show();source.setRoi(10,10,20,20);
                WholeBlotPanel.open(null);
                for(Frame frame:Frame.getFrames())if(frame instanceof WholeBlotPanel)panel=(WholeBlotPanel)frame;
            });
            for(int i=0;i<150;i++){
                boolean[] ready={false};
                SwingUtilities.invokeAndWait(()->ready[0]=panel.result!=null&&!panel.busy);
                if(ready[0])break;
                Thread.sleep(100);
            }
            SwingUtilities.invokeAndWait(()->{
                check(panel.result!=null&&panel.result.rows.size()==2&&panel.groups.getRowCount()==2,"no rows");
                check(panel.work!=source&&!panel.result.rows.get(0).include,"preserve original and require review");
                check(!panel.plot.isSelected()&&!panel.pixels.ready(),"pixel view starts closed");
                panel.plot.doClick(0);
                check(panel.pixels.isVisible()&&panel.pixels.ready()&&panel.pixelText.getText().contains("px"),"lane pixels missing");
                double before=panel.pixels.mean(0);
                panel.bands.setRowSelectionInterval(2,2);
                WholeBlotQuant.Item third=WholeBlotQuant.measure(panel.result,0,2);
                check(panel.pixelText.getText().equals(BlotPixels.summary(third,panel.result.plane.getBitDepth(),panel.result.dark)),"changed lane");
                panel.bands.setRowSelectionInterval(0,0);
                check(panel.pixels.mean(0)==before&&!panel.result.rows.get(0).include,"pixels changed result");
                panel.plot.doClick(0);check(!panel.pixels.ready(),"closed view");
                int marks=panel.work.getOverlay().size();
                panel.result.rows.get(1).reserve=true;
                panel.result.rows.get(0).reserve=true;
                panel.render(panel.result.initialRow(),0);
                check(panel.rows.getSelectedRow()<0&&panel.bands.getSelectedRow()<0&&!panel.reserve.isSelected(),"no first row if all are secondary");
                check((panel.work.getOverlay()==null||panel.work.getOverlay().size()==0)&&panel.feedback.getText().contains("未找到首选排"),"unprompted overlay");
                panel.rows.setRowSelectionInterval(1,1);
                check(panel.work.getOverlay().size()>0&&panel.bands.getSelectedRow()==0&&!panel.result.rows.get(1).include,"manual reveal");
                panel.result.rows.get(0).reserve=false;
                panel.render(0,0);
                check(!panel.reserve.isSelected()&&panel.reserve.isEnabled(),"reserve control");
                check(panel.work.getOverlay().size()==marks-8&&!panel.result.rows.get(1).include,"secondary was applied");
                panel.reserve.doClick();
                check(panel.work.getOverlay().size()==marks,"reserve visibility");
                panel.reserve.doClick();
                panel.rows.setRowSelectionInterval(1,1);
                check(panel.work.getOverlay().size()>=marks,"selection must override concealment");
                check(panel.result.snapshot().get(1).reserve,"reserve history");
                panel.result.rows.get(1).reserve=false;
                panel.render(0,0);
                panel.perform("tail");
                check(panel.read().height>0&&panel.read().width>0&&panel.result.settings.height==0,"long-tail proposal not applied");
                panel.perform("restore");
                check(panel.read().width==0&&panel.read().height==0&&panel.read().gap==4,"restore proposal");
                panel.groups.setValueAt(true,1,0);
                panel.groups.setValueAt(true,0,0);
                check(panel.result.rows.get(0).include,"checkbox");
                panel.perform("pick");
                Roi band=panel.work.getRoi();Rectangle area=band.getBounds();
                band.setLocation(area.x+1,area.y+1);
                panel.perform("replace");
                check(panel.result.rows.get(0).bands.get(0).rect.x==area.x+1&&!panel.result.rows.get(0).include,"manual edit invalidates export");
                check(!panel.result.rows.get(1).include,"change invalidates adjacent rows");
                try{
                    PersonalLibrary lib=new PersonalLibrary(java.nio.file.Files.createTempDirectory("fiji-wb-model-"));
                    lib.select("WB test");panel.bindLibrary(lib);
                    WholeBlotLearning model=new WholeBlotLearning(panel.result,null);
                    check(model.learn(panel.result,0).changed==1,"learn drawn ROI");
                    lib.save(model.kind,null,model.save(),"desktop");
                    panel.perform("suggest");
                    check(panel.feedback.getText().contains("青框"),"preview model");
                    lib.select("WB alternate");panel.refreshExperiment();
                    panel.perform("apply");
                    check(panel.feedback.getText().contains("实验已切换")&&!panel.result.rows.get(0).bands.get(1).personal,"reject stale preview");
                    lib.select("WB test");panel.perform("suggest");
                    check(panel.singleBox.isVisible()&&panel.feedback.getText().contains("仅此道"),"per-box preview");
                    int chosen=panel.bands.getSelectedRow();int generation=lib.entries().size();
                    panel.perform("keepBox");
                    check(panel.result.rows.get(0).bands.get(chosen).choice==WholeBlot.Band.Choice.KEEP,"reject per-box");
                    check(panel.bands.getSelectedRow()!=chosen,"auto-advance");
                    int secondLane=panel.bands.getSelectedRow();panel.perform("useBox");
                    check(panel.result.rows.get(0).bands.get(secondLane).choice==WholeBlot.Band.Choice.ACCEPT,"accept per-box");
                    check(generation==lib.entries().size()&&Arrays.equals(lib.read(model.kind),model.save()),"no implicit training");
                    panel.perform("undo");panel.perform("undo");
                    check(panel.result.rows.get(0).bands.get(chosen).choice==WholeBlot.Band.Choice.NONE,"undo choice");
                    panel.perform("suggest");panel.perform("tuneBox");
                    check(panel.work.getRoi()!=null,"missing tune ROI");
                    int edited=panel.bands.getSelectedRow();panel.perform("replace");
                    check(panel.result.rows.get(0).bands.get(edited).choice==WholeBlot.Band.Choice.REDRAW,"mark adjustment");
                    panel.perform("undo");
                    panel.perform("suggest");panel.perform("apply");
                    check(panel.result.rows.get(0).bands.get(1).personal,"applied suggestions");
                    lib.select("WB alternate");panel.perform("train");
                    check(panel.feedback.getText().contains("实验已切换")&&lib.read(model.kind)==null,"reject cross-experiment training");
                    lib.select("WB test");panel.refreshExperiment();
                    panel.perform("undo");
                    check(!panel.result.rows.get(0).bands.get(1).personal,"undo suggestions");
                }catch(Exception e){throw new RuntimeException(e);}
                panel.perform("undo");
                check(panel.result.rows.get(1).include,"undo restores other row approval");
                check(panel.result.rows.get(0).bands.get(0).rect.x==area.x,"undo");
                panel.work.setRoi(14,21,26,8);panel.perform("bg");
                check(panel.result.rows.get(0).bands.get(0).background!=null,"manual BG");
                panel.perform("reset");
                panel.work.setRoi(15,261,620,19);panel.lanes.setText("6");panel.perform("addRow");
                check(panel.result.rows.size()==3&&panel.result.rows.get(2).bands.size()==6,"manual row");
                panel.perform("dropRow");panel.rows.setRowSelectionInterval(0,0);
                panel.work.setRoi(9,135,17,9);panel.perform("add");
                check(panel.result.rows.get(0).bands.size()==9,"add lane");
                panel.perform("drop");
                panel.perform("learn");
                check(panel.read().height>0&&panel.read().width>0,"reuse geometry");
                panel.perform("auto");
                check(source.getRoi().getBounds().equals(new Rectangle(10,10,20,20))&&source.getOverlay()==null,"source untouched");
                panel.groups.setValueAt(true,0,0);
                panel.work.getWindow().setLocation(4,115);panel.toFront();
            });
            SwingUtilities.invokeAndWait(()->{
                panel.rows.setRowSelectionInterval(0,0);
                panel.work.deleteRoi();panel.buttons.get("shift").doClick();
                check(panel.busy,"shift did not start");
            });
            for(int i=0;i<100;i++){
                boolean[] ready={false};
                SwingUtilities.invokeAndWait(()->ready[0]=!panel.busy);
                if(ready[0])break;
                Thread.sleep(80);
            }
            SwingUtilities.invokeAndWait(()->{
                check(panel.shiftReport!=null&&panel.shiftReport.lanes.length==8,"trial absent");
                check(panel.result.rows.get(0).include&&panel.work.getRoi()==null&&source.getOverlay()==null,"trial changed selection");
                check(panel.feedback.getText().contains("整排试移"),"trial summary");
                int k=panel.shiftReport.next(panel.bands.getSelectedRow());
                if(k>=0){
                    panel.buttons.get("shift").doClick();check(panel.bands.getSelectedRow()==k&&!panel.busy,"jump");
                }
                panel.rows.setRowSelectionInterval(1,1);
                check(panel.shiftReport==null&&panel.buttons.get("shift").getText().equals("框位检查"),"stale trial in another row");
                panel.rows.setRowSelectionInterval(0,0);
                panel.work.setRoi(new Roi(10,10,10,10));panel.perform("shift");
                check(!panel.busy&&panel.work.getRoi()!=null&&panel.feedback.getText().contains("手绘"),"lost drawn selection");
                panel.work.deleteRoi();panel.highlight();
            });
            if(args.length>0){
                Thread.sleep(500);
                Rectangle screen=new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
                javax.imageio.ImageIO.write(new Robot().createScreenCapture(screen),"png",Paths.get(args[0],"wholeWB.png").toFile());
            }
            SwingUtilities.invokeAndWait(()->panel.dispose());
            System.out.println("WholeBlotDesktopTest passed unbound source, rows, edited ROI, manual background, add/drop, undo, reuse, source protection");
            System.exit(0);
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
}
