package lens;

import ij.ImagePlus;
import ij.io.RoiDecoder;
import ij.process.ByteProcessor;
import ij.process.FloatProcessor;
import ij.process.ShortProcessor;
import java.awt.Rectangle;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipFile;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

public final class WholeBlotTest {
    private static int checks;
    private static void verify(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        checks++;
    }
    static ImagePlus synthetic(int seed,boolean dark){
        ShortProcessor ip=new ShortProcessor(704,344);
        Random r=new Random(seed);
        for(int y=0;y<344;y++)for(int x=0;x<704;x++){
            int lane=(x-32)/80;
            int v=(dark?48500:5100)+x/6+y/3+r.nextInt(9)-4;
            for(int row=0;row<2;row++){
                int center=97+row*139+(lane%3-1)*2;
                if(lane>=0&&lane<8&&Math.abs(x-(72+80*lane))<=24&&Math.abs(y-center)<=6)
                    v+=(dark?-1:1)*level(seed,lane,row);
            }
            ip.set(x,y,v);
        }
        return new ImagePlus("WB · known signal",ip);
    }
    static int level(int seed,int lane,int row){return 2800+(97*seed+lane*1761+row*2119)%9100;}
    private static void quantitative(){
        int n=0,frames=0,detected=0;double sum=0,worst=0;
        for(int seed=301;seed<=320;seed++)for(boolean dark:new boolean[]{false,true}){
            ImagePlus input=synthetic(seed,dark);
            short[] raw=((short[])input.getProcessor().getPixels()).clone();
            Settings config=new Settings();Analysis analysis=find(input,config);
            verify(analysis.dark==dark&&analysis.rows.size()==2,"matrix "+seed+" rows="+analysis.rows.size());
            for(int row=0;row<2;row++){
                Row r=analysis.rows.get(row);
                verify(r.bands.size()==8,"lane count "+r.bands.size());
                for(int lane=0;lane<8;lane++){
                    WholeBlotQuant.Item m=WholeBlotQuant.measure(analysis,row,lane);
                    double expected=level(seed,lane,row)*49.0*13;
                    double error=Math.abs(m.net-expected)/expected;
                    verify(Double.isFinite(error),"unavailable net");
                    n++;sum+=error;worst=Math.max(worst,error);
                    if(error<.01)detected++;
                }
            }
            verify(Arrays.equals(raw,(short[])input.getProcessor().getPixels()),"measurement changed pixels");
            frames++;
        }
        System.out.printf(Locale.ROOT,"Synthetic end-to-end %d planes / %d bands, absolute relative net error mean=%.6f%% max=%.6f%% below 1%%=%d%n",frames,n,100*sum/n,100*worst,detected);
        verify(worst<.01,"known intensity error");
    }
    static void checks(Path tmp)throws Exception{
        ByteProcessor ip=new ByteProcessor(64,48);
        Arrays.fill((byte[])ip.getPixels(),(byte)200);
        ImagePlus blank=new ImagePlus("constant",ip);
        Analysis a=find(blank,new Settings());
        verify(a.rows.isEmpty(),"blank rejected");
        a=new Analysis(blank,new Settings(),true);
        Rectangle bounds=new Rectangle(14,18,21,10);
        Row r=a.manual(bounds,1);a.rows.add(r);
        for(int y=18;y<28;y++)for(int x=14;x<35;x++)ip.set(x,y,140);
        for(int x=14;x<26;x++){ip.set(x,10,0);ip.set(x,32,255);}
        WholeBlotQuant.Item m=WholeBlotQuant.measure(a,0,0);
        verify(m.bg==200&&m.net==12600&&m.raw==29400&&m.strips.size()==2,"background impulse robustness");
        Band b=r.bands.get(0);
        b.background=new Rectangle(9,12,19,12);
        verify(Double.isNaN(WholeBlotQuant.measure(a,0,0).net),"reject manual overlap");
        b.background=new Rectangle(0,0,8,8);
        ip.set(17,20,0);
        verify(WholeBlotQuant.measure(a,0,0).notes().contains("极值"),"raw saturation");
        ip.set(17,20,140);
        b.background=null;
        r.bands.add(new Band(new Rectangle(28,24,16,9),true));
        verify(Double.isNaN(WholeBlotQuant.measure(a,0,0).net),"overlapping band");
        r.bands.remove(1);
        b.rect=new Rectangle(2,0,8,8);
        m=WholeBlotQuant.measure(a,0,0);
        verify(m.strips.size()==1&&m.notes().contains("单侧")&&m.notes().contains("触边"),"one-sided warning");
        b.rect=new Rectangle(18,0,12,48);
        verify(Double.isNaN(WholeBlotQuant.measure(a,0,0).net),"unavailable background");
        b.rect=bounds;
        List<Row> copy=a.snapshot();copy.get(0).bands.get(0).rect.x=3;
        verify(b.rect.x==14,"undo snapshots do not alias");
        r.include=true;
        Path dir=WholeBlotStore.export(tmp,a,"=source.tif",1,1,Collections.singletonList("unit test"));
        for(String name:new String[]{"settings.properties","bands.csv","rows.csv","overlay.png","rois.zip","events.txt"})
            verify(Files.size(dir.resolve(name))>0,"missing "+name);
        verify(!Files.exists(dir.resolve("INCOMPLETE")),"incomplete export");
        List<String> lines=Files.readAllLines(dir.resolve("bands.csv"),StandardCharsets.UTF_8);
        verify(lines.size()==2&&lines.get(1).contains("'=source.tif")&&lines.get(1).contains("12600.0"),"safe CSV and net");
        try(ZipFile zip=new ZipFile(dir.resolve("rois.zip").toFile())){
            verify(zip.size()==3&&zip.getEntry("R1-L1.roi")!=null,"ROI archive");
            byte[] bytes=new byte[(int)zip.getEntry("R1-L1.roi").getSize()];
            new java.io.DataInputStream(zip.getInputStream(zip.getEntry("R1-L1.roi"))).readFully(bytes);
            verify(new RoiDecoder(bytes,"band").getRoi().getBounds().equals(bounds),"ROI coordinates");
        }
        Settings s=new Settings();s.width=23;s.height=9;s.polarity=1;s.gap=7;s.minimum=23;s.channel=3;
        Path p=tmp.resolve("rule.properties");WholeBlotStore.save(s,p);
        Settings read=WholeBlotStore.load(p);
        verify(read.width==23&&read.height==9&&read.polarity==1&&read.minimum==23&&read.channel==3&&read.gap==7,"template round trip");
        FloatProcessor fp=new FloatProcessor(40,24);fp.setf(0,Float.NaN);
        try{find(new ImagePlus("nonfinite",fp),s);throw new AssertionError("nonfinite");}
        catch(IllegalArgumentException expected){checks++;}
    }
    public static void main(String[] args)throws Exception {
        quantitative();
        Path tmp=Files.createTempDirectory(Paths.get(args.length==0?System.getProperty("user.home"):args[0]),"wholewb-");
        checks(tmp);
        System.out.println("WholeBlotTest passed "+checks+" checks");
    }
}
