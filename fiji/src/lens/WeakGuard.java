package lens;
import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.util.*;

/** A small supervised boundary check applied to the older weak shoulder proposal, not to measurement intensities. */
final class WeakGuard {
    private WeakGuard(){}
    static final int D=24,H=12;
    static final class Features {
        final int w,h,n,stride;
        final double low,span;
        final float[] coarse,weak;
        final double[] sum,sq;
        final int[] support;
        final ImageProcessor ip;
        Features(ImagePlus im,MethodChoice.Pick before,MethodChoice.Pick first){
            ip=im.getProcessor();w=im.getWidth();h=im.getHeight();n=w*h;stride=w+1;
            coarse=before.base;weak=first.base;
            float[] sorted=new float[Math.min(n,65536)];
            for(int i=0;i<sorted.length;i++)sorted[i]=ip.getf((int)((long)i*n/sorted.length));
            Arrays.sort(sorted);
            low=sorted[sorted.length*3/100];
            double range=sorted[sorted.length*97/100]-low;
            span=range<=0?Math.max(1e-12,(double)sorted[sorted.length-1]-sorted[0]):range;
            int size=stride*(h+1);
            sum=new double[size];sq=new double[size];support=new int[size];
            for(int y=0;y<h;y++){
                if((y&31)==0)Segments.interrupted();
                double s=0,t=0;int k=0;
                for(int x=0;x<w;x++){
                    int i=y*w+x,j=(y+1)*stride+x+1;
                    double v=norm(i);s+=v;t+=v*v;k+=weak[i]>=.5f?1:0;
                    sum[j]=sum[j-stride]+s;sq[j]=sq[j-stride]+t;support[j]=support[j-stride]+k;
                }
            }
        }
        double norm(int i){return Math.max(-.2,Math.min(1.5,(ip.getf(i)-low)/span));}
        double mean(double[] a,int x0,int y0,int x1,int y1){
            return (a[y1*stride+x1]-a[y0*stride+x1]-a[y1*stride+x0]+a[y0*stride+x0])/((x1-x0)*(y1-y0));
        }
        double frac(int x0,int y0,int x1,int y1){
            return (support[y1*stride+x1]-support[y0*stride+x1]-support[y1*stride+x0]+support[y0*stride+x0])/(double)((x1-x0)*(y1-y0));
        }
        boolean read(int i,float[] f){
            int x=i%w,y=i/w;
            double shoulder=frac(Math.max(0,x-4),Math.max(0,y-4),Math.min(w,x+5),Math.min(h,y+5));
            if(shoulder<.05||shoulder>.99)return false;
            double center=norm(i),near=0;
            f[0]=coarse[i];f[1]=weak[i]>=.5f?1:0;f[2]=(float)center;f[3]=(float)shoulder;
            int k=4;
            for(int r=1;r<=9;r*=3){
                int x0=Math.max(0,x-r),x1=Math.min(w,x+r+1),y0=Math.max(0,y-r),y1=Math.min(h,y+r+1);
                double m=mean(sum,x0,y0,x1,y1);
                double sd=Math.sqrt(Math.max(0,mean(sq,x0,y0,x1,y1)-m*m));
                f[k++]=(float)m;f[k++]=(float)sd;f[k++]=(float)frac(x0,y0,x1,y1);
                if(r==1){near=m;f[k++]=(float)((center-m)/(.025+sd));continue;}
                double a=mean(sum,x0,y0,x+1,y+1),b=mean(sum,x,y0,x1,y+1),
                       c=mean(sum,x0,y,x+1,y1),d=mean(sum,x,y,x1,y1);
                double bottom=Math.min(Math.min(a,b),Math.min(c,d)),top=Math.max(Math.max(a,b),Math.max(c,d));
                f[k++]=(float)bottom;f[k++]=(float)top;
                f[k++]=(float)((near-m)/(.025+sd));f[k++]=(float)((near-bottom)/(.025+top-bottom));
                f[k++]=(float)(Math.abs(a+d-b-c)/(.025+sd));
            }
            return true;
        }
    }
    static float score(float[] x){
        final float[] f=WeakGuardWeights.VALUES;
        for(int i=0;i<D;i++)x[i]=Math.max(-5f,Math.min(5f,(x[i]-f[i])*f[i+D]));
        int bias=2*D+D*H;
        float z=f[bias+2*H];
        for(int j=0;j<H;j++){
            float h=f[bias+j];
            for(int k=0;k<D;k++)h+=x[k]*f[2*D+k*H+j];
            z+=f[bias+H+j]*(float)Math.tanh(h);
        }
        return (float)(1/(1+Math.exp(-z)));
    }
    static MethodChoice.Pick extend(ImagePlus im,MethodChoice.Pick before){
        return refine(im,before,WeakSignal.extend(im,before));
    }
    static MethodChoice.Pick refine(ImagePlus im,MethodChoice.Pick before,MethodChoice.Pick first){
        int w=im.getWidth(),h=im.getHeight(),n=w*h;
        String actual=before.actual+" · 弱边复核";
        float[] base=before.base,weak=first.base;
        int count=0,grown=0;
        for(int i=0;i<n;i++)if(weak[i]>=.5f){count++;if(base[i]<.5f)grown++;}
        if(count<48||n-count<48||w<16||h<16)
            return new MethodChoice.Pick(weak,first.disputed,actual,"有效前景或背景不足，保留旧版弱边，请手动复核。");
        // When the weak shoulder is substantial, protect more of the original faint evidence.
        double gate=.16+.24*Math.min(1,Math.max(0,(.08-grown/(double)count)/.05));
        Features f=new Features(im,before,first);
        float[] x=new float[D],out=weak.clone();
        BitSet review=first.disputed==null?new BitSet(n):(BitSet)first.disputed.clone();
        BitSet plus=new BitSet(),minus=new BitSet();
        for(int i=0;i<n;i++){
            if((i&8191)==0)Segments.interrupted();
            if(!f.read(i,x))continue;
            float score=score(x);
            boolean retained=weak[i]>=.5f;
            double cutoff=retained?gate:gate+.18;
            if(Math.abs(score-cutoff)<.06)review.set(i);
            if(retained&&score<cutoff){
                minus.set(i);out[i]=(float)Math.max(.05,.499-.8*(cutoff-score));
            }else if(!retained&&score>=cutoff){
                plus.set(i);out[i]=(float)Math.min(.95,.501+.8*(score-cutoff));
            }
        }
        // Keep only new candidates linked to at least two retained neighbours within three waves.
        BitSet accepted=new BitSet();
        for(int k=0;k<3&&!plus.isEmpty();k++){
            BitSet wave=new BitSet();
            for(int i=plus.nextSetBit(0);i>=0;i=plus.nextSetBit(i+1)){
                int xx=i%w,yy=i/w,friends=0;
                for(int y0=Math.max(0,yy-1);y0<=Math.min(h-1,yy+1);y0++)
                    for(int x0=Math.max(0,xx-1);x0<=Math.min(w-1,xx+1);x0++){
                        int j=y0*w+x0;
                        if(out[j]>=.5f&&!plus.get(j))friends++;
                    }
                if(friends>=2)wave.set(i);
            }
            if(wave.isEmpty())break;
            plus.andNot(wave);accepted.or(wave);
        }
        for(int i=plus.nextSetBit(0);i>=0;i=plus.nextSetBit(i+1))out[i]=weak[i];
        review.or(accepted);review.or(minus);
        int add=accepted.cardinality(),drop=minus.cardinality();
        if(add+drop>.3*count)
            return new MethodChoice.Pick(weak,review,actual,"修订超过 30%，保留旧版弱边，请重点核对分歧位置。");
        return new MethodChoice.Pick(out,review,actual,
            "与弱边相比 · 50% 下限增 "+add+" px，减 "+drop+" px。检查灰暗边界及背景。");
    }
}
