package lens;
import ij.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import javax.imageio.ImageIO;
import static lens.BoundaryAdvisor.Hint;
import static lens.VisionDesktopTest.*;

public final class LedgerDesktopTest {
    static void capture(JComponent target,String file){
        BufferedImage image=new BufferedImage(target.getWidth(),target.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();
        try{target.paint(g);ImageIO.write(image,"png",root.resolve(file+".png").toFile());}
        catch(Exception e){throw new RuntimeException(e);}finally{g.dispose();}
    }
    static void values(JButton show,String tag)throws Exception{
        SwingUtilities.invokeLater(()->show.doClick(0));
        for(int i=0;i<80;i++){
            Thread.sleep(45);boolean[] found={false};
            ui(()->{
                for(Window x:Window.getWindows())if(x.isShowing()&&"boundary-measurements".equals(x.getName())){
                    JDialog v=(JDialog)x;capture(v.getRootPane(),tag+"-values");
                    ok(v.isModal()&&v.getRootPane().getDefaultButton().isEnabled(),"readout back");
                    v.getRootPane().getDefaultButton().doClick(0);found[0]=true;
                }
            });
            if(found[0])return;
        }
        throw new AssertionError("missing measurement preview");
    }
    static VisitDialog ledger()throws Exception{
        SwingUtilities.invokeLater(()->click("advOrder"));
        VisitDialog[] chosen={null};
        for(int i=0;i<80;i++){
            Thread.sleep(50);
            ui(()->{for(Window w:d.getOwnedWindows())if(w.isShowing()&&w instanceof VisitDialog)chosen[0]=(VisitDialog)w;});
            if(chosen[0]!=null)return chosen[0];
        }
        throw new AssertionError("ledger did not appear "+d.phase.getText());
    }
    static Analysis scene(String[] args)throws Exception{
        if(args.length==1){
            // Use a reproducible two-plane run, so undo must reconstruct the very same labels.
            int w=144,h=100;
            ij.process.ShortProcessor nuclei=new ij.process.ShortProcessor(w,h),body=new ij.process.ShortProcessor(w,h);
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                double dist=Math.min(Math.hypot(x-48,y-48),Math.hypot(x-88,y-48));
                nuclei.set(x,y,dist<=10?210:6);body.set(x,y,dist<=24?9000:dist<=30?2020:60);
            }
            ImageStack stack=new ImageStack(w,h);stack.addSlice(nuclei);stack.addSlice(body);
            ImagePlus im=new ImagePlus("registered",stack);im.setDimensions(2,1,1);
            Params p=new Params();p.channel=2;p.low=0;p.high=65535;p.threshold="fixed";
            Analysis a=new Analysis(im,p,null);new CellPlan(1,2,true,0).run(a);
            DenseMerge.Pair pair=new DenseMerge.Pair(1,2);pair.x=68;pair.y=48;
            Hint q=new Hint(pair,null,w,h,.36,"test",false,new float[12]);
            int[] ids=DenseEdit.copy(a.gray,a.p,a.result);
            q.first=java.util.stream.IntStream.range(0,w*h).filter(i->ids[i]==1).toArray();
            q.second=java.util.stream.IntStream.range(0,w*h).filter(i->ids[i]==2).toArray();
            q.guardAvailable=q.limitedEvidence=true;
            VisitOrder.attach(Collections.singletonList(q),new ReviewProfile().compare(VisitPreference.CULTURE));
            a.advisory=new ArrayList<>(Collections.singletonList(q));return a;
        }
        ImagePlus n=IJ.openImage(args[1]),body=IJ.openImage(args[2]);
        ImageStack planes=new ImageStack(n.getWidth(),n.getHeight());
        planes.addSlice(n.getProcessor());planes.addSlice(body.getProcessor());
        ImagePlus field=new ImagePlus("test",planes);field.setDimensions(2,1,1);
        Params p=new Params();p.channel=2;p.threshold="fixed";p.low=0;p.high=65535;
        Analysis a=new Analysis(field,p,null);new CellPlan(1,2,true,0,"auto").run(a);
        a.advisory=BoundaryAdvisor.review(a,null);
        return a;
    }
    static void unranked(Analysis a)throws Exception{
        int n=a.advisory.size();Result r=a.result;
        ui(()->{
            d=new Desk();d.setVisible(true);a.src.show();d.view(a);
            Map<String,Object> map=new HashMap<>();d.boundary.evidenceTotals(map);
            ok(n>0&&map.isEmpty()&&d.buttons.get("advOrder").isEnabled(),"plain queue totals");
        });
        VisitDialog v=ledger();
        ui(()->{
            ok(!v.onlyLimited.isVisible()&&!v.onlyMoved.isVisible()&&v.table.getColumnCount()==6&&v.table.getRowCount()==n,"unranked list");
            v.table.getRowSorter().toggleSortOrder(1);v.table.setRowSelectionInterval(0,0);
            ok(v.choice()==n-1&&v.details.reveal.isEnabled(),"plain sorting");
            v.details.reveal.doClick(0);capture(v.getRootPane(),"plain-list");
        });
        values(v.details.values,"plain");
        ui(()->v.visit.doClick(0));ui(()->{
            ok(v.picked!=null&&!d.boundary.compare&&d.boundary.line.getText().contains("("+v.picked.x+", "+v.picked.y+")"),"plain jump");
            click("advSkip");ok(a.result==r&&!a.hasFeedback(),"plain view changed measurement");
        });
        System.out.println("LedgerDesktopTest PASS plain "+count+" positions="+n);
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            Analysis a=scene(args);boolean real=args.length!=1;
            if(real&&!a.advisory.isEmpty()&&a.advisory.get(0).place==null){unranked(a);System.exit(0);}
            Result initial=a.result;
            int[] labels=DenseEdit.copy(a.gray,a.p,initial);
            int n=initial.rows.size();
            int limited=(int)a.advisory.stream().filter(q->q.limitedEvidence).count();
            int checked=(int)a.advisory.stream().filter(q->q.guardAvailable).count();
            ui(()->{
                d=new Desk();d.setVisible(true);a.src.show();d.view(a);
                Map<String,Object> state=new HashMap<>();d.boundary.evidenceTotals(state);
                ok(limited>0&&state.size()==2&&state.get("evidenceLimited").equals(limited)&&state.get("evidenceChecked").equals(checked),"pending only");
                ok(!d.boundary.compare&&!a.hasFeedback(),"hidden");
            });
            VisitDialog win=ledger();
            ui(()->{
                ok(win.onlyLimited.isEnabled()&&win.table.getRowCount()==checked,"all positions");
                win.onlyLimited.doClick(0);win.onlyOpen.doClick(0);
                ok(win.table.getRowCount()==limited,"intersection");
                win.table.getRowSorter().toggleSortOrder(1);win.table.setRowSelectionInterval(0,0);
                ok(win.entries.get(win.choice()).limitedEvidence&&win.visit.isEnabled(),"sort and select");
                VisitDetails view=win.details;
                ok(!view.shown&&view.other.im==null&&view.raw.im!=null&&view.current.im!=null&&!view.values.isEnabled(),"no alternate");
                capture(win.getRootPane(),"ledger-raw");
                view.reveal.doClick(0);ok(view.shown&&view.other.im!=null,"explicit alternate");
                if(real){
                    int[] first=LimitedEvidenceTest.colors(view.raw.im);
                    view.channels.setSelectedIndex(1);
                    ok(view.shown&&!Arrays.equals(first,LimitedEvidenceTest.colors(view.raw.im)),"registered channel");
                    view.channels.setSelectedIndex(3);
                }
                capture(win.getRootPane(),"ledger-alt");ok(view.values.isEnabled(),"visible readout");
            });
            values(win.details.values,"ledger");
            ui(()->{
                VisitDetails view=win.details;
                ok(view.shown&&!a.hasFeedback()&&a.result==initial,"readout changed state");
                if(limited>1){
                    win.table.setRowSelectionInterval(1,1);
                    ok(!view.shown&&view.other.im==null&&!view.values.isEnabled(),"new row resets");
                }
                win.visit.doClick(0);
            });
            ui(()->{
                ok(win.picked!=null&&win.picked.limitedEvidence,"limited pick");
                ok(!d.boundary.compare&&!d.boundary.direct.isEnabled()&&d.boundary.status.getText().contains("依据有限"),"guard");
                ok(!d.buttons.get("advYes").isEnabled()&&!d.buttons.get("advKeep").isEnabled()&&!d.buttons.get("advDraw").isEnabled(),"no decision");
                ok(initial==a.result&&Arrays.equals(labels,DenseEdit.copy(a.gray,a.p,a.result))&&!a.hasFeedback(),"ledger is read-only");
                click("advSkip");ok(!a.hasFeedback()&&a.result==initial,"skip");
            });
            VisitDialog revisit=ledger();
            ui(()->{
                int id=-1;
                for(int j=0;j<revisit.entries.size();j++)if(revisit.entries.get(j)==win.picked)id=j;
                ok(id>=0&&"已跳过".equals(revisit.statuses[id]),"skipped state");
                revisit.table.setRowSelectionInterval(id,id);
                ok(!revisit.visit.isEnabled(),"skipped jump");
                revisit.onlyOpen.doClick(0);revisit.onlyLimited.doClick(0);
                ok(revisit.table.getRowCount()==limited-1,"pending intersection");
                if(limited==1)ok(!revisit.visit.isEnabled()&&!revisit.details.reveal.isEnabled()&&revisit.details.raw.im==null,"empty guard");
                revisit.dispose();
            });
            ui(()->click("advAgain"));
            VisitDialog second=ledger();
            ui(()->{
                second.onlyLimited.doClick(0);second.table.setRowSelectionInterval(0,0);second.visit.doClick(0);
            });
            ui(()->{
                ok(!d.boundary.compare&&second.picked.limitedEvidence,"jump hides alternative");
                capture(d.getRootPane(),"boundary-limited");
                click("advCompare");ok(d.boundary.compare&&d.buttons.get("advKeep").isEnabled(),"show");
                capture(d.getRootPane(),"boundary-explicit");
            });
            values(d.buttons.get("advValues"),"boundary");
            ui(()->{
                ok(!a.hasFeedback()&&a.result==initial&&d.boundary.compare,"preview decision");
                click("advKeep");ok(a.kept.size()==1&&a.result.rows.size()==n&&a.result.boundaryReview.get(0).contains("依据有限"),"explicit rejection");
                click("advUndo");ok(!a.hasFeedback()&&a.result.rows.size()==n&&Arrays.equals(labels,DenseEdit.copy(a.gray,a.p,a.result)),"undo");
            });
            System.out.println("LedgerDesktopTest PASS "+count+" rows="+n+" limited="+limited+" checked="+checked);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}
