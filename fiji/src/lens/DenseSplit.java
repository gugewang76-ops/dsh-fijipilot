package lens;

import ij.ImagePlus;
import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.util.*;

/** Secondary search for a missed boundary inside a measured nucleus. */
final class DenseSplit {
    static final int FEATURES=18;
    static final class Cut {
        final int id;
        final double[] feature=new double[FEATURES];
        int x,y;
        boolean guided;
        double dx,dy,limit;
        double cost=Double.POSITIVE_INFINITY;
        Cut(int id){this.id=id;}
        boolean right(int x,int y){return x*dx+y*dy>=limit;}
    }

    private static final int ANGLES=12;
    private static final double[] FX=new double[ANGLES],FY=new double[ANGLES];
    static{
        for(int i=0;i<ANGLES;i++){
            FX[i]=Math.cos(Math.PI*i/ANGLES);FY[i]=Math.sin(Math.PI*i/ANGLES);
        }
    }
    private final ImageProcessor ip;
    private final int w,h;
    private final int[] ids,offset,positions;
    private final double low,mean,typical;
    private final int minimum;
    DenseSplit(ImageProcessor ip,int[] ids,double low,int count,int minimum){
        this.ip=ip;this.ids=ids;this.w=ip.getWidth();this.h=ip.getHeight();
        this.low=low;this.minimum=Math.max(1,minimum);
        int[] sizes=new int[count+1];
        double signal=0;
        for(int i=0;i<ids.length;i++)if(ids[i]!=0){
            sizes[ids[i]]++;signal+=ip.getf(i)-low;
        }
        offset=new int[count+2];
        for(int i=1;i<=count;i++)offset[i+1]=offset[i]+sizes[i];
        positions=new int[offset[count+1]];
        int[] pointer=offset.clone();
        for(int i=0;i<ids.length;i++)if(ids[i]!=0)positions[pointer[ids[i]]++]=i;
        Arrays.sort(sizes);
        typical=Math.max(1,sizes[(count+1)/2]);mean=signal/Math.max(1,positions.length);
    }
    private double excess(int i){
        return mean>0 && Double.isFinite(mean)?Math.min(5,Math.max(0,(ip.getf(i)-low)/mean)):0;
    }
    private static double clamp(double q){return Math.max(0,Math.min(5,q));}

    int[] pixels(int id){return Arrays.copyOfRange(positions,offset[id],offset[id+1]);}
    int count(int id){return offset[id+1]-offset[id];}

