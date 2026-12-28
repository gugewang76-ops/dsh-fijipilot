package lens;

import ij.ImagePlus;
import ij.ImageStack;
import ij.gui.Line;
import ij.gui.OvalRoi;
import ij.gui.Roi;
import ij.gui.ShapeRoi;
import ij.process.ByteProcessor;
import ij.process.ColorProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import java.util.Arrays;
import java.util.Random;

public final class GuidedTest {
    private static int checks;
    private static void check(boolean value,String description) {
        if(!value)throw new AssertionError(description);
        checks++;
    }
    private static void reject(Runnable action,String why) {
        try { action.run(); }
        catch(IllegalArgumentException expected) {
            check(expected.getMessage().contains(why),"unexpected reason: "+expected.getMessage());
            return;
        }
        throw new AssertionError("should reject: "+why);
    }
    private static int[] runs(int... lengthAndValue) {
        int n=0;
        for(int i=0;i<lengthAndValue.length;i+=2)n+=lengthAndValue[i];
        int[] values=new int[n];n=0;
        for(int i=0;i<lengthAndValue.length;i+=2) {
            Arrays.fill(values,n,n+lengthAndValue[i],lengthAndValue[i+1]);n+=lengthAndValue[i];
        }
        return values;
    }
    private static Guided.Fit fit(int[] p,int[] n) {
        ByteProcessor bp=new ByteProcessor(p.length+n.length,1);
        for(int i=0;i<p.length;i++)bp.set(i,p[i]);
        for(int i=0;i<n.length;i++)bp.set(p.length+i,n[i]);
        return Guided.fit(new ImagePlus("two samples",bp),new Roi(0,0,p.length,1),new Roi(p.length,0,n.length,1));
    }
    private static void optimum() {
        // Ordinary unweighted accuracy would choose a cutoff above 120.
        Guided.Fit f=fit(runs(14,110,2,210),runs(144,10,16,120));
        check(f.low==60&&f.high==255,"class weights and midpoint");
        check(f.summary.contains("16、阴性 160")&&f.summary.contains("95.0%")&&f.summary.contains("另图复核"),"training summary");
        check(fit(runs(2,30,2,70,16,100),runs(16,10,2,30,2,70)).low==50,"prefer larger worse-class rate");
        check(fit(runs(4,50,16,250),runs(16,10,4,50)).low==150,"prefer wider gap");
        check(fit(runs(16,73),runs(16,72)).low==73,"adjacent integer levels");
        check(fit(runs(12,180,8,20),runs(18,20,2,180)).low==100,"exact minimum scores");
        Random random=new Random(312);
        for(int trial=0;trial<80;trial++) {
            int[] p=new int[30+random.nextInt(90)],n=new int[30+random.nextInt(200)];
            for(int i=0;i<p.length;i++)p[i]=i%5==0?random.nextInt(256):151+random.nextInt(105);
            for(int i=0;i<n.length;i++)n[i]=i%5==0?random.nextInt(256):random.nextInt(145);
            Guided.Fit real=fit(p,n);
            long best=-1,actual=-1;
            for(int threshold=0;threshold<=255;threshold++) {
                int tp=0,tn=0;
                for(int v:p)if(v>=threshold)tp++;
                for(int v:n)if(v<threshold)tn++;
                long score=(long)tp*n.length+(long)tn*p.length;
                best=Math.max(best,score);
                if(real.low==threshold)actual=score;
            }
            check(best==actual,"exact exhaustive optimum "+trial);
        }
    }
    private static void geometryAndDepth() {
        Roi inner=new Roi(3,3,6,6);
        ShapeRoi ring=new ShapeRoi(new Roi(0,0,12,12));
        ring.not(new ShapeRoi(inner));
        ShortProcessor sp=new ShortProcessor(12,12);
        for(int i=0;i<144;i++)sp.set(i,inner.contains(i%12,i/12)?50999:41000);
        ImagePlus gray=new ImagePlus("ring",sp);
        gray.setRoi(new OvalRoi(2,1,6,6));
        Roi saved=gray.getRoi();
        sp.invertLut();sp.setMinAndMax(750,2800);sp.setThreshold(950,1234,ImageProcessor.NO_LUT_UPDATE);
        short[] orig=((short[])sp.getPixels()).clone();
        Guided.Fit f=Guided.fit(gray,inner,ring);
        check(f.low==46000&&f.high==65535&&f.summary.contains("36、阴性 108"),"disjoint ring and raw 16-bit");
        check(Arrays.equals(orig,(short[])sp.getPixels())&&saved==gray.getRoi()&&sp.getMinThreshold()==950&&sp.getMaxThreshold()==1234&&sp.isInvertedLut(),"source unchanged");
        check(!ring.contains(4,4)&&inner.contains(4,4),"input ROI unchanged");
        ShortProcessor large=new ShortProcessor(400,400);
        for(int i=0;i<80000;i++)large.set(i,65535);
        f=Guided.fit(new ImagePlus("large",large),new Roi(0,0,400,200),new Roi(0,200,400,200));
        check(f.low==32768&&f.summary.contains("100.0%"),"score numerator larger than int range");
        FloatProcessor fp=new FloatProcessor(9,4);
        ImagePlus real=new ImagePlus("float",fp);
        Roi p=new Roi(0,0,4,4),n=new Roi(4,0,4,4);
        for(int i=0;i<36;i++)fp.setf(i,i%9<4?-1.5f:-2.5f);
        f=Guided.fit(real,p,n);
        check(f.low==-2.0&&f.high==-1.5,"negative float native range");
        float hi=Math.nextUp(1f);
        for(int i=0;i<36;i++)fp.setf(i,i%9<4?hi:1f);
        fp.setf(8,1e30f);
        f=Guided.fit(real,p,n);
        check(f.low>1f&&f.low<=hi&&f.high==fp.getf(8),"adjacent float levels and extreme outlier");
        fp.setf(1,Float.NaN);
        reject(()->Guided.fit(real,p,n),"非有限");
        fp.setf(1,hi);fp.setf(5,Float.POSITIVE_INFINITY);
        reject(()->Guided.fit(real,p,n),"非有限");
    }
    private static void invalid() {
        Roi p=new Roi(0,0,4,4),n=new Roi(4,0,4,4);
        ImagePlus im=new ImagePlus("invalid",new ByteProcessor(8,8));
        reject(()->Guided.fit(null,p,n),"灰度");
        reject(()->Guided.fit(new ImagePlus("rgb",new ColorProcessor(8,8)),p,n),"灰度");
        ImageStack stack=new ImageStack(8,8);
        stack.addSlice(new ByteProcessor(8,8));stack.addSlice(new ByteProcessor(8,8));
        reject(()->Guided.fit(new ImagePlus("stack",stack),p,n),"灰度");
        reject(()->Guided.fit(im,null,n),"阳性");
        reject(()->Guided.fit(im,p,new Line(0,0,2,2)),"阴性");
        reject(()->Guided.fit(im,p,new Roi(5,0,4,4)),"完整");
        reject(()->Guided.fit(im,new Roi(-1,0,4,4),n),"完整");
        reject(()->Guided.fit(im,p,new Roi(3,3,4,4)),"重叠");
        reject(()->Guided.fit(im,new Roi(0,0,3,5),n),"16");
        reject(()->Guided.fit(im,p,new Roi(4,0,3,5)),"16");
        reject(()->Guided.fit(im,p,n),"区分");
        reject(()->fit(runs(20,1),runs(20,255)),"暗");
        reject(()->fit(runs(14,180,6,20),runs(14,20,6,180)),"区分");
        reject(()->fit(runs(11,180,9,20),runs(20,20)),"区分");
    }
    public static void main(String[] args) {
        optimum();geometryAndDepth();invalid();
        System.out.println("GuidedTest passed "+checks+" checks");
    }
}
