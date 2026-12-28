package lens;

import ij.ImageJ;
import ij.ImagePlus;
import ij.gui.Roi;
import ij.io.FileSaver;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Callable;
import javax.swing.SwingUtilities;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Run with a temporary user.home and xvfb-run to exercise real ImageJ windows. */
public class BatchTest {
    private static Desk d;
    private static Path tmp;
    private static int checks;
    private static void check(boolean ok,String msg) {
        checks++; if(!ok)throw new AssertionError(msg);
    }
    private static <T> T edt(Callable<T> fn) throws Exception {
        FutureTask<T> f=new FutureTask<>(fn);SwingUtilities.invokeAndWait(f);return f.get();
    }
    private static void until(Callable<Boolean> test) throws Exception {
        long deadline=System.nanoTime()+20000000000L;
        while(System.nanoTime()<deadline){
            if(edt(test))return;
            Thread.sleep(30);
        }
        throw new AssertionError("timeout: "+edt(()->d.progress.getText()+" / "+d.phase.getText()));
    }
    private static void idle() throws Exception {
        until(()->!d.batch.active);
        check(edt(()->!d.batch.busy&&!d.buttons.get("next").isEnabled()&&!d.buttons.get("fileNext").isEnabled()),"stale next button");
    }
    private static void ready(String title) throws Exception {
        until(()->d.batch.active&&!d.batch.busy&&d.a.src.getTitle().equals(title));
        check(edt(()->d.buttons.get("next").isEnabled()),"missing next");
    }
    private static Path folder(String suffix) throws Exception {
        return Files.createDirectory(tmp.resolve(suffix));
    }
    private static void write(ImagePlus src,Path path) {
        check(new FileSaver(src).saveAsTiff(path.toString()),"save input");
    }
    private static String log(Path p)throws Exception{
        return new String(Files.readAllBytes(p.resolve("batch-log.tsv")),UTF_8);
    }
    private static void trial() throws Exception {
        Path in=folder("in IF"),out=folder("out IF");
        for(int i=1;i<7;i++)write(Samples.make(false,i),in.resolve("F"+i+".tif"));
        Files.write(in.resolve("F0.tif"),new byte[2048]);
        Files.write(in.resolve("unrelated.txt"),new byte[1]);
        write(Samples.make(false,55),Files.createDirectory(in.resolve("nested")).resolve("A.tif"));
        byte[] before=Files.readAllBytes(in.resolve("F1.tif"));
        Analysis example=edt(()->{
            d.bind(Samples.make(false,9),d.fresh(false));
            d.batch.start(in,out,true);
            d.action("pause");
            return d.a;
        });
        until(()->d.phase.getText().contains("已暂停"));
        check(edt(()->d.batch.busy && d.batch.active),"pause");
        edt(()->{d.action("pause");return null;});
        idle();
        String history=log(out);
        check(history.contains("F0.tif\tFAILED") && history.contains("F4.tif\tAUTO"),history);
        check(!history.contains("F5.tif") && !history.contains("A.tif"),"trial nonrecursive and cap 5");
        check(Files.readAllLines(out.resolve("summary.csv"),UTF_8).size()==5,"trial rows");
        check(edt(()->d.a==example),"trial example preserved");
        check(Arrays.equals(before,Files.readAllBytes(in.resolve("F1.tif"))),"source unchanged");
        check(edt(()->{
            try{d.batch.start(in,out,true);return false;}catch(java.io.IOException e){return true;}
        }),"occupied directory accepted");
    }
    private static void wb() throws Exception {
        Path in=folder("in WB"),out=folder("out WB");
        for(int i=1;i<=3;i++)write(Samples.make(true,20+i),in.resolve("B"+i+".tif"));
        Analysis example=edt(()->{
            d.bind(Samples.make(true,9),d.fresh(true));
            d.batch.start(in,out,false);
            return d.a;
        });
        ready("B1.tif");
        Rectangle moved=edt(()->{
            d.roi.setSelectedIndex(0);d.action("edit");
            Roi band=d.work.getRoi();Rectangle rect=band.getBounds();
            band.setLocation(rect.x+2,rect.y+1);d.action("capture");
            Rectangle b=d.a.regions.get(0).getBounds();
            check(b.x==rect.x+2,"band moved");
            d.action("fileNext");return b;
        });
        ready("B2.tif");
        edt(()->{check(d.a.locked.isEmpty(),"leaked edit");d.action("skip");return null;});
        ready("B3.tif");edt(()->{d.action("next");return null;});
        ready("B1.tif");
        edt(()->{
            check(!d.buttons.get("fileNext").isEnabled(),"looping defer");
            check(d.a.regions.get(0).getBounds().equals(moved)&&d.a.locked.contains(0),"deferred edit lost");
            d.action("next");return null;
        });
        idle();
        String s=log(out);
        check(s.contains("B1.tif\tDEFERRED")&&s.contains("B1.tif\tREVIEWED")&&s.contains("B2.tif\tSKIP"),s);
        check(Files.readAllLines(out.resolve("measurements.csv"),UTF_8).size()==13,"WB expected 12 lanes");
        check(edt(()->d.a==example && d.a.locked.isEmpty()),"restore original WB");
    }
    private static void manualAndStop() throws Exception {
        Path in=folder("手绘 输入"),out=folder("手绘 输出");
        for(int i=1;i<=2;i++)write(Samples.make(false,i),in.resolve("手绘"+i+".tif"));
        edt(()->{
            Params p=d.fresh(false);p.region="manual";
            d.bind(Samples.make(false,17),p);d.batch.start(in,out,false);return null;
        });
        ready("手绘1.tif");
        edt(()->{
            d.action("next");check(!d.batch.busy&&d.a.regions.isEmpty(),"required ROI bypassed");
            d.work.setRoi(4,3,246,284);d.action("next");return null;
        });
        ready("手绘2.tif");
        edt(()->{check(d.a.regions.isEmpty(),"manual ROI leaked");d.action("stop");return null;});
        idle();
        check(log(out).contains("STOPPED"),"stop not logged");
        check(Files.readAllLines(out.resolve("summary.csv"),UTF_8).size()==2,"stop retained completed output");
    }
    private static void surveyResume() throws Exception {
        Path in=folder("resumeIn"),out=folder("resumeOut");
        for(int i=0;i<2;i++)write(FieldSurveyTest.field(322,256).src,in.resolve("survey"+i+".tif"));
        edt(()->{
            Params p=AutoReviewTest.rules();p.review="all";
            d.bind(FieldSurveyTest.field(322,256).src,p);d.batch.start(in,out,false);return null;
        });
        ready("survey0.tif");
        edt(()->{
            d.a.survey=new FieldSurvey(d.a);d.a.survey.position=2;d.a.survey.mark(true);d.a.survey.checks.toggle(d.a.result,3);
            d.action("fileNext");return null;
        });
        ready("survey1.tif");
        edt(()->{check(d.a.survey==null,"coverage transferred between jobs");d.action("skip");return null;});
        ready("survey0.tif");
        edt(()->{
            FieldSurvey s=d.a.survey;
            check(s!=null&&s.reviewed()==1&&s.position==2&&s.status[2]==FieldSurvey.SEEN&&s.checks.contains(3),"resume coverage");
            d.action("skip");return null;
        });
        idle();check(log(out).contains("survey0.tif\tDEFERRED"),"survey was not deferred");
    }
    private static void fixed() throws Exception {
        Path in=folder("fixedIn"),out=folder("fixedOut");
        ImagePlus sample=Samples.make(false,12);
        write(sample,in.resolve("a.tif"));
        sample.getCalibration().pixelHeight=.5;
        write(sample,in.resolve("b.tif"));
        edt(()->{
            Params p=d.fresh(false);p.region="fixed";p.physical=true;
            d.view(new Analysis(Samples.make(false,17),p,Arrays.asList(new Roi(10,10,200,300))));
            d.batch.start(in,out,false);return null;
        });
        idle();
        String s=log(out);
        check(s.contains("a.tif\tAUTO")&&s.contains("b.tif\tFAILED")&&s.contains("标尺"),s);
        check(Files.readAllLines(out.resolve("summary.csv"),UTF_8).size()==2,"fixed rows");
    }
    public static void main(String[] args) {
        try {
            tmp=args.length>0?Files.createTempDirectory(Paths.get(args[0]),"batch-"):Files.createTempDirectory("batch-");
            new ImageJ(ImageJ.NO_SHOW);
            edt(()->{d=new Desk();d.setVisible(true);return null;});
            trial();wb();manualAndStop();fixed();surveyResume();
            edt(()->{d.shutdown();return null;});
            System.out.println("BatchTest: "+checks+" checks passed | "+tmp);
            System.exit(0);
        } catch(Throwable e) {e.printStackTrace();System.exit(1);}
    }
}
