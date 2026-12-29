package lens;
import ij.*;
import ij.gui.*;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;
public final class ExperimentDesktopTest{
    static void confirm(String button){
        javax.swing.SwingUtilities.invokeLater(()->{
            for(java.awt.Window w:d.getOwnedWindows())if(w instanceof javax.swing.JDialog&&w.isShowing()){
                javax.swing.JOptionPane pane=(javax.swing.JOptionPane)javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JOptionPane.class,((javax.swing.JDialog)w).getRootPane().getDefaultButton());
                if(pane!=null)pane.setValue(javax.swing.JOptionPane.YES_OPTION);
            }
        });click(button);
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(()->{
                d=new Desk();d.setVisible(true);
                ImagePlus img=args.length>1?IJ.openImage(args[1]):ExperimentTest.pair();
                img.show();d.bind(img,d.fresh(false));
                click("labHome");d.personal.names.getEditor().setItem("HeLa · 双通道");click("labSelect");
                ok(d.library.name().equals("HeLa · 双通道"),"select");
                d.personal.route.setSelectedIndex(2);d.personal.weak.setSelected(true);click("labRun");ok(d.personal.busy,"started");
            });
            for(int j=0;j<240;j++){Thread.sleep(100);boolean[] done={false};ui(()->done[0]=!d.personal.busy);if(done[0])break;}
            ui(()->{
                ok(d.a.cellPlan!=null&&d.a.result.rows.size()>1&&d.tabs.getSelectedComponent()==d.inspector.page,"cells");
                if(!d.a.result.suspects.isEmpty())click("qcNext");
            });
            shot("cells");
            ui(()->{
                click("labOpen");click("labFlow");ok(d.flow.plan.code().startsWith("FijiPilot.flow.1 IF 2 16\nCELLS 1 2 true 0\nCHECK\nMEASURE"),"flow");
                ImagePlus blob=AutoReviewTest.blob();blob.show();d.bind(blob,AutoReviewTest.rules());
                click("countQC");d.work.setRoi(new Line(65,32,65,102));click("qcSplit");
                confirm("labLearnQC");ok(d.personal.list.size()==1,"commit");
                click("qcUndo");
                int single=d.a.result.rows.size();String intensity=d.a.result.summary.get("rawSum");
                click("labRankQC");
                ok(d.a.instanceModel!=null&&d.a.instanceModel.ordering&&single==d.a.result.rows.size(),"ranking changed count");
                ok(intensity.equals(d.a.result.summary.get("rawSum"))&&!d.a.result.summary.containsKey("learnedSplits"),"ranking changed data");
                click("labUndo");ok(d.a.instanceModel==null,"undo rank");
                click("labApplyQC");ok(d.a.instanceModel!=null&&!d.a.instanceModel.ordering,"preview");
                click("labUndo");ok(d.a.instanceModel==null,"undo model");
                click("labOpen");click("labInfo");
                final boolean[] seen={false};
                javax.swing.SwingUtilities.invokeLater(()->{
                    for(java.awt.Window w:d.getOwnedWindows())if(w instanceof javax.swing.JDialog&&w.isShowing()){
                        javax.swing.JDialog v=(javax.swing.JDialog)w;
                        if(v.getTitle().startsWith("排序依据")&&v.getRootPane().getDefaultButton()!=null)seen[0]=true;
                        v.dispose();
                    }
                });
                click("labEvidence");ok(seen[0]&&d.a.instanceModel==null&&d.personal.list.size()==1,"read-only report");
            });
            shot("library");
            ui(()->{
                confirm("labRollback");ok(d.personal.list.size()==0,"rollback");
                click("labOff");ok(d.library.name().isEmpty(),"off");
            });
            if(args.length>2){
                WholeBlotPanel[] box={null};
                ui(()->{ImagePlus raw=IJ.openImage(args[2]);raw.show();box[0]=new WholeBlotPanel(d);box[0].bindLibrary(d.library);});
                for(int j=0;j<200;j++){Thread.sleep(100);boolean[] done={false};ui(()->done[0]=!box[0].busy&&box[0].result!=null);if(done[0])break;}
                ui(()->{
                    WholeBlotPanel wb=box[0];ok(wb.result!=null,"WB");
                    wb.perform("slot");d.setVisible(false);wb.toFront();
                });
                Thread.sleep(400);
                javax.imageio.ImageIO.write(new java.awt.Robot().createScreenCapture(new java.awt.Rectangle(java.awt.Toolkit.getDefaultToolkit().getScreenSize())),"png",root.resolve("wb.png").toFile());
            }
            ui(()->{
                try{
                    Analysis a=CellReviewTest.scene();a.src.show();d.view(a);
                    click("countQC");click("qcNext");
                    ok(d.inspector.inset.isVisible()&&d.inspector.focus==0,"live crop");
                    d.work.setRoi(1,1,12,12);
                    try{d.inspector.action("qcNext");throw new AssertionError("selection stale");}
                    catch(IllegalArgumentException ex){ok(d.inspector.focus==0&&d.work.getRoi()!=null,"kept selection");}
                    try{d.inspector.action("qcInclude");throw new AssertionError("used wrong marker");}
                    catch(IllegalArgumentException ex){ok(!a.hasFeedback(),"wrong inclusion");}
                    d.work.deleteRoi();click("qcNext");
                    if(CellCheck.lookup(a,d.inspector.focus).id!=0)click("qcNext");
                    ok(CellCheck.lookup(a,d.inspector.focus).id==0,"target omitted instance");click("qcInclude");
                    ok(a.result.rows.size()==2&&!d.inspector.inset.isVisible(),"confirmed addition");
                    click("qcUndo");
                    ok(a.result.rows.size()==1,"undo after thumbnail");
                }catch(Exception e){throw new RuntimeException(e);}
            });
            System.out.println("ExperimentDesktopTest PASS "+count);System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}