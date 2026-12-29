package lens;

import ij.ImageJ;
import ij.gui.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import static lens.VisionDesktopTest.*;

public final class BrushDesktopTest {
    static BrushDialog open()throws Exception{
        SwingUtilities.invokeLater(()->click("qcBrush"));
        BrushDialog[] ref=new BrushDialog[1];
        for(int k=0;k<90;k++){
            Thread.sleep(45);
            ui(()->{for(Window w:d.getOwnedWindows())if(w instanceof BrushDialog&&w.isShowing())ref[0]=(BrushDialog)w;});
            if(ref[0]!=null)return ref[0];
        }
        throw new AssertionError("missing brush "+d.phase.getText());
    }
    static void send(BrushDialog.Pad p,int type,Point point,boolean erase){
        int flags=type==MouseEvent.MOUSE_RELEASED?0:erase?InputEvent.BUTTON3_DOWN_MASK:InputEvent.BUTTON1_DOWN_MASK;
        p.dispatchEvent(new MouseEvent(p,type,System.currentTimeMillis(),flags,point.x,point.y,1,false,
            type==MouseEvent.MOUSE_DRAGGED?0:erase?3:1));
    }
    static Point at(BrushDialog.Pad pad,int i){
        Point p=pad.pixel(i);
        ok(pad.index(p.x,p.y)==i,"screen to raw "+p+" index "+i+" returned "+pad.index(p.x,p.y));
        return p;
    }
    static void mark(BrushDialog win,int x,int y,boolean erase,int size){
        win.radius.setValue(size);
        Point q=at(win.newMask,win.b.index(x,y));
        send(win.newMask,MouseEvent.MOUSE_PRESSED,q,erase);
        ok(!win.accept.isEnabled(),"uncommitted stroke");
        send(win.newMask,MouseEvent.MOUSE_RELEASED,q,erase);
    }
    static void snap(BrushDialog win,String name){
        JRootPane p=win.getRootPane();
        BufferedImage img=new BufferedImage(p.getWidth(),p.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();p.printAll(g);g.dispose();
        try{ImageIO.write(img,"png",root.resolve(name+".png").toFile());}
        catch(Exception e){throw new AssertionError(e);}
    }
    static void checkView(BrushDialog win){
        for(JComponent j:new JComponent[]{win.accept,win.fit,win.redo,win.radius,win.close,win.shield,win.channel}){
            ok(j.isShowing()&&j.getVisibleRect().equals(new Rectangle(0,0,j.getWidth(),j.getHeight())),"clipped "+j.getClass());
        }
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            Analysis a=ContourBrushTest.scene();Result baseline=a.result;
            ui(()->{
                d=new Desk();d.setVisible(true);a.src.show();d.view(a);click("countQC");
                ok(d.buttons.get("qcBrush").isEnabled(),"missing local refinement");
                d.work.setRoi(new PointRoi(118,62));
            });
            BrushDialog win=open();
            ui(()->{
                checkView(win);ok(win.b.target==null&&!win.accept.isEnabled(),"new");
                int area=win.b.area();Point pt=at(win.clean,win.b.seed);
                send(win.clean,MouseEvent.MOUSE_PRESSED,pt,false);
                send(win.clean,MouseEvent.MOUSE_RELEASED,pt,false);
                ok(win.b.area()==area&&!win.b.changed()&&!a.hasFeedback(),"left editable");
                if(win.snap.isSelected())win.snap.doClick();
                mark(win,118,62,false,6);
                ok(win.b.area()==113&&win.accept.isEnabled(),"drawing");
                mark(win,120,62,true,0);
                ok(win.b.area()==112&&!win.b.inside(win.b.index(120,62)),"right erase");
                mark(win,118,62,true,0);
                ok(win.b.area()==112&&win.b.inside(win.b.seed),"center");
                Point seed=at(win.newMask,win.b.seed);
                win.newMask.dispatchEvent(new MouseWheelEvent(win.newMask,MouseEvent.MOUSE_WHEEL,System.currentTimeMillis(),0,
                        seed.x,seed.y,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,1,-4));
                ok(win.zoom>2&&win.newMask.index(seed.x,seed.y)==win.b.seed,"zoom anchor");
                Point hidden=win.newMask.pixel(win.b.index(132,72));
                ok(win.newMask.index(hidden.x,hidden.y)<0,"outside viewport");
                int button=InputEvent.BUTTON2_DOWN_MASK;
                for(int event:new int[]{MouseEvent.MOUSE_PRESSED,MouseEvent.MOUSE_DRAGGED,MouseEvent.MOUSE_RELEASED})
                    win.newMask.dispatchEvent(new MouseEvent(win.newMask,event,System.currentTimeMillis(),event==MouseEvent.MOUSE_RELEASED?0:button,
                        seed.x-(event==MouseEvent.MOUSE_PRESSED?0:Math.max(1,win.newMask.extent()/6)),seed.y,1,false,
                        event==MouseEvent.MOUSE_DRAGGED?0:2));
                ok(win.b.area()==112,"pan edited pixels");
                Point from=at(win.newMask,win.b.index(118,64)),to=at(win.newMask,win.b.index(132,72));
                send(win.newMask,MouseEvent.MOUSE_PRESSED,from,false);
                send(win.newMask,MouseEvent.MOUSE_DRAGGED,to,false);
                send(win.newMask,MouseEvent.MOUSE_RELEASED,to,false);
                ok(win.b.area()>112&&win.b.detached()==0&&win.b.inside(win.b.index(132,72)),"registration");
                int full=win.b.area();
                win.undo.doClick();ok(win.b.area()==112,"undo");
                win.redo.doClick();ok(win.b.area()==full,"redo");
                win.fit.doClick();mark(win,68,18,false,2);
                ok(!win.accept.isEnabled()&&win.state.getText().contains("分离"),"detached check");
                win.undo.doClick();ok(win.accept.isEnabled(),"recovered");
                win.reset.doClick();ok(win.b.area()==1&&!win.accept.isEnabled(),"reset");
                win.undo.doClick();ok(win.accept.isEnabled()&&win.b.area()==full,"recover reset");
                win.channel.setSelectedIndex(0);win.setSize(824,570);win.validate();checkView(win);
                for(JLabel l:new JLabel[]{win.where,win.state,win.numbers})ok(l.getWidth()>=l.getPreferredSize().width,"clipped readout "+l.getText());
                win.close.doClick();
            });
            PointDesktopTest.waitPoint();
            ui(()->{
                ok(a.result==baseline&&!a.hasFeedback()&&!d.inspector.pending()&&d.work.getRoi() instanceof PointRoi,"cancel changed image");
                d.work.setRoi(new PointRoi(85,48));
            });
            ui(()->d.work.setRoi(new Roi(112,70,24,16)));
            BrushDialog box=open();
            ui(()->{
                ok(box.dab.isShowing()&&!box.accept.isEnabled()&&!box.snap.isSelected()&&box.b.startRadius==6,"center guided brush");
                box.dab.doClick();ok(box.b.area()==113&&box.accept.isEnabled(),"center dab");
                box.accept.doClick();
            });
            PointDesktopTest.waitPoint();
            ui(()->{
                ok(d.inspector.pending()&&!a.hasFeedback()&&d.buttons.get("qcRetry").getText().equals("返回粗框"),"manual box provisional");
                click("qcRetry");
                ok(d.work.getRoi().getBounds().equals(new Rectangle(112,70,24,16))&&!d.inspector.pending()&&!a.hasFeedback(),"box restored");
                d.work.setRoi(new PointRoi(85,48));
            });
            BrushDialog suggest=open();
            ui(()->{
                ok(suggest.b.target.id==0&&suggest.b.oldArea>0,"pending candidate");
                mark(suggest,69,48,false,5);
                mark(suggest,93,48,true,2);
                ok(suggest.accept.isEnabled(),"mark pending "+suggest.state.getText());suggest.validate();checkView(suggest);
                ok(suggest.state.getWidth()>=suggest.state.getPreferredSize().width,"clipped guidance");snap(suggest,"brush");
                suggest.accept.doClick();
            });
            PointDesktopTest.waitPoint();
            ui(()->{
                ok(a.result==baseline&&!a.hasFeedback()&&d.inspector.pending()&&d.work.getRoi().isArea(),"manual provisional");
                ok(!d.buttons.get("qcKeep").isVisible()&&d.buttons.get("qcUse").isEnabled(),"manual listed as automatic");
                click("qcUse");ok(a.result.rows.size()==2&&a.cellEdits.size()==1,"manual admit");
                ok(!a.cellEdits.get(0).prompted&&a.cellEdits.get(0).preset==0,"manual provenance");
                click("qcUndo");ok(!a.hasFeedback()&&a.result.rows.equals(baseline.rows)&&PixelGuard.same(a.result.instances,baseline.instances),"manual undo");
                click("qcMiss");click("qcTrial");
            });
            PointDesktopTest.waitPoint();
            ui(()->ok(d.inspector.pending()&&d.buttons.get("qcBrush").isEnabled(),"missing trial"));
            BrushDialog trial=open();
            ui(()->{
                ok(trial.b.pending.preset,"lost AI source");
                mark(trial,88,48,true,0);ok(trial.accept.isEnabled(),"adjust trial");
                trial.accept.doClick();
            });
            PointDesktopTest.waitPoint();
            ui(()->{
                ok(!a.hasFeedback()&&d.inspector.preview==trial.b.pending,"return replaced origin");
                ok(trial.b.pending.brushed()&&!trial.b.pending.drawn()&&"brush".equals(trial.b.pending.draftKind()),"edited preview type");
                ok(trial.b.pending.canKeep()&&d.buttons.get("qcKeep").isVisible(),"lost ability to reject original draft");
                click("qcUse");
                ok(a.cellEdits.get(0).preset==2&&a.cellEdits.get(0).prompted,"adjusted AI trial misattributed");
                ok(a.events.stream().anyMatch(line->line.contains("局部修边后采纳")&&line.contains("疑点试画")),"missing event source");
                click("qcUndo");ok(!a.hasFeedback(),"undo AI");d.work.setRoi(new PointRoi(122,63));
            });
            BrushDialog stale=open();
            ui(()->{
                mark(stale,122,63,false,4);d.work.setRoi(new PointRoi(51,21));stale.accept.doClick();
            });
            PointDesktopTest.waitPoint();
            ui(()->ok(!a.hasFeedback()&&!d.inspector.pending()&&d.work.getRoi().getBounds().x==51,"stale dialog overwrote edit"));
            System.out.println("BrushDesktopTest "+count+" checks");System.exit(0);
        }catch(Throwable ex){ex.printStackTrace();System.exit(1);}
    }
}
