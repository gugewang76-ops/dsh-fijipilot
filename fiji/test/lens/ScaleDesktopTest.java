package lens;

import ij.*;
import java.nio.file.*;
import static lens.VisionDesktopTest.*;

public final class ScaleDesktopTest {
    static void open(){
        d=new Desk();d.setVisible(true);
        ImagePlus im=ScaleCellsTest.scene(32,0,false);im.show();
        d.bind(im,d.fresh(false));click("labHome");
        d.personal.nuc.setText("1");d.personal.cell.setText("2");d.personal.measure.setText("3");
        d.personal.route.setSelectedIndex(11);
        ok(d.personal.scope.getText().contains("EGFP"),"scope persists for 32-bit");
        ok(d.personal.cell.isEnabled()&&!d.personal.rim.isShowing(),"culture inputs");
        ok(d.personal.weak.isSelected()&&!d.personal.weak.isEnabled(),"adaptive required");
    }
    static void choice(String answer){
        javax.swing.SwingUtilities.invokeLater(()->{
            for(java.awt.Window w:d.getOwnedWindows())if(w instanceof javax.swing.JDialog&&w.isShowing()){
                javax.swing.JDialog dialog=(javax.swing.JDialog)w;
                if(!dialog.getTitle().equals("选择工作流"))continue;
                javax.swing.JOptionPane pane=(javax.swing.JOptionPane)javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JOptionPane.class,dialog.getRootPane().getDefaultButton());
                if(pane!=null)pane.setValue(answer);
            }
        });
    }
    static void review(boolean pair){
        String mode=pair?"u2os":"scales0";
        Analysis a=d.a;
        ok(d.tabs.getSelectedComponent()==d.inspector.page,"Fiji preview");
        ok(a.cellPlan!=null&&a.cellPlan.method.equals(mode)&&a.p.channel==3&&a.result.rows.size()>0,"method, plane and results");
        ok(ScaleOrder.grouped(a)&&d.inspector.priorityRow.isShowing(),"separate priority");
        ok(d.inspector.group.getHeight()>=62,"review details reduced to "+d.inspector.group.getHeight()+" px");
        ok(d.inspector.density.isShowing()&&d.inspector.text.getText().contains("蓝圈"),"local legend");
        ok(d.buttons.get("qcMethods").getText().contains(pair?"宽胞质":"核外扩"),"method contrast");
        if(!pair)ok(d.buttons.get("qcMarker").getText().equals("对照 DAPI 组织核"),"tissue contrast");
        int n=a.result.rows.size(),all=a.result.suspects.size();
        int priorities=ReviewPins.priorityCount(a.result.suspects,false)+ReviewPins.priorityCount(a.result.suspects,true);
        ok((priorities>0)==d.buttons.get("qcFirst").isEnabled(),"priority status");
        if(priorities>0){
            click("qcFirst");
            ok(ReviewPins.priority(a.result.suspects,d.inspector.focus),"priority navigation");
        }else if(all>0)click("qcNext");
        ok(d.a.result.rows.size()==n&&d.a.result.suspects.size()==all,"navigation changed count");
        try{
            String summary=d.remote(null);
            ok(summary.contains("\"cellMethod\":\""+(pair?ScaleCells.U2OS:ScaleCells.SCALES)+"\"")&&summary.contains("\"reviewFirstOmitted\"")&&summary.contains("raw_float32"),"DSH fields");
        }catch(Exception ex){throw new RuntimeException(ex);}
        if(all>0){
            CellCheck q=CellCheck.lookup(a,d.inspector.focus);
            ok(q!=null,"position registry");
            click("qcExclude");
            ok(d.a.cellEdits.size()==1&&d.a.result.rows.size()==n-(q.id>0?1:0),"counted vs omitted");
            click("qcUndo");
            ok(d.a.cellEdits.isEmpty()&&d.a.result.rows.size()==n,"undo review");
        }
        click("labOpen");
        if(!pair){
            choice("保留原流程");click("labFlow");
            ok(d.flow.plan.code().contains("u2os")&&d.flow.note.getText().contains("未改动原流程"),"preserve earlier method");
            click("labHome");choice("从当前图新建");
        }
        click("labFlow");
        ok(d.flow.plan.code().contains("CELLS 1 "+(pair?"2":"1")+" true 0 "+mode+"\nCHECK\nMEASURE"),"flow not fixed coordinates");
    }
    static void point(boolean cell)throws Exception{
        Analysis a=d.a;
        ImagePlus original=a.result.instances.duplicate();
        ui(()->{
            ok(d.buttons.get("qcPoint").isShowing()&&d.buttons.get("qcPoint").isEnabled(),"point buttons");
            ok(d.buttons.get("qcTrial").isShowing(),"trial hidden");
            d.work.setRoi(new ij.gui.PointRoi(52,51));click("qcPoint");
            ok(d.inspector.busy&&!a.hasFeedback(),"takes action too early");
        });
        PointDesktopTest.waitPoint();shot(cell?"u2os-point":"scale-nucleus-point");
        ui(()->{
            ok(d.inspector.preview instanceof PointContour&&d.work.getRoi().isArea(),"draft");
            ok(d.buttons.get("qcKeep").isShowing()&&d.buttons.get("qcRetry").isShowing(),"trial actions");
            ok(d.buttons.get("qcUse").isShowing()&&d.buttons.get("qcCancel").isShowing(),"trial confirm");
            try{
                String status=d.remote(null);
                ok(status.contains("\"pointAvailable\":true")&&status.contains("\"pointDraft\":true"),"DSH draft");
            }catch(Exception ex){throw new RuntimeException(ex);}
            click("qcRetry");
            ok(d.work.getRoi() instanceof ij.gui.PointRoi&&!a.hasFeedback(),"retains point");
            click("qcPoint");
        });PointDesktopTest.waitPoint();
        ui(()->{
            ok(d.inspector.pending(),"retry");
            click("qcKeep");
            ok(a.cellEdits.size()==1&&"1".equals(a.result.summary.get("draftDeclined"))&&PixelGuard.same(original,a.result.instances),"keep original");
            click("qcUndo");ok(!a.hasFeedback(),"undo keep");
            d.work.setRoi(new ij.gui.PointRoi(52,51));click("qcPoint");
        });PointDesktopTest.waitPoint();
        ui(()->{
            d.work.setRoi(new ij.gui.OvalRoi(43,41,21,21));click("qcUse");
            ok(!d.inspector.pending()&&"1".equals(a.result.summary.get("clickAdjusted")),"manual point audit");
            click("qcUndo");
            ok(PixelGuard.same(original,a.result.instances)&&!a.hasFeedback()&&d.work.getRoi()==null,"restore");
        });
    }
    static void dual(boolean pair)throws Exception{
        Analysis a=ScalePromptTest.joined(pair);
        Result before=a.result;
        ui(()->{
            a.src.show();d.view(a);click("countQC");
            d.work.setRoi(ScalePromptTest.markers(pair));click("qcDual");
        });PointDesktopTest.waitPoint();
        ui(()->{
            ok(d.inspector.preview instanceof PointSplit&&d.work.getRoi()==null&&!a.hasFeedback(),"dual draft");
            PointSplit initial=(PointSplit)d.inspector.preview;
            ok(initial.alternate!=null&&initial.assisted==pair&&initial.changed>0,"dual comparison");
            ok(d.buttons.get("qcSwitch").isShowing()&&d.buttons.get("qcSwitch").getText().equals(pair?"看图像分界":"看模型分界"),"compare options");
            click("qcSwitch");
            ok(d.inspector.preview==initial.alternate&&d.work.getRoi()==null&&a.result==before,"switching changed result");
            ij.gui.Line line=new ij.gui.Line(100,90,100,170);
            d.work.setRoi(line);click("qcSwitch");
            ok(d.inspector.preview==initial.alternate&&d.work.getRoi()==line&&a.result==before,"did not protect user line");
            d.work.deleteRoi();click("qcSwitch");
            ok(d.inspector.preview==initial&&d.work.getRoi()==null&&a.result==before&&!a.hasFeedback(),"reversible preview");
        });shot(pair?"u2os-dual":"nucleus-dual");
        ui(()->{
            PointSplit first=(PointSplit)d.inspector.preview;
            click("qcSwitch");click("qcUse");
            ok(!d.inspector.pending()&&a.result.rows.size()==2&&!d.buttons.get("qcSwitch").isShowing(),"confirm selected");
            ok(a.result.boundaryReview.get(0).contains(first.alternate.parts.evidence),"recorded wrong version");
            NuclearPairsTest.sameSupport(before,a.result,1);
            click("qcUndo");
            ok(PixelGuard.same(before.instances,a.result.instances)&&!a.hasFeedback(),"undo split comparison");
        });
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(ScaleDesktopTest::open);shot("scale-culture");
            ui(()->{
                ok(d.personal.route.getWidth()>245,"method selector width");
                click("labRun");
            });CompactDesktopTest.ready();shot("scale-culture-review");
            ui(()->{if(d.buttons.get("qcNext").isEnabled())click("qcNext");});shot("scale-location");
            point(true);
            ui(()->{
                review(true);click("labHome");d.personal.route.setSelectedIndex(12);
                ok(!d.personal.cell.isEnabled()&&d.personal.rim.isShowing(),"single nucleus plane");
                d.personal.rim.setSelectedIndex(0);click("labRun");
            });
            CompactDesktopTest.ready();shot("scale-nuclei-review");
            point(false);
            ui(()->review(false));
            dual(false);dual(true);
            System.out.println("ScaleDesktopTest OK "+count);System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