    Cut candidate(int id){
        int start=offset[id],end=offset[id+1],n=end-start;
        if(n<2L*minimum || n<60 || n>25000)return null;
        double x=0,y=0,xx=0,yy=0,xy=0,total=0,squares=0;
        int border=0,touch=0,x0=w,y0=h,x1=0,y1=0;
        for(int t=start;t<end;t++){
            int i=positions[t],a=i%w,b=i/w;
            x+=a;y+=b;xx+=a*(double)a;yy+=b*(double)b;xy+=a*(double)b;
            x0=Math.min(a,x0);x1=Math.max(a,x1);y0=Math.min(b,y0);y1=Math.max(b,y1);
            double s=excess(i);
            total+=s;squares+=s*s;
            for(int k=0;k<4;k++){
                int j=k==0?(a==0?-1:i-1):k==1?(a==w-1?-1:i+1):k==2?i-w:i+w;
                if(j<0 || j>=ids.length || ids[j]!=id){
                    border++;
                    if(j>=0 && j<ids.length && ids[j]!=0)touch++;
                }
            }
        }
        if(total<=0)return null;
        if(x1-x0+y1-y0>1024)return null;
        double u=x/n,v=y/n;
        xx=xx/n-u*u;yy=yy/n-v*v;xy=xy/n-u*v;
        Cut cut=new Cut(id);
        double[] z=cut.feature;
        z[0]=Math.log(n/600.0);z[1]=Math.log(n/typical);
        z[2]=Math.hypot(xx-yy,2*xy)/Math.max(.01,xx+yy);
        z[3]=border/Math.sqrt(n);z[4]=touch/(double)border;
        z[5]=total/n;z[6]=Math.sqrt(Math.max(0,n*squares/(total*total)-1));
        z[7]=(x0==0 || y0==0 || x1==w-1 || y1==h-1)?1:0;
        int len=x1-x0+y1-y0+10;
        int[] number=new int[len];double[] energy=new double[len];
        for(int angle=0;angle<ANGLES;angle++){
            double dx=FX[angle],dy=FY[angle];
            int base=(int)Math.floor((dx>=0?x0:x1)*dx+y0*dy)-1;
            Arrays.fill(number,0);Arrays.fill(energy,0);
            int size=0;
            for(int t=start;t<end;t++){
                int i=positions[t],k=(int)Math.floor((i%w)*dx+(i/w)*dy)-base;
                number[k]++;energy[k]+=excess(i);size=Math.max(size,k+1);
            }
            for(int k=1;k<size;k++){number[k]+=number[k-1];energy[k]+=energy[k-1];}
            for(int k=3;k<=size-4;k++){
                int left=number[k-1],right=n-left;
                if(Math.min(left,right)<Math.max(minimum,n*.08))continue;
                int bridge=number[k+1]-number[k-3];
                if(bridge==0)continue;
                double a=energy[k-1]/left,b=(total-energy[k-1])/right;
                double center=(energy[k+1]-energy[k-3])/bridge;
                double width=bridge*.25;
                double throat=width/Math.sqrt(Math.min(left,right));
                double brightness=clamp(center/(.05+Math.min(a,b)));
                int p=Math.max(0,k-7),q=Math.min(size-1,k+6);
                double sideA=(number[k-3]-number[p])/(double)(k-3-p+1e-6);
                double sideB=(number[q]-number[k+1])/(double)(q-k-1+1e-6);
                double groove=clamp(width/(.5+Math.min(sideA,sideB)));
                double cost=throat*(.7+.3*brightness)+.32*groove;
                if(cost>=cut.cost)continue;
                cut.dx=dx;cut.dy=dy;cut.limit=base+k;cut.cost=cost;
                z[8]=Math.min(left,right)/(double)n;
                z[9]=throat;z[10]=brightness;z[11]=groove;
                z[12]=center;
                z[13]=Math.abs(a-b)/(.05+a+b);
                z[14]=Math.min(a,b);
                z[15]=Math.max(a,b);
                z[16]=(size-1)/Math.sqrt(n);
                z[17]=width;
            }
        }
        if(!Double.isFinite(cut.cost))return null;
        double best=Double.POSITIVE_INFINITY;
        for(int t=start;t<end;t++){
            int i=positions[t],a=i%w,b=i/w;
            double dist=Math.abs(a*cut.dx+b*cut.dy-cut.limit+.5)+.04*Math.hypot(a-u,b-v);
            if(dist<best){best=dist;cut.x=a;cut.y=b;}
        }
        return cut;
    }

