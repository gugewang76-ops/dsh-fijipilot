package lens;

import ij.process.ImageProcessor;
import java.io.*;
import static lens.Segments.check;

/** Opt-in methods. The nuclear model sees exactly one channel.
 * Predict on a global pooling grid. A tile never renormalizes its own signal.
 * Output pixels are samples at native pixel centres, not measured values. */
final class ScaleMap {
    static final int NUCLEAR=0x46504239, CULTURE=0x46504139;
    static final String NUC_PATH="/lens/scales-1.bin", CELL_PATH="/lens/u2os-1.bin";
    static final int HALO=128;
    private static MosaicMap.Model one,two,rim,control;
    private static synchronized MosaicMap.Model control(){
        try{
            if(control==null)control=new MosaicMap.Model(ScaleMap.class.getResourceAsStream("/lens/membrane-check-1.bin"),0x46504d47);
            return control;
        }catch(IOException ex){throw new IllegalArgumentException("亮膜结构核对模型缺失或损坏，请核对配套 JAR",ex);}
    }
    private static synchronized MosaicMap.Model model(boolean paired,boolean membrane){
        try{
            if(membrane){
                if(rim==null)rim=new MosaicMap.Model(ScaleMap.class.getResourceAsStream("/lens/membrane-1.bin"),0x46504d46);
                return rim;
            }
            if(paired){
                if(two==null)two=new MosaicMap.Model(ScaleMap.class.getResourceAsStream(CELL_PATH),CULTURE);
                return two;
            }
            if(one==null)one=new MosaicMap.Model(ScaleMap.class.getResourceAsStream(NUC_PATH),NUCLEAR);
            return one;
        }catch(IOException ex){throw new IllegalArgumentException("缺少或损坏的"+(membrane?"亮膜整细胞":paired?"U2OS 双通道":"多尺度组织核")+"权重，请核对配套 JAR",ex);}
    }
    static final class Plane {
        final int low,high;
        final boolean rare;
        final float[] z;
        Plane(ImageProcessor ip,boolean paired,String name){
            int w=ip.getWidth(),h=ip.getHeight(),n=ip.getPixelCount();
            int[] hist=new int[1<<ip.getBitDepth()];
            for(int i=0;i<n;i++){
                if((i&65535)==0)Segments.interrupted();
                hist[ip.get(i)]++;
            }
            int a=MosaicMap.quantile(hist,(int)((15L*n-1)/100));
            int b=MosaicMap.quantile(hist,(int)(((paired?9995L:9980L)*n-1)/10000));
            rare=b<=a;
            low=rare?MosaicMap.quantile(hist,0):a;
            high=rare?MosaicMap.quantile(hist,n-1):b;
            check(high>low,name+"灰度单一，无法定位。请核对通道");
            float[] lut=new float[hist.length];
            for(int i=0;i<lut.length;i++){
                float f=(i-low)/(float)(high-low);
                lut[i]=paired?Math.max(0,Math.min(1.8f,f)):Math.max(-.2f,Math.min(1.65f,f));
            }
            if(!paired){
                z=new float[n];
                for(int i=0;i<n;i++)z[i]=lut[ip.get(i)];
            }else{
                // Area average before square root. At an odd right/bottom edge,
                // replicate the last real pixel; do not crop an object away.
                z=new float[((w+1)/2)*((h+1)/2)];
                for(int y=0,i=0;y<h;y+=2){
                    Segments.interrupted();
                    int t=y*w,u=Math.min(y+1,h-1)*w;
                    for(int x=0;x<w;x+=2){
                        int v=Math.min(x+1,w-1);
                        float sum=lut[ip.get(t+x)]+lut[ip.get(t+v)]+lut[ip.get(u+x)]+lut[ip.get(u+v)];
                        z[i++]=(float)Math.sqrt(.25f*sum);
                    }
                }
            }
        }
    }
    final int w,h,n,nx,ny,iw,ih,stride;
    final boolean paired,brightMembrane,dense;
    final Plane nuclear,stain;
    final float[][] scores;
    final float[] membraneSupport;
    private static int reflect(int i,int m){return i<m?i:2*m-2-i;}
    ScaleMap(ImageProcessor d,ImageProcessor b){this(d,b,512);}
    ScaleMap(ImageProcessor d,ImageProcessor b,int step){this(d,b,step,false);}
    ScaleMap(ImageProcessor d,ImageProcessor b,int step,boolean membrane){
        check(!membrane||b==null,"亮膜分割只使用一个膜通道");
        paired=b!=null;brightMembrane=membrane;
        check(d!=null&&(d.getBitDepth()==8||d.getBitDepth()==16),membrane?"请指定膜灰度平面":"请指定核灰度平面");
        w=d.getWidth();h=d.getHeight();n=d.getPixelCount();
        check(w>=(paired?128:64)&&h>=(paired?128:64)&&n<=8388608,
            (membrane?"亮膜分割要求边长至少 64 px":paired?"U2OS 双通道要求边长至少 128 px":"多尺度组织核要求边长至少 64 px")+"，最多 8388608 个像素");
        check(!paired||b.getWidth()==w&&b.getHeight()==h&&b.getBitDepth()==d.getBitDepth(),"双通道灰度位深或尺寸不一致");
        check(step>=32&&step<=640&&step%16==0,"模型分块尺寸异常");
        check(Segments.room(112L*n+116L*1024*1024+1),
            "内存不足，请关闭其他图或裁小视野");
        nuclear=new Plane(d,paired,membrane?"膜通道":"核通道");
        dense=membrane&&MembraneScale.dense(nuclear.z,w,h);
        stride=paired?4:dense?1:2;
        iw=paired?(w+1)/2:dense?2*w:w;ih=paired?(h+1)/2:dense?2*h:h;
        nx=(iw+1)/2;ny=(ih+1)/2;
        float[] detail=dense?MembraneScale.detail(nuclear.z,w,h):null;
        stain=paired?new Plane(b,true,"胞质通道"):null;
        scores=new float[paired?5:4][nx*ny];
        membraneSupport=membrane?new float[nx*ny]:null;
        int pw=(iw+15)&~15,ph=(ih+15)&~15;
        int sx=pw<=step+HALO?pw:step,sy=ph<=step+HALO?ph:step;
        MosaicMap.Model predictor=model(paired,membrane);
        for(int y=0;y<ph;y+=sy)for(int x=0;x<pw;x+=sx){
            Segments.interrupted();
            int left=Math.max(0,x-HALO),right=Math.min(pw,x+sx+HALO);
            int top=Math.max(0,y-HALO),bottom=Math.min(ph,y+sy+HALO);
            int cols=(right-left)/2,rows=(bottom-top)/2;
            float[] tile=new float[cols*rows*(paired?8:4)];
            int pos=0;
            for(int v=top;v<bottom;v+=2)for(int u=left;u<right;u+=2){
                int x0=reflect(u,iw),x1=reflect(u+1,iw),y0=reflect(v,ih),y1=reflect(v+1,ih);
                if(dense){
                    tile[pos++]=MembraneScale.sample(detail,w,h,x0,y0);
                    tile[pos++]=MembraneScale.sample(detail,w,h,x1,y0);
                    tile[pos++]=MembraneScale.sample(detail,w,h,x0,y1);
                    tile[pos++]=MembraneScale.sample(detail,w,h,x1,y1);
                    continue;
                }
                int a=y0*iw,t=y1*iw;
                for(int c=0;c<(paired?2:1);c++){
                    float[] plane=c==0?nuclear.z:stain.z;
                    tile[pos++]=plane[a+x0];tile[pos++]=plane[a+x1];
                    tile[pos++]=plane[t+x0];tile[pos++]=plane[t+x1];
                }
            }
            int maxY=Math.min(ny,(y+sy)/2),maxX=Math.min(nx,(x+sx)/2);
            if(membrane){
                // A second network trained with off-target fields may veto an
                // unsupported patch, but never supplies or edits object boundaries.
                float[] gate=control().forward(tile,cols,rows);
                for(int v=y/2;v<maxY;v++)for(int u=x/2;u<maxX;u++){
                    int index=(v-top/2)*cols+u-left/2;
                    float f=gate[4*index];
                    check(Float.isFinite(f),"膜定位结构核对数值异常");
                    membraneSupport[v*nx+u]=(float)(1./(1.+Math.exp(-f)));
                }
            }
            int passes=membrane&&!dense?4:1;
            for(int flip=0;flip<passes;flip++){
                Segments.interrupted();
                boolean horizontal=(flip&1)!=0,vertical=(flip&2)!=0;
                float[] data=tile;
                if(flip!=0){
                    // Flip the padded 2x2 input grid and its sub-pixels together. The
                    // odd extent of the native image never changes the sampling phase.
                    data=new float[tile.length];
                    for(int r=0;r<rows;r++)for(int c=0;c<cols;c++){
                        int src=((vertical?rows-1-r:r)*cols+(horizontal?cols-1-c:c))*4;
                        int dst=(r*cols+c)*4;
                        for(int j=0;j<4;j++)data[dst+j]=tile[src+(j^flip)];
                    }
                }
                float[] logits=predictor.forward(data,cols,rows);
                for(int v=y/2;v<maxY;v++)for(int u=x/2;u<maxX;u++){
                    int r=v-top/2,t=u-left/2;
                    int off=((vertical?rows-1-r:r)*cols+(horizontal?cols-1-t:t))*scores.length,index=v*nx+u;
                    for(int c=0;c<scores.length;c++){
                        float f=logits[off+c];check(Float.isFinite(f),"模型计算异常，无法生成轮廓");
                        scores[c][index]+=(float)(1./(1.+Math.exp(-f)))/passes;
                    }
                }
            }
        }
    }
    float[] full(int channel){
        float[] grid=scores[channel],out=new float[n];
        for(int y=0;y<h;y++){
            if((y&63)==0)Segments.interrupted();
            float fy=Math.max(0,(y+.5f)/stride-.5f);
            int t=(int)fy,b=Math.min(t+1,ny-1);
            float r=fy-t;
            for(int x=0;x<w;x++){
                float fx=Math.max(0,(x+.5f)/stride-.5f);
                int l=(int)fx,u=Math.min(l+1,nx-1);
                float s=fx-l;
                float v=(1-s)*grid[t*nx+l]+s*grid[t*nx+u];
                float z=(1-s)*grid[b*nx+l]+s*grid[b*nx+u];
                out[y*w+x]=(1-r)*v+r*z;
            }
        }
        return out;
    }
}
