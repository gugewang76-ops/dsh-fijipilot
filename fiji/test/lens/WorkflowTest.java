package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.io.Opener;
import ij.io.RoiDecoder;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import org.w3c.dom.*;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Replays validated templates on fresh synthetic images, checks exported measurements against masks + ROI geometry. */
public final class WorkflowTest {
    private static void check(boolean ok,String detail) {
        if(!ok) throw new AssertionError(detail);
    }
    private static double metric(Map<String,String> row,String key) {
        return Double.parseDouble(row.get(key));
    }
    private static void close(double a,double b,String name) {
        check(Math.abs(a-b)<1e-8*Math.max(1,Math.abs(b)),name+" actual="+a+" expected="+b);
    }
    private static Roi restore(ZipFile zip,String label) throws Exception {
        ZipEntry entry=zip.getEntry(label+".roi");
        check(entry!=null,"missing "+label);
        try(DataInputStream in=new DataInputStream(zip.getInputStream(entry))) {
            byte[] content=new byte[(int)entry.getSize()];
            in.readFully(content);
            return new RoiDecoder(content,entry.getName()).getRoi();
        }
    }
    private static double sum(ImageProcessor ip,Rectangle box){
        double v=0;
        for(int y=box.y;y<box.y+box.height;y++)for(int x=box.x;x<box.x+box.width;x++)v+=ip.getf(x,y);
        return v;
    }
    private static void checkWB(ImageProcessor ip,Analysis a,Path folder) throws Exception {
        check(a.result.rows.size()==6 && a.p.rows==2,"WB layout");
        try(ZipFile zip=new ZipFile(folder.resolve("rois.zip").toFile())) {
            check(zip.size()==24,"WB ROI archive");
            for(int lane=1;lane<=6;lane++) {
                Map<String,String> row=a.result.rows.get(lane-1);
                double[] net=new double[2];
                for(int i=0;i<2;i++) {
                    String label=(i==0?"T":"R")+lane;
                    Rectangle band=restore(zip,label).getBounds(),bg=restore(zip,"BG-"+label).getBounds();
                    check(!band.intersects(bg) && band.width==a.p.boxW && band.height==a.p.boxH,"WB equal boxes");
                    net[i]=sum(ip,bg)-sum(ip,band);
                    close(metric(row,i==0?"targetNet":"referenceNet"),net[i],label+" integrated");
                }
                close(metric(row,"ratio"),net[0]/net[1],"WB ratio");
            }
        }
        check(!Files.exists(folder.resolve("mask.tif")),"unexpected WB mask");
    }
    private static void checkIF(ImageProcessor ip,Analysis a,Path folder) throws Exception {
        Map<String,String> m=a.result.summary;
        check(a.result.rows.size()==metric(m,"count") && !a.result.rows.isEmpty(),"IF objects");
        ImageProcessor mask=new Opener().openImage(folder.resolve("mask.tif").toString()).getProcessor();
        int foreground=0;
        double sum=0;
        try(ZipFile zip=new ZipFile(folder.resolve("rois.zip").toFile())) {
            Roi analysis=restore(zip,"Analysis");
            check(analysis.getBounds().equals(a.regions.get(0).getBounds()),"IF target position");
            check(restore(zip,"Background").getBounds().equals(a.regions.get(1).getBounds()),"IF background position");
            for(int y=0;y<ip.getHeight();y++)for(int x=0;x<ip.getWidth();x++) {
                if(mask.get(x,y)==0) continue;
                double pixel=ip.getf(x,y);
                check(mask.get(x,y)==255 && analysis.contains(x,y) && pixel>=a.p.low && pixel<=a.p.high,"IF mask");
                foreground++;
                sum+=pixel;
            }
            check(zip.size()==a.result.rows.size()+2,"IF ROI archive");
        }
        double area=0;
        for(Map<String,String> row:a.result.rows) area+=metric(row,"area");
        close(foreground,metric(m,"positivePixels"),"IF pixel count");
        close(sum/foreground,metric(m,"positiveMean"),"IF mean");
        close(area,metric(m,"positiveArea"),"IF area");
        close(area,foreground*.0625,"IF calibration");
        close(100.0*foreground/metric(m,"roiPixels"),metric(m,"positivePercent"),"IF denominator");
    }
    private static List<String> parseCsv(String line) {
        if(line.startsWith("\ufeff")) line=line.substring(1);
        List<String> cells=new ArrayList<>();
        StringBuilder cell=new StringBuilder();
        boolean quoted=false;
        for(int pos=0;pos<line.length();pos++){
            char c=line.charAt(pos);
            if(c=='"') {
                if(quoted && pos+1<line.length() && line.charAt(pos+1)=='"') {cell.append('"');pos++;}
                else quoted=!quoted;
            } else if(!quoted && c==',') {cells.add(cell.toString());cell.setLength(0);}
            else cell.append(c);
        }
        check(!quoted,"CSV unclosed quote");
        cells.add(cell.toString());return cells;
    }
    private static void compare(Path root,String csv,int sheet,int expected) throws Exception {
        List<String> lines=Files.readAllLines(root.resolve(csv),UTF_8);
        check(lines.size()==expected+1,"count in "+csv);
        try(ZipFile zip=new ZipFile(root.resolve("FijiPilot.xlsx").toFile());
            InputStream in=zip.getInputStream(zip.getEntry("xl/worksheets/sheet"+sheet+".xml"))) {
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
            NodeList rows=f.newDocumentBuilder().parse(in).getElementsByTagName("row");
            check(rows.getLength()==lines.size(),"row count in "+csv);
            for(int i=0;i<lines.size();i++){
                List<String> parsed=parseCsv(lines.get(i));
                NodeList cells=((Element)rows.item(i)).getElementsByTagName("c");
                check(parsed.size()==cells.getLength(),"column count in "+csv);
                for(int j=0;j<cells.getLength();j++)
                    check(parsed.get(j).equals(cells.item(j).getTextContent()),"CSV/XLSX mismatch "+csv+" "+i+","+j);
            }
        }
    }

