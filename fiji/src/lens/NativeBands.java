package lens;

import ij.ImagePlus;
import ij.WindowManager;
import ij.gui.*;
import java.awt.*;
import java.awt.event.*;
import java.util.Arrays;

/** Explicit short-lived edit mode on the actual ImageJ window. Neither
 * ImagePlus.overlay nor the current ROI, pixels, LUT or global tool are
 * changed. Drawing is transient (the canvas' Show All layer only). */
final class NativeBands implements BandPointer.Plane,KeyEventDispatcher {
    final BlueHome home;
    final BandPointer pointer;
    ImageCanvas canvas;
    Analysis state;
    Cursor cursor;
    Overlay prior,layer;
    boolean mouse,motion;
    final WindowAdapter closing=new WindowAdapter(){
        @Override public void windowClosing(WindowEvent e){stop();}
        @Override public void windowClosed(WindowEvent e){stop();}
    };
    ImageWindow window;

    NativeBands(BlueHome home){this.home=home;pointer=new BandPointer(home,this);}
    public double scale(){return canvas.getMagnification();}
    public double x0(){return -canvas.getSrcRect().x*scale();}
    public double y0(){return -canvas.getSrcRect().y*scale();}
    public Component surface(){return canvas;}
    boolean active(){return canvas!=null;}
    public boolean live(){
        if(!active()||state!=home.d.a||!home.simple||state.src.getCanvas()!=canvas||
             canvas.getShowAllList()!=layer||state.src.getWindow()!=window||!window.isDisplayable())return false;
        return state.src.getZ()==state.z&&state.src.getT()==state.t&&
            (state.src.getBitDepth()==24||state.src.getC()==state.p.channel)&&
            state.src.getWidth()==state.gray.getWidth()&&state.src.getHeight()==state.gray.getHeight();
    }
    void pulse(){
        if(active()&&!live()){
            stop();home.message("原图窗口、通道或叠加层已变化，已退出原图编辑");
        }
    }
    void begin(){
        if(active()){stop();return;}
        home.editable();
        Analysis a=home.d.a;
        BandEdits.check(a.wb()&&a.src.getCanvas()!=null&&a.src.getWindow()!=null&&a.src.getWindow().isDisplayable(),"请先在 Fiji 打开这张 WB 原图");
        BandEdits.check(a.src.getBitDepth()==24||a.src.getC()==a.p.channel,"请先将 Fiji 原图切换到测量通道 C"+a.p.channel);
        BandEdits.check(a.src.getRoi()==null||a.src.getRoi().getState()==Roi.NORMAL,"请先完成原图上的选区操作");
        state=a;canvas=a.src.getCanvas();window=a.src.getWindow();cursor=canvas.getCursor();
        prior=canvas.getShowAllList();
        try{
            mouse=Arrays.asList(canvas.getMouseListeners()).contains(canvas);
            motion=Arrays.asList(canvas.getMouseMotionListeners()).contains(canvas);
            if(mouse)canvas.removeMouseListener(canvas);
            if(motion)canvas.removeMouseMotionListener(canvas);
            layer=new Overlay();
            if(prior!=null)for(Roi old:prior)layer.add((Roi)old.clone());
            layer.selectable(false);
            Roi marks=new Roi(0,0,a.gray.getWidth(),a.gray.getHeight()){
                @Override public void drawOverlay(Graphics g){if(live())pointer.paint(g);}
            };
            marks.setStrokeColor(Blue.ACCENT);layer.add(marks);
            canvas.setShowAllList(layer);pointer.attach();window.addWindowListener(closing);
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this);
            home.veiled=false;home.updateTools();canvas.repaint();
            window.toFront();WindowManager.setCurrentWindow(window);canvas.requestFocus();
            home.message("在 Fiji 原图拖框。按 Esc 结束编辑，保留已完成的调整");
        }catch(RuntimeException error){stop();throw error;}
    }
    void stop(){
        if(!active())return;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this);
        window.removeWindowListener(closing);
        pointer.detach();
        if(canvas.getShowAllList()==layer)canvas.setShowAllList(prior);
        if(mouse&&!Arrays.asList(canvas.getMouseListeners()).contains(canvas))canvas.addMouseListener(canvas);
        if(motion&&!Arrays.asList(canvas.getMouseMotionListeners()).contains(canvas))canvas.addMouseMotionListener(canvas);
        canvas.setCursor(cursor);canvas.repaint();
        canvas=null;layer=null;prior=null;cursor=null;state=null;window=null;
        home.updateTools();home.redraw();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(!active()||e.getComponent()!=canvas||e.getID()!=KeyEvent.KEY_PRESSED)return false;
        if(e.getKeyCode()==KeyEvent.VK_ESCAPE){
            if(pointer.active())pointer.cancel();
            else{stop();home.d.toFront();home.message("已结束原图编辑，已保留调整");}
            return true;
        }
        if(!live()){pulse();return false;}
        return home.key(e);
    }
}
