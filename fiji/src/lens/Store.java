package lens;

import ij.IJ;
import ij.ImagePlus;
import ij.gui.Roi;
import ij.io.FileSaver;
import ij.io.RoiEncoder;
import ij.measure.Calibration;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** FijiPilot local outputs. Inputs are never used as output paths. */
public final class Store {
    private Store() {}
    private static final String FORMAT="fijipilot.rules.v2";
    private static final String[] OUTPUTS={"summary.csv","measurements.csv","FijiPilot.xlsx"};
    private static final Pattern NUMBER=Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");

    private static SortedMap<String,String> settings(Params p) {
        p.validate();
        SortedMap<String,String> values=new TreeMap<>();
        try {
            for(Field f:Params.class.getFields())
                if(!Modifier.isStatic(f.getModifiers())) values.put(f.getName(),String.valueOf(f.get(p)));
        } catch(IllegalAccessException ex) { throw new IllegalStateException(ex); }
        return values;
    }

    public static void saveTemplate(Path file,Params p) throws IOException {
        Properties values=new Properties();
        values.putAll(settings(p));
        // Unpaired rules retain the 0.8 schema for old assistants.
        if(p.pair.isEmpty())values.remove("pair");
        values.setProperty("format",FORMAT);
        StringWriter text=new StringWriter();
        values.store(text,"FijiPilot 规则 v2 · UTF-8\n只保存可复用的测量规则。当前图片的选区及手动修正单独保存在样本文件夹。\nthreshold = otsu / triangle / li / fixed / review    region = full / auto / manual / fixed (batch only)    review = errors / all");
        Files.write(file,text.toString().getBytes(UTF_8),CREATE_NEW,WRITE);
    }

    public static Params loadTemplate(Path file) throws IOException {
        if(!Files.isRegularFile(file) || Files.size(file)>65536)
            throw new IOException("无效模板，文件不是常规模板或超过 64 KiB");
        Properties data=new Properties();
        Params p=new Params();
        try (BufferedReader br=Files.newBufferedReader(file,UTF_8)) {
            data.load(br);
            String format=(String)data.remove("format");
            if("imagelens.rules.v1".equals(format)){ data.setProperty("autoBands","false");data.setProperty("structureChannel","0"); }
            else if(!FORMAT.equals(format)) throw new IOException("不支持的 FijiPilot 模板版本");
            if(!data.containsKey("pair"))data.setProperty("pair","");
            if(!data.containsKey("dense"))data.setProperty("dense","false");
            if(!data.containsKey("splitTouching"))data.setProperty("splitTouching","false");
            for(Field f:Params.class.getFields()) {
                if(Modifier.isStatic(f.getModifiers())) continue;
                String s=(String)data.remove(f.getName());
                if(s==null) throw new IOException("模板缺少字段 "+f.getName());
                Class<?> type=f.getType();
                if(type==int.class) f.setInt(p,Integer.parseInt(s));
                else if(type==double.class) f.setDouble(p,Double.parseDouble(s));
                else if(type==boolean.class) {
                    if(!"true".equals(s) && !"false".equals(s)) throw new IOException("无效的开关值 "+f.getName());
                    f.setBoolean(p,Boolean.parseBoolean(s));
                } else if(type==String.class) f.set(p,s);
                else throw new IOException("不支持的参数类型 "+type);
            }
            if(!data.isEmpty()) throw new IOException("模板包含未识别的参数 "+data.keySet());
            p.validate();
            return p;
        } catch(IllegalArgumentException|IllegalAccessException e) {
            throw new IOException("模板参数无效，请核对通道、尺寸及阈值",e);
        }
    }

    private static String simple(String s) {
        String safe=s.replaceAll("[^\\p{L}\\p{N}._-]+","_").replaceAll("^[._-]+|[._-]+$","");
        if(safe.isEmpty()) safe="sample";
        return safe.substring(0,safe.offsetByCodePoints(0,Math.min(54,safe.codePointCount(0,safe.length()))));
    }

