package lens;
import ij.process.ImageProcessor;
import java.io.*;

/** Three heads on a 4 px grid, trained on Dohmen et al., 2024, CC BY-NC 4.0.
 *  Resource and attribution are separate from the general nuclear seed model. */
final class IrregularNet {
    private static final int[] DILATION={1,1,2,2,1,1,0};
    final int nx,ny;
    final float[][] maps;
    private static int level(int[] hist,int left){
        for(int i=0;i<hist.length;i++)if((left-=hist[i])<=0)return i;
        return hist.length-1;
    }
    private float[] plane(ImageProcessor p){
        int[] hist=new int[65536];
        int w=p.getWidth(),h=p.getHeight(),n=w*h;
        float[] x=new float[nx*ny];
        for(int y=0;y<h;y++)for(int u=0;u<w;u++){
            int v=p.get(u,y);
            hist[v]++;x[y/4*nx+u/4]+=v;
        }
        int lo=level(hist,(int)Math.ceil(n*.15)),hi=level(hist,(int)Math.ceil(n*.9999));
        float gain=1f/Math.max(1,hi-lo);
        for(int i=0;i<x.length;i++){
            int size=Math.min(4,w-4*(i%nx))*Math.min(4,h-4*(i/nx));
            x[i]=(float)Math.sqrt(Math.max(0,Math.min(1.5f,(x[i]/size-lo)*gain)));
        }
        return x;
    }
    IrregularNet(ImageProcessor nu,ImageProcessor body){
        nx=(nu.getWidth()+3)/4;ny=(nu.getHeight()+3)/4;
        float[][] x={plane(nu),plane(body)};
        InputStream raw=getClass().getResourceAsStream("/lens/irregular-v1.bin");
        if(raw==null)throw new IllegalArgumentException("未安装非商业研究模型，请改用原核引导");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(raw))){
            if(in.readLong()!=0x465049433030310aL)throw new IOException("model version");
            for(int d:DILATION){
                Segments.interrupted();
                int n=d==0?3:12;
                float[][] out=new float[n][nx*ny];
                for(float[] z:x)for(int dy=-d;dy<=d;dy+=Math.max(1,d))
                  for(int dx=-d;dx<=d;dx+=Math.max(1,d))for(float[] a:out){
                    float coeff=in.readFloat();
                    int delta=dy*nx+dx;
                    for(int y=Math.max(0,-dy);y<Math.min(ny,ny-dy);y++){
                        int end=(y+1)*nx-Math.max(0,dx);
                        for(int i=y*nx+Math.max(0,-dx);i<end;i++)a[i]+=coeff*z[i+delta];
                    }
                }
                for(float[] a:out){
                    float b=in.readFloat();
                    for(int i=0;i<a.length;i++)a[i]=d==0?a[i]+b:Math.max(0,a[i]+b);
                }
                x=out;
            }
            if(in.read()!=-1)throw new IOException("unexpected weights");
        }catch(IOException ex){throw new IllegalArgumentException("不规则胞质权重损坏，请重新安装",ex);}
        maps=x;
    }
    float value(int c,int x,int y){
        float u=Math.max(0,x*.25f-.375f),v=Math.max(0,y*.25f-.375f);
        int i=(int)u+(int)v*nx,r=(int)u==nx-1?0:1,b=(int)v==ny-1?0:nx;
        u-=(int)u;v-=(int)v;
        float[] a=maps[c];
        return (1-v)*((1-u)*a[i]+u*a[i+r])+v*((1-u)*a[i+b]+u*a[i+b+r]);
    }
}
