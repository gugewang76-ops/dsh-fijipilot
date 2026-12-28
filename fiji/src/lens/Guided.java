package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.ImageProcessor;

import java.awt.Rectangle;
import java.util.Arrays;
import java.util.Locale;

/** Fit a single inclusive lower bound to hand-labelled bright and negative pixels. */
public final class Guided {
    private Guided() {}

    public static final class Fit {
        public final double low, high;
        public final String summary;

        private Fit(double low, double high, int positives, int negatives, double score) {
            this.low=low;
            this.high=high;
            summary=String.format(Locale.ROOT,
                "阳性 %d、阴性 %d 像素 · 示教内平衡准确率 %.1f%%，不代表新图表现，请另图复核",
                positives,negatives,100*score);
        }
    }

    // These are preview safeguards, not an estimate of out-of-sample reliability.
    private static final int MIN_PIXELS=16;
    private static final double MIN_SCORE=.75, MIN_PER_CLASS=.60;

    private static void require(boolean valid, String reason) {
        if(!valid)throw new IllegalArgumentException(reason);
    }

    private static Rectangle bounds(ImageProcessor ip,Roi r,String label) {
        require(r!=null&&r.isArea(),"请在工作图手绘"+label+"面积选区");
        Rectangle b=r.getBounds();
        require(!b.isEmpty()&&new Rectangle(ip.getWidth(),ip.getHeight()).contains(b),
            label+"选区必须完整位于工作图内");
        return b;
    }

    /** Exact native histograms for integer data. Sorted raw float values preserve even
     * adjacent intensities and avoid a bin width dictated by extreme outliers. */
    private static final class Sample {
        final int total;
        final int[] hist;
        final float[] sorted;
        int below, bin;

        Sample(ImageProcessor ip,Rectangle b,Engine.RegionMask region,String label) {
            boolean real=ip.getBitDepth()==32;
            hist=real?null:new int[1<<ip.getBitDepth()];
            int n=0;
            for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++) {
                if(!region.contains(x,y))continue;
                if(!real)hist[ip.get(x,y)]++;
                n++;
            }
            require(n>=MIN_PIXELS,label+"选区至少需要 "+MIN_PIXELS+" 个像素，请扩大示范区域");
            total=n;
            if(real) {
                sorted=new float[n];
                int i=0;
                for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++) {
                    if(!region.contains(x,y))continue;
                    float v=ip.getf(x,y);
                    if(!Float.isFinite(v))throw new IllegalArgumentException(label+"选区包含非有限灰度，请重新选择");
                    sorted[i++]=v;
                }
                Arrays.sort(sorted);
            }else sorted=null;
        }

        double next() {
            if(below==total)return Double.POSITIVE_INFINITY;
            if(sorted!=null)return sorted[below];
            while(hist[bin]==0)bin++;
            return bin;
        }

        void consume(double v) {
            if(next()!=v)return;
            if(sorted==null)below+=hist[bin++];
            else while(below<total&&sorted[below]==v)below++;
        }
    }

    /** Read the bound measurement plane, ignoring the currently displayed LUT or threshold.
     * Samples may have intersecting bounding boxes, but cannot share actual pixels. */
    public static Fit fit(ImagePlus gray,Roi positive,Roi negative) {
        require(gray!=null&&gray.getStackSize()==1&&gray.getProcessor()!=null&&gray.getBitDepth()!=24,
            "请先提取单个灰度平面");
        ImageProcessor ip=gray.getProcessor();
        Rectangle pb=bounds(ip,positive,"阳性"),nb=bounds(ip,negative,"阴性");
        Engine.RegionMask pm=new Engine.RegionMask(positive,pb),nm=new Engine.RegionMask(negative,nb);
        Rectangle cross=pb.intersection(nb);
        if(!cross.isEmpty()) {
            for(int y=cross.y;y<cross.y+cross.height;y++)for(int x=cross.x;x<cross.x+cross.width;x++)
                require(!pm.contains(x,y)||!nm.contains(x,y),"阳性和阴性选区重叠，请分别圈选");
        }
        Sample p=new Sample(ip,pb,pm,"阳性"),n=new Sample(ip,nb,nm,"阴性");
        // For cutoffs in (left,right], TP and TN are constant. Compare scores
        // exactly using numerator TP*N + TN*P over the common denominator 2*P*N.
        long best=-1,balanced=-1;
        double gap=0,low=0;
        boolean reversed=false;
        for(;;) {
            double left=Math.min(p.next(),n.next());
            p.consume(left);
            n.consume(left);
            double right=Math.min(p.next(),n.next());
            if(!Double.isFinite(right))break;
            if(2L*p.below>p.total&&2L*n.below<n.total)reversed=true;
            long tp=(long)(p.total-p.below)*n.total,tn=(long)n.below*p.total;
            long score=tp+tn,worst=Math.min(tp,tn);
            // Break ties by the weaker class, then margin, then lowest cutoff.
            if(score>best || score==best&&(worst>balanced || worst==balanced&&right-left>gap)) {
                best=score;
                balanced=worst;
                gap=right-left;
                low=(left+right)/2.0;
            }
        }
        require(!reversed,"阳性示范整体比阴性暗，请核对选区与通道。仅支持亮阳性");
        double scale=(double)p.total*n.total;
        double accuracy=best/(2*scale);
        require(accuracy>=MIN_SCORE&&balanced/scale>=MIN_PER_CLASS,
            "两组灰度难以用单一阈值区分，请重新示范或手动调整");
        double high;
        if(ip.getBitDepth()==32) {
            high=Double.NEGATIVE_INFINITY;
            for(int i=0;i<ip.getPixelCount();i++) {
                float value=ip.getf(i);
                if(Float.isFinite(value)&&value>high)high=value;
            }
        }else {
            low=Math.ceil(low);
            high=ip.getBitDepth()==8?255:65535;
        }
        return new Fit(low,high,p.total,n.total,accuracy);
    }
}
