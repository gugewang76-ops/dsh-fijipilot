package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;

/** Estimate a common migration trend in an explicitly bounded row. Only geometry is
 * fitted. No image is rotated, interpolated, or altered for quantification. */
final class BlotTrack {
    private static double median(double[] a,int n){
        if(n==0)return 0;
        Arrays.sort(a,0,n);
        return .5*(a[n/2]+a[(n-1)/2]);
    }
    final double[] y,z,width;
    final boolean[] good,multiple;
    double slope,intercept;
    final double tolerance;
    boolean tilted;
    BlotTrack(ImageProcessor ip,Rectangle r,int count,int sign,double floor){
        y=new double[count];z=new double[count];width=new double[count];good=new boolean[count];multiple=new boolean[count];
        int h=r.height;
        tolerance=Math.max(2.8,h*.115);
        if(count<2)return;
        double pitch=r.width/(double)count;
        int span=Math.max(1,Math.min(h/22,(int)Math.round(pitch*.05)));
        double[] profile=new double[h],tmp=new double[h],v=new double[h],peak=new double[h];
        int[] valid=new int[count];int n=0;
        for(int j=0;j<count;j++){
            Segments.interrupted();
            Arrays.fill(profile,0);Arrays.fill(peak,0);
            int x0=r.x+(int)Math.round((j+.18)*pitch),x1=r.x+(int)Math.round((j+.82)*pitch);
            int step=1+(x1-x0-1)/64;
            int nx=0;
            for(int x=x0;x<x1;x+=step){
                for(int a=0;a<h;a++)tmp[a]=ip.getf(x,r.y+a);
                double base=median(tmp,h);
                for(int a=0;a<h;a++)profile[a]+=sign*(ip.getf(x,r.y+a)-base);
                nx++;
            }
            for(int a=0;a<h;a++)profile[a]/=nx;
            System.arraycopy(profile,0,tmp,0,h);
            double base=median(tmp,h);
            for(int a=0;a<h;a++)tmp[a]=Math.abs(profile[a]-base);
            double noise=Math.max(floor,median(tmp,h)*1.4826);
            double best=-Double.MAX_VALUE;int cy=0;
            double sum=0;
            for(int a=0;a<h;a++){
                sum+=profile[a]-base;
                if(a>=span*2+1)sum-=profile[a-span*2-1]-base;
                if(a<span*2)continue;
                double value=sum/(2*span+1);
                peak[a-span]=value;
                if(value>best){cy=a-span;best=value;}
            }
            if(best>0){
                for(int k=span+1;k<h-span-1;k++){
                    if(Math.abs(k-cy)<Math.max(5,h*.24)||peak[k]<Math.max(3.5*noise,best*.12)
                            ||peak[k]<peak[k-1]||peak[k]<=peak[k+1])continue;
                    double valley=peak[k];
                    for(int q=Math.min(k,cy);q<=Math.max(k,cy);q++)valley=Math.min(valley,peak[q]);
                    if(valley<.50*peak[k]){multiple[j]=true;break;}
                }
            }
            double coverage=0;
            for(int x=x0;x<x1;x+=step){
                for(int a=0;a<h;a++)tmp[a]=ip.getf(x,r.y+a);
                double ref=median(tmp,h);
                for(int a=0;a<h;a++)v[a]=Math.abs(tmp[a]-ref);
                double sd=Math.max(floor,median(v,h)*1.4826),contrast=0;
                for(int k=cy-span;k<=cy+span;k++)contrast+=sign*(ip.getf(x,r.y+k)-ref);
                if(contrast>(2*span+1)*2.2*sd)coverage++;
            }
            int lo=cy,hi=cy;
            while(lo>span&&peak[lo-1]>.48*best)lo--;
            while(hi+span+1<h&&peak[hi+1]>.48*best)hi++;
            double total=0,pos=0;
            for(int a=Math.max(0,lo-span);a<=Math.min(h-1,hi+span);a++){
                double f=Math.max(0,profile[a]-base-noise);
                total+=f;pos+=f*(a+.5);
            }
            y[j]=total>0?pos/total:cy+.5;z[j]=best/noise;width[j]=hi-lo+1;
            if(z[j]>=3.8&&coverage>=nx*.52&&width[j]>=2&&width[j]<=h*.47)valid[n++]=j;
        }
        if(n<Math.max(3,Math.ceil(.45*count)))return;
        double[] pairs=new double[n*(n-1)/2];int k=0;
        for(int j=0;j<n;j++)for(int i=0;i<j;i++){
            int u=valid[i],b=valid[j];pairs[k++]=(y[b]-y[u])/(b-u);
        }
        slope=median(pairs,k);
        for(int j=0;j<n;j++){int u=valid[j];pairs[j]=y[u]-slope*u;}
        intercept=median(pairs,n);
        int agree=0;
        for(int j=0;j<n;j++){
            int u=valid[j];
            if(Math.abs(y[u]-at(u))<=tolerance){good[u]=true;agree++;}
        }
        double delta=Math.abs(slope)*(count-1);
        tilted=agree>=Math.max(3,Math.ceil(.55*count))&&agree>=.75*n&&delta>=Math.max(3,h*.105)
                &&delta<h*.82&&Math.min(at(0),at(count-1))>-.05*h&&Math.max(at(0),at(count-1))<h*1.05;
    }
    double at(int j){return intercept+slope*j;}
    int height(int initial){
        if(!tilted)return initial;
        double[] a=new double[good.length];int n=0;
        for(int j=0;j<good.length;j++)if(good[j])a[n++]=width[j];
        return Math.min(initial,Math.max(8,(int)Math.round(median(a,n)*1.75)));
    }
}
