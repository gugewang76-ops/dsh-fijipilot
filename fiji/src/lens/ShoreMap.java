package lens;

import ij.process.ImageProcessor;
import java.io.IOException;
import static lens.Segments.check;
import static lens.MosaicMap.reflect;

/** Two native channels, spatial sampling at 2 px. All five outputs are scores for
 * locating and reviewing contours. Intensities always come from the unscaled image. */
final class ShoreMap {
    static final String RESOURCE="/lens/prospc-2.bin";
    static final int HALO=128,STEP=384;
    private static volatile MosaicMap.Model trained;
    private static synchronized MosaicMap.Model model(){
        if(trained==null)try{trained=new MosaicMap.Model(ShoreMap.class.getResourceAsStream(RESOURCE),true);}
        catch(IOException e){throw new IllegalArgumentException("proSPC 双通道权重不完整，请重新安装配套 JAR",e);}
        return trained;
    }
    static final class Plane {
        final int lo,hi;
        final float[] v;
        final boolean rare;
        Plane(ImageProcessor p,String label){
            int count=p.getPixelCount();
            int[] bins=new int[1<<p.getBitDepth()];
            for(int i=0;i<count;i++){
                if((i&65535)==0)Segments.interrupted();
                bins[p.get(i)]++;
            }
            int low=MosaicMap.quantile(bins,(int)((15L*count-1)/100));
            int high=MosaicMap.quantile(bins,(int)((9995L*count-1)/10000));
            rare=low>=high;
            lo=rare?MosaicMap.quantile(bins,0):low;hi=rare?MosaicMap.quantile(bins,count-1):high;
            check(hi>lo,label+"没有可分辨的亮度变化，请核对原始灰度通道");
            float[] lut=new float[bins.length];
            for(int i=lo+1;i<lut.length;i++)lut[i]=(float)Math.sqrt(Math.min(1.8f,(i-lo)/(float)(hi-lo)));
            v=new float[count];for(int i=0;i<count;i++)v[i]=lut[p.get(i)];
        }
    }
    final Plane nuclear,stain;
    final int w,h,n,nx,ny;
    final float[][] prob;
    private static int preferred(ImageProcessor p){
        Runtime rt=Runtime.getRuntime();
        long free=rt.maxMemory()-rt.totalMemory()+rt.freeMemory();
        // Avoid repeating convolution over tile borders when a single complete
        // field fits comfortably. The pooling grid and padding do not change.
        if(p.getWidth()<=1152&&p.getHeight()<=1152&&free>380L*1024*1024)return 1024;
        return STEP;
    }
    ShoreMap(ImageProcessor d,ImageProcessor m){this(d,m,preferred(d));}
    ShoreMap(ImageProcessor d,ImageProcessor m,int step){
        w=d.getWidth();h=d.getHeight();n=d.getPixelCount();nx=(w+1)/2;ny=(h+1)/2;
        check(w>=64&&h>=64&&n<=8388608&&m.getWidth()==w&&m.getHeight()==h,"双通道轮廓需同尺寸视野，边长至少 64 px，最多 8388608 个像素");
        check((d.getBitDepth()==8||d.getBitDepth()==16)&&m.getBitDepth()==d.getBitDepth(),
            "请使用相同位深的两张 8 或 16 位灰度平面");
        check(step>=32&&step<=1024&&step%16==0,"双通道分块步长异常");
        check(Segments.room(110L*n+112L*1024*1024+1),"双通道模型所需内存不足，请裁小视野或调高 Fiji 内存后重试");
        nuclear=new Plane(d,"DAPI");stain=new Plane(m,"标记图");
        prob=new float[5][nx*ny];
        int pw=(w+15)&~15,ph=(h+15)&~15;
        int sx=pw<=step+HALO?pw:step,sy=ph<=step+HALO?ph:step;
        for(int y=0;y<ph;y+=sy)for(int x=0;x<pw;x+=sx){
            Segments.interrupted();
            int left=Math.max(0,x-HALO),right=Math.min(pw,x+sx+HALO);
            int top=Math.max(0,y-HALO),bottom=Math.min(ph,y+sy+HALO);
            int cols=(right-left)/2,rows=(bottom-top)/2;
            float[] tile=new float[cols*rows*8];
            int pos=0;
            for(int v=top;v<bottom;v+=2)for(int u=left;u<right;u+=2){
                int x0=reflect(u,w),x1=reflect(u+1,w),a=reflect(v,h)*w,b=reflect(v+1,h)*w;
                for(int c=0;c<2;c++){
                    float[] plane=c==0?nuclear.v:stain.v;
                    tile[pos++]=plane[a+x0];tile[pos++]=plane[a+x1];
                    tile[pos++]=plane[b+x0];tile[pos++]=plane[b+x1];
                }
            }
            float[] raw=model().forward(tile,cols,rows);
            int maxY=Math.min(ny,(y+sy)/2),maxX=Math.min(nx,(x+sx)/2);
            for(int v=y/2;v<maxY;v++)for(int u=x/2;u<maxX;u++){
                int off=((v-top/2)*cols+u-left/2)*5,index=v*nx+u;
                for(int c=0;c<5;c++){
                    float f=raw[off+c];check(Float.isFinite(f),"双通道模型计算异常");
                    prob[c][index]=(float)(1./(1.+Math.exp(-f)));
                }
            }
        }
    }
    float at(int c,int j){return CellMap.value(prob[c],nx,ny,j%w,j/w);}
    float center(int j){return (.54f*at(3,j)+.46f*at(4,j))*(1-.35f*at(1,j));}
}
