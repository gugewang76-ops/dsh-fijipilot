package lens;

import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.io.*;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.zip.CRC32;

/** Cell foreground (including interiors), independent of display LUTs, ROIs and thresholds.
 * Training and prediction use the same seven-scale features. Never separates cell instances. */
public final class WholeCell {
    public static final String VERSION="FP-Cell-1";
    private WholeCell(){}
    private static final int[] R={2,5,11,23,45,85,150};
    static final int D=57,H=20,G=10, N=2*D+(D+1)*H+(H+1)*G+G+1;
    private static volatile float[] trained;
    private static synchronized float[] weights(){
        if(trained!=null)return trained;
        InputStream src=WholeCell.class.getResourceAsStream("/whole-cell.bin");
        if(src==null)throw new IllegalStateException("未找到整细胞模型，请核对 FijiPilot 安装。");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(src))){
            if(in.readInt()!=0x4650434c||in.readInt()!=1||in.readInt()!=N)throw new IOException("模型格式或版本不匹配");
            CRC32 crc=new CRC32();float[] data=new float[N];
            for(int i=0;i<N;i++){
                int bits=in.readInt();
                for(int shift=24;shift>=0;shift-=8)crc.update(bits>>>shift);
                data[i]=Float.intBitsToFloat(bits);
                if(!Float.isFinite(data[i]))throw new IOException("非有限参数");
            }
            if(in.readLong()!=crc.getValue()||in.read()!=-1)throw new IOException("整细胞权重校验未通过");
            trained=data;return data;
        }catch(IOException e){throw new IllegalStateException("无法读取整细胞模型",e);}
    }
    private static void poll(){if(Thread.currentThread().isInterrupted())throw new CancellationException();}
    static final class Features {
        final int width,height,stride;
        final double[] sum,squares;
        final float[] gray;
        final boolean flat;
        Features(ImageProcessor ip){
            width=ip.getWidth();height=ip.getHeight();stride=width+1;
            int n=ip.getPixelCount();
            if(n<1||(long)stride*(height+1L)>Integer.MAX_VALUE)throw new IllegalArgumentException("请裁剪过大的灰度平面");
            double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
            int count=Math.min(n,131072);
            double[] samples=new double[count];
            Random random=new Random(15397);
            for(int i=0;i<n;i++){
                if((i&65535)==0)poll();
                float v=ip.getf(i);
                if(!Float.isFinite(v))throw new IllegalArgumentException("灰度平面中含非有限像素");
                if(v<lo)lo=v;if(v>hi)hi=v;
            }
            flat=hi==lo;gray=new float[n];
            if(flat){sum=squares=null;return;}
            for(int j=0;j<count;j++){
                int from=(int)((long)j*n/count),to=(int)((long)(j+1)*n/count);
                samples[j]=ip.getf(from+random.nextInt(to-from));
            }
            Arrays.sort(samples);
            double floor=samples[(count-1)/100],ceiling=samples[count-1-(count-1)/200];
            if(ceiling<=floor){floor=lo;ceiling=hi;}
            double factor=15/(ceiling-floor),scale=1/Math.log(16);
            sum=new double[stride*(height+1)];squares=new double[sum.length];
            for(int y=0,k=0;y<height;y++){
                if((y&63)==0)poll();
                double s=0,q=0;
                for(int x=0,j=(y+1)*stride+1;x<width;x++,j++,k++){
                    float v=(float)(scale*Math.log1p(Math.max(0,Math.min(60,(ip.getf(k)-floor)*factor))));
                    gray[k]=v;s+=v;q+=(double)v*v;sum[j]=sum[j-stride]+s;squares[j]=squares[j-stride]+q;
                }
            }
        }
        // Clipping to the actual image avoids an artificial dark frame along field edges.
        private double box(int x1,int y1,int x2,int y2){
            int up=y1*stride,down=y2*stride;
            return (sum[down+x2]-sum[down+x1]-sum[up+x2]+sum[up+x1])/((x2-x1)*(y2-y1));
        }
        void read(int i,float[] dst){
            int x=i%width,y=i/width,k=0;
            double v=gray[i],center=v;
            dst[k++]=(float)v;
            for(int radius:R){
                int l=Math.max(x-radius,0),r=Math.min(x+radius+1,width);
                int t=Math.max(y-radius,0),b=Math.min(y+radius+1,height);
                double mean=box(l,t,r,b);
                double second=(squares[b*stride+r]-squares[b*stride+l]-squares[t*stride+r]+squares[t*stride+l])/((r-l)*(b-t));
                double sd=Math.sqrt(Math.max(0,second-mean*mean));
                double a=box(l,t,x+1,y+1),c=box(x,t,r,y+1),e=box(l,y,x+1,b),f=box(x,y,r,b);
                double min=Math.min(Math.min(a,c),Math.min(e,f)),max=Math.max(Math.max(a,c),Math.max(e,f));
                if(radius==2)center=mean;
                dst[k++]=(float)mean;
                dst[k++]=(float)sd;
                dst[k++]=(float)((v-mean)/(.025+sd));
                dst[k++]=(float)((center-mean)/(.025+sd));
                dst[k++]=(float)min;
                dst[k++]=(float)max;
                dst[k++]=(float)((max-min)/(.025+sd));
                dst[k++]=(float)(Math.abs(a+f-c-e)/(.025+sd));
            }
        }
    }
    static float score(float[] w,float[] x,float[] h,float[] g){
        for(int i=0;i<D;i++)x[i]=Math.max(-5f,Math.min(5f,(x[i]-w[i])*w[i+D]));
        int k=2*D;
        for(int o=0;o<H;o++){
            float v=w[k++];for(int i=0;i<D;i++)v+=w[k++]*x[i]; h[o]=v<0?.1f*v:v;
        }
        for(int o=0;o<G;o++){
            float v=w[k++];for(int i=0;i<H;i++)v+=w[k++]*h[i];g[o]=v<0?.1f*v:v;
        }
        float z=w[k++];for(int i=0;i<G;i++)z+=w[k++]*g[i];
        return (float)(1/(1+Math.exp(-z)));
    }
    public static float[] predict(ImagePlus im){
        if(im==null||im.getProcessor()==null||im.getBitDepth()==24||im.getStackSize()!=1)
            throw new IllegalArgumentException("整细胞模型需要单个灰度平面");
        Features f=new Features(im.getProcessor());
        float[] scores=new float[f.gray.length];
        if(f.flat)return scores;
        float[] w=weights(),x=new float[D],h=new float[H],g=new float[G];
        for(int i=0;i<scores.length;i++){
            if((i&8191)==0)poll();
            f.read(i,x);scores[i]=score(w,x,h,g);
        }
        return scores;
    }
}
