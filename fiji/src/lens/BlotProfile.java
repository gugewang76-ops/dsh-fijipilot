package lens;

import java.util.Arrays;
import java.util.List;

/** Conservative rescue for one wide horizontal row whose adjacent bands merge
 * under a global threshold. Never use the user's lane count as a fitted label. */
final class BlotProfile {
    private BlotProfile() {}

    private static double[] prefix(double[] values){
        double[] sum=new double[values.length+1];
        for(int j=0;j<values.length;j++)sum[j+1]=sum[j]+values[j];
        return sum;
    }
    private static double mean(double[] sum,int start,int end){
        start=Math.max(0,start);end=Math.min(sum.length-1,end);
        return (sum[end]-sum[start])/(end-start);
    }
    private static double positive(float value,boolean dark){
        return Math.max(0,dark?-value:value);
    }
    private static int grid(double[] projection,double peak) {
        int width=projection.length;
        double[] sum=prefix(projection);
        int best=0;
        double score=0;
        // Test supported lane spacings. Strong, aligned valleys on both sides
        // of a band distinguish dense, touching bands from a broad plateau.
        for(int count=3;count<=Math.min(128,width/8);count++){
            double pitch=width/(double)count;
            int half=(int)(pitch*.035),support=0;
            double prev=0,quality=0;
            for(int k=0;k<count;k++){
                int left=(int)Math.round((k+.35)*pitch),right=(int)Math.round((k+.65)*pitch);
                double center=mean(sum,left,right);
                if(center<peak*.05){support=0;break;}
                if(k>0){
                    double valley=Double.POSITIVE_INFINITY;
                    int end=(int)Math.round((k+.18)*pitch);
                    for(int j=(int)Math.round((k-.18)*pitch);j<end;j++)
                        valley=Math.min(valley,mean(sum,j-half,j+half+1));
                    double prominence=Math.max(0,1-valley/Math.min(center,prev));
                    quality+=prominence;
                    if(prominence>.35)support++;
                }
                prev=center;
            }
            quality/=count-1;
            if(support<.74*(count-1)||quality<.57)continue;
            double value=quality*Math.log1p(count);
            if(value>score){score=value;best=count;}
        }
        return best;
    }

    static Params fit(float[] v,int w,int h,int originalWidth,int originalHeight,int step,
                      boolean dark,int bits,Params seed,List<String> warnings) {
        int window=Math.max(2,h/12);
        double[] xProfile=new double[w],yProfile=new double[h];
        for(int x=0;x<w;x++){
            double cur=0;
            for(int y=0;y<h;y++){
                double signal=positive(v[y*w+x],dark);
                yProfile[y]+=signal;cur+=signal;
                if(y>=window)cur-=positive(v[(y-window)*w+x],dark);
                xProfile[x]=Math.max(xProfile[x],cur/window);
            }
        }
        // The fallback cannot assign doublets or infer a reference protein.
        double[] cumulative=prefix(yProfile);
        int half=h/90;
        double yMax=0;
        for(int j=0;j<h;j++){
            yProfile[j]=mean(cumulative,j-half,j+half+1);
            yMax=Math.max(yMax,yProfile[j]);
        }
        if(yMax<=0)return null;
        int start=-1,end=-1;
        for(int j=0;j<h;j++)if(yProfile[j]>=yMax*.31){
            if(end>=0&&j-end>Math.max(1,h/40))return null;
            if(start<0)start=j;
            end=j;
        }
        if(start<=0||end>=h-1||end-start+1>h*.65)return null;
        double[] order=xProfile.clone();Arrays.sort(order);
        double peak=order[(int)((w-1)*.98)];
        if(peak<=0)return null;
        int lanes=grid(xProfile,peak);
        if(lanes==0)return null;
        int[] widths=new int[lanes],heights=new int[lanes];
        double[] trace=new double[h];
        double pitch=w/(double)lanes;
        for(int k=0;k<lanes;k++){
            int begin=k*w/lanes,limit=(k+1)*w/lanes;
            int left=(int)Math.round((k+.23)*pitch),right=(int)Math.round((k+.77)*pitch);
            double highest=0;
            for(int x=left;x<right;x++)highest=Math.max(highest,xProfile[x]);
            int center=(int)((k+.5)*pitch);
            if(xProfile[center]<highest*.23)return null;
            int l=center,r=center;
            while(l>begin&&xProfile[l-1]>=highest*.23)l--;
            while(r+1<limit&&xProfile[r+1]>=highest*.23)r++;
            widths[k]=r-l+1;
            Arrays.fill(trace,0);
            int maxY=0;
            for(int y=0;y<h;y++){
                for(int x=left;x<right;x++)trace[y]+=positive(v[y*w+x],dark);
                if(trace[y]>trace[maxY])maxY=y;
            }
            if(maxY<start-h*.12||maxY>end+h*.12)return null;
            int top=maxY,bottom=maxY;
            while(top>0&&trace[top-1]>=trace[maxY]*.27)top--;
            while(bottom+1<h&&trace[bottom+1]>=trace[maxY]*.27)bottom++;
            heights[k]=bottom-top+1;
            if(heights[k]<2||widths[k]<Math.max(pitch*.25,heights[k]*1.2))return null;
        }
        Arrays.sort(widths);Arrays.sort(heights);
        int q=(int)Math.round((lanes-1)*.8);
        int boxW=2+(int)Math.ceil(widths[q]*step*1.17);
        int boxH=2+(int)Math.ceil(heights[q]*step*1.35);
        int maxW=originalWidth/lanes;
        Params p=seed.copy();p.mode="WB";p.dark=dark;p.rows=1;p.lanes=lanes;
        p.boxW=Math.min(maxW,boxW);p.boxH=Math.min(originalHeight,boxH);
        p.expectedBits=bits;p.review="all";p.validate();
        warnings.add("连通区域难以分离，已按泳道间信号低谷估计单排，请检查粘连和弱带");
        if(boxW>=maxW||2*boxH+seed.gap>originalHeight)
            warnings.add("相邻条带或可用背景过近，请检查框大小和背景");
        if(p.lanes!=seed.lanes||p.rows!=seed.rows)warnings.add("与原设泳道或排数不同，请按样本表确认");
        return p;
    }
}
