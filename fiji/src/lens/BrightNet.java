package lens;

import ij.ImagePlus;
import ij.process.ImageProcessor;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;

/**
 * Compact local bright-foreground network. All weights, including spatial
 * filters, are trained offline on procedurally generated grey planes.
 * Does not identify any biological class. Scores require human review.
 */
public final class BrightNet {
    private BrightNet() {}
    static final int MAGIC=0x424e5431, C=4;
    // Two channel-major convolution banks followed by an affine sigmoid.
    static final int W1=0,B1=9*C,W2=B1+C,B2=W2+9*C*C,W3=B2+C,B3=W3+C,COUNT=B3+1;
    private static volatile float[] saved;

    static long checksum(float[] weights) {
        CRC32 crc=new CRC32();
        for(float w:weights) {
            int v=Float.floatToIntBits(w);
            for(int shift=24;shift>=0;shift-=8)crc.update(v>>>shift);
        }
        return crc.getValue();
    }

    private static synchronized float[] weights() {
        if(saved!=null)return saved;
        InputStream source=BrightNet.class.getResourceAsStream("/brightnet.bin");
        if(source==null)throw new IllegalStateException("缺少亮区分割模型，请检查像析插件安装");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(source))) {
            if(in.readInt()!=MAGIC||in.readInt()!=COUNT)throw new IOException("模型版本不匹配");
            float[] w=new float[COUNT];
            for(int i=0;i<w.length;i++) {
                w[i]=in.readFloat();
                if(!Float.isFinite(w[i]))throw new IOException("权重无效");
            }
            if(in.readLong()!=checksum(w)||in.read()!=-1)throw new IOException("模型校验失败");
            saved=w;
            return saved;
        }catch(IOException ex) {
            throw new IllegalStateException("无法读取亮区分割模型，请检查安装",ex);
        }
    }

    /** One plane-wide transform, shared by all tiles, training and inference. */
    static final class Scale {
        final double base,factor;
        final boolean flat;

        Scale(ImageProcessor ip) {
            int w=ip.getWidth(),n=ip.getPixelCount(),limit=Math.min(n,65536);
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            for(int i=0;i<n;i++) {
                float value=ip.getf(i);
                if(!Float.isFinite(value))throw new IllegalArgumentException("亮区分割需要有限的灰度值");
                if(value<min)min=value;
                if(value>max)max=value;
            }
            flat=min==max;
            if(flat){base=min;factor=0;return;}
            double[] values=new double[limit],diffs=new double[limit];
            Random jitter=new Random(51293);
            for(int k=0;k<limit;k++) {
                int i=k;
                if(n>limit) {
                    int a=(int)((long)k*n/limit),b=(int)((long)(k+1)*n/limit);
                    i=a+jitter.nextInt(b-a);
                }
                int other=w==1?(i+1<n?i+1:i-1):(i%w==0?i+1:i-1);
                values[k]=ip.getf(i);
                diffs[k]=Math.abs(values[k]-ip.getf(other));
            }
            Arrays.sort(values);Arrays.sort(diffs);
            // A winsorized mean is less sensitive to quantization than the
            // median alone. Gaussian noise has E|dx| = 2*sigma/sqrt(pi).
            double cap=4*diffs[limit/2];
            if(cap==0)cap=2.4*diffs[limit*3/4];
            double sigma=0;
            for(double d:diffs)sigma+=Math.min(cap,d);
            sigma*=.894/limit;
            // The 5th..25th percentile trimmed mean of a standard normal
            // is -1.073. Do not add an offset for a flat background floor.
            int left=limit/20,right=Math.max(left+1,limit/4);
            double foot=0;
            for(int i=left;i<right;i++)foot+=values[i];
            foot/=(right-left);
            double span=values[(int)((limit-1)*.998)]-foot;
            base=values[right-1]==min?min:foot+1.073*sigma;
            factor=1/Math.max(sigma,(span>0?span:max-min)/80);
        }
        float value(double x){return (float)Math.max(-1,Math.min(2,(x-base)*factor/3));}
    }

    static float activate(float x){return x<0?.10f*x:x;}

    /**
     * Valid convolutions. Halo = 1 pixel (first layer) + 2 pixels (second
     * layer dilation). At a plane border, padding is normalized background.
     * A single tile and its features are reused for the entire plane.
     */
    static final class Tile {
        final int w,h,n,aw,ah,an,iw,ih;
        final float[] input,a,b,scores;
        Tile(int w,int h) {
            this.w=w;this.h=h;n=w*h;
            aw=w+4;ah=h+4;an=aw*ah;iw=w+6;ih=h+6;
            input=new float[iw*ih];a=new float[C*an];b=new float[C*n];scores=new float[n];
        }
        void read(ImageProcessor ip,Scale scale,int ox,int oy) {
            Arrays.fill(input,0);
            int x0=Math.max(0,ox-3),y0=Math.max(0,oy-3);
            int x1=Math.min(ip.getWidth(),ox+w+3),y1=Math.min(ip.getHeight(),oy+h+3);
            for(int y=y0;y<y1;y++) {
                int offset=(y-oy+3)*iw+3-ox;
                for(int x=x0;x<x1;x++)input[offset+x]=scale.value(ip.getf(x,y));
            }
        }

        private static void conv(float[] src,int channels,int stride,int plane,int dilation,
                                 float[] dst,int width,int height,float[] model,int kernel,int bias) {
            int size=width*height;
            for(int o=0;o<C;o++) {
                int start=o*size;
                Arrays.fill(dst,start,start+size,model[bias+o]);
                for(int c=0;c<channels;c++)for(int v=0;v<3;v++)for(int u=0;u<3;u++) {
                    float weight=model[kernel++];
                    int pos=c*plane+dilation*(v*stride+u);
                    for(int y=0;y<height;y++,pos+=stride) {
                        int q=start+y*width;
                        for(int x=0;x<width;x++)dst[q+x]+=weight*src[pos+x];
                    }
                }
                for(int i=start;i<start+size;i++)dst[i]=activate(dst[i]);
            }
        }
        void run(float[] model) {
            conv(input,1,iw,input.length,1,a,aw,ah,model,W1,B1);
            conv(a,C,aw,an,2,b,w,h,model,W2,B2);
            Arrays.fill(scores,model[B3]);
            for(int o=0;o<C;o++) {
                int start=o*n;
                float k=model[W3+o];
                for(int i=0;i<n;i++)scores[i]+=k*b[start+i];
            }
            for(int i=0;i<n;i++)scores[i]=(float)(1/(1+Math.exp(-scores[i])));
        }
    }

    static float[] run(ImageProcessor ip,float[] model) {
        int width=ip.getWidth(),height=ip.getHeight();
        Scale norm=new Scale(ip);
        float[] output=new float[ip.getPixelCount()];
        if(norm.flat)return output;
        Tile tile=new Tile(Math.min(width,256),Math.min(height,128));
        for(int y=0;y<height;y+=tile.h)for(int x=0;x<width;x+=tile.w) {
            if(Thread.currentThread().isInterrupted())throw new IllegalStateException("已取消亮区分割");
            tile.read(ip,norm,x,y);
            tile.run(model);
            int copyWidth=Math.min(tile.w,width-x),copyHeight=Math.min(tile.h,height-y);
            for(int j=0;j<copyHeight;j++)System.arraycopy(tile.scores,j*tile.w,output,(y+j)*width+x,copyWidth);
        }
        return output;
    }

    /** Native plane dimensions, row-major scores in [0,1]. A constant plane returns all zeros. */
    public static float[] predict(ImagePlus gray) {
        if(gray==null||gray.getProcessor()==null||gray.getStackSize()!=1||gray.getBitDepth()==24||
           gray.getWidth()<=0||gray.getHeight()<=0)
            throw new IllegalArgumentException("亮区分割需要一张 8、16 或 32 位灰度平面");
        return run(gray.getProcessor(),weights());
    }
}
