package lens;

import java.util.*;
import static lens.Segments.check;

/** Spatial peaks on the inference grid. All pixel ownership is decided at native
 * resolution. A faint reserve patch may occupy unclaimed space only. */
final class ScaleRegions {
    static final class Settings {
        final float level,cut,edge,blend;
        final double sigma,separation;
        final int exclusion;
        Settings(float level,float cut,int exclusion,float edge,float blend,double sigma){
            this(level,cut,exclusion,edge,blend,sigma,.56);
        }
        Settings(float level,float cut,int exclusion,float edge,float blend,double sigma,double separation){
            this.separation=separation;
            this.level=level;this.cut=cut;this.exclusion=exclusion;this.edge=edge;
            this.blend=blend;this.sigma=sigma;
        }
    }
    static final class Part {
        final int anchor;
        final double peak;
        final boolean reserve;
        int[] pixels;
        int size,core,x0=Integer.MAX_VALUE,y0=Integer.MAX_VALUE,x1,y1,perimeter,adjacent;
        double support,shade,radial;
        boolean clipped;
        int id;
        Part(int at,double heat,boolean faint){anchor=at;peak=heat;reserve=faint;}
        int width(){return x1-x0+1;}
        int height(){return y1-y0+1;}
        double shape(){return (double)perimeter*perimeter/size;}
        double box(){return size/(double)(width()*height());}
        double aspect(){return Math.min(width(),height())/(double)Math.max(width(),height());}
        double fraction(){return core/(double)size;}
        double[] features(double rank){
            return new double[]{rank,size,width(),height(),core,width()*height(),perimeter,adjacent,
                9*peak-2,1.5*aspect(),18*box(),3*radial,6*shade,10*support-8,clipped?1:0,fraction(),Math.min(1,shape()/100)};
        }
    }
    final ScaleMap m;
    final int w,h,n;
    final int[] ids;
    final Settings s;
    final float[] cell,border,depth,nuc;
    final ArrayList<Part> found=new ArrayList<>();
    ScaleRegions(ScaleMap input,Settings settings){
        m=input;w=m.w;h=m.h;n=m.n;s=settings;
        ids=new int[n];
        cell=m.full(0);border=m.full(1);depth=m.full(m.paired?3:2);nuc=m.paired?m.full(2):null;
    }
    private float[] heat(){
        float[] z=new float[m.nx*m.ny];
        float[] c=m.scores[m.paired?4:3],d=m.scores[m.paired?3:2],b=m.scores[1];
        for(int i=0;i<z.length;i++)z[i]=(s.blend*c[i]+(1-s.blend)*d[i])*(1-.35f*b[i]);
        return CompactNuclei.blur(z,m.nx,m.ny,s.sigma,(int)Math.ceil(3*s.sigma),false,true);
    }
    // A stronger centre nearby suppresses a second peak only when the path
    // to it also lacks a plausible membrane or a trough in the interior map.
    private boolean separates(int j,int i){
        int dx=i%m.nx-j%m.nx,dy=i/m.nx-j/m.nx;
        int length=Math.max(Math.abs(dx),Math.abs(dy));
        if(length<=2)return false;
        double edge=0,trough=0;
        for(int a=1;a<length;a++){
            int k=j+Math.round(dy*(a/(float)length))*m.nx+Math.round(dx*(a/(float)length));
            edge=Math.max(edge,m.scores[1][k]);
            trough=Math.max(trough,1.-m.scores[2][k]);
        }
        return .64*edge+.36*trough>=s.separation;
    }
    private boolean maximum(float[] score,int j){
        int x=j%m.nx,y=j/m.nx,r=s.exclusion;
        for(int v=Math.max(0,y-r);v<=Math.min(m.ny-1,y+r);v++)
            for(int u=Math.max(0,x-r);u<=Math.min(m.nx-1,x+r);u++){
                int k=v*m.nx+u;
                if(score[k]>score[j]||score[k]==score[j]&&k<j){
                    if(!m.brightMembrane||!separates(j,k))return false;
                }
            }
        return true;
    }
    private int anchor(int j){
        int x0=(j%m.nx)*m.stride,y0=(j/m.nx)*m.stride;
        int best=y0*w+x0;
        for(int y=y0;y<Math.min(h,y0+m.stride);y++)for(int x=x0;x<Math.min(w,x0+m.stride);x++){
            int i=y*w+x;
            if(cell[i]>cell[best])best=i;
        }
        return best;
    }
    private void seeds(float[] score,SeedCells.Heap heap,boolean reserve){
        float cutoff=reserve?(m.paired?.16f:.14f):s.cut;
        for(int j=0;j<score.length;j++){
            if((j&65535)==0)Segments.interrupted();
            if(score[j]<cutoff||!maximum(score,j))continue;
            int at=anchor(j);
            if(ids[at]!=0||cell[at]<(reserve?s.level*.75f:s.level))continue;
            check(found.size()<100000,"超过 10 万个候选，请裁小视野或核对通道");
            found.add(new Part(at,score[j],reserve));
            ids[at]=found.size();heap.offer(at,0);
        }
    }
    private float penalty(int j){
        float d=1-depth[j];
        return 1+s.edge*border[j]*border[j]+3*d*d+2*(1-cell[j]);
    }
    private void fill(SeedCells.Heap heap,float level){
        int steps=0;
        while(heap.n>0){
            if((steps++&16383)==0)Segments.interrupted();
            int i=heap.pop(),x=i%w,y=i/w;
            float base=heap.cost[i],start=penalty(i);
            for(int v=Math.max(0,y-1);v<=Math.min(h-1,y+1);v++)
                for(int u=Math.max(0,x-1);u<=Math.min(w-1,x+1);u++){
                    int j=v*w+u;
                    if(heap.slot[j]<0||cell[j]<level)continue;
                    float cost=base+(start+penalty(j))*(x!=u&&y!=v?1.41421356f:1f);
                    if(heap.slot[j]==0||cost<heap.cost[j]){
                        ids[j]=ids[i];heap.offer(j,cost);
                    }
                }
        }
    }
    private void tally(Part p,int other,int id){
        if(other==id)return;
        p.perimeter++;
        if(other!=0&&!found.get(other-1).reserve)p.adjacent++;
    }
    List<Part> parts(){
        float[] z=heat();
        SeedCells.Heap heap=new SeedCells.Heap(new int[n]);
        seeds(z,heap,false);fill(heap,s.level);
        // The same heap remembers finalized pixels. Do not reallocate even
        // a single counted pixel when suggesting an omitted object.
        seeds(z,heap,true);fill(heap,s.level*.75f);
        for(int i:ids)if(i>0)found.get(i-1).size++;
        for(Part p:found){p.pixels=new int[p.size];p.size=0;}
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            int id=ids[i];
            if(id==0)continue;
            Part p=found.get(id-1);int x=i%w,y=i/w;
            p.pixels[p.size++]=i;
            if(!m.paired||nuc[i]>=.50f)p.core++;
            p.support+=cell[i];p.radial+=depth[i];
            p.shade+=m.paired?m.stain.z[(y/2)*m.iw+x/2]:Math.max(0,m.nuclear.z[i]);
            p.x0=Math.min(p.x0,x);p.x1=Math.max(p.x1,x);
            p.y0=Math.min(p.y0,y);p.y1=Math.max(p.y1,y);
            if(x==0||x==w-1||y==0||y==h-1)p.clipped=true;
            tally(p,x==0?0:ids[i-1],id);tally(p,x==w-1?0:ids[i+1],id);
            tally(p,y==0?0:ids[i-w],id);tally(p,y==h-1?0:ids[i+w],id);
        }
        for(Part p:found){
            check(p.size>0&&Arrays.binarySearch(p.pixels,p.anchor)>=0,"中心与轮廓不一致，请核对信号");
            p.support/=p.size;p.radial/=p.size;p.shade/=p.size;
        }
        return found;
    }
}