    /** A fresh subfolder per accepted sample, with only known outputs replaced in an existing batch. */
    public static synchronized void export(Path root,String name,ImagePlus gray,Params p,List<Roi> rois,
            Result result,List<String> events) throws IOException {
        p.validate();
        if(result==null||!result.pairRule.equals(p.pair))throw new IOException("双通道规则与预览不一致，请重新计算");
        Files.createDirectories(root);
        Path marker=root.resolve(".imagelens-batch");
        boolean existing=Files.exists(marker,NOFOLLOW_LINKS);
        if(existing && (!Files.isRegularFile(marker,NOFOLLOW_LINKS) || Files.size(marker)>128 ||
                !"FijiPilot batch v1".equals(new String(Files.readAllBytes(marker),UTF_8))))
            throw new IOException("输出目录标识不匹配，建议另选空文件夹");
        for(String output:OUTPUTS) {
            Path path=root.resolve(output);
            if(existing ? !Files.isRegularFile(path,NOFOLLOW_LINKS) : Files.exists(path,NOFOLLOW_LINKS))
                throw new IOException("不能安全地更新 "+output+"，请另选空目录");
        }
        if(!existing) Files.write(marker,"FijiPilot batch v1".getBytes(UTF_8),CREATE_NEW);
        boolean committed=false;
        try(FileChannel channel=FileChannel.open(marker,WRITE,NOFOLLOW_LINKS);
            FileLock lock=channel.tryLock()) {
            if(lock==null) throw new IOException("其他任务正在写入此批次");
            String base="Sample-"+simple(name);
            String id=base;
            for(int n=2;Files.exists(root.resolve(id),NOFOLLOW_LINKS);n++) id=base+"-"+n;
            Path scratch=Files.createTempDirectory(root,".imagelens-");
            Path sample=scratch.resolve(id);
            try {
                Files.createDirectory(sample);
                boolean specialized=CellAudit.active(result)||result.summary.containsKey("instanceModel")||result.summary.containsKey("reviewModel");
                saveTemplate(sample.resolve(specialized?"measurement-only.properties":"settings.properties"),p);
                if(specialized)Files.write(sample.resolve("复用说明.txt"),Collections.singletonList("此处参数仅供查阅。实例算法与分合模型请从工作流另存 .fpflow，手工分合保留在本图 instances.tif。"),UTF_8,CREATE_NEW);
                List<String> log=new ArrayList<>();
                log.add("FijiPilot "+Preview.VERSION+"   ImageJ "+IJ.getVersion()+"   "+Instant.now());
                log.add("样本 "+name+"    "+p.mode+"    "+gray.getBitDepth()+" bit");
                log.add("预览图仅供复核，数据来自分析引擎的原始测量。IF 轮廓数量 "+result.outlines.size()+"，WB 轮廓为背景框。");
                for(String warning:result.warnings) log.add("QC  "+warning);
                log.addAll(events);
                Files.write(sample.resolve("events.txt"),log,UTF_8,CREATE_NEW);
                if(result.mask!=null) {
                    if(result.mask.getWidth()!=gray.getWidth() || result.mask.getHeight()!=gray.getHeight())
                        throw new IOException("掩膜和分析图片尺寸不一致");
                    ImagePlus mask=new ImagePlus("mask",result.mask.getProcessor());
                    mask.setCalibration(gray.getCalibration().copy());
                    if(!new FileSaver(mask).saveAsTiff(sample.resolve("mask.tif").toString()))
                        throw new IOException("掩膜保存失败");
                }
                if(result.pairMask!=null){
                    if(result.pairMask.getWidth()!=gray.getWidth()||result.pairMask.getHeight()!=gray.getHeight()||
                        !new FileSaver(result.pairMask).saveAsTiff(sample.resolve("pair-classes.tif").toString()))
                        throw new IOException("双通道类别图写入失败");
                }
                if(result.instances!=null){
                    if(result.instances.getWidth()!=gray.getWidth()||result.instances.getHeight()!=gray.getHeight())
                        throw new IOException("编号图和分析图片尺寸不一致");
                    ImagePlus labels=new ImagePlus("instances",result.instances.getProcessor());
                    labels.setCalibration(gray.getCalibration().copy());
                    if(!new FileSaver(labels).saveAsTiff(sample.resolve("instances.tif").toString()))
                        throw new IOException("实例编号图保存失败");
                }
                if(!result.survey.isEmpty())
                    Files.write(sample.resolve("field-review.csv"),result.survey,UTF_8,CREATE_NEW);
                if(!result.suspects.isEmpty()||!result.visionChecks.isEmpty()){
                    try(BufferedWriter file=Files.newBufferedWriter(sample.resolve("review.tsv"),UTF_8,CREATE_NEW)){
                        file.write("type\tindex\tx\ty\twidth\theight\treason\tcounted\tinstanceId\n");
                        for(String kind:new String[]{"vision","count"}){
                            List<Roi> marks=kind.equals("vision")?result.visionChecks:result.suspects;
                            for(int i=0;i<marks.size();i++){
                                Roi zone=marks.get(i);
                                Rectangle b=zone.getBounds();
                                CellCheck check=ReviewPins.cell(marks,i);
                                String disposition=check==null?"\t":check.id==0?"no\t":
                                    "yes\t"+(int)result.instances.getProcessor().getf(check.x,check.y);
                                file.write(kind+"\t"+(i+1)+"\t"+b.x+"\t"+b.y+"\t"+b.width+"\t"+b.height+"\t"+
                                    safe(zone.getName())+"\t"+disposition+"\n");
                            }
                        }
                    }
                }
                if(!result.boundaryReview.isEmpty()){
                    List<String> reviews=new ArrayList<>();
                    reviews.add("decision\taction\tx\ty\tsource\treason");reviews.addAll(result.boundaryReview);
                    Files.write(sample.resolve("boundaries.tsv"),reviews,UTF_8,CREATE_NEW);
                }
                render(sample,gray,p,rois,result);

                Map<String,String> meta=new LinkedHashMap<>();
                meta.put("sample",id);
                meta.put("source",name);
                meta.put("mode",p.mode);
                ObjectChecks.Selection selected=result.instances==null?null:new ObjectChecks.Selection(gray,result);
                if(selected!=null&&selected.labels!=null){
                    makeCsv(sample.resolve("checked-objects.csv"),meta,selected.chosen);
                    if(!new FileSaver(selected.labels).saveAsTiff(sample.resolve("checked-instances.tif").toString()))
                        throw new IOException("核定对象编号图保存失败");
                    Files.write(sample.resolve("核定子集.txt"),Arrays.asList(
                        "checked-objects.csv 和 checked-instances.tif 只含逐块查漏中逐个点选并核定的对象。同一编号与全量明细相同，可能不连续。",
                        "核定表示使用者查看并认可该轮廓。查看整块、采纳改画、分合、个人学习和确认导出均不自动核定。",
                        "主表 measurements.csv 仍包含所有对象，checkedByUser 为 yes 表示另列入子集。未核定不等于阴性或错误。",
                        "核定对象是人工选择的子集。请勿据此估计全图总量、阳性率或识别准确率。"),UTF_8,CREATE_NEW);
                }
                if(CellAudit.active(result)){
                    CellAudit.Output audit=CellAudit.verify(gray,result);
                    makeCsv(sample.resolve("cell-review.csv"),meta,audit.groups);
                    makeCsv(sample.resolve("image-edge.csv"),meta,audit.locations);
                    if(!result.rows.isEmpty())makeCsv(sample.resolve("edge-objects.csv"),meta,audit.borders.objects(result));
                    List<FieldEdges.Entry> pins=audit.borders.pending(result);
                    if(!pins.isEmpty())makeCsv(sample.resolve("edge-candidates.csv"),meta,new AbstractList<Map<String,String>>(){
                        public int size(){return pins.size();}
                        public Map<String,String> get(int i){return pins.get(i).row();}
                    });
                    if(!new FileSaver(audit.map).saveAsTiff(sample.resolve("cell-review.tif").toString()))
                        throw new IOException("复核状态图写入失败");
                    Files.write(sample.resolve("复核分组.txt"),Arrays.asList(
                        "cell-review.tif 是复核来源分类图。0 为实例外，1 至 10 见 cell-review.csv 的 reviewCode。9 为对照轮廓，10 为粗框试画，只在本图采用时列出。",
                        "instances.tif 的像素值对应测量明细中的 id。分组表按最终编号统计，rawSum 为原始测量通道总和，pixelMean 按像素加权。",
                        "image-edge.csv 按最终测量轮廓分全图、触边、图内三行。任一像素落在原图最外一行或一列即触边，含外扩和人工改画。角落不重复计数。触边不一定截断，图内也可能不完整。",
                        "有实例时另存 edge-objects.csv，按 id 标明接触的图边。所有分组均保留在主表内。pixelMean 为像素加权均值，组内无像素时留空。",
                        "有单对象待复核时另存 edge-candidates.csv。queueIndex 从 1 开始，坐标从 0 开始，includedId 为空表示未计入。未计入按建议轮廓标边，可能与已有对象重合，禁止相加。",
                        "DAPI 组织核的 priorityMiss 和 priorityCounted 分别表示未计入和已计入中建议先查的对象，按图像证据标出，仅作导航。其余仍可能误分。列表不含一般疑点或分合建议。",
                        "自动计入中也有依据较强的对象。人工分合仅代表调整了边界。两者均不表示逐个确认目标身份。",
                        "漏检提示、主动排除、跳过意见不另增实例。操作次数和最终对象数可能不同。确认导出不会改变分组。",
                        "此表仅用于检查操作来源。按复核状态挑选的细胞可能有选择偏差，不能据此估计总体阳性率。"),UTF_8,CREATE_NEW);
                }
                Map<String,String> summary=new LinkedHashMap<>(meta);
                summary.putAll(CellAudit.report(result.summary));
                if(selected!=null){
                    summary.put("checkedObjects",""+selected.chosen.size());
                    summary.put("uncheckedObjects",""+(selected.rows.size()-selected.chosen.size()));
                }
                summary.put("qcWarnings",String.join(" | ",result.warnings));
                Calibration cal=gray.getCalibration();
                summary.put("imageWidth",String.valueOf(gray.getWidth()));
                summary.put("imageHeight",String.valueOf(gray.getHeight()));
                summary.put("bitDepth",String.valueOf(gray.getBitDepth()));
                summary.put("pixelWidth",String.valueOf(cal.pixelWidth));
                summary.put("pixelHeight",String.valueOf(cal.pixelHeight));
                summary.put("unit",cal.getUnit());
                for(Map.Entry<String,String> e:settings(p).entrySet()) summary.put("setting."+e.getKey(),e.getValue());
                makeCsv(sample.resolve(OUTPUTS[0]),Collections.<String,String>emptyMap(),Collections.singletonList(summary));
                if(!result.stages.isEmpty())makeCsv(sample.resolve("workflow.csv"),meta,result.stages);
                makeCsv(sample.resolve(OUTPUTS[1]),meta,selected==null?result.rows:selected.rows);
                try(Book book=new Book(scratch.resolve(OUTPUTS[2]))) {
                    for(int i=0;i<2;i++) {
                        String key=OUTPUTS[i];
                        combine(book,i==0?"样本汇总":"测量明细",existing?root.resolve(key):null,sample.resolve(key),scratch.resolve(key));
                    }
                    book.finish();
                }
                publish(root,scratch,sample,existing);
                committed=true;
            } finally {
                // Remove only this invocation's temporary data. Never touch an older sample.
                if(Files.isDirectory(sample,NOFOLLOW_LINKS)) {
                    try(DirectoryStream<Path> entries=Files.newDirectoryStream(sample)) {
                        for(Path entry:entries) Files.deleteIfExists(entry);
                    }
                    Files.deleteIfExists(sample);
                }
                for(String output:OUTPUTS) Files.deleteIfExists(scratch.resolve(output));
                try { Files.deleteIfExists(scratch); } catch(DirectoryNotEmptyException keepRollback) { /* preserve backups */ }
            }
        } finally {
            if(!existing && !committed) Files.deleteIfExists(marker);
        }
    }

