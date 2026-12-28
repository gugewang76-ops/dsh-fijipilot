package lens;

import ij.process.ImageProcessor;
import java.util.*;

/** Descriptors for adjacent labels. Only existing side-sharing boundaries are eligible. */
final class DenseMerge {
    static final class Pair {
        final int a,b;
        int x,y,n,anchor;
        long sumX,sumY;
        double value,squared;
        double[] features;
        Pair(int a,int b){this.a=a;this.b=b;}
    }
    private static final class Shape {
        int size,border;
        double x,y,xx,yy,xy,signal,squared;
        void add(int a,int b,double v){
            size++;x+=a;y+=b;xx+=(double)a*a;yy+=(double)b*b;xy+=(double)a*b;
            signal+=v;squared+=v*v;
        }
        double aspect(){
            double u=xx-x*x/size,v=yy-y*y/size,t=xy-x*y/size;
            return Math.hypot(u-v,2*t)/Math.max(.01,u+v);
        }
    }
    private static double cv(double sum,double squares,int n){
        return sum>0?Math.sqrt(Math.max(0,n*squares/(sum*sum)-1)):0;
    }
    static List<Pair> collect(int[] ids,int count,ImageProcessor ip,double low,double mean,double typical){
        int w=ip.getWidth(),h=ip.getHeight();
        Shape[] objects=new Shape[count+1];
        for(int j=1;j<=count;j++)objects[j]=new Shape();
        Map<Long,Pair> adjacent=new LinkedHashMap<>();
        for(int i=0;i<ids.length;i++){
            int id=ids[i];if(id<=0)continue;
            int x=i%w,y=i/w;
            double v=Math.min(5,(ip.getf(i)-low)/mean);
            Shape r=objects[id];r.add(x,y,v);
            for(int axis=0;axis<4;axis++){
                int pos=axis==0?(x==0?-1:i-1):axis==1?(x+1==w?-1:i+1):axis==2?i-w:i+w;
                if(pos<0 || pos>=ids.length){r.border++;continue;}
                int other=ids[pos];
                if(other==id)continue;
                r.border++;
                if(other==0 || id>other)continue;
                long key=((long)id<<32)+other;
                Pair pair=adjacent.get(key);
                if(pair==null){pair=new Pair(id,other);pair.anchor=i;adjacent.put(key,pair);}
                double local=.5*(v+Math.min(5,(ip.getf(pos)-low)/mean));
                pair.n++;pair.value+=local;pair.squared+=local*local;pair.sumX+=x;pair.sumY+=y;
            }
        }
        List<Pair> out=new ArrayList<>();
        for(Pair pair:adjacent.values()){
            Shape a=objects[pair.a],b=objects[pair.b];
            if(a.size>b.size){Shape t=a;a=b;b=t;}
            if(a.size<12 || a.size+b.size>25000 || pair.n<3)continue;
            double ax=a.x/a.size,ay=a.y/a.size,bx=b.x/b.size,by=b.y/b.size;
            double u=a.signal/a.size,v=b.signal/b.size,c=pair.value/pair.n;
            Shape joint=new Shape();
            joint.size=a.size+b.size;joint.x=a.x+b.x;joint.y=a.y+b.y;
            joint.xx=a.xx+b.xx;joint.yy=a.yy+b.yy;joint.xy=a.xy+b.xy;
            double r=Math.sqrt(joint.size);
            pair.x=Math.round(pair.sumX/(float)pair.n);pair.y=Math.round(pair.sumY/(float)pair.n);
            int center=ids[pair.y*w+pair.x];
            if(center!=pair.a && center!=pair.b){pair.x=pair.anchor%w;pair.y=pair.anchor/w;}
            pair.features=new double[]{
                Math.log(joint.size/600.),Math.log(joint.size/typical),a.size/(double)b.size,
                (a.border+b.border-2*pair.n)/r,joint.aspect(),a.aspect(),b.aspect(),
                Math.hypot(ax-bx,ay-by)/r,pair.n/Math.sqrt(a.size),pair.n/(double)a.border,
                cv(a.signal,a.squared,a.size),cv(b.signal,b.squared,b.size),u,v,c,
                (c+.05)/(.05+Math.min(u,v)),(c+.05)/(.05+Math.max(u,v)),
                cv(pair.value,pair.squared,pair.n)
            };
            out.add(pair);
        }
        return out;
    }
}
