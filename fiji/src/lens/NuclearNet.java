package lens;

import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.io.*;
import java.util.*;
import java.util.zip.CRC32;

/** MLP over five spatial scales, fit on expert-delineated nuclear fluorescence.
 * Same feature code is used to write the training matrix and at inference. */
public final class NuclearNet {
    private NuclearNet(){}
    static final int D=26,H=16,G=8,N=2*D+(D+1)*H+(H+1)*G+G+1;
    static final int[] radii={2,7,20,50,110};
    static final String VERSION="FP-Nuclear-1";
    private static volatile float[] trained;
    static synchronized float[] weights(){
        if(trained!=null)return trained;
        InputStream stream=NuclearNet.class.getResourceAsStream("/nuclear-net.bin");
        if(stream==null)throw new IllegalStateException("缺少实图核区模型，请检查安装");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(stream))){
            if(in.readInt()!=0x46504e31||in.readInt()!=N)throw new IOException("核区模型版本错误");
            float[] w=new float[N]; CRC32 crc=new CRC32();
            for(int i=0;i<N;i++){
                int k=in.readInt();w[i]=Float.intBitsToFloat(k);if(!Float.isFinite(w[i]))throw new IOException("权重异常");
                for(int j=24;j>=0;j-=8)crc.update(k>>>j);
            }
            if(in.readLong()!=crc.getValue()||in.read()!=-1)throw new IOException("核区模型校验失败");
            trained=w;return w;
        }catch(IOException e){throw new IllegalStateException("无法加载核区模型",e);}
    }
    static final class Features {
        final int width,height,stride;
        final double[] sum,sq;
        final float[] scaled;
        final boolean flat;
        Features(ImageProcessor ip){
            width=ip.getWidth();height=ip.getHeight();stride=width+1;int n=ip.getPixelCount();
            double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
            int m=Math.min(n,131072);double[] sample=new double[m];
            Random rand=new Random(1721);
            for(int j=0;j<m;j++){
                int a=(int)((long)j*n/m),b=(int)((long)(j+1)*n/m);
                sample[j]=ip.getf(a+rand.nextInt(b-a));
            }
            Arrays.sort(sample);
            for(int i=0;i<n;i++){
                float x=ip.getf(i);if(!Float.isFinite(x))throw new IllegalArgumentException("核区模型需要有限灰度值");
                if(x<lo)lo=x;if(x>hi)hi=x;
            }
            flat=lo==hi;double floor=sample[(int)(.04*(m-1))],range=sample[(int)(.998*(m-1))]-floor;
            if(!(range>0)){floor=lo;range=flat?1:hi-lo;}
            sum=new double[Math.multiplyExact(stride,height+1)];sq=new double[sum.length];scaled=new float[n];
            for(int y=0,p=0;y<height;y++){
                double s=0,q=0;
                for(int x=0,j=(y+1)*stride+1;x<width;x++,j++,p++){
                    float v=(float)Math.max(-.2,Math.min(1.6,(ip.getf(p)-floor)/range));
                    scaled[p]=v;s+=v;q+=(double)v*v;sum[j]=sum[j-stride]+s;sq[j]=sq[j-stride]+q;
                }
            }
        }
        void read(int i,float[] dst){
            int x=i%width,y=i/width,j=0;
            double v=scaled[i],small=v;dst[j++]=scaled[i];
            for(int r:radii){
                int left=Math.max(0,x-r),right=Math.min(width,x+r+1),top=Math.max(0,y-r),bottom=Math.min(height,y+r+1);
                int a=top*stride+left,b=top*stride+right,c=bottom*stride+left,d=bottom*stride+right;
                double area=(right-left)*(bottom-top);
                double mu=(sum[d]+sum[a]-sum[b]-sum[c])/area;
                double sd=Math.sqrt(Math.max(0,(sq[d]+sq[a]-sq[b]-sq[c])/area-mu*mu));
                dst[j++]=(float)mu;dst[j++]=(float)sd;
                dst[j++]=(float)((v-mu)/(sd+.03));
                dst[j++]=(float)((small-mu)/(sd+.03));
                dst[j++]=(float)(sd/(Math.abs(mu)+.07));
                if(r==2)small=mu;
            }
        }
    }
    static float score(float[] w,float[] x,float[] h,float[] g){
        for(int i=0;i<D;i++)x[i]=Math.max(-6,Math.min(6,(x[i]-w[i])*w[D+i]));
        int k=2*D;
        for(int o=0;o<H;o++){
            float v=w[k++];for(int i=0;i<D;i++)v+=w[k++]*x[i];h[o]=Math.max(v,.05f*v);
        }
        for(int o=0;o<G;o++){
            float v=w[k++];for(int i=0;i<H;i++)v+=w[k++]*h[i];g[o]=Math.max(v,.05f*v);
        }
        float v=w[k++];for(int i=0;i<G;i++)v+=w[k++]*g[i];
        return (float)(1/(1+Math.exp(-v)));
    }
    public static float[] predict(ImagePlus image){
        if(image==null||image.getBitDepth()==24||image.getStackSize()!=1)throw new IllegalArgumentException("请先选择一个灰度平面");
        Features f=new Features(image.getProcessor());
        float[] scores=new float[f.scaled.length];if(f.flat)return scores;
        float[] w=weights(),x=new float[D],h=new float[H],g=new float[G];
        for(int i=0;i<scores.length;i++){
            if((i&65535)==0&&Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            f.read(i,x);scores[i]=score(w,x,h,g);
        }
        return scores;
    }
}
