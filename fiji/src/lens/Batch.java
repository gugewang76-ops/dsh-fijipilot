package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.io.Opener;
import ij.measure.Calibration;
import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.SwingWorker;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** One owned file at a time. State transitions happen on the Swing EDT.
 * No blocking wait for human input, and no mutations of the user's example or source files. */
final class Batch {
    private final Desk d;
    boolean active,busy;
    private boolean paused,stopping,loading,writing,skipLoad,trial;
    private final Deque<Job> queue=new ArrayDeque<>();
    private Job job;
    private Analysis example,review;
    private Params recipe;
    private Workflow program;
    private List<Roi> fixed;
    private Path output,log;
    private int total,success,failed,skipped;
    private String logError="";

    private static final class Job {
        final Path file;
        Analysis.Snapshot edit;
        FieldSurvey.Progress coverage;
        byte[] fingerprint;
        List<String> notes;
        int position;String hold;
        List<Map<String,String>> stages;
        Job(Path path) {file=path;}
        String name(){return file.getFileName().toString();}
    }

    Batch(Desk d){this.d=d;}

    void start(Path in,Path out,boolean trial) throws IOException {start(in,out,trial,null);}
    void start(Path in,Path out,boolean trial,Workflow program) throws IOException {
        if(active)throw new IllegalStateException("已有任务运行中");
        if(d.a==null)throw new IllegalArgumentException("先绑定一张代表图");
        if(!Files.isDirectory(in) || !Files.isDirectory(out,NOFOLLOW_LINKS) || Files.isSameFile(in,out))
            throw new IOException("请选择有效输入目录和独立的空输出目录");
        try(DirectoryStream<Path> files=Files.newDirectoryStream(out)){
            if(files.iterator().hasNext())throw new IOException("批次目录应为空，不覆盖已有分析");
        }
        List<Job> jobs;
        try(Stream<Path> files=Files.list(in)){
            jobs=files.filter(path->Files.isRegularFile(path,NOFOLLOW_LINKS))
                .filter(path->path.getFileName().toString().matches("(?i)^[^.].*\\.(tiff?|png|jpe?g|bmp|gif)$"))
                .sorted(Comparator.comparing(path->path.getFileName().toString().toLowerCase(Locale.ROOT)))
                .limit(trial?5L:Long.MAX_VALUE).map(Job::new).collect(Collectors.toList());
        }
        if(jobs.isEmpty())throw new IOException("输入目录下没有 TIFF、PNG、JPEG、BMP 或 GIF 图片");
        example=d.a;this.program=program;
        recipe=program==null?example.p.copy():program.base();recipe.validate();
        fixed=null;
        if(!example.wb() && "fixed".equals(recipe.region)) {
            if(example.regions.isEmpty())throw new IllegalArgumentException("请先指定本批复用的选区");
            fixed=Analysis.cloneAll(example.regions);
        }
        this.trial=trial;
        output=out.toAbsolutePath().normalize();
        log=output.resolve("batch-log.tsv");
        if(program==null)Store.saveTemplate(output.resolve("batch-plan.properties"),recipe);
        else program.save(output.resolve("batch-plan.fpflow"));
        Files.write(log,"\ufefftime\tfile\tstatus\tdetail\n".getBytes(UTF_8),CREATE_NEW);
        queue.clear();queue.addAll(jobs);total=jobs.size();
        success=failed=skipped=0;
        logError="";
        paused=stopping=skipLoad=false;
        active=true;
        record("START", (trial?"试跑":"批量")+" "+total+" 文件，C="+recipe.channel+" Z="+example.z+" T="+example.t+"  输入 "+in.toAbsolutePath());
        advance();
    }

