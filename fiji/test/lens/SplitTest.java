package lens;
import ij.ImagePlus;
import ij.io.Opener;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CancellationException;

/** Label identity, filtering and measurement invariants. No external data needed. */
public final class SplitTest {
    private static int checks;
    private static void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
        checks++;
    }
    private static Params settings(){
        Params p=new Params();
        p.threshold="fixed";p.low=80;p.high=255;p.minArea=40;
        p.splitTouching=true;p.watershed=true;
        return p;
    }
    private static ImagePlus pair(int bits){
        int w=112,h=84;
        ImageProcessor ip=bits==8?new ByteProcessor(w,h):bits==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double d=Math.min(Math.hypot(x-40,y-39),Math.hypot(x-66,y-39));
            int raw=d<=15?(int)(223-7*d):12;
            ip.setf(x,y,bits==8?raw:bits==16?raw*200:raw*.25f-40);
        }
        ImagePlus im=new ImagePlus("synthetic",ip);
        im.getCalibration().pixelWidth=.5;im.getCalibration().pixelHeight=.5;im.getCalibration().setUnit("um");
        return im;
    }
    private static Result analyze(ImagePlus source,Params p,Roi... rois){
        return Engine.analyze(source,p,Arrays.asList(rois));
    }
    private static void verify(ImagePlus im,Result result){
        check(result.instances!=null,"missing labels");
        int w=im.getWidth(),h=im.getHeight(),n=result.rows.size();
        check(result.instances.getWidth()==w && result.instances.getHeight()==h,"map geometry");
        ImageProcessor labels=result.instances.getProcessor(),mask=result.mask.getProcessor();
        int[] areas=new int[n+1];double[] sum=new double[n+1];
        for(int i=0;i<w*h;i++){
            int id=(int)labels.getf(i);
            if(id<0 || id>n || (id==0)!=(mask.get(i)==0))throw new AssertionError("bad label or mask");
            if(id>0){areas[id]++;sum[id]+=im.getProcessor().getf(i);}
        }
        int positive=0;
        for(int i=1;i<=n;i++){
            Map<String,String> row=result.rows.get(i-1);
            if(areas[i]==0 || Integer.parseInt(row.get("id"))!=i || Integer.parseInt(row.get("pixels"))!=areas[i] ||
               Math.abs(Double.parseDouble(row.get("rawSum"))-sum[i])>1e-6)throw new AssertionError("row mismatch "+i);
            positive+=areas[i];
            if(n<=10){
                Roi outline=result.outlines.get(i-1);
                check(outline.getName().equals("Particle-"+i),"contour name");
                Engine.RegionMask inside=new Engine.RegionMask(outline,outline.getBounds());
                for(int y=0;y<h;y++)for(int x=0;x<w;x++)
                    if(inside.contains(x,y)!=(labels.getf(x,y)==i))throw new AssertionError("contour differs from label");
            }
        }
        check(Integer.parseInt(result.summary.get("positivePixels"))==positive,"positive area mismatch");
    }
    private static void touching(){
        short[] reference=null;
        for(int bits:new int[]{8,16,32}){
            Params p=settings();
            if(bits==16){p.low*=200;p.high*=200;}
            if(bits==32){p.low=p.low*.25-40;p.high=p.high*.25-40;}
            ImagePlus input=pair(bits);
            ImageProcessor before=input.getProcessor().duplicate();
            p.watershed=false;
            Result unsplit=analyze(input,p);
            check(unsplit.rows.size()==1 && unsplit.instances==null,"disabled watershed affected count");
            p.watershed=true;p.splitTouching=false;
            check(analyze(input,p).instances==null,"legacy EDM changed");
            p.splitTouching=true;
            Result r=analyze(input,p);verify(input,r);
            check(r.rows.size()==2,"touching pair must split; got "+r.rows.size());
            check(r.summary.get("thresholdPixels").equals(r.summary.get("positivePixels")),"ridge pixels dropped");
            check(r.summary.get("positivePixels").equals(unsplit.summary.get("positivePixels")),"foreground changed");
            check(r.instances.getBitDepth()==16 && r.instances.getCalibration().pixelWidth==.5,"label depth or scale");
            short[] values=(short[])r.instances.getProcessor().getPixels();
            if(reference==null)reference=values;
            else check(Arrays.equals(reference,values),"linear brightness transform changed segmentation");
            for(int i=0;i<before.getPixelCount();i++)if(before.getf(i)!=input.getProcessor().getf(i))
                throw new AssertionError("source changed");
            p.physical=true;p.minArea=210;
            Result removed=analyze(input,p);
            verify(input,removed);
            check(removed.rows.isEmpty() && "2".equals(removed.summary.get("removedSmall")),"physical area filtering");
        }
    }
    private static void filters(){
        Params p=settings();p.excludeEdge=true;
        ImagePlus src=pair(8);ImageProcessor ip=src.getProcessor();
        for(int y=0;y<10;y++)for(int x=0;x<10;x++)ip.set(x,y,190);
        ip.set(16,16,200);
        Result r=analyze(src,p);
        verify(src,r);
        check(r.rows.size()==2 && "1".equals(r.summary.get("removedSmall")) &&
              "1".equals(r.summary.get("removedEdge")),"filter and reindex");
        Roi limited=new Roi(26,15,64,52);
        Result local=analyze(src,p,limited);verify(src,local);
        check(local.rows.size()==1 && "1".equals(local.summary.get("removedEdge")),"ROI edge exclusion");
        p.excludeEdge=false;p.minArea=1;
        ImagePlus constant=new ImagePlus("constant",new ByteProcessor(35,29));
        Result empty=analyze(constant,p);verify(constant,empty);
        check(empty.rows.isEmpty(),"empty input");
        p.low=0;
        Result full=analyze(constant,p);verify(constant,full);
        check(full.rows.size()==1 && !full.warnings.isEmpty(),"full input warning");
        Result flat=analyze(constant,p,new Roi(4,4,20,10));verify(constant,flat);
        check(flat.rows.size()==1,"flat rectangle has spurious splits");
        byte[] noise=new byte[128*128];new Random(5).nextBytes(noise);
        ImagePlus blank=new ImagePlus("noise",new ByteProcessor(128,128,noise));
        Params noisy=settings();noisy.low=132;
        Result guarded=analyze(blank,noisy);verify(blank,guarded);
        noisy.watershed=false;
        check(guarded.rows.size()==analyze(blank,noisy).rows.size() &&
              guarded.warnings.stream().anyMatch(s->s.contains("噪声")),"dense noise guard");
        Thread.currentThread().interrupt();
        try{analyze(src,settings());throw new AssertionError("cancel ignored");}
        catch(CancellationException expected){checks++;}
        finally{Thread.interrupted();}
    }
    private static void many(){
        Params p=settings();p.minArea=1;
        ByteProcessor ip=new ByteProcessor(512,512);
        for(int y=0;y<512;y+=2)for(int x=0;x<512;x+=2)ip.set(x,y,200);
        ImagePlus src=new ImagePlus("many",ip);
        Result many=analyze(src,p);verify(src,many);
        check(many.rows.size()==65536 && many.instances.getBitDepth()==32 &&
              many.instances.getProcessor().getf(510,510)==65536,"32-bit overflow");
    }
    private static void export(Path root)throws Exception{
        Files.createDirectories(root);
        Path dir=Files.createTempDirectory(root,"split-");
        ImagePlus image=pair(16);
        Params p=settings();p.low=16000;p.high=65535;p.expectedBits=16;
        Result r=analyze(image,p);
        Store.export(dir,"pair",image,p,java.util.Collections.emptyList(),r,java.util.Collections.emptyList());
        ImagePlus saved=new Opener().openImage(dir.resolve("Sample-pair/instances.tif").toString());
        check(saved!=null && saved.getBitDepth()==16,"instances TIFF missing or wrong type");
        check(Arrays.equals((short[])saved.getProcessor().getPixels(),(short[])r.instances.getProcessor().getPixels()),"instance TIFF changed labels");
        check(saved.getCalibration().pixelWidth==.5 && saved.getCalibration().pixelHeight==.5,"lost TIFF scale");
    }
    public static void main(String[] args)throws Exception{
        touching();filters();many();
        if(args.length>0)export(Paths.get(args[0]));
        System.out.println("SplitTest OK: "+checks+" checks");
    }
}
