package lens;

import java.util.*;
import static lens.Segments.check;

/** Separate connected islands by multiple interior peaks. Pixels cannot jump
 * over background and each kept region is connected to its own centre. */
final class ShoreRegions {
    static final int MIN=100,MIN_CORE=14;
    static final float FOREGROUND=.59f,CENTRE=.47f;
    static final class Part {
        final int[] pixels;
        final int id,seeds;
        final double[] info;
        final double rank;
        final int position;
        Part(int[] pixels,int id,int seeds,int position,double[] info,double rank){
            this.pixels=pixels;this.id=id;this.seeds=seeds;this.info=info;this.rank=rank;this.position=position;
        }
    }
    private static final class Quality {
        static final EvidenceForest FOREST=new EvidenceForest("prospc-quality-2.bin",53);
    }
    private final ShoreMap map;
    private final int w,h,n;
    final int[] labels;
    private final int[] queue;
    private final List<int[]> points=new ArrayList<>();
    private final List<Integer> heads=new ArrayList<>();
    private long work;
    private final float cut,center;
    ShoreRegions(ShoreMap map,int[] queue){this(map,queue,FOREGROUND,CENTRE);}
    ShoreRegions(ShoreMap map,int[] queue,float cut,float center){
        this.map=map;w=map.w;h=map.h;n=map.n;this.queue=queue;this.cut=cut;this.center=center;
        check(queue!=null&&queue.length>=n,"缺少定位工作区");
        labels=new int[n];
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            if(map.at(0,i)>cut)labels[i]=-1;
        }
        for(int i=0;i<n;i++)if(labels[i]==-1){
            int size=flood(labels,w,i,-1,0,queue);
            if(size>=MIN)split(size);
        }
    }
    private static int flood(int[] a,int w,int i,int find,int paint,int[] list){
        list[0]=i;a[i]=paint;int size=1;
        for(int k=0;k<size;k++){
            if((k&65535)==0)Segments.interrupted();
            int p=list[k],x=p%w;
            if(p>=w&&a[p-w]==find){a[p-w]=paint;list[size++]=p-w;}
            if(x>0&&a[p-1]==find){a[p-1]=paint;list[size++]=p-1;}
            if(x<w-1&&a[p+1]==find){a[p+1]=paint;list[size++]=p+1;}
            if(p+w<a.length&&a[p+w]==find){a[p+w]=paint;list[size++]=p+w;}
        }
        return size;
    }
    private void keep(int[] ps,int cores){
        check(points.size()<65534,"候选数过多，请按视野裁剪后核对标记通道");
        points.add(ps);heads.add(cores);
        for(int p:ps)labels[p]=points.size();
    }
    private void split(int size){
        int x0=w,x1=-1,y0=h,y1=-1;
        for(int i=0;i<size;i++){
            int p=queue[i],x=p%w,y=p/w;
            x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
        }
        int u=x1-x0+1,v=y1-y0+1;
        work+=(long)(u+12)*(v+12);
        check(work<20L*n+1000000,"区域交叠过多，请检查原图或分块处理");
        int[] sites=new int[u*v];
        Arrays.fill(sites,-2);
        for(int i=0;i<size;i++){
            int p=queue[i],k=(p/w-y0)*u+(p%w-x0);
            sites[k]=map.center(p)>center?-1:0;
        }
        int[] buf=new int[size],sources=new int[size/MIN_CORE+1];
        int count=0;
        for(int k=0;k<sites.length;k++)if(sites[k]==-1){
            int m=flood(sites,u,k,-1,count+1,buf);
            if(m>=MIN_CORE)sources[++count]=k;
            else for(int j=0;j<m;j++)sites[buf[j]]=0;
        }
        if(count<2){keep(Arrays.copyOf(queue,size),count);return;}
        int[] near=MosaicRegions.nearest(sites,u,v);
        for(int i=0;i<near.length;i++)if(sites[i]==-2)near[i]=0;
        for(int j=1;j<=count;j++){
            int m=flood(near,u,sources[j],j,0,buf);
            if(m<MIN)continue;
            int[] pts=new int[m];
            for(int i=0;i<m;i++)pts[i]=(buf[i]/u+y0)*w+buf[i]%u+x0;
            keep(pts,count);
        }
    }
    List<Part> parts(){
        List<Part> out=new ArrayList<>();
        for(int i=0;i<points.size();i++)out.add(describe(i+1,points.get(i),heads.get(i)));
        return out;
    }
    private static final class Stats {
        double sum,sq,peak;
        void add(double v){sum+=v;sq+=v*v;peak=Math.max(peak,v);}
        double avg(int n){return sum/n;}
        double sd(int n){double a=avg(n);return Math.sqrt(Math.max(0.,sq/n-a*a));}
    }
    private Part describe(int id,int[] pts,int seeds){
        int size=pts.length,x0=w,y0=h,x1=0,y1=0,at=pts[0],per=0;
        double best=-1,mx=0,my=0;
        Stats[] s=new Stats[7];for(int i=0;i<s.length;i++)s[i]=new Stats();
        double[] f=new double[53];
        for(int j=0;j<size;j++){
            if((j&65535)==0)Segments.interrupted();
            int a=pts[j],x=a%w,y=a/w;mx+=x;my+=y;
            x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
            per+=4;if(x>0&&labels[a-1]==id)per-=2;if(y>0&&labels[a-w]==id)per-=2;
            double fg=map.at(0,a),e=map.at(1,a),nu=map.at(2,a),d=map.at(3,a),c=map.at(4,a);
            double score=map.center(a);
            if(score>best||(score==best&&a<at)){best=score;at=a;}
            s[0].add(fg);s[1].add(e);s[2].add(nu);s[3].add(d);s[4].add(c);
            if(fg>.87)f[17]++;if(nu>.5)f[20]++;
            double a0=map.nuclear.v[a],a1=map.stain.v[a];
            for(int channel=0;channel<=1;channel++){
                double v=channel==0?a0:a1;s[5+channel].add(v);int b=25+9*channel;
                if(v>.10)f[b+3]++;if(v>.32)f[b+4]++;if(v>.56)f[b+5]++;if(v>.81)f[b+6]++;
            }
            f[43]+=a0*a1;if(a1>.20&&a0>.22)f[44]++;if(a1>.14&&a0<.12)f[45]++;
            f[46]+=a1*nu;f[47]+=a1*(1.-nu);f[48]+=a0*nu;f[49]+=a0*(1.-nu);
            f[50]+=a1*e;f[51]+=a1*d;f[52]+=a0*d;
        }
        mx/=size;my/=size;
        double xx=0,yy=0,xy=0,far=0;
        for(int a:pts){
            double x=a%w-mx,y=a/w-my;
            xx+=x*x;yy+=y*y;xy+=x*y;far=Math.max(far,x*x+y*y);
        }
        int bw=x1-x0+1,bh=y1-y0+1;
        f[0]=size;f[1]=s[0].avg(size);f[2]=best;f[3]=s[4].peak;f[4]=s[3].peak;
        f[5]=s[2].peak;f[6]=seeds;f[7]=(.5*f[1]+.29*f[2]+.21*f[3])*(seeds==0?.975:1.);f[8]=s[1].avg(size);
        f[9]=(double)size/(bw*bh);f[10]=(double)Math.max(bw,bh)/Math.min(bw,bh);
        f[11]=(xx+yy)/size/size;f[12]=Math.hypot(yy-xx,2*xy)/(xx+yy+1.e-6*size);f[13]=(double)per*per/size;
        f[14]=Math.sqrt(far/size);f[15]=(x0==0||y0==0||x1+1==w||y1+1==h)?1:0;
        f[16]=s[0].sd(size);f[17]/=size;f[18]=s[1].sd(size);f[19]=s[2].avg(size);f[20]/=size;
        f[21]=s[3].avg(size);f[22]=s[3].sd(size);f[23]=s[4].avg(size);f[24]=s[4].sd(size);
        for(int c=0;c<2;c++){
            int b=25+9*c,count=0;double mean=0;
            float[] plane=c==0?map.nuclear.v:map.stain.v;
            for(int y=Math.max(0,y0-6);y<=Math.min(h-1,y1+6);y++)
                for(int x=Math.max(0,x0-6);x<=Math.min(w-1,x1+6);x++){
                    int i=y*w+x;if(labels[i]==0){count++;mean+=plane[i];}
                }
            mean/=Math.max(1,count);
            f[b]=s[5+c].avg(size);f[b+1]=s[5+c].sd(size);f[b+2]=s[5+c].peak;
            for(int i=b+3;i<=b+6;i++)f[i]/=size;
            f[b+7]=mean;f[b+8]=(f[b]+.02)/(mean+.02);
        }
        for(int i=43;i<53;i++)f[i]/=size;
        for(double value:f)check(Double.isFinite(value),"轮廓复核特征异常");
        return new Part(pts,id,seeds,at,f,Quality.FOREST.score(f));
    }
}