    private static String safe(String s) {
        String clean=s.replace('\n',' ').replace('\t',' ').replace('\r',' ');
        String trimmed=clean.trim();
        return !trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0))>=0?"'"+clean:clean;
    }

    private void record(String status,String detail){
        String line=Instant.now()+"\t"+safe(job==null?"":job.name())+"\t"+status+"\t"+safe(detail)+"\n";
        try {Files.write(log,line.getBytes(UTF_8),APPEND,NOFOLLOW_LINKS);}
        catch(IOException e) {logError="日志未写入："+Desk.message(e);stopping=true;}
    }

    private void showProgress(String phase) {
        String name=job==null?"":job.name();
        int handled=success+failed+skipped;
        String info=(trial?"试跑":"批量")+" "+handled+"/"+total+"  已导出 "+success+"  跳过 "+skipped+"  失败 "+failed;
        d.progress.setText(info+"  "+name);d.progress.setToolTipText(info+"   "+name+"   "+output);
        d.say(phase);
    }

    private void reviewing(boolean enabled) {
        d.buttons.get("next").setEnabled(enabled);
        d.buttons.get("fileNext").setEnabled(enabled && job!=null && job.edit==null);
        busy=active && !enabled;
    }

    private void advance(){
        if(!active)return;
        job=null;review=null;skipLoad=false;
        reviewing(false);
        if(stopping || queue.isEmpty()){finish();return;}
        if(paused){showProgress("已暂停 · 点击「暂停 / 继续」恢复");return;}
        job=queue.removeFirst();loading=true;
        showProgress("正在读取 "+job.name());
        final Job item=job;
        new SwingWorker<Analysis,Void>() {
            protected Analysis doInBackground() throws Exception {return load(item);}
            protected void done() {
                loading=false;
                if(stopping){finish();return;}
                if(skipLoad){skipNow();return;}
                try{
                    Analysis a=get();
                    if(item.edit!=null || "all".equals(recipe.review) || a.needsReview || !a.result.warnings.isEmpty()) {
                        display(a);
                    } else {
                        a.requireReady();save(a,false);
                    }
                }catch(Exception e){failure(e);}
            }
        }.execute();
    }

    private static boolean same(double left,double right) {
        return Math.abs(left-right)<=1e-6*Math.max(Math.abs(left),Math.abs(right));
    }
    private static String unit(String u){return u.trim().replace('μ','u').replace('µ','u');}
    private static boolean sameGeometry(ImagePlus left,ImagePlus right) {
        Calibration a=left.getCalibration(),b=right.getCalibration();
        return left.getWidth()==right.getWidth() && left.getHeight()==right.getHeight()
            && same(a.pixelWidth,b.pixelWidth) && same(a.pixelHeight,b.pixelHeight)
            && unit(a.getXUnit()).equals(unit(b.getXUnit())) && unit(a.getYUnit()).equals(unit(b.getYUnit()));
    }

    private static byte[] content(Path path)throws IOException{
        java.security.MessageDigest digest;
        try{digest=java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException ex){throw new IOException(ex);}
        try(java.io.InputStream in=Files.newInputStream(path,NOFOLLOW_LINKS)){
            byte[] block=new byte[65536];int n;
            while((n=in.read(block))!=-1){Segments.interrupted();digest.update(block,0,n);}
        }
        return digest.digest();
    }
    private Analysis load(Job item) throws IOException {
        if(!Files.isRegularFile(item.file,NOFOLLOW_LINKS))throw new IOException("原文件已移出");
        Opener op=new Opener();
        op.setSilentMode(true);
        byte[] signature=content(item.file);
        if(item.edit!=null&&!Arrays.equals(item.fingerprint,signature))throw new IOException("原文件在稍后处理期间已变更，请重新绑定并复核");
        item.fingerprint=signature;
        String path=item.file.toAbsolutePath().toString();
        int kind=op.getFileType(path);
        if(kind!=Opener.TIFF && kind!=Opener.PNG && kind!=Opener.JPEG && kind!=Opener.BMP && kind!=Opener.GIF)
            throw new IOException("未知或损坏的图片格式");
        ImagePlus src=op.openImage(path);
        if(src==null)throw new IOException("Fiji 无法读取该图片");
        if(example.z>src.getNSlices() || example.t>src.getNFrames())
            throw new IOException("缺少指定 Z/T 层，请单独复核");
        if(fixed!=null && !sameGeometry(example.gray,src))
            throw new IOException("固定 ROI 不能跨尺寸或标尺复用，请单独复核");
        src.setPositionWithoutUpdate(1,example.z,example.t);
        Analysis a=program!=null&&item.edit==null?program.begin(src,false):new Analysis(src,recipe,fixed);
        if(item.edit!=null) {
            Desk.assign(a.p,item.edit.p);a.regions.clear();a.regions.addAll(Analysis.cloneAll(item.edit.regions));
            a.locked.addAll(item.edit.locked);a.rowMoved.addAll(item.edit.rowMoved);a.events.addAll(item.notes);
            if(item.edit.cells!=null)item.edit.cells.run(a);
            a.attach(item.edit.cells,a.cellOutput,item.edit.model,item.edit.experiment);
            CellCheck.resume(a,item.edit.objects);
            a.kept.addAll(item.edit.kept);a.instanceEdits.addAll(item.edit.edits);a.reviewInfo=item.edit.review;a.vision=item.edit.vision;a.visionScoped=item.edit.scoped;
            a.program=program;a.position=item.position;a.hold=item.hold;a.stages.addAll(item.stages);
            a.events.add("恢复稍后处理的图像");a.compute();
            if(program!=null&&a.position>0&&program.steps.get(a.position-1).isReview())
                Workflow.execute(a,program.steps.get(a.position-1));
            FieldSurvey.restore(a,item.coverage);
        }
        return a;
    }

    private void display(Analysis a){
        review=a;d.view(a);reviewing(true);
        boolean pending=program!=null&&a.position<program.steps.size();
        d.buttons.get("next").setText(pending?"确认并继续流程":"确认并下一张");
        showProgress(program==null?"复核 "+job.name()+" · 修正仅作用于本图":
            "步骤 "+a.position+"/"+program.steps.size()+" · "+(a.hold.isEmpty()?"核对后确认导出":a.hold));
    }
    void confirm(){
        assertReview();
        review.requireReady();
        if(program!=null&&review.position<program.steps.size()){
            reviewing(false);loading=true;showProgress("继续处理本图");
            Analysis before=review;
            new SwingWorker<Analysis,Void>(){
                protected Analysis doInBackground(){
                    Analysis copy=before.fork();program.advance(copy,false);return copy;
                }
                protected void done(){
                    loading=false;
                    if(stopping){finish();return;}
                    if(skipLoad){skipNow();return;}
                    try{display(get());}
                    catch(Exception e){
                        reviewing(true);String msg=Desk.message(e.getCause()==null?e:e.getCause());
                        record("RETRY",msg);d.report.setText(msg);showProgress("步骤失败，可修正后重试或跳过");
                    }
                }
            }.execute();
        }else{
            ReviewGate check=d.exportCheck(true);
            if(check==null)return;
            check.record(review);save(review,true);
        }
    }
    private void assertReview(){
        if(!active || busy || review==null || d.a!=review) throw new IllegalStateException("当前没有待确认的图片");
    }
    private void save(Analysis a,boolean manual){
        a.logMeasure();
        a.events.add(manual?"人工复核后导出":"按冻结方案自动导出");
        reviewing(false);writing=true;
        String name=job.name();
        showProgress("正在导出 "+name);
        new SwingWorker<Void,Void>() {
            protected Void doInBackground() throws Exception {
                Store.export(output,name,a.gray,a.p,a.regions,a.result,new ArrayList<>(a.events));
                return null;
            }
            protected void done(){
                writing=false;
                try {
                    get();success++;
                    record(manual?"REVIEWED":"AUTO",String.join(" | ",a.result.warnings));
                    advance();
                } catch(Exception e){failure(e);}
            }
        }.execute();
    }
    private void failure(Exception e){
        Throwable cause=e instanceof ExecutionException?e.getCause():e;
        record("FAILED",Desk.message(cause));failed++;advance();
    }
    void pause(){
        if(!active)return;
        paused=!paused;
        if(paused)showProgress("已请求暂停 · 当前图片处理后暂停");
        else if(job==null)advance();
        else showProgress("已继续");
    }
    void skip(){
        if(!active || job==null)return;
        if(writing){d.say("本图已提交导出，请等待下一张");return;}
        if(loading){skipLoad=true;showProgress("本图读取后跳过");return;}
        assertReview();skipNow();
    }
    private void skipNow(){skipped++;record("SKIP","人工跳过");advance();}
    void defer(){
        assertReview();
        if(job.edit!=null)throw new IllegalArgumentException("已回到待处理队列，请确认或跳过");
        if(queue.isEmpty()){d.say("只剩当前一张，请确认或跳过");return;}
        job.coverage=FieldSurvey.save(review);
        job.edit=new Analysis.Snapshot(review,false);
        job.notes=new ArrayList<>(review.events);
        job.position=review.position;job.hold=review.hold;job.stages=new ArrayList<>(review.stages);
        queue.addLast(job);
        record("DEFERRED","已移至队尾，保留已采纳修改");advance();
    }
    void stop(){
        if(!active)return;
        stopping=true;reviewing(false);
        if(writing||loading) showProgress("正在结束 · 保留已导出的结果");
        else finish();
    }
    private void finish(){
        if(!active)return;
        record(stopping?"STOPPED":"COMPLETE","导出 "+success+"，失败 "+failed+"，跳过 "+skipped+"，未处理 "+(total-success-failed-skipped));
        active=false;reviewing(false);d.buttons.get("next").setText("确认并下一张");program=null;
        String title=stopping?"已结束":"已完成";
        if(d.a!=example && d.isDisplayable())d.view(example);
        job=null;review=null;example=null;fixed=null;queue.clear();
        showProgress(title+" · "+output);
        String result=d.progress.getText()+"\n结果路径  "+output+"\n逐文件状态和失败原因见 batch-log.tsv";
        if(!logError.isEmpty())result+="\n"+logError;
        d.report.setText(result);d.report.setCaretPosition(0);
    }
}
