package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;

public final class DesktopTest {
    static Desk d;
    static Path root;
    static void check(boolean ok,String s){if(!ok)throw new AssertionError(s+" / "+d.phase.getText());}
    static void captureImage(String name)throws Exception{
        Thread.sleep(400);
        Rectangle desk=new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        ImageIO.write(new Robot().createScreenCapture(desk),"png",root.resolve(name+".png").toFile());
    }
    public static void main(String[] args){
        try{run(args);System.out.println("Desktop test OK");System.exit(0);}
        catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
    static void run(String[] args)throws Exception{
        root=Paths.get(System.getProperty("user.home"));Files.createDirectories(root);
        new ImageJ(ImageJ.STANDALONE);
        SwingUtilities.invokeAndWait(()->{
            d=new Desk();d.setVisible(true);d.action("connect");
            check(d.bridge.running(),"bridge");d.action("demo");
            check(d.getTitle().contains(Preview.VERSION),"stale version");
            check(d.tabs.getTabCount()==10,"check menu order");
            int page=0;
            for(Component c:d.shortcuts.getComponents())if(c instanceof JMenuItem){
                JMenuItem line=(JMenuItem)c;
                check(line.getText().startsWith(d.tabs.getTitleAt(page)),"mislabeled navigation");
                line.doClick(0);check(d.tabs.getSelectedIndex()==page++,"menu navigation");
            }
            check(page==10&&d.tabs.getSelectedComponent()==d.pairs.page,"pair page missing");
            d.getRootPane().getActionMap().get("page0").actionPerformed(null);
            check(d.tabs.getSelectedIndex()==0,"keyboard shortcut");
            check(d.a.result.rows.size()==72,"navigating changed results");
            check(d.a!=null&&!d.a.wb(),"IF demo");d.toFront();
        });
        if(args.length>0&&args[0].equals("--serve")){
            System.out.println("READY");
            for(int i=0;i<300&&!Files.exists(root.resolve("done"));i++)Thread.sleep(1000);
            SwingUtilities.invokeAndWait(d::shutdown);return;
        }
        captureImage("if");
        SwingUtilities.invokeAndWait(()->{
            d.action("record");d.work.setRoi(50,30,280,220);d.action("target");
            check(d.a.regions.size()==1,"capture target");
            check(d.a.src.getRoi()==null,"source changed");
            d.work.setRoi(2,2,6,6);d.action("bg");check(d.a.p.background&&d.a.regions.size()==2,"background");
            d.work.getProcessor().setThreshold(6800,65535,ImageProcessor.RED_LUT);d.work.updateAndDraw();
            d.observe();check(d.a.p.low==6800&&d.a.p.threshold.equals("fixed"),"native threshold");
            d.low.setText("7000");d.action("capture");check(d.a.p.low==7000,"fixed threshold");
            d.action("undo");check(d.a.p.low==6800,"undo");
            d.action("record");check(!d.recording&&d.a.events.size()>=4,"record");
            d.mode.setSelectedIndex(1);d.demo(true);check(d.a.wb()&&d.a.result.rows.size()==6,"WB");
            d.roi.setSelectedIndex(1);d.action("edit");
            Roi r=d.work.getRoi();Rectangle old=r.getBounds();Rectangle bg=d.a.regions.get(13).getBounds();
            r.setLocation(old.x+2,old.y+1);d.action("capture");
            check(d.a.regions.get(1).getBounds().x==old.x+2&&d.a.locked.contains(1),"WB edit");
            check(d.a.regions.get(13).getBounds().x==bg.x+2,"relative background");
            d.action("detect");check(d.a.regions.get(1).getBounds().x==old.x+2,"protect manual ROI");
            d.toFront();
        });
        captureImage("wb");
        SwingUtilities.invokeAndWait(()->{
            d.action("plan");
            try{
                HashMap<String,String> req=new HashMap<>();req.put("revision","-1");req.put("action","preview");
                try{d.remote(req);throw new AssertionError("stale revision");}catch(IllegalStateException expected){}
                String status=d.remote(null);check(status.contains("\"WB\""),"response");
            }catch(Exception e){throw new AssertionError(e);}
        });
        captureImage("queue");
        SwingUtilities.invokeAndWait(d::shutdown);
        check(!Files.exists(root.resolve(".imagelens/bridge.properties")),"token cleanup");
    }
}
