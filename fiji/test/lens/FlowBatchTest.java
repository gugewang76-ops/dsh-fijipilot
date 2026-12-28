package lens;

import ij.ImageJ;
import ij.ImagePlus;
import ij.io.FileSaver;
import ij.process.ShortProcessor;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;
import javax.swing.SwingUtilities;
import static java.nio.charset.StandardCharsets.UTF_8;

/** A two-file Swing trial with human checkpoints. Run under xvfb-run in an isolated home. */
public final class FlowBatchTest {
    private static Desk d;
    private static int checks;
    private static final String first="A.tif", second="B.tif";
    private static final Rectangle aTarget=new Rectangle(5,7,43,44),bTarget=new Rectangle(10,11,46,42);
    private static final Rectangle aBg=new Rectangle(61,58,9,6),bBg=new Rectangle(72,65,8,7);

    private static void check(boolean ok,String detail){
        checks++;
        if(!ok)throw new AssertionError(detail);
    }
    private static <T> T edt(Callable<T> fn)throws Exception{
        FutureTask<T> task=new FutureTask<>(fn);
        SwingUtilities.invokeLater(task);
        return task.get(12,TimeUnit.SECONDS);
    }
    private static void waitFor(Callable<Boolean> done)throws Exception{
        long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        while(System.nanoTime()<limit){
            if(edt(done))return;
            Thread.sleep(30);
        }
        throw new AssertionError("Timed out at "+edt(()->d.progress.getText()+" / "+d.phase.getText()+" / "+d.report.getText()));
    }
    private static void checkpoint(String file,int position,String hold)throws Exception{
        waitFor(()->d.batch.active&&!d.batch.busy&&file.equals(d.a.src.getTitle())&&d.a.position==position);
        edt(()->{
            check(d.buttons.get("next").isEnabled(),"missing confirmation");
            check(d.a.hold.contains(hold),"wrong pause "+d.a.hold);
            check(d.a.program!=null,"lost workflow");
            check(d.buttons.get("next").getText().contains(position<d.a.program.steps.size()?"继续流程":"下一张"),"wrong continuation");
            return null;
        });
    }
    private static void press(String id){
        check(d.buttons.get(id).isEnabled(),"disabled "+id);
        d.buttons.get(id).doClick(0);
    }
    private static void click(String id)throws Exception{edt(()->{press(id);return null;});}
    // Three separate objects (30, 9, 20 pixels). The two hand-drawn fields contain the first two.
    private static ImagePlus fixture(int background){
        ShortProcessor ip=new ShortProcessor(96,80);
        ip.setValue(background);ip.fill();
        ip.setValue(3500);
        for(Rectangle box:Arrays.asList(new Rectangle(18,16,6,5),new Rectangle(21,38,3,3),new Rectangle(79,21,5,4))){
            ip.setRoi(box);ip.fill();
        }
        ip.resetRoi();ip.resetMinAndMax();
        return new ImagePlus("fixture-"+background,ip);
    }
    private static void draw(Rectangle box,String action){
        d.work.setRoi(box.x,box.y,box.width,box.height);
        press(action);
    }
    private static void annotate(String name,Rectangle target,Rectangle bg)throws Exception{
        checkpoint(name,4,"复核");
        edt(()->{
            check(d.a.stages.size()==1&&"3".equals(d.a.stages.get(0).get("count")),"initial measurement");
            check(d.a.regions.isEmpty()&&d.a.locked.isEmpty()&&!d.a.p.background,"cross-file state leak");
            press("next");return null;
        });
        checkpoint(name,5,"手绘分析");
        edt(()->{
            press("next");
            check(!d.batch.busy&&d.a.position==5&&d.a.regions.isEmpty(),"accepted missing target");
            draw(target,"target");
            check(d.a.regions.size()==1&&target.equals(d.a.regions.get(0).getBounds()),"target capture");
            press("next");return null;
        });
        checkpoint(name,6,"手绘背景");
        edt(()->{
            press("next");
            check(!d.batch.busy&&d.a.position==6&&d.a.p.background&&d.a.regions.size()==1,"accepted missing background");
            draw(bg,"bg");
            check(d.a.regions.size()==2&&bg.equals(d.a.regions.get(1).getBounds()),"background capture");
            return null;
        });
    }
    private static void completeImage(String name,boolean pause)throws Exception{
        click("next");
        checkpoint(name,10,"复核");
        edt(()->{
            check(d.a.stages.size()==3,"lost or double-counted stages");
            check("1".equals(d.a.result.summary.get("count")),"filtered preview count");
            if(pause)d.action("pause");
            press("next");return null;
        });
    }
    private static String read(Path p)throws Exception{return new String(Files.readAllBytes(p),UTF_8);}
    // Store quotes every cell. These generated fixtures contain no embedded quotes.
    private static List<Map<String,String>> csv(Path p)throws Exception{
        List<String> lines=Files.readAllLines(p,UTF_8);
        List<Map<String,String>> result=new ArrayList<>();
        String[] fields=null;
        for(String line:lines){
            if(line.startsWith("\ufeff"))line=line.substring(1);
            check(line.startsWith("\"")&&line.endsWith("\""),"malformed CSV "+p);
            String[] cells=line.substring(1,line.length()-1).split("\",\"",-1);
            if(fields==null){fields=cells;continue;}
            check(fields.length==cells.length,"wrong column count "+p);
            Map<String,String> row=new HashMap<>();
            for(int i=0;i<fields.length;i++)row.put(fields[i],cells[i]);
            result.add(row);
        }
        return result;
    }
    private static void verifySample(Path out,Map<String,String> summary,String name,int bg,Rectangle box)throws Exception{
        check(name.equals(summary.get("source")),"unexpected export order "+summary.get("source"));
        check("1".equals(summary.get("count"))&&"30".equals(summary.get("positivePixels")),"wrong final values");
        Path sample=out.resolve(summary.get("sample"));
        for(String filename:new String[]{"events.txt","overlay.png","mask.tif","settings.properties","rois.zip","summary.csv","measurements.csv","workflow.csv"})
            check(Files.size(sample.resolve(filename))>0,"missing "+filename);
        List<Map<String,String>> rows=csv(sample.resolve("workflow.csv"));
        check(rows.size()==3,"wrong intermediate row count");
        String[] steps={"3","7","9"},counts={"3","2","1"},pixels={"59","39","30"};
        for(int i=0;i<3;i++){
            Map<String,String> row=rows.get(i);
            check(name.equals(row.get("source"))&&steps[i].equals(row.get("step")),"stage identity");
            check(counts[i].equals(row.get("count"))&&pixels[i].equals(row.get("positivePixels")),"stage contents "+row);
            int area=i==0?96*80:box.width*box.height;
            check(Double.parseDouble(row.get("roiPixels"))==area,"wrong target on "+name);
            if(i>0)check("roi".equals(row.get("backgroundMethod"))&&Double.parseDouble(row.get("backgroundMean"))==bg,"wrong background on "+name);
        }
        check(csv(sample.resolve("measurements.csv")).size()==1,"unexpected per-file object count");
        check(read(sample.resolve("events.txt")).contains("恢复稍后处理的图像")==name.equals(first),"incorrect restore event");
    }
    private static void trial(Path root)throws Exception{
        Path in=Files.createDirectory(root.resolve("inputs")),out=Files.createDirectory(root.resolve("results"));
        Map<String,byte[]> original=new HashMap<>();
        for(String name:Arrays.asList(first,second)){
            Path path=in.resolve(name);
            check(new FileSaver(fixture(name.equals(first)?100:200)).saveAsTiff(path.toString()),"save fixture");
            original.put(name,Files.readAllBytes(path));
        }
        Workflow flow=new Workflow("IF",1,16);
        for(String step:new String[]{"THRESH fixed 1000 65535","FILTER 1 false false false","MEASURE","CHECK","MANUAL","BG","MEASURE","FILTER 15 false false false","MEASURE","CHECK"})flow.add(step);
        Analysis example=edt(()->{
            d.bind(fixture(150),d.fresh(false));
            Analysis a=d.a;
            d.batch.start(in,out,true,flow);
            return a;
        });
        annotate(first,aTarget,aBg);
        click("fileNext");
        annotate(second,bTarget,bBg);
        check(!Files.exists(out.resolve("summary.csv")),"exported without confirmation");
        completeImage(second,true);
        waitFor(()->d.batch.active&&d.batch.busy&&d.phase.getText().contains("已暂停"));
        check(csv(out.resolve("summary.csv")).size()==1,"paused after wrong number of files");
        edt(()->{d.action("pause");return null;});
        checkpoint(first,6,"手绘背景");
        edt(()->{
            check(!d.buttons.get("fileNext").isEnabled(),"can defer twice");
            check(d.a.stages.size()==1&&"3".equals(d.a.stages.get(0).get("step")),"lost intermediate readout on restore");
            check(d.a.regions.size()==2&&d.a.locked.contains(0)&&d.a.locked.contains(1),"lost manual locks");
            check(aTarget.equals(d.a.regions.get(0).getBounds())&&aBg.equals(d.a.regions.get(1).getBounds()),"lost deferred edits");
            return null;
        });
        completeImage(first,false);
        waitFor(()->!d.batch.active);
        edt(()->{
            check(d.a==example&&d.a.program==null&&d.a.stages.isEmpty(),"example not restored");
            check(!d.batch.busy&&!d.buttons.get("next").isEnabled()&&!d.buttons.get("fileNext").isEnabled(),"controls not reset");
            return null;
        });
        check(Workflow.load(out.resolve("batch-plan.fpflow")).code().equals(flow.code()),"wrong frozen plan");
        String log=read(out.resolve("batch-log.tsv"));
        check(log.contains(first+"\tDEFERRED")&&log.contains(first+"\tREVIEWED")&&log.contains(second+"\tREVIEWED")&&log.contains("\tCOMPLETE\t"),log);
        check(!log.contains("\tFAILED\t")&&!log.contains("\tSKIP\t")&&!log.contains("\tRETRY\t"),log);
        List<Map<String,String>> summary=csv(out.resolve("summary.csv"));
        check(summary.size()==2&&csv(out.resolve("measurements.csv")).size()==2,"unexpected batch row counts");
        verifySample(out,summary.get(0),second,200,bTarget);
        verifySample(out,summary.get(1),first,100,aTarget);
        try(ZipFile book=new ZipFile(out.resolve("FijiPilot.xlsx").toFile())){
            check(book.getEntry("xl/worksheets/sheet1.xml")!=null&&book.getEntry("xl/worksheets/sheet2.xml")!=null,"missing workbook sheets");
        }
        for(String name:original.keySet())check(Arrays.equals(original.get(name),Files.readAllBytes(in.resolve(name))),"source modified");
    }
    public static void main(String[] args){
        try{
            Path root=args.length>0?Files.createTempDirectory(Paths.get(args[0]),"flow-batch-"):Files.createTempDirectory("flow-batch-");
            System.out.println("FlowBatchTest | "+root);
            new ImageJ(ImageJ.NO_SHOW);
            edt(()->{d=new Desk();d.setVisible(true);return null;});
            trial(root);
            edt(()->{d.shutdown();return null;});
            System.out.println("FlowBatchTest: "+checks+" checks passed");
            System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
