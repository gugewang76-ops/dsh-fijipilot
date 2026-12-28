package lens;

import ij.process.ImageProcessor;
import java.util.*;

/** Image evidence across a proposed interface. Only transient statistics.
 * The reference annotation, experiment name and file name are never inputs. */
final class ContactEvidence {
    static final int DIM=80;
    final ContactMap map;
    final int w,h;
    final ImageProcessor nu,body;
    final double typical,gate,bgate;
    final BitSet band,left,seen;
    final int[] parts;
    final double[] prior;
    final int[] area;
    final int[] labels;
    ContactEvidence(Analysis a,int[] ids,ReviewProfile.Field field){
        w=a.gray.getWidth();h=a.gray.getHeight();
        this.labels=ids;
        map=a.cellOutput.contact;
        nu=CellPlan.reference(a,true);
        body=field.body;typical=field.typical;
        gate=Math.max(.00001,ReviewProfile.Field.value(a.cellOutput.summary,"seedNuclearGate",1));
        bgate=field.gate;
        band=new BitSet(ids.length);left=new BitSet(ids.length);seen=new BitSet(ids.length);
        // After manual edits, labels may have changed. Do not transfer a prior across a changed contour.
        int count=a.result.rows.size();
        area=new int[count+1];prior=new double[count+1];
        Arrays.fill(prior,.5);
        for(int id:ids)area[id]++;
        for(CellCheck q:a.cellOutput.checks){
            if(q.id<1)continue;
            int id=ids[q.x+q.y*w];
            if(id<1)continue;
            String tag=a.result.rows.get(id-1).get("cellReview");
            if("review".equals(tag)||"higher_support".equals(tag))prior[id]=q.rank;
        }
        int[] counts=area.clone();if(count>0)counts[0]=0;
        Arrays.sort(counts);
        parts=new int[Math.min(ids.length,Math.max(1,counts[count]+(count>1?counts[count-1]:0)))];
    }
    static double ratio(double a,double b){return Math.min(a,b)/Math.max(.0001,Math.max(a,b));}
    final class Side{
        double x,y,nx,ny,total,peak,power,signal,bmax,skin,edge;
        int core,bright;
        double cx,cy,momentum,fg,depth,offset,confidence,maxPeak,mass;
        final int n;
        Side(int[] indices,boolean first){
            n=indices.length;
            for(int k:indices){
                int px=k%w,py=k/w;
                if(first)left.set(k);
                if(map!=null){
                    int t=map.index(px,py);
                    double u=px+map.dx(t),v=py+map.dy(t);
                    double center=map.center(t);
                    maxPeak=Math.max(maxPeak,center);
                    mass+=Math.max(0,center-.30);
                    cx+=u;cy+=v;momentum+=u*u+v*v;
                    fg+=map.fg(t);depth+=map.depth(t);confidence+=map.edge(t);
                }
                double f=nu.getf(k)/gate,b=body.getf(k)/bgate;
                x+=px;y+=py;
                if(px==0||py==0||px==w-1||py==h-1)edge++;
                total+=f;peak=Math.max(peak,f);
                if(f>=1){
                    band.set(k);nx+=px;ny+=py;core++;power+=Math.min(f-1,4);
                    if(f>=1.4)bright++;
                }
                signal+=b;bmax=Math.max(bmax,b);
                if(f<1)skin+=Math.max(0,b-1);
            }
            if(core>0){nx/=core;ny/=core;}
            cx/=n;cy/=n;fg/=n;depth/=n;confidence/=n;
            offset=Math.sqrt(Math.max(0,momentum/n-cx*cx-cy*cy));
            x/=n;y/=n;total/=n;signal/=n;skin/=Math.max(1,n-core);
        }
    }
    double[] describe(BoundaryAdvisor.Hint q){
        Side a=new Side(q.first,true),b=new Side(q.second,false);
        int contact=0,nb=0,cross=0;
        double f=0,g=0,peak=0,cmax=0;
        double edgeAt=0,depthAt=0,fgAt=0,centerAt=0,stretch=0,jump=0;
        for(int k:q.second)for(int m=0;m<4;m++){
            int j=m==0?(k%w==0?-1:k-1):m==1?(k%w==w-1?-1:k+1):m==2?k-w:k+w;
            if(j<0||j>=labels.length||!left.get(j))continue;
            double nn=.5*(nu.getf(k)+nu.getf(j))/gate;
            double bc=.5*(body.getf(k)+body.getf(j))/bgate;
            if(map!=null){
                int l=map.index(j%w,j/w),r=map.index(k%w,k/w);
                edgeAt+=.5*(map.edge(l)+map.edge(r));
                depthAt+=.5*(map.depth(l)+map.depth(r));
                fgAt+=.5*(map.fg(l)+map.fg(r));
                centerAt+=.5*(map.center(l)+map.center(r));
                double dx=map.dx(l)-map.dx(r),dy=map.dy(l)-map.dy(r);
                stretch+=Math.hypot(dx,dy);
                jump+=Math.abs(dx*(k%w-j%w)+dy*(k/w-j/w));
            }
            contact++;if(nn>=1)nb++;
            if(band.get(k)&&band.get(j))cross++;
            f+=nn;g+=bc;peak=Math.max(peak,nn);cmax=Math.max(cmax,bc);
        }
        f/=Math.max(1,contact);g/=Math.max(1,contact);
        // Restrict connected nuclear components to the union of these two pieces.
        int maxL=0,maxR=0,joined=0,complete=0;
        for(int[] pixels:new int[][]{q.first,q.second}){
            for(int k:pixels){
                if(!band.get(k)||seen.get(k))continue;
                int m=0,n=1,l=0;
                parts[0]=k;seen.set(k);
                while(m<n){
                    int i=parts[m++],x=i%w,y=i/w;
                    if(left.get(i))l++;
                    for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)
                        for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++){
                            int p=xx+yy*w;
                            if(band.get(p)&&!seen.get(p)){seen.set(p);parts[n++]=p;}
                        }
                }
                int r=n-l;
                if(n>=Math.max(5,.12*typical))complete++;
                if(l>maxL)maxL=l;
                if(r>maxR)maxR=r;
                joined=Math.max(joined,Math.min(l,r));
            }
        }
        for(int[] ps:new int[][]{q.first,q.second})for(int i:ps){left.clear(i);band.clear(i);seen.clear(i);}
        double t=Math.max(1,contact);
        double d=Math.sqrt(typical),lo=Math.min(a.core,b.core);
        double ls=prior[labels[q.first[0]]],rs=prior[labels[q.second[0]]];
        double[] x={
            q.split?1:0,Math.min(ls,rs),Math.max(ls,rs),
            Math.min(a.n,b.n)/typical,Math.max(a.n,b.n)/typical,
            ratio(a.power,b.power),Math.min(a.bright,b.bright)/typical,
            Math.min(a.peak,b.peak),Math.max(a.peak,b.peak),ratio(a.peak,b.peak),
            Math.min(a.total,b.total),Math.max(a.total,b.total),ratio(a.total,b.total),
            Math.min(a.skin,b.skin),Math.max(a.skin,b.skin),ratio(a.bmax,b.bmax),
            f,g,peak,cmax,nb/(double)Math.max(1,contact),cross/(double)Math.max(1,contact),
            f/Math.max(.01,Math.min(a.total,b.total)),g/Math.max(.01,Math.min(a.signal,b.signal)),
            Math.min(maxL,maxR)/typical,Math.max(maxL,maxR)/typical,joined/Math.max(1,lo),
            Math.min(4,complete),Math.hypot(a.x-b.x,a.y-b.y)/d,
            lo>0?Math.hypot(a.nx-b.nx,a.ny-b.ny)/d:0,
            (a.edge+b.edge)/d,contact/d,q.split&&q.cut.guided?1:0,
            map==null?0:1,
            Math.hypot(a.cx-b.cx,a.cy-b.cy)/d,Math.min(a.offset,b.offset)/d,Math.max(a.offset,b.offset)/d,
            Math.min(a.maxPeak,b.maxPeak),Math.max(a.maxPeak,b.maxPeak),
            Math.min(a.mass,b.mass)/typical,Math.max(a.mass,b.mass)/typical,
            edgeAt/t*.5+6,depthAt/t+.25,fgAt/t*.5+6,centerAt/t+.25,stretch/t/d,jump/t/d,
            (a.depth+b.depth)*.5-depthAt/t+2,(2*edgeAt/t-a.confidence-b.confidence)*.25+6,
            Math.min(a.fg,b.fg)*.5+6,Math.max(a.fg,b.fg)*.5+6,
            Math.min(a.depth,b.depth)+.25,Math.max(a.depth,b.depth)+.25,
            ratio(a.mass,b.mass)
        };
        if(x.length+q.cue.length!=DIM)throw new IllegalStateException("分合复核特征不完整");
        double[] out=new double[DIM];
        for(int i=0;i<q.cue.length;i++)out[i]=q.cue[i];
        for(int j=0;j<x.length;j++)out[j+q.cue.length]=Math.max(0,Math.min(12,x[j]));
        return out;
    }
}