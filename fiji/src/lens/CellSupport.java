package lens;
import java.util.*;

/** Field-normalized geometry, nuclear alignment and marker support of a candidate.
 * No coordinates, specimen names or reference images become model inputs. */
final class CellSupport {
    static final int DIM=44;
    private static final class Moments{
        int n,outer,contacts,brightCore,components,biggest,next;
        double sx,sy,xx,xy,yy,nx,ny,fx,fy,coreMax,total,spread,body,bodyOut,nuOut,edge;
    }
    private final Moments[] moments;
    private final int typical;
    private final double cell,fieldNuclei,density;
    CellSupport(CellRegions z,int[] ids,BitSet core,SeedCells.Plane nucleus,SeedCells.Plane body,
                int typical,int[] queue){
        this.typical=Math.max(1,typical);
        int count=z.candidates.size(),w=z.w,h=z.h;
        moments=new Moments[count];
        int[] sizes=new int[count];
        for(int i=1;i<count;i++){
            moments[i]=new Moments();
            sizes[i]=z.candidates.get(i).area;
        }
        Arrays.sort(sizes);
        cell=Math.max(1,sizes[count/2]);density=(count-1)*361920./ids.length;
        fieldNuclei=core.cardinality()/(double)ids.length;
        double ng=Math.max(.01,nucleus.gate-nucleus.base),bg=Math.max(.01,body.gate-body.base);
        BitSet seen=new BitSet(ids.length);
        for(int i=0;i<ids.length;i++){
            if((i&65535)==0)Segments.interrupted();
            int id=ids[i];if(id<=0)continue;
            Moments m=moments[id];
            int x=i%w,y=i/w;
            double v=Math.max(0,Math.min(6,(nucleus.values[i]-nucleus.base)/ng));
            double b=Math.max(0,Math.min(6,(body.values[i]-body.base)/bg));
            m.sx+=x;m.sy+=y;m.xx+=x*(double)x;m.xy+=x*(double)y;m.yy+=y*(double)y;
            m.total+=v;m.spread+=v*v;m.coreMax=Math.max(v,m.coreMax);
            m.body+=b;m.fx+=b*x;m.fy+=b*y;
            if(core.get(i)){
                m.nx+=x;m.ny+=y;m.n++;
                if(b>=.8)m.brightCore++;
                if(!seen.get(i)){
                    int tail=1;queue[0]=i;seen.set(i);
                    for(int j=0;j<tail;j++){
                        int k=queue[j],cx=k%w,cy=k/w;
                        for(int y1=Math.max(0,cy-1);y1<=Math.min(h-1,cy+1);y1++)
                            for(int x1=Math.max(0,cx-1);x1<=Math.min(w-1,cx+1);x1++){
                                int u=y1*w+x1;
                                if(ids[u]==id&&core.get(u)&&!seen.get(u)){seen.set(u);queue[tail++]=u;}
                            }
                    }
                    if(tail>=Math.max(6,typical*.10))m.components++;
                    if(tail>m.biggest){m.next=m.biggest;m.biggest=tail;}else if(tail>m.next)m.next=tail;
                }
            }
            for(int off=0;off<4;off++){
                int j=off==0?(x>0?i-1:-1):off==1?(x<w-1?i+1:-1):off==2?i-w:i+w;
                if(j<0||j>=ids.length){m.outer++;continue;}
                if(ids[j]==id)continue;
                m.outer++;
                if(ids[j]!=0)m.contacts++;
                m.bodyOut+=Math.max(0,Math.min(6,(body.values[j]-body.base)/bg));
                m.nuOut+=Math.max(0,Math.min(6,(nucleus.values[j]-nucleus.base)/ng));
                m.edge+=z.at(5,x,y);
            }
        }
    }
    double[] vector(CellRegions.Candidate c){
        Moments m=moments[c.id];double n=Math.max(1,c.area),d=Math.sqrt(n);
        double x=m.sx/n,y=m.sy/n,xx=m.xx/n-x*x,xy=m.xy/n-x*y,yy=m.yy/n-y*y;
        double cx=m.n>0?m.nx/m.n:x,cy=m.n>0?m.ny/m.n:y;
        double px=m.body>0?m.fx/m.body:x,py=m.body>0?m.fy/m.body:y;
        double edge=Math.max(1,m.outer);
        double[] shape={n/cell,n/typical,m.n/(double)typical,m.n>0?(double)m.brightCore/m.n:0,m.coreMax,
            m.total/n,Math.max(0,m.spread/n-m.total*m.total/(n*n)),m.body/n,
            Math.hypot(cx-x,cy-y)/d,Math.hypot(c.x-x,c.y-y)/d,Math.hypot(cx-c.x,cy-c.y)/d,
            Math.hypot(px-cx,py-cy)/d,Math.hypot(px-x,py-y)/d,
            edge/d,m.contacts/edge,m.bodyOut/edge,m.nuOut/edge,m.edge/edge,
            (xx+yy)/n,Math.hypot(xx-yy,2*xy)/Math.max(.01,xx+yy),m.components,
            m.biggest/(1.+m.n),m.next/(1.+m.biggest),density,fieldNuclei,cell,typical};
        double[] out=Arrays.copyOf(c.features(),DIM);
        if(shape.length+17!=DIM)throw new IllegalArgumentException("复核维度异常");
        System.arraycopy(shape,0,out,17,shape.length);
        return out;
    }
}
