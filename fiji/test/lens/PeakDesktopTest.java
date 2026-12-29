package lens;

import ij.ImageJ;
import ij.ImagePlus;
import ij.process.ByteProcessor;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.file.*;
import java.util.BitSet;
import javax.swing.*;
import static lens.BlotLanesDesktopTest.await;
import static lens.BlotLanesDesktopTest.picture;

/** Actual JDialog and mouse events. Optional extra arguments point to a local
 * test plane (8-bit row-major, width, height, x, w, count, exclude, y0, y1). */
public final class PeakDesktopTest {
    static int checks;
    static WholeBlotPanel panel;
    static PeakDialog d;
    static Desk desk;
    static String status(String op){
        try{return desk.remote(op==null?null:java.util.Collections.singletonMap("action",op));}
        catch(Exception ex){throw new AssertionError(ex);}
    }
    static ImagePlus orig;
    static Rectangle rect;
    static int n,first,last;
    static String omit;
    static boolean real;
    static void need(boolean ok,String reason){
        checks++;
        if(!ok)throw new AssertionError(reason+" / "+(panel==null?"":panel.feedback.getText())+
                (d==null?"":" / "+d.hint.getText()));
    }
    static void click(String action){
        JButton b=d.buttons.get(action);
        need(b.isEnabled(),"disabled "+action);b.doClick(0);
    }
    static void mouse(Component v,int type,int x,int y){
        v.dispatchEvent(new MouseEvent(v,type,System.currentTimeMillis(),type==MouseEvent.MOUSE_RELEASED?0:MouseEvent.BUTTON1_DOWN_MASK,
                x,y,1,false,MouseEvent.BUTTON1));
    }
    static void drag(int a,int b){
        int from=d.plot.x(a),to=d.plot.x(b);
        mouse(d.plot,MouseEvent.MOUSE_PRESSED,from,110);
        mouse(d.plot,MouseEvent.MOUSE_DRAGGED,to,121);
        mouse(d.plot,MouseEvent.MOUSE_RELEASED,to,121);
    }
    static void start(String[] args)throws Exception{
        real=args.length>1;
        if(real){
            int w=Integer.parseInt(args[2]),h=Integer.parseInt(args[3]);
            byte[] raw=Files.readAllBytes(Paths.get(args[1]));
            need(raw.length==w*h,"input length");
            orig=new ImagePlus("WB profile",new ByteProcessor(w,h,raw,null));
            rect=new Rectangle(Integer.parseInt(args[4]),0,Integer.parseInt(args[5]),h);
            n=Integer.parseInt(args[6]);omit=args[7];first=Integer.parseInt(args[8]);last=Integer.parseInt(args[9]);
            if(args.length>11){rect.y=Integer.parseInt(args[10]);rect.height=Integer.parseInt(args[11]);}
        }else{
            orig=LanePeaksTest.sample(true).plane;rect=new Rectangle(LanePeaksTest.area);
            n=4;omit="3";first=rect.y+7;last=rect.y+27;
        }
        SwingUtilities.invokeAndWait(()->{
            orig.show();orig.setRoi(3,4,5,6);
            desk=new Desk();
            if(!real){
                Params p=desk.fresh(true);p.lanes=4;p.rows=1;
                try{desk.bind(orig,p);throw new AssertionError("resized explicit setting");}
                catch(IllegalArgumentException expected){need(expected.getMessage().contains("条带框"),"manual geometry");}
                java.util.Map<String,String> f=new java.util.HashMap<>();f.put("action","bind");f.put("mode","WB");
                f.put("imageId",""+orig.getID());f.put("revision",""+desk.revision);
                try{
                    String response=desk.remote(f);
                    need(response.contains("图像小于默认布局")&&desk.a.needsReview&&desk.a.src==orig&&
                        !desk.a.p.autoBands&&desk.a.p.boxW*desk.a.p.lanes<=orig.getWidth(),"small WB preview");
                }catch(Exception ex){throw new AssertionError(ex);}
            }
            panel=new WholeBlotPanel(desk);BlotLanesDesktopTest.panel=panel;desk.blotWindow=panel;
            panel.images.setSelectedIndex(panel.available.indexOf(orig));
            panel.direction.setSelectedIndex(1);panel.buttons.get("run").doClick(0);
        });
        await(()->panel.result!=null&&!panel.busy&&panel.work!=null);
        SwingUtilities.invokeAndWait(()->{
            need(panel.source==orig&&panel.result.dark,"original");
            if(!real&&!desk.a.wbPlaceholder())need(panel.lanes.getText().equals(""+desk.a.p.lanes),"bound count was replaced");
            panel.lanes.setText(""+n);panel.excluded.setText(omit);
            if(panel.result.rows.size()>1){
                int j=panel.rows.getSelectedRow(),next=(j+1)%panel.result.rows.size();
                panel.rows.setRowSelectionInterval(next,next);
                need(panel.lanes.getText().equals(""+n)&&panel.excluded.getText().isEmpty(),"handoff exclusions");
                panel.rows.setRowSelectionInterval(j,j);
                need(panel.lanes.getText().equals(""+n)&&panel.excluded.getText().equals(omit),"edited count lost");
            }
            panel.work.deleteRoi();panel.buttons.get("peaks").doClick(0);
            need(!panel.busy&&panel.feedback.getText().contains("矩形"),"missing ROI");
            panel.work.setRoi(rect);panel.peakWidth.setText("36");panel.buttons.get("peaks").doClick(0);
            need(!panel.busy&&panel.feedback.getText().contains("40"),"invalid width");
            panel.peakWidth.setText(args.length>12?args[12]:"80");panel.buttons.get("peaks").doClick(0);
        });
        await(()->{
            for(Window w:Window.getWindows())if(w instanceof PeakDialog&&w.isShowing()){d=(PeakDialog)w;return true;}
            return false;
        });
    }
    static void useFirst(Path root){
        need(d.trace.lane==1&&d.book.lanes.length==n&&d.book.pending()==n-1,"lane load");
        String start=status(null);
        need(start.contains("\"peakReview\":true")&&start.contains("\"samePlane\":"+(!real))&&
            start.contains("\"pending\":"+(n-1))&&!start.contains("WB review"),"bridge "+start.substring(0,Math.min(380,start.length())));
        need(status("focus").contains("\"peakReview\":true"),"focus");
        for(String op:new String[]{"preview","demo","bind","showMembrane","undo","capture","record"}){
            try{desk.remote(java.util.Collections.singletonMap("action",op));throw new AssertionError("mutated "+op);}
            catch(Exception expected){need(expected.getMessage().contains("泳道曲线"),"wrong guard");}
        }
        need(panel.busy&&!panel.buttons.get("export").isEnabled(),"parent lock");
        need(!d.buttons.get("export").isEnabled()&&!d.buttons.get("confirm").isEnabled(),"no automatic approval");
        need(d.trace.span.width==(int)Math.floor(rect.width/(double)n*.80),"width");
        need(d.plot.widthPx()>375&&d.plot.getHeight()>125,"layout");
        picture(d,root,"peak-initial.png");
        d.table.setRowSelectionInterval(2,2);
        need(d.index==0&&d.table.getSelectedRow()==0&&d.hint.getText().contains("排除"),"excluded");
        int px=d.map.getWidth()*3/(2*n);
        mouse(d.map,MouseEvent.MOUSE_PRESSED,px,22);
        need(d.index==1,"overview navigation");
        d.table.setRowSelectionInterval(0,0);need(d.index==0,"table navigation");
        d.shift.setValue(1);need(d.trace.offset==1,"shift");click("undo");need(d.trace.offset==0,"restore");
        d.shade.doClick(0);need(!d.plot.showHints,"hide");d.shade.doClick(0);
        if(!d.trace.hints.isEmpty()){
            d.candidates.setSelectedIndex(1);need(d.draft!=null&&d.trace.items.isEmpty(),"proposal preview");
            click("focus");need(d.plot.a<=d.draft.first&&d.plot.b>=d.draft.last,"zoom");click("full");
            picture(d,root,"peak-candidate.png");
            click("add");need(d.trace.items.get(0).proposed,"proposal committed only as draft");
            d.picked.setSelectedIndex(1);
            d.end.setValue(d.trace.span.y+d.trace.items.get(0).last-1);
            need(!d.buttons.get("confirm").isEnabled(),"pending edit");
            click("add");need(!d.trace.items.get(0).proposed,"manual boundary");
            click("undo");need(d.trace.items.get(0).proposed,"undo edit");
            d.picked.setSelectedIndex(1);click("delete");need(d.trace.items.isEmpty(),"remove");
        }
        drag(last-rect.y,first-rect.y);
        need(d.modified&&d.draft!=null,"reverse drag");
        d.start.setValue(first);d.end.setValue(last);
        need(d.draft.first==first-rect.y&&d.draft.last==last-rect.y,"absolute positions");
        picture(d,root,"peak-draft.png");
        JFormattedTextField entry=((JSpinner.NumberEditor)d.end.getEditor()).getTextField();
        for(String bad:new String[]{"","9999999","1.5","20X"}){
            entry.setText(bad);click("add");need(d.trace.items.isEmpty(),"invalid typed coordinate");
        }
        entry.setText(String.valueOf(last));click("add");
        drag(first-rect.y+2,last-rect.y-3);
        need(!d.buttons.get("add").isEnabled()&&!d.buttons.get("confirm").isEnabled()&&d.review.getText().contains("重叠"),"overlap");
        click("reset");
        if(!real){
            drag(32,53);click("add");need(d.trace.items.size()==2,"multiple");
            drag(11,11);need(d.editing==0,"select first");click("reset");
        }
        click("confirm");
        need(d.trace.lane==2&&d.book.accepted()==1,"advance");
        click("copy");
        need(d.trace.state==LanePeaks.State.PENDING&&d.trace.items.get(0).fromLane==1,"copy pending");
        need(!d.buttons.get("skip").isEnabled()&&!d.buttons.get("copy").isEnabled(),"copied guard");
        need((Integer)d.start.getValue()==first&&(Integer)d.end.getValue()==last&&d.editing==0,"copied readout");
        picture(d,root,"peak-copy.png");
        click("undo");need(d.trace.items.isEmpty(),"undo copy");
        click("copy");click("confirm");need(d.trace.lane==4,"exclude");
        if(!real){
            click("skip");need(d.book.accepted()==2&&d.book.pending()==0,"skip blank");
            click("reopen");need(!d.buttons.get("export").isEnabled(),"reopened");
            click("copy");click("undo");click("skip");
        }else{
            while(d.book.pending()>0){
                int pos=d.index;click("copy");
                need(d.trace.items.get(0).first==first&&d.trace.items.get(0).last==last,"same interval");
                click("confirm");need(pos!=d.index||d.book.pending()==0,"advanced");
            }
        }
        need(d.buttons.get("export").isEnabled(),"export ready");
        String summary=status(null);
        need(summary.contains("\"pending\":0")&&summary.contains("\"confirmed\":"+d.book.accepted())&&summary.contains("\"excluded\":1")&&
            summary.contains("\"skipped\":"+(real?0:1))&&summary.contains("\"flagged\":"+d.flagged.cardinality())&&summary.contains("\"saved\":false"),"bridge counts");
        d.table.setRowSelectionInterval(1,1);d.picked.setSelectedIndex(1);
        picture(d,root,"peak-final.png");
        if(real){
            need(d.flagged.cardinality()>0,"real QC alerts");
            BitSet visited=new BitSet();int unchanged=d.book.revision;
            for(int i=0;i<d.flagged.cardinality();i++){
                click("issue");
                need(d.editing>=0&&d.draft!=null&&d.flagged.get(d.index*LanePeaks.MAX+d.editing),"flag index");
                visited.set(d.index*LanePeaks.MAX+d.editing);
            }
            need(visited.equals(d.flagged)&&unchanged==d.book.revision,"every concern reached without modification");
            picture(d,root,"peak-flag.png");
        }
    }
    static void run(String[] args)throws Exception{
        Path root=Paths.get(args[0]);start(args);
        int rows=panel.result.rows.size();int before=orig.getProcessor().get(7,7);
        SwingUtilities.invokeAndWait(()->useFirst(root));
        SwingUtilities.invokeAndWait(()->{orig.getProcessor().set(7,7,before==0?1:0);d.save(root);});
        await(()->!d.busy);
        SwingUtilities.invokeAndWait(()->{
            need(d.saved==null&&d.hint.getText().contains("原图"),"source drift");
            orig.getProcessor().set(7,7,before);d.save(root);
        });
        await(()->!d.busy);
        SwingUtilities.invokeAndWait(()->{
            need(d.saved!=null&&d.savedRevision==d.book.revision,"export complete");
            need(Files.isRegularFile(d.saved.resolve("peaks.zip"))&&!Files.exists(d.saved.resolve("INCOMPLETE")),"ROI");
            need(status(null).contains("\"saved\":true"),"current save flag");
            click("close");
        });
        await(()->!panel.busy);
        SwingUtilities.invokeAndWait(()->{
            need(panel.work.getRoi().getBounds().equals(rect)&&orig.getRoi().getBounds().equals(new Rectangle(3,4,5,6)),"source selection");
            need(panel.result.rows.size()==rows&&panel.buttons.get("peaks").isEnabled()&&panel.grid==null,"whole unchanged");
            need(panel.feedback.getText().contains(d.saved.toString()),"handoff");
            need(PixelGuard.same(panel.result.plane,orig),"source pixels");
            need(!status(null).contains("peakReview"),"retained state");
            panel.dispose();desk.shutdown();orig.changes=false;orig.close();
        });
        System.out.println("PeakDesktopTest OK "+checks+" "+d.saved);
    }
    public static void main(String[] args){
        try{new ImageJ(ImageJ.STANDALONE);run(args);System.exit(0);}
        catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
