package lens;

import java.util.*;
import static lens.Segments.check;

/** Instance proposals from the DAPI foreground and a second, compact centre.
 * All indices refer to this image. A connected island cannot be counted
 * merely because a different island has a nearby centre.
 */
final class MosaicRegions {
    static final int MAX=150000;
    static final class Settings {
        final float mask,mix,seed;
        final int minSeed,margin;
        Settings(float foreground,float radial,float threshold,int seedSize,int gap){
            mask=foreground;mix=radial;seed=threshold;minSeed=seedSize;margin=gap;
        }
    }
    static final class Part {
        final int[] pixels;
        final boolean clipped;
        final float average,edge,core,centre,peak,signal;
        final int anchor,width,height;
        final boolean seeded;
        int label;
        Part(int[] q,int count,boolean seeded,MosaicRegions p){
            this.seeded=seeded;
            int w=p.w,h=p.h,x0=w,x1=-1,y0=h,y1=-1,index=-1;
            float strongest=-1,max=0,centroid=0;double total=0,ring=0,inner=0;
            for(int i=0;i<count;i++){
                int k=q[i],x=k%w,y=k/w;
                x0=Math.min(x,x0);x1=Math.max(x,x1);y0=Math.min(y,y0);y1=Math.max(y,y1);
                total+=p.z[k];ring+=p.e[k];inner+=p.d[k];
                max=Math.max(max,p.z[k]);centroid=Math.max(centroid,p.c[k]);
                float strength=p.mix(k);
                if(strength>strongest||strength==strongest&&k<index){index=k;strongest=strength;}
            }
            width=x1-x0+1;height=y1-y0+1;
            clipped=x0==0||y0==0||x1==w-1||y1==h-1;
            average=(float)(total/count);edge=(float)(ring/count);core=(float)(inner/count);
            anchor=index;peak=strongest;signal=max;centre=centroid;
            pixels=Arrays.copyOf(q,count);Arrays.sort(pixels);
        }
    }
    private final int w,h,n;
    private final float[] z,e,d,c;
    private final Settings settings;
    private final int[] queue;
    MosaicRegions(int width,int height,float[][] maps,Settings s){
        w=width;h=height;n=w*h;z=maps[0];e=maps[1];d=maps[2];c=maps[3];settings=s;
        queue=new int[n];
    }
    private float mix(int i){return settings.mix*d[i]+(1f-settings.mix)*c[i];}
    /** 4-connected component. Mark seen on enqueue so there is at most one visit per pixel. */
    private int grow(int[] id,BitSet seen,int p){
        int size=1,k=id[p];queue[0]=p;seen.set(p);
        for(int j=0;j<size;j++){
            if((j&65535)==65535)Segments.interrupted();
            int i=queue[j],x=i%w;
            if(x>0&&id[i-1]==k&&!seen.get(i-1)){seen.set(i-1);queue[size++]=i-1;}
            if(x!=w-1&&id[i+1]==k&&!seen.get(i+1)){seen.set(i+1);queue[size++]=i+1;}
            if(i>=w&&id[i-w]==k&&!seen.get(i-w)){seen.set(i-w);queue[size++]=i-w;}
            if(i<n-w&&id[i+w]==k&&!seen.get(i+w)){seen.set(i+w);queue[size++]=i+w;}
        }
        return size;
    }
    private int[] makeSeeds(){
        int[] seeds=new int[n];
        for(int i=0;i<n;i++)if(z[i]>=settings.mask&&mix(i)>settings.seed)seeds[i]=-1;
        BitSet seen=new BitSet(n);
        int number=0;
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            if(seeds[i]!=-1)continue;
            int m=grow(seeds,seen,i);
            int v=m<settings.minSeed?0:++number;
            check(number<=MAX,"候选核过多，请裁小视野并核对 DAPI 通道");
            for(int j=0;j<m;j++)seeds[queue[j]]=v;
        }
        return seeds;
    }
    /** Exact squared Euclidean Voronoi assignment in linear time. For two
     * seeds at equal distance prefer smaller x then smaller y. Seedless
     * images have no assignments. Accumulate squares in long for thin images. */
    static int[] nearest(int[] seeds,int w,int h){
        int[] tmp=new int[w*h];Arrays.fill(tmp,-1);
        for(int x=0;x<w;x++){
            if((x&127)==0)Segments.interrupted();
            int old=-1;
            for(int y=0,j=x;y<h;y++,j+=w){
                if(seeds[j]>0)old=j;tmp[j]=old;
            }
            old=-1;
            for(int y=h-1,j=x+y*w;y>=0;y--,j-=w){
                if(seeds[j]>0)old=j;
                if(old>=0&&(tmp[j]<0||old-j<j-tmp[j]))tmp[j]=old;
            }
        }
        int[] site=new int[w];long[] start=new long[w],cost=new long[w];
        for(int y=0;y<h;y++){
            if((y&63)==0)Segments.interrupted();
            int count=0;
            for(int x=0;x<w;x++){
                int k=tmp[y*w+x];if(k<0)continue;
                long dy=y-k/w,v=(long)x*x+dy*dy,s=Long.MIN_VALUE;
                while(count>0){
                    int t=count-1;
                    s=1+Math.floorDiv(v-cost[t],2L*(x-site[t]%w));
                    if(s>start[t])break;
                    count--;
                }
                start[count]=count==0?Long.MIN_VALUE:s;
                site[count]=k;cost[count]=v;count++;
            }
            int m=0;
            for(int x=0;x<w;x++){
                // Multiple sites may already have been overtaken to the left of x=0.
                while(m+1<count&&start[m+1]<=x)m++;
                tmp[y*w+x]=count==0?0:seeds[site[m]];
            }
        }
        return tmp;
    }
    private BitSet boundaries(int[] a){
        BitSet omit=new BitSet(n);
        if(settings.margin==0)return omit;
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            if(a[i]==0)continue;
            int x=i%w,y=i/w;
            for(int j=Math.max(0,y-1);j<=Math.min(h-1,y+1);j++){
                boolean stop=false;
                for(int u=Math.max(0,x-1);u<=Math.min(w-1,x+1);u++){
                    int k=j*w+u;
                    if(a[k]!=0&&a[k]!=a[i]&&(settings.margin==2||a[i]>a[k])){
                        omit.set(i);stop=true;break;
                    }
                }
                if(stop)break;
            }
        }
        return omit;
    }
    List<Part> parts(){
        int[] seeds=makeSeeds(),id=nearest(seeds,w,h);
        for(int i=0;i<n;i++)if(z[i]<settings.mask)id[i]=0;
        BitSet omit=boundaries(id);
        for(int i=omit.nextSetBit(0);i>=0;i=omit.nextSetBit(i+1))id[i]=0;
        // Only the largest still-connected piece containing one of the
        // originating seed pixels can represent a given seed.
        int max=0;
        for(int i:seeds)if(i>max)max=i;
        Part[] bySeed=new Part[max+1];
        BitSet seen=new BitSet(n);
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            int k=id[i];
            if(k==0||seen.get(i))continue;
            int size=grow(id,seen,i);
            if(size<4||bySeed[k]!=null&&bySeed[k].pixels.length>=size)continue;
            for(int j=0;j<size;j++)if(seeds[queue[j]]==k){
                bySeed[k]=new Part(queue,size,true,this);break;
            }
        }
        List<Part> parts=new ArrayList<>();
        BitSet taken=new BitSet(n);
        for(Part p:bySeed)if(p!=null){
            parts.add(p);for(int k:p.pixels)taken.set(k);
        }
        // A separate, less stringent pass finds entirely unassigned islands.
        // No pixels compete with, shrink or move previously allocated nuclei.
        seen.clear();
        for(int i=0;i<n;i++)id[i]=!taken.get(i)&&!omit.get(i)&&z[i]>=.34f?1:0;
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            if(id[i]==0||seen.get(i))continue;
            int count=grow(id,seen,i);if(count<16)continue;
            boolean plausible=false;
            for(int j=0;j<count;j++)if(mix(queue[j])>=.20f){plausible=true;break;}
            if(!plausible)continue;
            check(parts.size()<MAX,"未计入的候选过多，请核对通道或裁小视野");
            parts.add(new Part(queue,count,false,this));
        }
        return parts;
    }
}