    private static void publish(Path root,Path scratch,Path sample,boolean existing) throws IOException {
        int saved=0,placed=0;
        try {
            if(existing) for(String output:OUTPUTS) {
                Files.move(root.resolve(output),scratch.resolve("old-"+output));
                saved++;
            }
            for(String output:OUTPUTS) {
                Files.move(scratch.resolve(output),root.resolve(output));
                placed++;
            }
            Files.move(sample,root.resolve(sample.getFileName()));
        } catch(IOException problem) {
            for(int i=0;i<placed;i++)
                try { Files.deleteIfExists(root.resolve(OUTPUTS[i])); } catch(IOException e) {problem.addSuppressed(e);}
            for(int i=0;i<saved;i++)
                try { Files.move(scratch.resolve("old-"+OUTPUTS[i]),root.resolve(OUTPUTS[i])); }
                catch(IOException e) {problem.addSuppressed(e);}
            throw problem;
        }
        if(existing) for(String output:OUTPUTS)
            try { Files.deleteIfExists(scratch.resolve("old-"+output)); } catch(IOException ignored) { /* retain on disk */ }
    }

    private static void render(Path dir,ImagePlus gray,Params p,List<Roi> rois,Result result) throws IOException {
        BufferedImage preview=new BufferedImage(gray.getWidth(),gray.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=preview.createGraphics();
        try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(dir.resolve("rois.zip")))) {
            g.drawImage(gray.getProcessor().getBufferedImage(),0,0,null);
            g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,Math.min(22,Math.max(10,gray.getWidth()/85))));
            // PolygonRoi may call ImagePlus.draw() even when rendering into a buffered preview.
            // A detached non-displayed target keeps the user's canvas and current zoom out of it.
            ImagePlus detached=new ImagePlus();
            boolean wb="WB".equals(p.mode);
            int count=wb?p.lanes*p.rows:2;
            List<Roi> all=new ArrayList<>();
            for(int i=0;i<Math.min(rois.size(),count);i++) all.add(rois.get(i));
            if(!wb && (all.isEmpty() || all.get(0)==null)) {
                if(all.isEmpty()) all.add(null);
                all.set(0,new Roi(0,0,gray.getWidth(),gray.getHeight()));
            }
            int original=all.size();
            all.addAll(result.outlines);
            for(int i=0;i<all.size();i++) {
                if(all.get(i)==null) continue;
                Roi copy=(Roi)all.get(i).clone();
                copy.setImage(detached);
                int idx=i<original?i:i-original;
                String label;
                if(wb) label=(i>=original?"BG-":"")+(idx<p.lanes?"T":"R")+(idx%p.lanes+1);
                else if(i>=original) label="Particle-"+(idx+1);
                else label=i==0?"Analysis":"Background";
                copy.setName(label);
                Color color=(wb?i>=original:i==1 && i<original)?new Color(255,180,49):
                        i>=original?new Color(33,242,165):new Color(75,177,255);
                copy.setFillColor(null);
                copy.setStrokeColor(color);
                copy.drawOverlay(g);
                copy.setImage(null);
                if(wb && i<original) {
                    Rectangle b=copy.getBounds();
                    int baseline=b.y<g.getFont().getSize()+2?b.y+g.getFont().getSize():b.y-2;
                    g.setColor(Color.BLACK);g.drawString(label,b.x+1,baseline+1);
                    g.setColor(color);g.drawString(label,b.x,baseline);
                }
                zip.putNextEntry(new ZipEntry(label+".roi"));
                new RoiEncoder(zip).write(copy);
                zip.closeEntry();
            }
        } finally { g.dispose(); }
        if(!ImageIO.write(preview,"png",dir.resolve("overlay.png").toFile()))
            throw new IOException("无法保存 PNG 预览");
    }

    // Always quote text fields; neutralize spreadsheet formulas while retaining real numeric values.
    private static String safe(String s) {
        if(s==null) return "";
        String v=s.replace('\n',' ').replace('\r',' ').replace('\t',' ').replace('\0',' ');
        String trim=v.trim();
        if(!trim.isEmpty() && "=+@-".indexOf(trim.charAt(0))>=0 && !NUMBER.matcher(trim).matches()) v="'"+v;
        return v;
    }
    private static void csvLine(Writer out,List<String> values) throws IOException {
        int i=0;
        for(String value:values) {
            if(i++>0) out.write(',');
            out.write('"');
            out.write(safe(value).replace("\"","\"\""));
            out.write('"');
        }
        out.write("\r\n");
    }
    private static void makeCsv(Path path,Map<String,String> common,List<Map<String,String>> rows) throws IOException {
        Set<String> keys=new LinkedHashSet<>(common.keySet());
        for(Map<String,String> row:rows) keys.addAll(row.keySet());
        try(BufferedWriter out=Files.newBufferedWriter(path,UTF_8)) {
            out.write('\ufeff');
            csvLine(out,new ArrayList<>(keys));
            for(Map<String,String> row:rows) {
                List<String> cells=new ArrayList<>(keys.size());
                for(String key:keys) cells.add(common.containsKey(key)?common.get(key):row.get(key));
                csvLine(out,cells);
            }
        }
    }
    static List<String> readLine(BufferedReader in) throws IOException {
        String line=in.readLine();
        if(line==null) return null;
        if(line.startsWith("\ufeff")) line=line.substring(1);
        List<String> cells=new ArrayList<>();
        int i=0;
        while(i<line.length()) {
            if(line.charAt(i++)!='"') throw new IOException("汇总文件已被外部修改，请另选输出目录");
            StringBuilder value=new StringBuilder();
            for(;;) {
                int next=line.indexOf('"',i);
                if(next<0) throw new IOException("汇总文件内容不完整");
                value.append(line,i,next);i=next+1;
                if(i==line.length()) break;
                char c=line.charAt(i++);
                if(c==',') break;
                if(c!='"') throw new IOException("汇总文件格式不匹配");
                value.append('"');
            }
            cells.add(value.toString());
        }
        return cells;
    }
    private static List<String> header(BufferedReader reader) throws IOException {
        List<String> h=readLine(reader);
        if(h==null || h.size()<3 || !"sample".equals(h.get(0)) || !"source".equals(h.get(1)) ||
                !"mode".equals(h.get(2)) || h.size()!=new HashSet<>(h).size())
            throw new IOException("汇总文件表头不匹配，请勿修改输出目录中的 CSV");
        return h;
    }
    private static void combine(Book book,String type,Path old,Path add,Path target) throws IOException {
        try(BufferedReader past=old==null?null:Files.newBufferedReader(old,UTF_8);
            BufferedReader now=Files.newBufferedReader(add,UTF_8);
            BufferedWriter out=Files.newBufferedWriter(target,UTF_8)) {
            List<String> h=past==null?Collections.<String>emptyList():header(past), j=header(now);
            List<String> columns=new ArrayList<>(h);
            for(String key:j) if(!columns.contains(key)) columns.add(key);
            out.write('\ufeff');csvLine(out,columns);
            book.start(type,columns);
            if(past!=null) merge(past,h,columns,out,book);
            merge(now,j,columns,out,book);
            book.endSheet();
        }
    }
    private static void merge(BufferedReader in,List<String> fields,List<String> columns,Writer out,Book book) throws IOException {
        int[] map=new int[columns.size()];
        for(int i=0;i<map.length;i++) map[i]=fields.indexOf(columns.get(i));
        List<String> values;
        while((values=readLine(in))!=null) {
            if(values.size()!=fields.size()) throw new IOException("汇总文件列数异常");
            List<String> row=new ArrayList<>(map.length);
            for(int pos:map) row.add(pos<0?"":values.get(pos));
            csvLine(out,row);book.row(row);
        }
    }

    /** Forward-only OOXML output. Wide result sets split at Excel's worksheet row limit. */
    private static final class Book implements Closeable {
        private static final String MAIN="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
        private static final String REL="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
        private static final String ROOT="http://schemas.openxmlformats.org/package/2006/relationships";
        private static final String PART="application/vnd.openxmlformats-officedocument.spreadsheetml.";
        private final ZipOutputStream zip;
        private final Writer out;
        private final List<String> titles=new ArrayList<>();
        private String base;
        private List<String> columns;
        private int page,number;

        Book(Path path) throws IOException {
            zip=new ZipOutputStream(Files.newOutputStream(path));
            zip.setLevel(1);
            out=new BufferedWriter(new OutputStreamWriter(zip,UTF_8),65536);
        }
        private static String xml(String value) {
            StringBuilder b=new StringBuilder();
            for(int i=0;i<value.length();i++) {
                char c=value.charAt(i);
                if(c=='&') b.append("&amp;");
                else if(c=='<') b.append("&lt;");
                else if(c=='>') b.append("&gt;");
                else if(c>=32 && c<0xfffe) b.append(c);
                else b.append(' ');
            }
            return b.toString();
        }
        private void entry(String file,String data) throws IOException {
            zip.putNextEntry(new ZipEntry(file)); out.write(data); endEntry();
        }
        private void endEntry() throws IOException {
            out.flush(); zip.closeEntry();
        }
        void start(String title,List<String> header) throws IOException {
            base=title; columns=header; page=0; nextSheet();
        }
        private void nextSheet() throws IOException {
            titles.add(++page==1?base:base+" "+page);
            number=0;
            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet"+titles.size()+".xml"));
            out.write("<worksheet xmlns=\""+MAIN+"\"><sheetViews><sheetView workbookViewId=\"0\"><pane xSplit=\"1\" ySplit=\"1\" topLeftCell=\"B2\" activePane=\"bottomRight\" state=\"frozen\"/></sheetView></sheetViews><cols>");
            int i=0;
            for(String label:columns) {
                int width=i<2?28:Math.max(14,Math.min(35,label.length()+5));
                i++;
                out.write("<col min=\""+i+"\" max=\""+i+"\" width=\""+width+"\" customWidth=\"1\"/>");
            }
            out.write("</cols><sheetData>");
            row(columns);
        }
        void row(List<String> values) throws IOException {
            if(number==1048576) {endSheet();nextSheet();}
            boolean head=++number==1;
            out.write(head?"<row r=\"1\" ht=\"27\" customHeight=\"1\">":"<row r=\""+number+"\">");
            int i=0;
            for(String value:values) {
                boolean numeric= !head && i>2 && !columns.get(i).equals("setting.channelLabel") &&
                        !value.isEmpty() && value.length()<80 && NUMBER.matcher(value).matches() &&
                        Double.isFinite(Double.parseDouble(value));
                if(value.length()>32767) throw new IOException("Excel 单元格超出长度上限");
                if(numeric) {out.write("<c><v>");out.write(value);out.write("</v></c>");}
                else if(value.isEmpty()) out.write("<c/>");
                else {
                    out.write(head?"<c s=\"1\" t=\"inlineStr\"><is><t xml:space=\"preserve\">":"<c t=\"inlineStr\"><is><t xml:space=\"preserve\">");
                    out.write(xml(value));out.write("</t></is></c>");
                }
                i++;
            }
            out.write("</row>");
        }
        void endSheet() throws IOException {
            String last="";
            for(int i=columns.size();i>0;i=(i-1)/26) last=(char)('A'+(i-1)%26)+last;
            out.write("</sheetData><autoFilter ref=\"A1:"+last+number+"\"/></worksheet>");
            endEntry();
        }
        void finish() throws IOException {
            StringBuilder wb=new StringBuilder("<workbook xmlns=\""+MAIN+"\" xmlns:r=\""+REL+"\"><sheets>");
            StringBuilder links=new StringBuilder("<Relationships xmlns=\""+ROOT+"\"><Relationship Id=\"style\" Type=\""+REL+"/styles\" Target=\"styles.xml\"/>");
            StringBuilder types=new StringBuilder("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\""+PART+"sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\""+PART+"styles+xml\"/>");
            for(int i=1;i<=titles.size();i++) {
                wb.append("<sheet name=\""+titles.get(i-1)+"\" sheetId=\""+i+"\" r:id=\"r"+i+"\"/>");
                links.append("<Relationship Id=\"r"+i+"\" Type=\""+REL+"/worksheet\" Target=\"worksheets/sheet"+i+".xml\"/>");
                types.append("<Override PartName=\"/xl/worksheets/sheet"+i+".xml\" ContentType=\""+PART+"worksheet+xml\"/>");
            }
            entry("[Content_Types].xml",types.append("</Types>").toString());
            entry("_rels/.rels","<Relationships xmlns=\""+ROOT+"\"><Relationship Id=\"r1\" Type=\""+REL+"/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            entry("xl/workbook.xml",wb.append("</sheets></workbook>").toString());
            entry("xl/_rels/workbook.xml.rels",links.append("</Relationships>").toString());
            entry("xl/styles.xml","<styleSheet xmlns=\""+MAIN+"\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><color rgb=\"FFFFFFFF\"/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"+
                    "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF156862\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>"+
                    "<borders count=\"1\"><border/></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"+
                    "<cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/><xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/></cellXfs>"+
                    "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>");
        }
        @Override public void close() throws IOException {zip.close();}
    }
}
