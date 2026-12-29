package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.Arrays;
import static lens.WholeBlot.*;

/** Display triage only. A film join may be interrupted by dust, so it can
 * pass the narrower uniform-stripe check. Keep every box and its background
 * exclusion. Match against the original plane in its original orientation. */
final class BlotSeam {
    private BlotSeam(){}
    static String review(ImageProcessor ip,boolean dark,Row row){
        int n=row.bands.size(),w=ip.getWidth(),h=ip.getHeight();
        if(n<3||w<96||h<24)return null;
        double[] cx=new double[n],cy=new double[n],width=new double[n],height=new double[n],gap=new double[n-1];
        double highestGap=0;
        for(int i=0;i<n;i++){
            Rectangle r=row.bands.get(i).rect;
            cx[i]=r.getCenterX();cy[i]=r.getCenterY();width[i]=r.width;height[i]=r.height;
            if(i>0){
                gap[i-1]=cx[i]-cx[i-1];
                if(gap[i-1]<=0)return null;
                highestGap=Math.max(highestGap,gap[i-1]);
            }
        }
        if(cx[n-1]-cx[0]<.51*w)return null;
        Arrays.sort(height);Arrays.sort(width);Arrays.sort(gap);
        double size=height[n/2],interval=gap[gap.length/2];
        boolean ends=cx[0]<.10*w&&cx[n-1]>.90*w;
        if(ends&&(highestGap>.60*w||interval>3*width[n/2]||
            highestGap>.33*w&&(row.bounds().getMaxY()>.98*h||row.bounds().y<.02*h)))
            return "两端集中特征明显，请核实是否为 Marker 或膜边";
        if(size>h*.10||size>96)return null;
        int total=Math.min(320,w),offset=Math.max(4,(int)Math.round(.92*size));
        int radius=Math.max(2,(int)Math.round(.60*size));
        double[] relief=new double[total];int[] thick=new int[total];
        int lane=0,usable=0;
        for(int i=0;i<total;i++){
            int x=(int)((i+.5)*w/total);
            while(lane+1<n-1&&cx[lane+1]<x+.5)lane++;
            double t=Math.min(1.,Math.max(0.,(x+.5-cx[lane])/(cx[lane+1]-cx[lane])));
            int y=(int)Math.floor(cy[lane]+t*(cy[lane+1]-cy[lane]));
            if(y-offset-1<0||y+offset+1>=h)continue;
            int sign=dark?-1:1;double high=Double.NEGATIVE_INFINITY;
            double bg=Math.max(median3(ip,x,y-offset,sign),median3(ip,x,y+offset,sign));
            for(int j=y-radius;j<=y+radius;j++)high=Math.max(high,sign*ip.getf(x,j));
            relief[usable]=high-bg;
            for(int j=y-radius;j<=y+radius;j++)if(sign*ip.getf(x,j)>.5*(bg+high))thick[usable]++;
            usable++;
        }
        if(usable<.93*total)return null;
        double[] sorted=Arrays.copyOf(relief,usable);Arrays.sort(sorted);
        double peak=sorted[(int)(.95*usable)];
        if(!(peak>0))return null;
        double floor=ip.getBitDepth()==32?1.e-9:2;
        int valid=0,narrow=0;
        for(int i=0;i<usable;i++)if(relief[i]>=Math.max(floor,.15*peak)){
            valid++;
            if(thick[i]<=Math.max(2,Math.round(.70*size)))narrow++;
        }
        // A pair of joined edges can fan out on one side. Require a two-thirds
        // majority of narrow transects and over nine-tenths full-width support.
        if(valid>=.915*total&&3*narrow>=2*valid)
            return "细线几乎横贯图像，核对接缝、标注线或连片强带";
        return null;
    }
    static double median3(ImageProcessor ip,int x,int y,int sign){
        double a=ip.getf(x,y-1),b=ip.getf(x,y),c=ip.getf(x,y+1);
        return sign*Math.max(Math.min(a,b),Math.min(Math.max(a,b),c));
    }
}
