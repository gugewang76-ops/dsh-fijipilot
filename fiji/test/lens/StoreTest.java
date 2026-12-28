package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.gui.OvalRoi;
import ij.io.Opener;
import ij.io.RoiDecoder;
import ij.process.ByteProcessor;
import ij.process.ShortProcessor;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Runs entirely on synthetic fixtures. Optional single argument is a scratch directory. */
public final class StoreTest {
    private static void check(boolean ok,String detail) {
        if(!ok) throw new AssertionError(detail);
    }
    private interface Attempt { void run() throws IOException; }
    private static void fails(Attempt attempt) throws IOException {
        try {attempt.run();} catch(IOException expected) {return;}
        throw new AssertionError("expected IOException");
    }
    private static String text(Path f) throws IOException {return new String(Files.readAllBytes(f),UTF_8);}
    private static ImagePlus sample() {
        ShortProcessor ip=new ShortProcessor(128,96);
        ip.setValue(72);ip.fill();ip.setValue(1300);
        ip.fillRect(10,10,10,12);ip.setMinAndMax(0,1450);
        ImagePlus imp=new ImagePlus("IF 图",ip);
        imp.getCalibration().setUnit("um");
        imp.getCalibration().pixelWidth=0.3;
        imp.getCalibration().pixelHeight=0.4;
        return imp;
    }
    private static void testRules(Path dir) throws Exception {
        Path file=dir.resolve("模板 绿.properties");
        Params p=new Params();
        p.channelLabel="试样 绿色 ATP = 10,000 \\n";
        p.low=1570.5;p.threshold="fixed";p.expectedBits=16;p.physical=true;
        Store.saveTemplate(file,p);
        Params q=Store.loadTemplate(file);
        check(p.channelLabel.equals(q.channelLabel) && p.low==q.low && q.physical && q.expectedBits==16,"rules roundtrip");
        fails(()->Store.saveTemplate(file,p));
        String data=text(file);
        Path legacy=dir.resolve("legacy.properties");
        Files.write(legacy,data.replace("fijipilot.rules.v2","imagelens.rules.v1")
            .replace("structureChannel=0","").replace("autoBands=false","").getBytes(UTF_8));
        Params before=Store.loadTemplate(legacy);
        check(before.structureChannel==0&&!before.autoBands&&before.low==p.low&&before.physical,"v1 migration");
        Path wrong=dir.resolve("invalid.properties");
        for(String invalid:new String[]{data.replace("low=1570.5","low=NaN"),data+"runMacro=anything\n",
                    data.replace("physical=true","physical=yes"),data.replace("rows=2",""),"format=xyz\n"}) {
            Files.write(wrong,invalid.getBytes(UTF_8));
            fails(()->Store.loadTemplate(wrong));
        }
    }
    private static void testExcel(Path book) throws Exception {
        try(ZipFile xlsx=new ZipFile(book.toFile())) {
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
            for(Enumeration<? extends ZipEntry> e=xlsx.entries();e.hasMoreElements();) {
                ZipEntry part=e.nextElement();
                try(InputStream in=xlsx.getInputStream(part)) {
                    Document doc=f.newDocumentBuilder().parse(in);
                    String value=doc.getDocumentElement().getTextContent();
                    check(doc.getElementsByTagName("f").getLength()==0,"no spreadsheet formula");
                    if(part.getName().endsWith("sheet1.xml")) {
                        check(doc.getElementsByTagName("row").getLength()==4,"summary rows");
                        check(value.contains("设置,标题") && value.contains("A < 5 & B") && value.contains("T1"),"summary text");
                    }
                    if(part.getName().endsWith("sheet2.xml")) {
                        check(doc.getElementsByTagName("row").getLength()==4,"detail rows");
                        check(value.contains("ctcf") && value.contains("ratio"),"detail metrics");
                        boolean numeric=false;
                        NodeList values=doc.getElementsByTagName("v");
                        for(int i=0;i<values.getLength();i++) numeric|=values.item(i).getTextContent().equals("-3.25");
                        check(numeric,"numbers stay numeric");
                    }
                }
            }
        }
    }
    public static void main(String[] args) throws Exception {
        Path tmp=args.length>0?Files.createTempDirectory(Paths.get(args[0]),"store-"):Files.createTempDirectory("store-test-");
        testRules(tmp);
        ImagePlus image=sample();
        short[] original=((short[])image.getProcessor().getPixels()).clone();
        Params config=new Params();config.physical=true;config.channelLabel="设置,标题";
        Path root=tmp.resolve("示例");
        List<String> log=Arrays.asList("手动 ROI","阈值设置");
        List<Roi> rois=Arrays.asList(new OvalRoi(6,7,40,36),new Roi(60,65,8,10));
        rois.get(0).setName("原来的名字");
        Result result=new Result();
        result.mask=new ImagePlus("mask",new ByteProcessor(128,96));
        result.mask.getProcessor().set(10,10,255);
        result.summary.put("test","A < 5 & B");
        result.summary.put("count","1");result.outlines.add(new Roi(10,10,10,12));
        result.warnings.add("小于\"阈值\",复查");
        Map<String,String> item=new LinkedHashMap<>();item.put("id","1");item.put("ctcf","-3.25");result.rows.add(item);
        Store.export(root,"绿",image,config,rois,result,log);
        Path first=root.resolve("Sample-绿");
        check(text(first.resolve("events.txt")).contains("手动 ROI"),"events persisted");
        check(Store.loadTemplate(first.resolve("settings.properties")).physical,"stored rules");
        check("原来的名字".equals(rois.get(0).getName()),"source ROI changed");
        check(Arrays.equals(original,(short[])image.getProcessor().getPixels()),"source pixels changed");
        check(ImageIO.read(first.resolve("overlay.png").toFile()).getWidth()==128,"preview");
        ImagePlus mask=new Opener().openImage(first.resolve("mask.tif").toString());
        check(mask.getProcessor().get(10,10)==255 && Math.abs(mask.getCalibration().pixelHeight-0.4)<0.001,"calibrated mask");
        try(ZipFile zip=new ZipFile(first.resolve("rois.zip").toFile())) {
            check(zip.size()==3,"IF ROI count");
            ZipEntry entry=zip.getEntry("Analysis.roi");
            try(DataInputStream stream=new DataInputStream(zip.getInputStream(entry))) {
                byte[] bytes=new byte[(int)entry.getSize()];stream.readFully(bytes);
                Roi roundtrip=new RoiDecoder(bytes,entry.getName()).getRoi();
                check(roundtrip.getType()==Roi.OVAL && rois.get(0).getBounds().equals(roundtrip.getBounds()),"ROI geometry");
            }
        }
        Result empty=new Result();empty.summary.put("count","0");empty.mask=new ImagePlus("mask",new ByteProcessor(128,96));
        Store.export(root,"绿",image,config,Collections.<Roi>emptyList(),empty,log);
        check(Files.exists(root.resolve("Sample-绿-2/measurements.csv")),"same name retained");
        Params wb=new Params();wb.mode="WB";wb.lanes=2;wb.rows=1;
        List<Roi> bands=Arrays.asList(new Roi(7,8,18,16),new Roi(58,8,18,16));
        Result blot=new Result();blot.summary.put("reference","T1");
        for(int i=0;i<2;i++){
            Map<String,String> row=new LinkedHashMap<>();
            row.put("lane",String.valueOf(i+1));row.put("ratio",i==0?"0.812":"");
            blot.rows.add(row);
            blot.outlines.add(new Roi(7+51*i,35,18,16));
        }
        Store.export(root,"=HYPERLINK(\"x\")/../B",image,wb,bands,blot,log);
        String summary=text(root.resolve("summary.csv"));
        check(summary.contains("'=HYPERLINK") && summary.contains("小于\"\"阈值\"\",复查"),"CSV quoting");
        check(summary.split("\n").length==4 && text(root.resolve("measurements.csv")).split("\n").length==4,"batch append");
        testExcel(root.resolve("FijiPilot.xlsx"));
        try(DirectoryStream<Path> matches=Files.newDirectoryStream(root,"Sample-HYPERLINK*");
             ZipFile zip=new ZipFile(matches.iterator().next().resolve("rois.zip").toFile())) {
            check(zip.size()==4 && zip.getEntry("BG-T2.roi")!=null,"WB backgrounds");
        }
        Result bad=new Result();bad.mask=new ImagePlus("wrong size",new ByteProcessor(1,1));
        fails(()->Store.export(root,"bad",image,config,rois,bad,log));
        check(summary.equals(text(root.resolve("summary.csv"))) && !Files.exists(root.resolve("Sample-bad")),"failed export rollback");
        Path other=Files.createDirectory(tmp.resolve("unrelated"));
        Files.write(other.resolve("summary.csv"),"external".getBytes(UTF_8));
        fails(()->Store.export(other,"绿",image,config,rois,result,log));
        check("external".equals(text(other.resolve("summary.csv"))),"unrelated file untouched");
        System.out.println("PASS StoreTest "+root);
    }
}