    /** Construct a comparison between two substantial nuclear islands.
     * This does not change the count. Multinucleated cells require visual confirmation. */
    Cut guided(int id,BitSet core,double scale){
        int start=offset[id],end=offset[id+1],count=end-start;
        if(count<Math.max(100,scale*.65)||count>45000)return null;
        if(queue.length<count)queue=new int[count];
        for(int j=start;j<end;j++)visited.clear(positions[j]);
        int first=0,second=0,third=0;
        double ax=0,ay=0,bx=0,by=0;
        for(int j=start;j<end;j++){
            int k=positions[j];
            if(!core.get(k)||visited.get(k))continue;
            queue[0]=k;visited.set(k);
            int n=1;double sx=0,sy=0;
            for(int t=0;t<n;t++){
                int x=queue[t]%w,y=queue[t]/w;sx+=x;sy+=y;
                for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                    for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                        int p=r*w+c;
                        if(ids[p]==id&&core.get(p)&&!visited.get(p)){visited.set(p);queue[n++]=p;}
                    }
            }
            if(n>first){
                third=second;second=first;bx=ax;by=ay;
                first=n;ax=sx/n;ay=sy/n;
            }else if(n>second){third=second;second=n;bx=sx/n;by=sy/n;}
            else third=Math.max(third,n);
        }
        if(second<Math.max(12,.11*scale)||second<first*.16||third>second*.80)return null;
        double distance=Math.hypot(bx-ax,by-ay);
        if(distance<Math.max(.76*Math.sqrt(scale),.92*Math.sqrt(first+second)))return null;
        double angle=Math.atan2(by-ay,bx-ax);
        Cut best=new Cut(id);
        for(int a=-2;a<=2;a++){
            double dx=Math.cos(angle+.20*a),dy=Math.sin(angle+.20*a);
            for(int b=-2;b<=2;b++){
                double cx=(ax+bx)*.5+b*.065*(bx-ax),cy=(ay+by)*.5+b*.065*(by-ay);
                double limit=dx*cx+dy*cy;
                int left=0,width=0,bridge=0,pick=0;
                double l=0,r=0,mid=0,at=Double.MAX_VALUE;
                for(int j=start;j<end;j++){
                    int i=positions[j],x=i%w,y=i/w;
                    double s=excess(i),side=x*dx+y*dy-limit;
                    if(side<0){left++;l+=s;}else r+=s;
                    if(Math.abs(side)<1.8){
                        width++;mid+=s;if(core.get(i))bridge++;
                        double offset=Math.abs(side)+.04*Math.hypot(x-cx,y-cy);
                        if(offset<at){pick=i;at=offset;}
                    }
                }
                int smaller=Math.min(left,count-left);
                if(width==0||smaller<Math.max(25,count*.09))continue;
                double throat=width/(3.6*Math.sqrt(smaller));
                double valley=clamp(mid/width/(.05+Math.min(l/left,r/(count-left))));
                double cost=throat*(.73+.27*valley)+1.05*bridge/width+.025*(Math.abs(a)+Math.abs(b));
                if(cost>=best.cost)continue;
                best.guided=true;best.dx=dx;best.dy=dy;best.limit=limit;best.cost=cost;best.x=pick%w;best.y=pick/w;
                best.feature[1]=Math.log(count/typical);
                best.feature[2]=Math.min(1,distance/Math.sqrt(count));
                best.feature[8]=smaller/(double)count;best.feature[9]=throat;best.feature[10]=valley;
            }
        }
        return best.guided&&connected(best)?best:null;
    }

    private final BitSet visited=new BitSet();
    private int[] queue=new int[0];
    boolean connected(Cut cut){
        int id=cut.id,start=offset[id],end=offset[id+1];
        if(queue.length<end-start)queue=new int[end-start];
        for(int t=start;t<end;t++)visited.clear(positions[t]);
        int parts=0;
        for(int t=start;t<end;t++){
            int seed=positions[t];
            if(visited.get(seed))continue;
            if(++parts>2)return false;
            boolean side=cut.right(seed%w,seed/w);
            int tail=1;queue[0]=seed;visited.set(seed);
            for(int k=0;k<tail;k++){
                int i=queue[k],x=i%w,y=i/w;
                for(int row=Math.max(0,y-1);row<=Math.min(h-1,y+1);row++)
                    for(int col=Math.max(0,x-1);col<=Math.min(w-1,x+1);col++){
                        int j=row*w+col;
                        if(ids[j]==id && !visited.get(j) && cut.right(col,row)==side){
                            queue[tail++]=j;visited.set(j);
                        }
                    }
            }
            if(tail<minimum)return false;
        }
        return parts==2;
    }
    List<DenseMerge.Pair> pairs(){
        if(!(mean>0 && Double.isFinite(mean)))return Collections.emptyList();
        return DenseMerge.collect(ids,offset.length-2,ip,low,mean,typical);
    }

    private static double score(double[] weights,double[] x,boolean split){
        double u=weights[220],v=weights[221],w=weights[222];
        for(int i=0;i<220;i+=22){
            double a=weights[i];
            for(int j=0;j<FEATURES;j++)a+=weights[i+1+j]*x[j];
            double z=Math.tanh(a);
            u+=z*weights[i+19];v+=z*weights[i+20];w+=z*weights[i+21];
        }
        return 1/(1+Math.exp(-u))+(split?1:.25)/(1+Math.exp(-v))-.5/(1+Math.exp(-w));
    }

    private static final class Note {
        final int x,y;
        final String reason;
        final double priority;
        Note(int x,int y,String reason,double priority){
            this.x=x;this.y=y;this.reason=reason;this.priority=priority;
        }
    }
    private static final class Action {
        final DenseMerge.Pair pair;
        final double score;
        Action(DenseMerge.Pair pair,double score){this.pair=pair;this.score=score;}
    }
    private static void interrupted(){
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
    }

    static Result refine(ImagePlus gray,Params p,List<Roi> rois,Result prior,double pixelArea){
        int count=prior.rows.size();
        prior.summary.put("denseBeforeCount",String.valueOf(count));
        prior.summary.put("denseAutoSplits","0");prior.summary.put("denseAutoMerges","0");
        prior.summary.put("instanceSeparation","dense");
        if(count==0 || prior.warnings.stream().anyMatch(x->x.contains("缺少厚实核心")))return prior;
        ImageProcessor map=prior.instances.getProcessor();
        int[] ids=new int[map.getPixelCount()];
        // A thresholded binary plane has no intensity texture. Its geometry
        // has already been split by the first pass; do not invent a second cut.
        ImageProcessor source=gray.getProcessor();
        float lo=Float.POSITIVE_INFINITY,hi=Float.NEGATIVE_INFINITY;
        for(int i=0;i<ids.length;i++){
            ids[i]=(int)map.getf(i);
            if(ids[i]!=0){
                float value=source.getf(i);
                if(value<lo)lo=value;
                if(value>hi)hi=value;
            }
        }
        if(!(hi>lo))return prior;
        int minimum=(int)Math.ceil((p.minArea-4*Math.ulp(p.minArea))/pixelArea);
        DenseSplit d=new DenseSplit(gray.getProcessor(),ids,p.low,count,minimum);
        if(!(d.mean>0 && Double.isFinite(d.mean)))return prior;
        List<Note> notes=new ArrayList<>();
        List<Cut> splits=new ArrayList<>();
        List<Action> merges=new ArrayList<>();
        BitSet changed=new BitSet();
        for(int id=1;id<=count;id++){
            if((id&63)==0)interrupted();
            Cut cut=d.candidate(id);
            if(cut==null || cut.feature[6]<1e-6)continue;
            double value=score(DenseWeights.CUT,cut.feature,true);
            if(value>=1.25 && count+splits.size()<100000 && d.connected(cut)){
                changed.set(id);splits.add(cut);
                notes.add(new Note(cut.x,cut.y,"已自动分开，请核对两个核及分界",3+value));
            }else if(value>=.40){
                notes.add(new Note(cut.x,cut.y,"轮廓可能包含两个核，请查看分界",value));
            }else if(cut.feature[1]>Math.log(1.9) && cut.feature[2]>.45){
                notes.add(new Note(cut.x,cut.y,"面积较大且形状细长，请检查有无漏分",.25));
            }
        }
        for(DenseMerge.Pair pair:d.pairs()){
            double value=score(DenseWeights.JOIN,pair.features,false);
            if(value>=.60)merges.add(new Action(pair,value));
        }
        merges.sort((a,b)->Double.compare(b.score,a.score));
        int joins=0;
        for(Action a:merges){
            DenseMerge.Pair pair=a.pair;
            if(changed.get(pair.a)||changed.get(pair.b))continue;
            if(a.score>=1.15){
                changed.set(pair.a);changed.set(pair.b);joins++;
                for(int j=d.offset[pair.b];j<d.offset[pair.b+1];j++)ids[d.positions[j]]=pair.a;
                notes.add(new Note(pair.x,pair.y,"已自动合并，请核对是否同一核",3+a.score));
            }else{
                notes.add(new Note(pair.x,pair.y,"相邻碎片可能属于同一核，请核对",a.score));
            }
        }
        int next=count;
        for(Cut cut:splits){
            next++;
            for(int j=d.offset[cut.id];j<d.offset[cut.id+1];j++){
                int i=d.positions[j];if(cut.right(i%d.w,i/d.w))ids[i]=next;
            }
        }
        Result r=prior;
        if(joins+splits.size()>0){
            r=Engine.recount(gray,p,rois,prior,ids);
            if(r.rows.size()!=next-joins)throw new IllegalStateException("密集核标签不连续，请重新测量");
            r.summary.put("denseAutoSplits",Integer.toString(splits.size()));
            r.summary.put("denseAutoMerges",Integer.toString(joins));
            r.summary.put("instanceSeparation","dense");
        }
        notes.sort((a,b)->Double.compare(b.priority,a.priority));
        for(Note item:notes){
            if(r.suspects.size()>=30)break;
            Roi point=new PointRoi(item.x,item.y);
            point.setName(item.reason);r.suspects.add(point);
        }
        return r;
    }
}
