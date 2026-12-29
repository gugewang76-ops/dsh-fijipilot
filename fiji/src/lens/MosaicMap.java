package lens;

import ij.process.ImageProcessor;
import java.io.*;
import java.util.*;
import java.util.zip.CRC32;
import static lens.Segments.check;

/** DAPI only. The detector has no reference to the paired measurement channel.
 * A whole-plane histogram is shared by all tiles. Padding and the 16-pixel
 * pooling grid are fixed in image coordinates, even at an internal seam.
 */
final class MosaicMap {
    static final String RESOURCE="/lens/mosaic-1.bin";
    private static final int CORE=384, HALO=128, PLANES=4, SIZE=80860;
    private static final int[] IN ={4,12,12,20,20,28,28,36,64,28,48,20,32,12,12};
    private static final int[] OUT={12,12,20,20,28,28,36,36,28,28,20,20,12,12,4};
    private static volatile Model trained;
    /** Shared convolution layout. Independent detectors use different headers,
     * inputs, outputs and checksums. No paired plane enters the DAPI predictor. */
    static final class Model {
        final int[] inputs=IN.clone(),outputs=OUT.clone();
        final float[][] weight=new float[IN.length][],bias=new float[IN.length][];
        Model(InputStream src)throws IOException{this(src,false);}
        Model(InputStream src,boolean paired)throws IOException{
            this(src,paired?0x46505337:0x46504d31);
        }
        Model(InputStream src,int magic)throws IOException{
            String name;
            switch(magic){
                case 0x46505337:name="proSPC 双通道";break;
                case 0x46504d47:name="亮膜结构核对";break;
                case 0x46504d46:name="亮膜整细胞";break;
                case 0x46504d43:name="亮膜点选";break;
                case 0x4650504c:name="proSPC 点选";break;
                case 0x46505231:name="proSPC 局部复查";break;
                case 0x46504d31:name="DAPI 组织核";break;
                case 0x46504139:name="U2OS 双通道";break;
                case 0x46504239:name="多尺度组织核";break;
                case 0x46504e39:name="多尺度组织核点选";break;
                case 0x46504339:name="U2OS 点选";break;
                default:throw new IOException("未知轮廓模型");
            }
            boolean paired=magic==0x46505337||magic==0x46504139;
            int sizeExpected=paired?81305:SIZE;
            if(paired){inputs[0]=8;outputs[14]=5;}
            if(magic==0x46504e39||magic==0x46504339||magic==0x46505231||magic==0x46504d43||magic==0x4650504c){
                inputs[0]=magic==0x46504e39||magic==0x46504d43?12:16;
                sizeExpected=SIZE+(inputs[0]-IN[0])*9*outputs[0];
            }
            if(src==null)throw new IOException("未安装"+name+"模型");
            CRC32 crc=new CRC32();
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(src))){
                if(in.readInt()!=magic||in.readInt()!=sizeExpected)throw new IOException(name+"模型版本不符");
                int total=0;
                for(int k=0;k<IN.length;k++){
                    int n=inputs[k],m=outputs[k],size=k<14?9:1;
                    bias[k]=read(in,crc,m);weight[k]=read(in,crc,size*m*n);
                    total+=m+size*m*n;
                }
                if(total!=sizeExpected||in.readLong()!=crc.getValue()||in.read()!=-1)throw new IOException(name+"权重校验失败");
            }
        }
        private static float[] read(DataInputStream in,CRC32 crc,int n)throws IOException{
            float[] z=new float[n];
            for(int i=0;i<n;i++){
                int bits=in.readInt();z[i]=Float.intBitsToFloat(bits);
                if(!Float.isFinite(z[i]))throw new IOException("分割模型权重异常");
                for(int j=24;j>=0;j-=8)crc.update(bits>>>j);
            }
            return z;
        }
        float[] conv(int k,float[] input,int w,int h){
            int in=inputs[k],out=outputs[k],size=k<14?3:1,r=size/2;
            float[] weights=weight[k],result=new float[w*h*out],offset=bias[k];
            for(int y=0;y<h;y++){
                if((y&7)==0)Segments.interrupted();
                for(int x=0;x<w;x++){
                    int base=(y*w+x)*out;
                    System.arraycopy(offset,0,result,base,out);
                    int a=Math.max(0,r-x),b=Math.min(size,w+r-x);
                    for(int v=Math.max(0,r-y);v<Math.min(size,h+r-y);v++){
                        int start=((y+v-r)*w+x+a-r)*in,end=start+(b-a)*in;
                        int coeff=(v*size+a)*in*out;
                        for(int j=start;j<end;j++,coeff+=out){
                            float z=input[j];
                            if(z==0)continue;
                            int p=0;
                            for(;p+3<out;p+=4){
                                int i=base+p,t=coeff+p;
                                result[i]+=z*weights[t];result[i+1]+=z*weights[t+1];
                                result[i+2]+=z*weights[t+2];result[i+3]+=z*weights[t+3];
                            }
                            for(;p<out;p++)result[base+p]+=z*weights[coeff+p];
                        }
                    }
                    if(k<14)for(int i=base;i<base+out;i++)if(result[i]<0)result[i]*=.1f;
                }
            }
            return result;
        }
        private float[] block(int k,float[] x,int w,int h){return conv(k+1,conv(k,x,w,h),w,h);}
        float[] forward(float[] x,int w,int h){
            float[] a=block(0,x,w,h);
            float[] b=block(2,pool(a,w,h,12),w/2,h/2);
            float[] c=block(4,pool(b,w/2,h/2,20),w/4,h/4);
            float[] bottom=block(6,pool(c,w/4,h/4,28),w/8,h/8);
            float[] z=block(8,up(bottom,36,c,28,w/4,h/4),w/4,h/4);
            z=block(10,up(z,28,b,20,w/2,h/2),w/2,h/2);
            z=block(12,up(z,20,a,12,w,h),w,h);
            return conv(14,z,w,h);
        }
    }
    private static float[] pool(float[] x,int w,int h,int d){
        float[] z=new float[w*h*d/4];int j=0;
        for(int v=0;v<h;v+=2)for(int u=0;u<w;u+=2){
            int i=(v*w+u)*d,b=i+w*d;
            for(int k=0;k<d;k++,i++,b++)z[j++]=Math.max(Math.max(x[i],x[i+d]),Math.max(x[b],x[b+d]));
        }
        return z;
    }
    private static float[] up(float[] lower,int a,float[] skip,int b,int w,int h){
        float[] z=new float[w*h*(a+b)];
        for(int v=0;v<h;v++)for(int u=0;u<w;u++){
            int i=v*w+u,j=i*(a+b);
            System.arraycopy(lower,(v/2*(w/2)+u/2)*a,z,j,a);
            System.arraycopy(skip,i*b,z,j+a,b);
        }
        return z;
    }
    private static synchronized Model model(){
        if(trained==null)try{trained=new Model(MosaicMap.class.getResourceAsStream(RESOURCE));}
        catch(IOException e){throw new IllegalStateException("无法加载DAPI 组织核模型，请核对配套 JAR",e);}
        return trained;
    }
    static void verify(InputStream src)throws IOException{new Model(src);}
    static int quantile(int[] hist,int rank){
        for(int j=0;j<hist.length;j++)if((rank-=hist[j])<0)return j;
        throw new IllegalStateException("核通道灰度频数不符");
    }
    static final class Maps {
        final int w,h,nx,ny,lo,hi;
        final boolean outliers;
        final float[][] half;
        Maps(int w,int h,int lo,int hi,boolean outliers){
            this.w=w;this.h=h;this.lo=lo;this.hi=hi;this.outliers=outliers;
            nx=(w+1)/2;ny=(h+1)/2;
            half=hi>lo?new float[PLANES][nx*ny]:null;
        }
        float[] plane(int index){
            check(half!=null,"未得到核定位信号");
            float[] full=new float[w*h],z=half[index];
            for(int y=0;y<h;y++){
                if((y&127)==0)Segments.interrupted();
                for(int x=0,i=y*w;x<w;x++,i++)full[i]=CellMap.value(z,nx,ny,x,y);
            }
            return full;
        }
    }
    static int reflect(int i,int n){return i<n?i:2*n-1-i;}
    static Maps predict(ImageProcessor p){return predict(p,CORE);}
    static Maps predict(ImageProcessor p,int step){
        int w=p.getWidth(),h=p.getHeight(),n=p.getPixelCount();
        check((p.getBitDepth()==8||p.getBitDepth()==16)&&w>=32&&h>=32&&n<=16777216,"DAPI 组织核识别需要完整的 8/16 位灰度图或已转换的定位副本，边长至少 32 px");
        check(step>=32&&step<=768&&step%16==0,"分块步长异常");
        int[] hist=new int[1<<p.getBitDepth()];
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            hist[p.get(i)]++;
        }
        int lo=quantile(hist,(int)((n-1)*.01)),hi=quantile(hist,(int)((n-1)*.998));
        boolean outliers=lo>=hi;
        if(outliers){lo=quantile(hist,0);hi=quantile(hist,n-1);}
        Maps ans=new Maps(w,h,lo,hi,outliers);
        if(hi<=lo)return ans;
        float[] scale=new float[hist.length];
        for(int i=0;i<hist.length;i++)scale[i]=Math.max(-.1f,Math.min(1.45f,(i-lo)/(float)(hi-lo)));
        int pw=(w+15)&~15,ph=(h+15)&~15;
        int sx=pw<=step+HALO?pw:step,sy=ph<=step+HALO?ph:step;
        for(int y=0;y<ph;y+=sy)for(int x=0;x<pw;x+=sx){
            Segments.interrupted();
            int l=Math.max(0,x-HALO),r=Math.min(pw,x+sx+HALO);
            int t=Math.max(0,y-HALO),b=Math.min(ph,y+sy+HALO);
            int nx=(r-l)/2,ny=(b-t)/2;
            float[] tile=new float[nx*ny*4];
            int pos=0;
            // Four neighbours become channels, in pixel-unshuffle order.
            for(int v=t;v<b;v+=2)for(int u=l;u<r;u+=2){
                int x0=reflect(u,w),x1=reflect(u+1,w),y0=reflect(v,h),y1=reflect(v+1,h);
                tile[pos++]=scale[p.get(x0,y0)];tile[pos++]=scale[p.get(x1,y0)];
                tile[pos++]=scale[p.get(x0,y1)];tile[pos++]=scale[p.get(x1,y1)];
            }
            float[] raw=model().forward(tile,nx,ny);
            int maxY=Math.min(ans.ny,(y+sy)/2),maxX=Math.min(ans.nx,(x+sx)/2);
            for(int v=y/2;v<maxY;v++)for(int u=x/2;u<maxX;u++){
                int j=((v-t/2)*nx+u-l/2)*4,k=v*ans.nx+u;
                for(int c=0;c<4;c++){
                    float f=raw[j+c];
                    check(Float.isFinite(f),"DAPI 组织核计算出现非有限值");
                    ans.half[c][k]=(float)(1./(1.+Math.exp(-f)));
                }
            }
        }
        return ans;
    }
}
