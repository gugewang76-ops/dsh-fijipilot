package lens;

import ij.*;
import ij.gui.ImageCanvas;
import ij.gui.Overlay;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;

/** End-to-end synthetic UI checks. No personal data or DSH profile is needed. */
public final class BlueDesktopTest {
    static int checks;
    static void expect(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    static void mouse(Component c,int event,int x,int y){
        int m=event==MouseEvent.MOUSE_RELEASED?0:InputEvent.BUTTON1_DOWN_MASK;
        c.dispatchEvent(new MouseEvent(c,event,System.currentTimeMillis(),m,x,y,1,false,event==MouseEvent.MOUSE_DRAGGED?0:1));
    }
    static void drag(BandPointer.Plane view,double x,double y,int dx,int dy){
        int u=(int)Math.round(view.x0()+x*view.scale()),v=(int)Math.round(view.y0()+y*view.scale());
        int a=u+(int)Math.round(dx*view.scale()),b=v+(int)Math.round(dy*view.scale());
        mouse(view.surface(),501,u,v);mouse(view.surface(),506,a,b);mouse(view.surface(),502,a,b);
    }
    static void run()throws Exception{
        Desk d=new Desk();d.setVisible(true);BlueHome h=d.home;
        expect(h.simple&&h.wbMode&&h.landing.isShowing(),"initial view");
        ImagePlus src=HorizontalBandsTest.strip(9,-1,false,false,0,8);
        src.show();WindowManager.setCurrentWindow(src.getWindow());
        Roi roi=new Roi(12,10,42,19);src.setRoi(roi);
        Overlay keep=new Overlay(new Roi(8,3,11,12));src.setOverlay(keep);src.setHideOverlay(true);
        byte[] pixels=((byte[])src.getProcessor().getPixels()).clone();
        h.landing.use.doClick(0);d.validate();BlueCanvas p=h.canvas;p.fit(true);
        expect(d.a!=null&&d.a.src==src&&d.a.p.lanes==9&&d.a.p.rows==1,"bind actual Fiji image");
        expect(!d.work.getWindow().isVisible()&&src.getWindow().isVisible(),"duplicate not shown");
        expect(d.a.gaps.isEmpty()&&h.canvas.closeUp&&h.canvas.isShowing(),"band zoom");
        String measured=d.a.result.rows.toString();Rectangle r=d.a.regions.get(3).getBounds();
        p.zoom(1.6,p.x+r.getCenterX()*p.z,p.y+r.getCenterY()*p.z);
        drag(p,r.getCenterX(),r.getCenterY(),0,4);
        expect(d.a.locked.contains(3)&&h.selected==3&&!measured.equals(d.a.result.rows.toString()),"move");
        h.undo.doClick(0);expect(measured.equals(d.a.result.rows.toString()),"undo move");
        drag(p,r.x,r.y,5,-2);expect(d.a.regions.get(3).getBounds().width<r.width,"resize");
        h.undo.doClick(0);h.erase.doClick(0);expect(d.a.p.lanes==8,"delete");
        drag(p,r.x,r.y,r.width,r.height);expect(d.a.p.lanes==9&&h.selected==3,"insert by x");
        h.undo.doClick(0);h.undo.doClick(0);expect(!d.a.protectedRegions(),"undo insertion");
        p.fit(true);h.scopeButton.doClick(0);drag(p,162,107,571,104);
        expect(!h.scope&&d.a.p.lanes==9,"scope");
        h.undo.doClick(0);expect(measured.equals(d.a.result.rows.toString()),"undo scoped change");
        h.eye.doClick(0);drag(p,r.getCenterX(),r.getCenterY(),2,1);
        expect(!h.pending()&&d.a.history.isEmpty(),"do not edit invisible boxes");h.eye.doClick(0);
        mouse(p,501,(int)(p.x+p.z*r.getCenterX()),(int)(p.y+p.z*r.getCenterY()));
        Map<String,String> action=new HashMap<>();action.put("action","undo");action.put("revision",""+d.revision);
        try{d.remote(action);throw new AssertionError("concurrent edit");}
        catch(IllegalStateException ex){expect(ex.getMessage().contains("拖动"),"pointer guard");}
        h.gesture.cancel();
        int x=(int)Math.round(p.x+p.z*r.getCenterX()),y=(int)Math.round(p.y+p.z*r.getCenterY());
        int stop=x+(int)Math.round(38*p.z);
        mouse(p,501,x,y);mouse(p,506,stop,y);
        expect(h.gesture!=null&&h.gesture.conflict!=null&&h.gesture.conflict.contains("重叠"),"live overlap feedback");
        mouse(p,502,stop,y);
        expect(h.gesture==null&&d.a.history.isEmpty()&&d.a.regions.get(3).getBounds().equals(r),"overlap does not commit");
        ImageCanvas canvas=src.getCanvas();Overlay prior=new Overlay(new Roi(8,6,31,4));canvas.setShowAllList(prior);
        int count=canvas.getMouseListeners().length,motion=canvas.getMouseMotionListeners().length;
        for(int i=0;i<3;i++){
            h.nativeButton.doClick(0);
            expect(h.nativeEdit.live()&&canvas.getShowAllList()!=prior,"temporary layer");
            canvas.setMagnification(i==0?.5:i==1?1.:2.);
            drag(h.nativeEdit,r.getCenterX(),r.getCenterY(),0,-4);
            expect(d.a.regions.get(3).getBounds().y==r.y-4,"native pixel coordinate");
            h.undo.doClick(0);
            h.nativeEdit.dispatchKeyEvent(new KeyEvent(canvas,401,System.currentTimeMillis(),0,27,KeyEvent.CHAR_UNDEFINED));
            expect(canvas.getShowAllList()==prior&&canvas.getMouseListeners().length==count&&
                canvas.getMouseMotionListeners().length==motion&&!h.nativeEdit.active(),"restore tools");
        }
        h.nativeButton.doClick(0);Overlay external=new Overlay();canvas.setShowAllList(external);h.nativeEdit.pulse();
        expect(!h.nativeEdit.active()&&canvas.getShowAllList()==external,"respect replacement by ROI Manager");
        expect(src.getOverlay()==keep&&src.getRoi()==roi&&src.getHideOverlay(),"existing ROI and overlay");
        expect(!src.changes&&Arrays.equals(pixels,(byte[])src.getProcessor().getPixels()),"unchanged source");
        expect(measured.equals(d.a.result.rows.toString()),"unchanged measurements");
        h.more.doClick(0);expect(!h.simple&&d.work.getWindow().isVisible(),"advanced");
        h.simple(false);expect(h.simple&&measured.equals(d.a.result.rows.toString()),"return to simple");
        d.demo(false);d.validate();p.fit(false);
        h.slider.setValueIsAdjusting(true);h.slider.setValue(h.slider.getMaximum()/4);
        h.previewThreshold();h.slider.setValueIsAdjusting(false);
        expect(d.a.p.threshold.equals("fixed")&&!d.dirty(),"IF slider");
        drag(p,45,40,215,150);expect(d.a.locked.contains(0)&&d.a.p.region.equals("manual"),"IF area");
        h.entire.doClick(0);h.auto.doClick(0);
        expect(d.a.p.region.equals("full")&&d.a.p.threshold.equals("otsu"),"IF reset");
        ImagePlus sample=d.a.src;d.shutdown();sample.close();src.close();
    }
    public static void main(String[] args){
        try{
            new ImageJ(ImageJ.NO_SHOW);
            SwingUtilities.invokeAndWait(()->{try{run();}catch(Exception failure){throw new RuntimeException(failure);}});
            System.out.println("BlueDesktopTest OK "+checks);System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
