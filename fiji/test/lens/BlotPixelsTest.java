package lens;
import ij.ImagePlus;
import ij.process.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.Collections;
import static lens.WholeBlot.*;
/** Display and export use the original channel. A display LUT has no bearing on the detector range. */
public final class BlotPixelsTest {
    static int n;
    static void ok(boolean v){n++;if(!v)throw new AssertionError("pixel check "+n);}
    static void run(int bits,boolean dark,Path folder)throws Exception{
        ImageProcessor ip=bits==8?new ByteProcessor(100,80):bits==16?new ShortProcessor(100,80):new FloatProcessor(100,80);
        int bound=bits==8?255:65535;
        double edge=dark?0:bound;
        double body=bits==32?(dark?-5.25:1.25):dark?21:180;
        ip.setValue(bits==32?-2.75:dark?229:10);ip.fill();
        ip.setRoi(10,28,30,10);ip.setValue(body);ip.fill();ip.resetRoi();
        ip.setf(25,33,(float)edge);ip.setf(26,33,(float)edge);ip.invertLut();
        ImagePlus im=new ImagePlus("orig",ip);
        WholeBlot.Analysis a=new WholeBlot.Analysis(im,new Settings(),dark);
        Row r=new Row();r.include=true;r.manual=true;r.bands.add(new Band(new Rectangle(10,28,30,10),true));a.rows.add(r);
        WholeBlotQuant.Item m=WholeBlotQuant.measure(a,0,0);
        ok(m.n==300&&m.raw==body*298+2*edge);
        ok(m.minimum==Math.min(edge,body)&&m.maximum==Math.max(edge,body));
        ok(m.lowCount==(body<edge?298:2)&&m.highCount==(body<edge?2:298));
        ok(m.clipped==(bits==32?0:2));
        String text=BlotPixels.summary(m,bits,dark);
        ok(bits==32?text.contains("浮点")&&!text.contains("%"):text.contains("0.67%"));
        BlotPixels p=new BlotPixels();p.setSize(650,160);p.present(a,m);
        BufferedImage b=new BufferedImage(650,160,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=b.createGraphics();p.paint(g);g.dispose();
        ok(p.ready()&&p.mean(0)==body&&p.mean(5)==(body*28+2*edge)/30);
        boolean tip=false;int red=0;
        for(int y=31;y<131;y++)for(int x=10;x<330;x++){
            if((b.getRGB(x,y)&0xffffff)!=0xe43d2b)continue;
            red++;
            if(!tip){
                String q=p.getToolTipText(new MouseEvent(p,MouseEvent.MOUSE_MOVED,100,0,x,y,0,false));
                tip=q!=null&&q.contains("灰度 "+(int)edge)&&q.contains(", 33)");
            }
        }
        ok(bits==32?red==0:red>0&&tip);
        p.clear();ok(!p.ready());
        ok(ip.getf(25,33)==edge&&ip.getf(26,33)==edge&&ip.getf(28,33)==body);
        Path out=WholeBlotStore.export(folder,a,"orig",1,1,Collections.emptyList());
        java.util.List<String> lines=Files.readAllLines(out.resolve("signal-limits.csv"));
        ok(lines.size()==2&&lines.get(0).contains("limitFraction"));
        String line=lines.get(1);
        ok(bits==32?line.contains("\"\",\"\",\"\",\"float_unknown\""):line.contains("\""+(int)edge+"\",\"2\",\""+(2./300)+"\",\"check_limit\""));
        ip.setf(25,33,(float)body);ip.setf(26,33,(float)body);m=WholeBlotQuant.measure(a,0,0);
        ok(m.maximum==m.minimum&&m.lowCount==m.n&&m.highCount==m.n&&m.clipped==0);
    }
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("wb-pixel-test");
        for(int b:new int[]{8,16,32})for(boolean d:new boolean[]{true,false})run(b,d,Files.createDirectory(base.resolve(b+"-"+d)));
        System.out.println("BlotPixelsTest OK "+n);
    }
}
