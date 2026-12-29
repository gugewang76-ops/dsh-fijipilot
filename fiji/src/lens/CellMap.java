package lens;

import ij.process.ImageProcessor;
import java.io.*;
import java.util.Arrays;

/** Local tiled CPU inference for a small two-channel instance encoder/decoder.
 * No external runtimes, deserialization, subprocesses or network access. */
final class CellMap {
    private static final int TILE=256, PAD=32;
    private static final int[] INPUT={2,8,8,16,16,24,24,24,40,16,24,8,8};
    private static final int[] OUTPUT={8,8,16,16,24,24,24,24,16,16,8,8,6};
    private final float[][] weights=new float[13][],bias=new float[13][];
    final int nx,ny;
    private final int inputs;
    final float[][] maps;
    private static float[] read(DataInputStream stream,int count)throws IOException{
        float[] a=new float[count];
        for(int i=0;i<count;i++){
            float b=stream.readFloat();
            if(!Float.isFinite(b)||Math.abs(b)>10000)throw new IOException("模型参数异常");
            a[i]=b;
        }
        return a;
    }
    static boolean available(boolean tissue){
        return CellMap.class.getResource(resource(tissue))!=null;
    }
    private static String resource(boolean tissue){
        return tissue?"/lens/tissue-2.bin":"/lens/culture-1.bin";
    }
    CellMap(ImageProcessor nuclei,ImageProcessor body,boolean tissue){
        this(nuclei,body,CellMap.class.getResourceAsStream(resource(tissue)));
    }
    private static int percentile(int[] bins,int left){
        for(int i=0;i<bins.length;i++)if((left-=bins[i])<=0)return i;
        return bins.length-1;
    }
    private float[] input(ImageProcessor x){
        int w=x.getWidth(),h=x.getHeight(),n=w*h;
        float[] plane=new float[nx*ny];
        int[] hist=new int[65536];
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            int v=x.get(i);
            hist[v]++;
            plane[(i/w>>1)*nx+(i%w>>1)]+=v;
        }
        int lo=percentile(hist,(int)Math.ceil(.15*n));
        float span=Math.max(1,percentile(hist,(int)Math.ceil(.9995*n))-lo);
        for(int i=0;i<plane.length;i++){
            int count=Math.min(2,w-2*(i%nx))*Math.min(2,h-2*(i/nx));
            plane[i]=(float)Math.sqrt(Math.min(1.5f,Math.max(0,(plane[i]/count-lo)/span)));
        }
        return plane;
    }
    CellMap(ImageProcessor nuclei,ImageProcessor body,InputStream raw){
        this(nuclei,body,raw,false);
    }
    private CellMap(ImageProcessor nuclei,ImageProcessor body,InputStream raw,boolean point){
        inputs=point?4:2;
        readModel(raw,point);
        nx=(nuclei.getWidth()+1)/2;ny=(nuclei.getHeight()+1)/2;
        float[] a=input(nuclei),b=input(body);
        if(point){maps=new float[][]{a,b};return;}
        maps=new float[6][nx*ny];
        for(int y=0;y<ny;y+=TILE)for(int x=0;x<nx;x+=TILE)tile(a,b,x,y);
    }
    // Full resolution for the dedicated small-nucleus detector. Reuse the same
    // validated portable convolutions and halo, with a different input encoding.
    CellMap(int width,int height,float[] intensity,float[] contrast,InputStream model){
        if(width<1||height<1||intensity.length!=(long)width*height||contrast.length!=intensity.length)
            throw new IllegalArgumentException("密集小核输入尺寸不符");
        inputs=2;nx=width;ny=height;
        readModel(model,false);
        maps=new float[6][nx*ny];
        for(int y=0;y<ny;y+=TILE)for(int x=0;x<nx;x+=TILE){
            Segments.interrupted();tile(intensity,contrast,x,y);
        }
    }
    private void readModel(InputStream raw,boolean point){
        if(raw==null)throw new IllegalArgumentException("选用的胞质模型未安装，请切换为核引导或检查安装包");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(raw))){
            if(!Arrays.equals(inHeader(in),(point?"FPCLK01\n":"FPCD001\n").getBytes("US-ASCII")))throw new IOException("格式错误");
            for(int i=0;i<13;i++){
                weights[i]=read(in,(i==12?1:9)*(i==0?inputs:INPUT[i])*OUTPUT[i]);
                bias[i]=read(in,OUTPUT[i]);
            }
            if(in.read()!=-1)throw new IOException("文件长度不符");
        }catch(IOException fault){
            throw new IllegalArgumentException("胞质模型损坏，请重新安装配套版本",fault);
        }
    }
    private CellMap(CellMap focus,boolean tissue){
        inputs=4;nx=focus.nx;ny=focus.ny;maps=focus.maps;
        readModel(CellMap.class.getResourceAsStream(tissue?"/lens/tissue-point-check.bin":"/lens/culture-point-check.bin"),true);
    }
    private CellMap checkNet;
    float[] pointEvidence(java.awt.Polygon anchors,boolean tissue){
        if(inputs!=4)throw new IllegalStateException("无效的点选模型");
        if(checkNet==null)checkNet=new CellMap(this,tissue);
        return checkNet.prompt(anchors);
    }
    private static byte[] inHeader(DataInputStream in)throws IOException{
        byte[] header=new byte[8];in.readFully(header);return header;
    }
    private static int mirror(int i,int n){
        if(n<=1)return 0;
        int period=2*(n-1);
        i=Math.abs(i)%period;
        return i<n?i:period-i;
    }
    private void tile(float[] a,float[] b,int x,int y){
        int left=x-PAD,top=y-PAD;
        int w=(Math.min(nx-x,TILE)+2*PAD+3)&~3,h=(Math.min(ny-y,TILE)+2*PAD+3)&~3;
        float[] input=new float[w*h*2];
        for(int v=0;v<h;v++)for(int u=0;u<w;u++){
            int k=mirror(top+v,ny)*nx+mirror(left+u,nx);
            int j=(v*w+u)*2;
            input[j]=a[k];input[j+1]=b[k];
        }
        float[] result=forward(input,w,h);
        for(int r=y;r<Math.min(ny,y+TILE);r++)for(int u=x;u<Math.min(nx,x+TILE);u++){
            int k=6*((r-top)*w+u-left);
            for(int c=0;c<6;c++){
                if(!Float.isFinite(result[k+c]))throw new IllegalArgumentException("胞质图计算异常");
                maps[c][r*nx+u]=result[k+c];
            }
        }
    }
    private float[] forward(float[] input,int w,int h){
        float[] p=conv(1,conv(0,input,w,h),w,h);
        float[] q=conv(3,conv(2,pool(p,w,h,8),w/2,h/2),w/2,h/2);
        float[] t=pool(q,w/2,h/2,16);
        for(int i=4;i<=7;i++)t=conv(i,t,w/4,h/4);
        t=conv(9,conv(8,up(q,16,t,24,w/2,h/2),w/2,h/2),w/2,h/2);
        t=conv(11,conv(10,up(p,8,t,16,w,h),w,h),w,h);
        return conv(12,t,w,h);
    }
    /** Kept for one user gesture or one test field only. No image data goes into a template. */
    static CellMap forPoint(ImageProcessor a,ImageProcessor b,boolean tissue){
        if(a==null||b==null||a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight()||
            (a.getBitDepth()!=8&&a.getBitDepth()!=16)||(b.getBitDepth()!=8&&b.getBitDepth()!=16))
            throw new IllegalArgumentException("点选需要像素对齐的 8 或 16 位核与胞质图");
        return new CellMap(a,b,CellMap.class.getResourceAsStream(tissue?"/lens/tissue-point.bin":"/lens/culture-point.bin"),true);
    }
    static final int WINDOW=96;
    static CellMap forBox(ImageProcessor a,ImageProcessor b,InputStream model){
        if(a==null||b==null||a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight()||
          (a.getBitDepth()!=8&&a.getBitDepth()!=16)||(b.getBitDepth()!=8&&b.getBitDepth()!=16))
            throw new IllegalArgumentException("粗框需要配准的 8 或 16 位核和标记通道");
        return new CellMap(a,b,model,true);
    }
    // Plane indices refer to the centres of 2x2 blocks. No intensity measurement
    // or ROI is changed here. Invalid shapes are handled by the caller.
    float[] rectangle(java.awt.Rectangle r){
        if(inputs!=4||r.width<=0||r.height<=0)throw new IllegalArgumentException("无效的区域提示");
        int n=WINDOW,half=n/2;
        double cx=r.getCenterX()*.5-.5,cy=r.getCenterY()*.5-.5;
        int left=(int)Math.floor(cx+.5)-half,top=(int)Math.floor(cy+.5)-half;
        float[] a=new float[n*n*4];float[] dx=new float[n];
        for(int x=0;x<n;x++){
            double delta=2*(left+x-cx)/r.width;
            dx[x]=(float)Math.exp(-4.5*delta*delta);
        }
        for(int y=0;y<n;y++){
            double delta=2*(top+y-cy)/r.height;
            float dy=(float)Math.exp(-4.5*delta*delta);
            for(int x=0;x<n;x++){
                int u=left+x,v=top+y,j=(y*n+x)*4;
                if(u>=0&&v>=0&&u<nx&&v<ny){a[j]=maps[0][v*nx+u];a[j+1]=maps[1][v*nx+u];}
                a[j+2]=dx[x];a[j+3]=dy;
            }
        }
        return forward(a,n,n);
    }
    float[] prompt(java.awt.Polygon anchors){
        if(inputs!=4||anchors.npoints<1||anchors.npoints>7)throw new IllegalArgumentException("请先点目标，再点最多 6 处要排除的相邻区域");
        int n=WINDOW,half=n/2,left=(anchors.xpoints[0]>>1)-half,top=(anchors.ypoints[0]>>1)-half;
        float[] a=new float[n*n*4];
        for(int y=0;y<n;y++)for(int x=0;x<n;x++){
            int j=(y*n+x)*4,u=left+x,v=top+y;
            if(u>=0&&v>=0&&u<nx&&v<ny){
                int k=v*nx+u;
                a[j]=maps[0][k];a[j+1]=maps[1][k];
            }
            int dx=x-half,dy=y-half;
            a[j+2]=(float)Math.exp(-(dx*dx+dy*dy)/50.);
            double near=1e8;
            for(int k=1;k<anchors.npoints;k++){
                dx=u-(anchors.xpoints[k]>>1);dy=v-(anchors.ypoints[k]>>1);
                near=Math.min(near,(double)dx*dx+(double)dy*dy);
            }
            a[j+3]=(float)Math.exp(-near/32.);
        }
        return forward(a,n,n);
    }
    private static float[] pool(float[] a,int w,int h,int d){
        float[] z=new float[w*h*d/4];int k=0;
        for(int y=0;y<h;y+=2)for(int x=0;x<w;x+=2){
            int i=(y*w+x)*d,j=i+w*d;
            for(int c=0;c<d;c++,i++,j++)z[k++]=Math.max(Math.max(a[i],a[i+d]),Math.max(a[j],a[j+d]));
        }
        return z;
    }
    private static float[] up(float[] a,int da,float[] b,int db,int w,int h){
        float[] out=new float[w*h*(da+db)];
        for(int r=0;r<h;r++)for(int c=0;c<w;c++){
            int i=r*w+c,off=i*(da+db);
            System.arraycopy(a,i*da,out,off,da);
            System.arraycopy(b,((r/2)*(w/2)+c/2)*db,out,off+da,db);
        }
        return out;
    }
    private float[] conv(int layer,float[] a,int w,int h){
        int n=layer==0?inputs:INPUT[layer],m=OUTPUT[layer],size=layer==12?1:3,half=size/2;
        float[] kernel=weights[layer],base=bias[layer],out=new float[m*w*h];
        for(int y=0;y<h;y++){
            if((y&31)==0)Segments.interrupted();
            for(int x=0;x<w;x++){
                int idx=(y*w+x)*m;
                System.arraycopy(base,0,out,idx,m);
                for(int v=0;v<size;v++){
                    int row=y+v-half;
                    if(row<0||row>=h)continue;
                    int lo=Math.max(0,half-x),hi=Math.min(size,w+half-x);
                    int k=(v*size+lo)*n*m;
                    int j=(row*w+x+lo-half)*n,end=j+(hi-lo)*n;
                    for(;j<end;j++,k+=m){
                        float value=a[j];
                        if(value==0)continue;
                        if(m==6){
                            for(int p=0;p<6;p++)out[idx+p]+=value*kernel[k+p];
                        }else for(int p=0;p<m;p+=8){
                            int t=idx+p,b=k+p;
                            out[t]+=value*kernel[b];out[t+1]+=value*kernel[b+1];
                            out[t+2]+=value*kernel[b+2];out[t+3]+=value*kernel[b+3];
                            out[t+4]+=value*kernel[b+4];out[t+5]+=value*kernel[b+5];
                            out[t+6]+=value*kernel[b+6];out[t+7]+=value*kernel[b+7];
                        }
                    }
                }
                if(layer<12)for(int p=idx;p<idx+m;p++)if(out[p]<0)out[p]=0;
            }
        }
        return out;
    }
    float at(int channel,int x,int y){
        return value(maps[channel],nx,ny,x,y);
    }
    static float value(float[] z,int nx,int ny,int x,int y){
        int u=(x-1)>>1,v=(y-1)>>1;
        int left=Math.max(0,u),right=Math.min(nx-1,u+1),top=Math.max(0,v)*nx,bottom=Math.min(ny-1,v+1)*nx;
        float fx=(x&1)==1?.25f:.75f,fy=(y&1)==1?.25f:.75f;
        return (z[top+left]*(1-fx)+z[top+right]*fx)*(1-fy)+(z[bottom+left]*(1-fx)+z[bottom+right]*fx)*fy;
    }
}
