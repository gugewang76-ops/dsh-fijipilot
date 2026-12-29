package lens;

import ij.ImagePlus;
import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.plugin.filter.ThresholdToSelection;
import ij.process.*;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.util.*;
import static lens.Segments.check;

/** User-directed partition of ONE already counted instance. Both clicks
 * are positive. Propagation cannot leak into background or a neighbour.
 * A point-conditioned prior is optional and only used on matching models. */
final class PointSplit extends PointDraft {
    static final String TIP="用多点工具在同一个粘连轮廓内各点一个细胞中心，再点「双点试分」。这里两个点都表示目标。";
    final Partition parts;
    final Roi other;
    final boolean assisted;
    final BoundaryAdvisor.Hint suggestion;
    // Only the transient review draft points to a second proposal. The
    // committed change retains the selected partition, never the alternative.
    PointSplit alternate;
    int changed;
    PointSplit otherDraft(Analysis a){
        check(owner==a&&before==a.result&&alternate!=null&&alternate.before==before,"结果已变化，请重新试分");
        PixelGuard.check(a);
        return alternate;
    }
    static final class Partition {
        final int w,h,anchor1,anchor2;
        final int[] a,b;
        final String evidence;
        Partition(int w,int h,int[] a,int[] b,int u,int v,String method){
            this.w=w;this.h=h;this.a=a;this.b=b;anchor1=u;anchor2=v;evidence=method;
        }
        Result apply(ImagePlus gray,Params p,List<Roi> regions,Result current){
            String msg="粘连轮廓已变化，无法在当前位置重放双点修正。请重新点选";
            check(gray.getWidth()==w&&gray.getHeight()==h,msg);
            int[] ids=DenseEdit.copy(gray,p,current);
            int parent=ids[anchor1],n=current.rows.size();
            check(parent>0&&ids[anchor2]==parent&&Integer.parseInt(current.rows.get(parent-1).get("pixels"))==a.length+b.length,msg);
            for(int k:a)check(ids[k]==parent,msg);
            for(int k:b){check(ids[k]==parent,msg);ids[k]=n+1;}
            BitSet touched=new BitSet();touched.set(parent);
            Result r=DenseEdit.finish(gray,p,regions,current,ids,n+1,"split",touched);
            check(r.instances.getProcessor().getf(anchor1)!=r.instances.getProcessor().getf(anchor2),msg);
            return r;
        }
        String audit(boolean line){
            return (line?"redraw":"accept")+"\tsplit\t"+anchor1%w+"\t"+anchor1/w+
                "\t"+(line?"two_point_redraw":"two_point_preview")+"\t"+evidence+" · 另一点 ("+anchor2%w+","+anchor2/w+")";
        }
    }
    private PointSplit(Analysis a,PointRoi p,Partition plan,Roi first,Roi second,boolean ai,boolean caution,BoundaryAdvisor.Hint origin){
        super(a,p,first,((plan.anchor1%plan.w)+(plan.anchor2%plan.w))/2,((plan.anchor1/plan.w)+(plan.anchor2/plan.w))/2,caution);
        parts=plan;other=second;assisted=ai;suggestion=origin;
    }
    String describe(){return parts.evidence+" · "+parts.a.length+" + "+parts.b.length+" px"+
        (alternate==null?"":" · 两版归属不同 "+changed+" px");}
    boolean original(int u,int v){return roi.contains(u,v);}
    void commit(Analysis a,Roi stroke){
        check(a==owner&&a.result==before,"计数结果已改变，请清除预览后重新点选");
        if(suggestion!=null)check(suggestion.stillFits(a.result),"原建议对应的细胞已改变");
        InstanceChange op;
        if(stroke!=null){
            check(stroke.getType()==Roi.LINE||stroke.getType()==Roi.POLYLINE||stroke.getType()==Roi.FREELINE,
                "自定义分界请用直线、折线或手绘线，或清除选区后采纳原预览");
            op=new InstanceChange(a,true,stroke);
            Result checkLine=op.apply(a,a.result);
            ImageProcessor next=checkLine.instances.getProcessor();
            check(next.getf(parts.anchor1)!=next.getf(parts.anchor2),"分界线必须把两个指定点分到不同的实例");
        }else op=new InstanceChange(a,parts);
        op.original=suggestion;
        op.review=parts.audit(stroke!=null);
        if(suggestion!=null&&suggestion.viewScale>0)
            op.review+=" · 用户双点复核位置 nuclear_scale_"+suggestion.viewScale+" ("+suggestion.x+","+suggestion.y+")";
        a.commitEdit(op,true,(stroke==null?"采纳双点试分":"手改双点分界")+" · "+parts.evidence);
    }
    private static final class Visit implements Comparable<Visit>{
        final int position,team;
        final double cost;
        Visit(int i,int t,double d){position=i;team=t;cost=d;}
        public int compareTo(Visit b){
            int d=Double.compare(cost,b.cost);if(d!=0)return d;
            d=Integer.compare(position,b.position);return d!=0?d:Integer.compare(team,b.team);
        }
    }
    private static final class Patch {
        final int left,top,width,height,w,n;
        final int[] points;
        final boolean[] active;
        Patch(int[] indices,int w){
            this.w=w;
            int l=Integer.MAX_VALUE,t=l,r=-1,b=-1;
            for(int k:indices){l=Math.min(l,k%w);r=Math.max(r,k%w);t=Math.min(t,k/w);b=Math.max(b,k/w);}
            left=l-1;top=t-1;width=r-l+3;height=b-t+3;
            check((long)width*height<=1200000,"粘连区域过大，请直接手绘切线");n=width*height;
            active=new boolean[n];points=new int[indices.length];
            for(int j=0;j<indices.length;j++){int k=local(indices[j]);points[j]=k;active[k]=true;}
        }
        int local(int global){return (global/w-top)*width+global%w-left;}
        int global(int index){return (index/width+top)*w+left+index%width;}
        float[] scaled(ImageProcessor ip){
            float[] sample=new float[points.length],plane=new float[n];
            for(int j=0;j<points.length;j++){
                int i=points[j];float v=ip.getf(global(i));check(Float.isFinite(v),"区域有非有限值，请检查原图");
                plane[i]=sample[j]=v;
            }
            Arrays.sort(sample);
            float lo=sample[sample.length/20],hi=sample[(int)((sample.length-1)*.96)];
            if(!(hi>lo)){lo=sample[0];hi=sample[sample.length-1];}
            double span=(double)hi-lo;
            float[] out=new float[n];
            if(span<=0)return out;
            for(int i:points){
                double sum=0;int count=0;
                for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                    int k=i+dy*width+dx;
                    if(active[k]){sum+=Math.min(1,Math.max(0,(plane[k]-(double)lo)/span));count++;}
                }
                out[i]=(float)(sum/count);
            }
            return out;
        }
        float[] depth(){
            float[] v=new float[n];
            for(int i:points)v[i]=1e7f;
            for(int i:points)v[i]=Math.min(1+Math.min(v[i-1],v[i-width]),1.414f+Math.min(v[i-width-1],v[i-width+1]));
            float high=0;
            for(int j=points.length-1;j>=0;j--){
                int i=points[j];v[i]=Math.min(v[i],Math.min(1+Math.min(v[i+1],v[i+width]),1.414f+Math.min(v[i+width-1],v[i+width+1])));
                high=Math.max(high,v[i]);
            }
            for(int i:points)v[i]/=high;
            return v;
        }
        float[] probability(CellMap net,int a,int b){
            Polygon p=new Polygon();p.addPoint(a%w,a/w);p.addPoint(b%w,b/w);
            int d=CellMap.WINDOW,x0=(a%w&~1)-d,y0=(a/w&~1)-d;
            float[] maps=net.prompt(p),fg=new float[d*d],z=new float[n];
            for(int i=0;i<fg.length;i++){
                check(Float.isFinite(maps[6*i]),"点选分界计算异常，请检查模型");fg[i]=maps[6*i];
            }
            for(int i:points){
                int u=i%width+left-x0,v=i/width+top-y0;
                if(u>=0&&v>=0&&u<2*d&&v<2*d)z[i]=(float)(1/(1+Math.exp(.75-CellMap.value(fg,d,d,u,v))));
            }
            return z;
        }
        float[] probability(ScalePrompt net,int a,int b){
            Polygon p=new Polygon();p.addPoint(a%w,a/w);p.addPoint(b%w,b/w);
            ScalePrompt.Patch pred=net.new Patch(p);
            if(pred.valid<(net.membrane?.945:net.prospc?.955:.78)||pred.value(1,a%w,a/w)<.57||!net.structure(a%w,a/w))return null;
            float[] z=new float[n];
            for(int i:points){int k=global(i);z[i]=pred.value(0,k%w,k/w);}
            return z;
        }
        // A single queue with immutable final ownership. Every pixel added
        // to either side has a finalized 8-neighbour on the same side.
        byte[] grow(int a,int b,float[] one,float[] two,float[] dna,float[] body){
            float[] distance=depth();byte[] side=new byte[n];
            double[] best=new double[n];Arrays.fill(best,Double.POSITIVE_INFINITY);
            PriorityQueue<Visit> heap=new PriorityQueue<>();
            best[a]=best[b]=0;heap.add(new Visit(a,1,0));heap.add(new Visit(b,2,0));
            int seen=0;
            while(!heap.isEmpty()){
                Visit v=heap.remove();int i=v.position;
                if(side[i]!=0||v.cost>best[i])continue;
                if((seen++&4095)==0)Segments.interrupted();
                side[i]=(byte)v.team;
                for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                    int k=i+dy*width+dx;
                    if(!active[k]||side[k]!=0)continue;
                    double c=1+.9*(1-distance[k])+.8*(1-dna[k])+.55*(1-body[k])+
                        2*Math.abs(body[k]-body[i])+.9*Math.abs(dna[k]-dna[i]);
                    if(one!=null){
                        double own=v.team==1?one[k]:two[k],other=v.team==1?two[k]:one[k];
                        c*=1+.44*(1-own)+5*Math.max(0,other-own);
                    }
                    double cost=v.cost+c*((dx!=0&&dy!=0)?1.41421356237:1.);
                    if(cost<best[k]){best[k]=cost;heap.add(new Visit(k,v.team,cost));}
                }
            }
            check(seen==points.length,"原实例不连通，请在计数复核中手动改画");return side;
        }
        Roi region(byte[] assignment,int id){
            ByteProcessor bp=new ByteProcessor(width,height);
            for(int j:points)if(assignment[j]==id)bp.set(j,255);
            bp.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
            Roi roi=new ThresholdToSelection().convert(bp);
            check(roi!=null&&roi.isArea(),"无法生成分界预览，请改用手绘");
            Rectangle box=roi.getBounds();roi.setLocation(box.x+left,box.y+top);return roi;
        }
    }
    static PointSplit prepare(Analysis a,PointRoi markers,BoundaryAdvisor.Hint hint,CellMap cache){
        if(!ScalePrompt.supported(a))return prepare(a,markers,hint,cache,null,true);
        PointSplit plain=prepare(a,markers,hint,cache,null,false);
        PointSplit learned;
        try{learned=prepare(a,markers,hint,cache,null,true);}
        catch(IllegalArgumentException ex){
            if(ex.getMessage()!=null&&ex.getMessage().startsWith("有一侧过小"))return plain;
            throw ex;
        }
        if(!learned.assisted||Arrays.equals(plain.parts.a,learned.parts.a))return plain;
        BitSet diff=new BitSet();
        for(int i:plain.parts.a)diff.set(i);
        for(int i:learned.parts.a)diff.flip(i);
        plain.changed=learned.changed=diff.cardinality();
        plain.alternate=learned;learned.alternate=plain;
        return a.cellPlan.compact?plain:learned;
    }
    static PointSplit prepare(Analysis a,PointRoi markers,BoundaryAdvisor.Hint hint,CellMap cache,ScalePrompt local,boolean assistedIfAvailable){
        check(a!=null&&!a.wb()&&a.result!=null&&a.result.instances!=null,"请先分析细胞或核实例");
        check(markers!=null,TIP);
        PointRoi source=(PointRoi)markers.clone();Polygon p=source.getPolygon();check(p.npoints==2,TIP);
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        for(int i=0;i<2;i++)check(p.xpoints[i]>=0&&p.ypoints[i]>=0&&p.xpoints[i]<w&&p.ypoints[i]<h,TIP);
        int first=p.ypoints[0]*w+p.xpoints[0],second=p.ypoints[1]*w+p.xpoints[1];
        // Click order is immaterial. Keep the same solution even for a cost tie.
        int u=Math.min(first,second),v=Math.max(first,second);
        double gap=Math.hypot(u%w-v%w,u/w-v/w);
        check(gap>=5,"两点过近，请分别点击两个中心，至少相距 5 像素");
        ImageProcessor ids=a.result.instances.getProcessor();
        int id=(int)ids.getf(u);
        check(id>0&&id==ids.getf(v),TIP);
        if(hint!=null)check(hint.split&&hint.stillFits(a.result)&&ids.getf(hint.first[0])==id,"两点请落在待调整的同一拆分建议内");
        int size=Integer.parseInt(a.result.rows.get(id-1).get("pixels"));
        check(size>=24&&size<=200000,"双点试分适用 24 到 20 万像素的单个实例，其他情况请画切线");
        int[] active=new int[size];int n=0;
        for(int i=0;i<ids.getPixelCount();i++)if(ids.getf(i)==id){
            check(n<size,"实例编号与明细不符，请重新测量");active[n++]=i;
        }
        check(n==size,"实例面积已变，请重新测量");
        Patch patch=new Patch(active,w);
        int left=patch.local(u),right=patch.local(v);
        ImageProcessor nuc=a.cellPlan==null?a.gray.getProcessor():CellPlan.reference(a,true);
        ImageProcessor cyto=a.cellPlan==null?nuc:CellPlan.reference(a,false);
        float[] dna=patch.scaled(nuc),body=nuc==cyto?dna:patch.scaled(cyto),one=null,two=null;
        // A membrane ridge is a barrier; bright nuclei were growth evidence.
        if(a.cellPlan!=null&&a.cellPlan.membrane){
            for(int i:patch.points)dna[i]=1-dna[i];
            body=dna;
        }
        boolean assisted=false;
        boolean special=ScalePrompt.supported(a);
        if(assistedIfAvailable&&special&&gap>=(a.cellPlan.single?5:8)&&gap<=(a.cellPlan.single?48:ShoreCells.METHOD.equals(a.cellPlan.method)?64:144)){
            check(local==null||local.owner==a,"图像已变化，请重新点选");
            ScalePrompt net=local==null?new ScalePrompt(a):local;
            if(patch.width<=net.span-4&&patch.height<=net.span-4){
                one=patch.probability(net,u,v);two=patch.probability(net,v,u);
                assisted=one!=null&&two!=null&&one[left]>.76&&two[right]>.76&&one[right]<.30&&two[left]<.30;
                if(!assisted){one=null;two=null;}
            }
        }else if(assistedIfAvailable&&PointContour.supported(a)&&!special&&gap>=8&&gap<=90&&patch.width<=190&&patch.height<=190){
            CellMap net=cache==null?PointContour.network(a):cache;
            one=patch.probability(net,u,v);two=patch.probability(net,v,u);
            assisted=one[left]>.6&&two[right]>.6&&one[right]<.4&&two[left]<.4;
            if(!assisted){one=null;two=null;}
        }
        byte[] team=patch.grow(left,right,one,two,dna,body);
        int na=0;for(int i:patch.points)if(team[i]==1)na++;
        int nb=size-na;
        double scale=Double.parseDouble(a.result.summary.get("roiArea"))/Double.parseDouble(a.result.summary.get("roiPixels"));
        check(Math.min(na,nb)>=12&&Math.min(na,nb)*scale+4*Math.ulp(a.p.minArea)>=a.p.minArea,
            "有一侧过小，请调整点位或手绘分界");
        int[] A=new int[na],B=new int[nb];int i=0,j=0;
        for(int k:patch.points)if(team[k]==1)A[i++]=patch.global(k);else B[j++]=patch.global(k);
        Partition plan=new Partition(w,h,A,B,u,v,assisted?special?(a.cellPlan.membrane?"亮膜点选模型辅助分界":a.cellPlan.compact?"核点选模型辅助分界":ShoreCells.METHOD.equals(a.cellPlan.method)?"proSPC 点选模型辅助分界":"U2OS 点选模型辅助分界"):"点选模型和图像分界":"按点位和图像分界");
        return new PointSplit(a,source,plan,patch.region(team,1),patch.region(team,2),assisted,
            !assisted||Math.min(na,nb)<size*.16,hint);
    }
}
