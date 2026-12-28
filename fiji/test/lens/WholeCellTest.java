package lens;

import ij.ImagePlus;
import ij.ImageStack;
import ij.process.*;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CancellationException;

/** Runtime invariants and a synthetic smoke test. Real field evaluation lives in tools/wholecell. */
public final class WholeCellTest {
    private static int checks;
    private static void check(boolean ok,String name){checks++;if(!ok)throw new AssertionError(name);}
    private static void rejects(Runnable task){
        try{task.run();throw new AssertionError("invalid image accepted");}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void finite(float[] values,int n){
        check(values.length==n,"score shape");
        for(float x:values)if(!(x>=0&&x<=1))throw new AssertionError("score not in [0,1]");
    }
    public static void main(String[] args){
        check("FP-Cell-1".equals(WholeCell.VERSION),"model identifier");
        rejects(()->WholeCell.predict(null));
        rejects(()->WholeCell.predict(new ImagePlus("color",new ColorProcessor(6,10))));
        ImageStack stack=new ImageStack(8,9);
        stack.addSlice(new ByteProcessor(8,9));stack.addSlice(new ByteProcessor(8,9));
        rejects(()->WholeCell.predict(new ImagePlus("stack",stack)));
        for(float invalid:new float[]{Float.NaN,Float.NEGATIVE_INFINITY,Float.POSITIVE_INFINITY}){
            FloatProcessor fp=new FloatProcessor(3,7);fp.setf(5,invalid);
            rejects(()->WholeCell.predict(new ImagePlus("invalid",fp)));
        }
        for(int w:new int[]{1,3,8,13})for(int h:new int[]{1,2,11,21,97}){
            ByteProcessor ip=new ByteProcessor(w,h);
            ImagePlus im=new ImagePlus("test",ip);
            check(Arrays.equals(new float[w*h],WholeCell.predict(im)),"flat image");
            ip.set(w*h-1,10);finite(WholeCell.predict(im),w*h);
        }
        int w=339,h=293,n=w*h;
        ByteProcessor a=new ByteProcessor(w,h);
        ShortProcessor b=new ShortProcessor(w,h);
        FloatProcessor c=new FloatProcessor(w,h);
        Random random=new Random(1202);
        for(int i=0;i<n;i++){
            int dx=i%w-161,dy=i/w-123;
            int value=(dx*dx+dy*dy<60*60?111:11)+random.nextInt(8);
            a.set(i,value);b.set(i,value*235+200);c.setf(i,value*.25f-17);
        }
        ImagePlus im=new ImagePlus("first",a);
        byte[] source=(byte[])a.getPixelsCopy();
        float[] scores=WholeCell.predict(im);
        finite(scores,n);
        im.setRoi(32,13,24,10);im.setTitle("second");a.setMinAndMax(16,22);
        a.setThreshold(101,121,ImageProcessor.NO_LUT_UPDATE);
        check(Arrays.equals(scores,WholeCell.predict(im)),"display range, threshold or ROI affected prediction");
        check(Arrays.equals((byte[])a.getPixels(),source)&&im.getRoi().getBounds().x==32&&a.getMinThreshold()==101,"input changed");
        for(ImageProcessor image:new ImageProcessor[]{b,c}){
            float[] transformed=WholeCell.predict(new ImagePlus("scaled",image));
            finite(transformed,n);
            float max=0;
            for(int i=0;i<n;i++)max=Math.max(max,Math.abs(scores[i]-transformed[i]));
            check(max<1e-4f,"linear gain/offset changed score "+max);
        }
        double core=0,outside=0;
        for(int y=0;y<40;y++)for(int x=0;x<40;x++){
            core+=scores[(103+y)*w+141+x];outside+=scores[(200+y)*w+26+x];
        }
        check(core>outside,"bright core not distinguished");
        try{
            Thread.currentThread().interrupt();
            WholeCell.predict(im);throw new AssertionError("missing cancellation");
        }catch(CancellationException expected){checks++;}finally{Thread.interrupted();}
        System.out.println("WholeCellTest: "+checks+" checks passed");
    }
}
