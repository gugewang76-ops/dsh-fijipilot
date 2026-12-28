package lens;

import ij.ImagePlus;
import ij.ImageStack;
import ij.gui.OvalRoi;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import ij.process.ColorProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import java.io.DataInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Random;

/** CPU regression for the packaged weights, geometry and held-out synthetic patterns. */
public final class BrightNetTest {
    private static int checks;
    private static void check(boolean condition,String why) {
        if(!condition)throw new AssertionError(why);
        checks++;
    }
    private static void reject(ImagePlus image) {
        try { BrightNet.predict(image); }
        catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("Should reject invalid input");
    }
    private static float[] readPackaged()throws Exception {
        InputStream resource=BrightNet.class.getResourceAsStream("/brightnet.bin");
        check(resource!=null,"brightnet.bin missing from plugin root");
        try(DataInputStream in=new DataInputStream(resource)) {
            check(in.readInt()==BrightNet.MAGIC&&in.readInt()==BrightNet.COUNT,"weights format");
            float[] w=new float[BrightNet.COUNT];
            for(int k=0;k<w.length;k++)w[k]=in.readFloat();
            check(in.readLong()==BrightNet.checksum(w)&&in.read()==-1,"checksum");
            return w;
        }
    }
    private static void blankAndInvalid() {
        for(ImageProcessor ip:new ImageProcessor[]{new ByteProcessor(27,11),new ShortProcessor(1,1),new FloatProcessor(18,32)}) {
            for(int k=0;k<ip.getPixelCount();k++)ip.setf(k,ip.getBitDepth()==32?-4f:123f);
            float[] values=BrightNet.predict(new ImagePlus("blank",ip));
            check(Arrays.equals(values,new float[ip.getPixelCount()]),"constant signal must return zeros");
        }
        reject(null);
        reject(new ImagePlus("rgb",new ColorProcessor(5,5)));
        ImageStack stack=new ImageStack(4,5);
        stack.addSlice(new ByteProcessor(4,5));stack.addSlice(new ByteProcessor(4,5));
        reject(new ImagePlus("stack",stack));
        FloatProcessor ip=new FloatProcessor(19,7);
        ip.setf(0,Float.NaN);reject(new ImagePlus("NaN",ip));
        ip.setf(0,Float.NEGATIVE_INFINITY);reject(new ImagePlus("INF",ip));
    }
    private static boolean target(int x,int y) {
        return (x-256)*(x-256)+(y-128)*(y-128)<169 ||
               (x-29)*(x-29)+(y-18)*(y-18)<64 ||
               x>62&&x<157&&Math.abs(y-52-16*Math.sin(x*.13))<5;
    }
    private static float[] pattern(ImageProcessor ip,boolean noisy) {
        Random rng=new Random(8163417);
        int w=ip.getWidth(),h=ip.getHeight();
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            int v=35+(noisy?(int)Math.round(2.5*rng.nextGaussian()):0);
            if(target(x,y))v+=x>62&&x<157?12:160;
            ip.setf(x,y,ip.getBitDepth()==8?v:ip.getBitDepth()==16?256*v:4*v-480);
        }
        ImagePlus image=new ImagePlus("unseen",ip);
        image.setRoi(new OvalRoi(7,4,22,13));
        Roi original=image.getRoi();
        ip.invertLut();ip.setThreshold(7,10,ImageProcessor.NO_LUT_UPDATE);
        float[] before=new float[w*h];
        for(int i=0;i<before.length;i++)before[i]=ip.getf(i);
        float[] scores=BrightNet.predict(image);
        check(scores.length==w*h,"native resolution");
        int tp=0,fp=0,fn=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            int i=y*w+x;
            if(ip.getf(i)!=before[i])throw new AssertionError("source changed");
            if(!(scores[i]>=0&&scores[i]<=1))throw new AssertionError("invalid score");
            if(target(x,y)){if(scores[i]>=.5)tp++;else fn++;}
            else if(scores[i]>=.5)fp++;
        }
        check(image.getRoi()==original&&ip.isInvertedLut()&&ip.getMinThreshold()==7&&ip.getMaxThreshold()==10,
            "display state changed");
        double iou=tp/(double)(tp+fp+fn);
        check(iou>.74,"bright spots and thin foreground IoU "+iou);
        check(scores[128*w+256]>.5&&scores[18*w+29]>.5&&scores[100*w+10]<.5,"row-major coordinates");
        return scores;
    }
    private static double worstDifference(float[] a,float[] b) {
        double worst=0;
        for(int i=0;i<a.length;i++)worst=Math.max(worst,Math.abs(a[i]-b[i]));
        return worst;
    }
    private static void tiling(float[] model) {
        int width=371,height=213;
        ByteProcessor ip=new ByteProcessor(width,height);
        float[] actual=pattern(ip,true);
        BrightNet.Tile entire=new BrightNet.Tile(width,height);
        entire.read(ip,new BrightNet.Scale(ip),0,0);entire.run(model);
        check(worstDifference(actual,entire.scores)<1e-6,"tile seams or changed padding");
        check(worstDifference(actual,pattern(new ShortProcessor(width,height),true))<1e-5,"raw 16-bit scale");
        check(worstDifference(actual,pattern(new FloatProcessor(width,height),true))<1e-5,"negative float intensities");
        check(Arrays.equals(actual,BrightNet.predict(new ImagePlus("repeat",ip))),"repeatability");
        pattern(new ByteProcessor(width,height),false);
    }
    private static void noise() {
        Random rng=new Random(7216441);
        FloatProcessor ip=new FloatProcessor(300,151);
        for(int i=0;i<ip.getPixelCount();i++)ip.setf(i,(float)(72+rng.nextGaussian()*3));
        int found=0;
        for(float v:BrightNet.predict(new ImagePlus("noise",ip)))if(v>=.5)found++;
        check(found<ip.getPixelCount()*.01,"too many noise pixels "+found);
    }
    public static void main(String[] args)throws Exception {
        float[] model=readPackaged();
        blankAndInvalid();tiling(model);noise();
        System.out.println("BrightNetTest passed "+checks+" checks");
    }
}
