package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;

public final class PilotTest {
    static Desk d; static Path root; static int count;
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg+" / "+d.phase.getText());count++;}
    static void edt(Runnable body)throws Exception{SwingUtilities.invokeAndWait(body);}
    static int pixels(){return (int)Double.parseDouble(d.a.result.summary.get("roiPixels"));}
    static void inspectAdvice(){
        try{
            d.action("connect");d.demo(false);d.action("record");Advice ai=d.advice;
            check(d.a.result.rows.size()==72&&d.recording,"IF preview");
            ai.local("最小面积 120 像素");check(d.a.p.minArea==3&&ai.proposal.size()>1,"unconfirmed");
            ai.apply();check(d.a.result.rows.size()==21&&d.a.p.minArea==120,"apply");
            d.action("undo");check(d.a.result.rows.size()==72,"undo");
            ai.local("最小面积 130 像素");d.minimum.setText("10");ai.pulse();
            check(ai.proposal.isEmpty()&&!d.buttons.get("applyAI").isEnabled(),"stale parameters");
            d.minimum.setText("3");ai.begin("核对面积");String reply=ai.claim();
            check(!reply.contains("Demo-")&&!reply.contains(root.toString())&&reply.contains("roiPixels"),"redaction");
            check(ai.claim().contains("null")&&!Files.exists(ai.marker),"claim once");
            Map<String,String> f=new HashMap<>();f.put("id",ai.id);f.put("action","preview");f.put("minArea","120");f.put("answer","样例");
            d.work.setRoi(12,12,10,10);ai.receive(f);check(ai.proposal.isEmpty(),"stale ROI");
            d.work.deleteRoi();
            try{ai.offer(Collections.singletonMap("action","export"));throw new AssertionError("export allowed");}catch(IllegalArgumentException ok){count++;}
            ai.begin("核对面积");ai.claim();f.put("id",ai.id);ai.receive(f);
            check(d.a.p.minArea==3&&ai.proposal.containsKey("minArea"),"remote requires confirmation");
            ai.apply();check(d.a.p.minArea==120,"apply advice");d.action("undo");
            d.compare(false);check(d.a.comparisons.size()==3&&d.a.p.threshold.equals("otsu"),"compare");
        }catch(Exception err){throw new AssertionError(err);}
    }
    static void testRoi(){
        int n=pixels();d.work.setRoi(20,20,24,11);d.capture("minus");
        check(pixels()==n-264,"cut hole");d.region.setSelectedIndex(0);
        try{d.capture("capture");throw new AssertionError("hole mistaken for full");}
        catch(IllegalArgumentException ok){count++;}
        d.region.setSelectedIndex(1);d.work.setRoi(20,20,6,11);d.capture("plus");
        check(pixels()==n-198,"add");d.capture("whole");
        check(pixels()==n,"whole");
        d.foreground(false);
        check(pixels()>0&&pixels()<n&&d.a.p.region.equals("auto")&&d.a.needsReview,"new foreground");
        check(d.a.result.warnings.toString().contains("高估"),"same channel warning");
        int autoArea=pixels();d.work.setRoi(0,0,10,10);d.capture("plus");
        check(d.a.p.region.equals("auto")&&pixels()>autoArea,"refined foreground on this image");
        d.mode.setSelectedIndex(1);d.action("demo");
        check(d.a.wb()&&d.teacher.size()==1,"record on mode switch");
        d.action("record");check(!d.recording&&d.teacher.size()==2,"record mixed");
    }
    static void testGuided(){
        ImagePlus fixture=Samples.make(false,7);
        d.bind(fixture,new Params());d.tabs.setSelectedIndex(2);
        int x0=-1,y0=-1,best=0;
        ImageProcessor data=fixture.getProcessor();
        for(int y=2;y<393;y++)for(int x=2;x<533;x++){
            int v=data.get(x,y);
            if(v>best){best=v;x0=x;y0=y;}
        }
        d.work.setRoi(x0-2,y0-2,5,5);d.action("positive");d.work.setRoi(12,1,5,5);d.action("negative");
        d.action("fit");
        check(d.advice.proposal.containsKey("low")&&d.a.p.threshold.equals("otsu"),"guided threshold awaiting approval");
        check(d.a.regions.isEmpty()&&d.a.locked.isEmpty()&&d.work.getRoi()==null,"training sample not measured as ROI");
        d.toFront();
    }
    static void finishGuided(){
        d.action("applyAI");check(d.a.p.threshold.equals("fixed")&&d.a.p.low>0,"accept guided threshold");
        d.action("resetFit");check(d.positiveSample==null&&d.negativeSample==null,"clear sample");
        d.action("undo");check(d.a.p.threshold.equals("otsu"),"undo fit");
        d.threshold.setSelectedIndex(2);d.work.setRoi(0,0,155,123);d.capture("target");
        check(d.a.p.threshold.equals("review")&&d.a.p.low==Suggest.threshold(d.a.gray,d.a.regions.get(0),"otsu"),"review uses ROI");
        d.low.setText("6789");d.capture("capture");
        check(d.a.p.threshold.equals("fixed")&&d.a.p.low==6789,"override review");
        d.region.setSelectedIndex(3);d.structure.setText("12");
        try{d.capture("capture");throw new AssertionError("manual target labelled auto");}catch(IllegalArgumentException ok){count++;}
        check(d.a.p.region.equals("manual")&&d.a.p.structureChannel==0,"preserve manual target");
    }
    static int x(int i){return d.a.regions.get(i).getBounds().x;}
    static void testWB(){
        d.estimate(false);check(d.a.p.lanes==6&&d.a.p.rows==2,"WB estimate");
        int n=d.a.p.lanes*d.a.p.rows;
        d.roi.setSelectedIndex(n);d.nudge("right");int bg=x(n);
        d.roi.setSelectedIndex(1);d.nudge("left");int locked=x(1);
        int target=x(0),peer=x(2),follow=x(n+2);
        d.roi.setSelectedIndex(0);d.linkRow.setSelected(true);d.nudge("right");d.nudge("right");
        check(x(0)==target+2&&x(2)==peer+2,"continuous row shift");
        check(x(n)==bg&&x(1)==locked,"preserve prior locks");
        check(x(n+2)==follow+2,"automatic background followed");
        d.action("undo");check(x(2)==peer+1,"undo row shift");
        d.nudge("right");check(x(2)==peer+2,"continue after undo");
    }
    static void testChannels(){
        ImagePlus one=Samples.make(false,7),two=Samples.make(false,10);
        ImageStack stack=new ImageStack(540,400);stack.addSlice(one.getProcessor());stack.addSlice(two.getProcessor());
        stack.addSlice(two.getProcessor());stack.addSlice(one.getProcessor());
        ImagePlus src=new ImagePlus("two-channel",stack);src.setDimensions(2,2,1);src.setOpenAsHyperStack(true);src.show();
        d.bind(src,new Params());d.structure.setText("2");d.foreground(false);
        Roi region=Suggest.foreground(two);
        check(d.a.p.structureChannel==2&&d.a.p.channel==1,"independent channel");
        check(d.a.result.summary.get("structureChannel").equals("2"),"channel in summary");
        int valid=0;long sum=0;
        for(int y=0;y<400;y++)for(int x=0;x<540;x++)if(region.contains(x,y)){valid++;sum+=one.getProcessor().get(x,y);}
        check(pixels()==valid&&Math.abs(Double.parseDouble(d.a.result.summary.get("rawSum"))-sum)<0.1,"C2 selection, C1 measurement");
        Params template=d.a.p.copy();Analysis replay=new Analysis(src,template,null);
        check(replay.result.summary.get("rawSum").equals(d.a.result.summary.get("rawSum"))&&replay.needsReview,"replay channels");
        src.setPosition(1,2,1);
        try{d.foreground(false);throw new AssertionError("changed Z silently used");}catch(IllegalArgumentException ok){count++;}
        src.setPosition(1,1,1);d.structure.setText("3");
        try{d.foreground(false);throw new AssertionError("invalid channel");}catch(IllegalArgumentException ok){count++;}
        check(d.a.p.structureChannel==2&&pixels()==valid,"channel rollback");
        d.structure.setText("2");d.teacher.clear();d.action("record");d.channel.setText("2");d.action("channel");
        check(d.a.p.channel==2&&d.teacher.size()==1,"switch target channels while teaching");
        d.action("record");check(d.teacher.size()==2,"keep both channels");
    }
    static void gallery()throws Exception{
        SwingUtilities.invokeLater(()->d.action("compare"));
        for(int i=0;i<50;i++){
            Thread.sleep(100);
            final boolean[] open={false};
            edt(()->{for(Window w:Window.getWindows())if(w instanceof JDialog&&w.isShowing()&&((JDialog)w).getTitle().contains("比较三种阈值"))open[0]=true;});
            if(!open[0])continue;
            Thread.sleep(450);
            ImageIO.write(new Robot().createScreenCapture(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize())),"png",root.resolve("thresholds.png").toFile());
            edt(()->{for(Window w:Window.getWindows())if(w instanceof JDialog&&w.isShowing())w.dispose();});
            return;
        }
        throw new AssertionError("no comparison gallery "+d.phase.getText());
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);edt(()->{d=new Desk();d.setVisible(true);inspectAdvice();});
            gallery();edt(()->{testRoi();testWB();testGuided();});
            Thread.sleep(450);ImageIO.write(new Robot().createScreenCapture(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize())),"png",root.resolve("guide.png").toFile());
            edt(()->{finishGuided();testChannels();d.shutdown();});
            System.out.println("PilotTest passed "+count+" checks");System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}