    private static int process(Path tmp,Path dest,boolean wb) throws Exception {
        Params rule=new Params();rule.mode=wb?"WB":"IF";rule.physical=!wb;
        rule.channelLabel=wb?"目标,内参":"绿色";
        if(!wb){rule.region="manual";rule.threshold="fixed";rule.low=9000;rule.high=65535;rule.background=true;}
        Path template=tmp.resolve(rule.mode+".properties");
        int rows=0;
        for(int seed=0;seed<3;seed++) {
            ImagePlus src=Samples.make(wb,17+seed);
            ImageProcessor ip=src.getProcessor();
            short[] raw=((short[])ip.getPixels()).clone();
            Rectangle original=new Rectangle(10,10,124,36);
            src.setRoi(new Roi(original));
            ip.setThreshold(2,15,ImageProcessor.NO_LUT_UPDATE);
            Params p=seed==0?rule:Store.loadTemplate(template);
            Analysis a=new Analysis(src,p,null);
            check(a.gray!=src && a.gray.getProcessor().getPixels()!=ip.getPixels(),"preview must be detached");
            if(wb) {
                int idx=2;
                Roi modified=(Roi)a.regions.get(idx).clone();
                Rectangle b=modified.getBounds();
                modified.setLocation(b.x+1,b.y);
                a.saveUndo();
                a.capture(idx,modified);
                a.detect();a.compute();
                check(a.locked.contains(idx) && a.regions.get(idx).getBounds().equals(modified.getBounds()),"manual edit locked");
                a.undo();
                check(a.regions.get(idx).getBounds().equals(b) && !a.locked.contains(idx),"undo lock");
            } else {
                boolean blocked=false;
                try{a.requireReady();}catch(IllegalArgumentException required){blocked=true;}
                check(blocked && a.needsReview,"manual IF checkpoint");
                check(a.p.low==9000 && a.p.expectedBits==16 && a.p.physical,"IF reuse");
                a.capture(0,new Roi(10+seed*15,20,440,330));
                a.capture(1,new Roi(0,0,5,5));
                a.compute();
            }
            a.requireReady();
            a.gray.setOverlay(a.overlay());
            a.logMeasure();
            if(seed==0) Store.saveTemplate(template,a.p);
            Store.export(dest,src.getTitle(),a.gray,a.p,a.regions,a.result,a.events);
            rows+=a.result.rows.size();
            Path sub=dest.resolve("Sample-"+src.getTitle());
            BufferedImage preview=ImageIO.read(sub.resolve("overlay.png").toFile());
            check(preview.getWidth()==ip.getWidth() && preview.getHeight()==ip.getHeight(),"preview dimensions");
            int colored=0;
            for(int y=0;y<preview.getHeight();y++) for(int x=0;x<preview.getWidth();x++) {
                int rgb=preview.getRGB(x,y);
                if((rgb&255)!=((rgb>>16)&255)) colored++;
            }
            check(colored>=25,"preview missing overlay");
            check(Arrays.equals(raw,(short[])src.getProcessor().getPixels()) && src.getRoi().getBounds().equals(original) &&
                    src.getOverlay()==null && src.getProcessor().getMinThreshold()==2 && src.getProcessor().getMaxThreshold()==15,"source image changed");
            check(Files.readAllLines(sub.resolve("measurements.csv"),UTF_8).size()==a.result.rows.size()+1,"per-file CSV count");
            if(wb) checkWB(ip,a,sub);else checkIF(ip,a,sub);
        }
        boolean rejected=false;
        try{ new Analysis(new ImagePlus("8-bit",new ByteProcessor(540,400)),Store.loadTemplate(template),null); }
        catch(IllegalArgumentException expected){rejected=true;}
        check(rejected,"template expectedBits mismatch");
        return rows;
    }
    public static void main(String[] args) throws Exception {
        Path tmp=args.length>0?Files.createTempDirectory(Paths.get(args[0]),"workflow-"):Files.createTempDirectory("workflow-");
        Path dest=tmp.resolve("batch");
        int wb=process(tmp,dest,true), ifRows=process(tmp,dest,false);
        compare(dest,"summary.csv",1,6);
        compare(dest,"measurements.csv",2,wb+ifRows);
        System.out.println("PASS WorkflowTest WB rows="+wb+" IF particles="+ifRows+" | "+dest);
    }
}
