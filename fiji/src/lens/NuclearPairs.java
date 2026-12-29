package lens;
import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** One-versus-two disagreements between two independently computed instances.
 * A proposed edit only partitions or unites foreground pixels already measured.
 * There is no propagation to a second image and no implicit application. */
final class NuclearPairs {
    static final int DIM=34;
    static boolean supported(Analysis a){
        return a!=null&&!a.wb()&&a.result!=null&&a.result.instances!=null&&a.cellOutput!=null&&a.cellPlan!=null&&
            a.cellPlan.compact&&(!CompactNuclei.scales(a.cellPlan.method)||ScaleContacts.available(a))&&CompactNuclei.radius(a.cellPlan.method)==0&&(a.instanceModel==null||a.instanceModel.ordering);
    }
    static final class Ranking {
        static final EvidenceForest benefit=new EvidenceForest("nuc-pair-gain.bin",DIM);
        static final EvidenceForest risk=new EvidenceForest("nuc-pair-risk.bin",DIM);
    }
    // Only intact automatic objects may be offered. Do not assume that
    // displayed IDs equal the original detector IDs after a manual edit.
    static BitSet protect(Analysis a,int[] current){
        int n=a.result.rows.size();
        BitSet used=new BitSet(n+1);
        int[] original=a.cellOutput.labels;
        check(original.length==current.length,"原实例轮廓与当前图像尺寸不符");
        int max=0;for(int i:original)max=Math.max(max,i);
        int[] map=new int[n+1],back=new int[max+1],size=new int[max+1],count=new int[n+1];
        for(int id=1;id<=n;id++){
            String status=a.result.rows.get(id-1).get("cellReview");
            if(!"ungraded".equals(status)&&!"review".equals(status)&&!((ScaleContacts.active(a)||CellContacts.active(a))&&"higher_support".equals(status))||a.survey!=null&&a.survey.checks.contains(id))
                used.set(id);
        }
        for(int p=0;p<current.length;p++){
            int id=current[p],old=original[p];size[old]++;
            if(id==0)continue;
            count[id]++;
            if(old==0){used.set(id);continue;}
            if(map[id]==0)map[id]=old;
            if(back[old]==0)back[old]=id;
            if(back[old]!=id){used.set(back[old]);used.set(id);}
            if(map[id]!=old)used.set(id);
        }
        for(int id=1;id<=n;id++)if(map[id]==0||size[map[id]]!=count[id])used.set(id);
        for(BoundaryAdvisor.Hint q:a.kept)if(q.stillFits(a.result)){
            used.set(current[q.first[0]]);used.set(current[q.second[0]]);
        }
        return used;
    }
    static List<BoundaryAdvisor.Hint> review(Analysis a,byte[] payload)throws java.io.IOException{
        check(supported(a),"请先选择核分割方法，范围设为仅核，不应用整图分合");
        PixelGuard.check(a);
        InstanceLearner learned=InstanceLearner.forField(payload,a);
        ImageProcessor nuclei=new NuclearInput(CellPlan.reference(a,true)).detector;
        boolean section=CompactNuclei.section(a.cellPlan.method);
        int[] ids=DenseEdit.copy(a.gray,a.p,a.result);
        BitSet used=protect(a,ids);
        if(used.cardinality()>=a.result.rows.size())return new ArrayList<>();
        if(ScaleContacts.active(a)){
            List<BoundaryAdvisor.Hint> rows=ScaleContacts.review(a,learned,CellPlan.locator(a,true),ids,used);
            PixelGuard.check(a);return rows;
        }
        if(CompactNuclei.mosaic(a.cellPlan.method)){
            List<BoundaryAdvisor.Hint> rows=MosaicPairs.review(a,learned,nuclei,ids,used);
            PixelGuard.check(a);return rows;
        }
        int[] alt=new CompactNuclei(nuclei,a.cellPlan.min,0,!section).run().labels;
        PixelGuard.check(a);
        return new NuclearPairs(nuclei,ids,alt,used,section).rank(a,learned);
    }
    List<BoundaryAdvisor.Hint> rank(Analysis a,InstanceLearner model){
        ReviewProfile.Field context=a==null?null:new ReviewProfile.Field(a,current);
        ArrayList<BoundaryAdvisor.Hint> queue=new ArrayList<>();
        for(Case v:evaluate()){
            BoundaryAdvisor.Hint q=v.hint;
            q.contrast=true;
            q.visual=Ranking.benefit.score(v.stats);q.risk=Ranking.risk.score(v.stats);
            if(context!=null&&model!=null){
                check(q.stillFits(a.result),"核分隔已修改，请重新对照");
                q.cue=context.describe(q);
                // The general automatic edit model uses a different channel and
                // intensity convention. Only apply review votes in this queue.
                model.reviews.assess(q,new double[]{1,1,1},false);
                if(q.veto)continue;
            }
            boolean demoted=q.deferred;
            q.deferred=q.split||demoted||q.visual<.80||q.risk>.10;
            q.selection=q.visual-.8*q.risk;
            q.order=q.selection+Math.max(-.19,Math.min(.19,q.feedback*.40));
            String vote=q.repeat?" · 曾核定相同特征":q.feedback<0?" · 相似建议曾被拒绝":q.feedback>0?" · 采纳经验参与排序":"";
            q.prompt=(q.deferred?"备查":"优先")+" · 核分割有分歧"+vote;
            if(!q.repeat&&(q.split?(q.visual<.16||q.risk>.30):(q.visual<.50||q.risk>.30)))continue;
            queue.add(q);
        }
        return unique(queue,locked);
    }
    static List<BoundaryAdvisor.Hint> unique(List<BoundaryAdvisor.Hint> queue,BitSet locked){
        queue.sort(Comparator.<BoundaryAdvisor.Hint>comparingInt(q->q.deferred?1:0)
            .thenComparingDouble(q->-q.order).thenComparingInt(q->q.y).thenComparingInt(q->q.x));
        BitSet used=(BitSet)locked.clone();
        List<BoundaryAdvisor.Hint> picked=new ArrayList<>();
        for(BoundaryAdvisor.Hint q:queue){
            if(used.get(q.a)||!q.split&&used.get(q.b))continue;
            used.set(q.a);if(!q.split)used.set(q.b);
            if(picked.size()>=6&&!q.deferred){
                q.deferred=true;q.prompt="备查"+q.prompt.substring(2);
            }
            picked.add(q);if(picked.size()>=24)break;
        }
        return picked;
    }
    static final class Case {
        final BoundaryAdvisor.Hint hint;
        final double[] stats;
        Case(BoundaryAdvisor.Hint hint,double[] stats){this.hint=hint;this.stats=stats;}
    }
    static final class Top {
        int i,j,a,b,c;
        void put(int id,int count){
            if(count>a||count==a&&id<i){c=b;j=i;b=a;i=id;a=count;}
            else if(count>b||count==b&&id<j){c=b;j=id;b=count;}
            else c=Math.max(c,count);
        }
        boolean pair(){return b>=9&&c*2<b;}
    }
    private final int w,h,n,m;
    private final boolean section,sensitivity,cellComparison;
    private final int scale;
    private final ImageProcessor ip;
    private final int[] current,other,area,size;
    private final double typical;
    private final Top[] right,left;
    private final BitSet locked;
    private final int[] temporary;
    private final ArrayList<Case> cases=new ArrayList<>();
    NuclearPairs(ImageProcessor ip,int[] current,int[] other,BitSet locked,boolean section){
        this(ip,current,other,locked,section,false);
    }
    NuclearPairs(ImageProcessor ip,int[] current,int[] other,BitSet locked,boolean section,boolean sensitivity){
        this(ip,current,other,locked,section,sensitivity,0);
    }
    NuclearPairs(ImageProcessor ip,int[] current,int[] other,BitSet locked,boolean section,boolean sensitivity,int scale){
        this(ip,current,other,locked,section,sensitivity,scale,false);
    }
    NuclearPairs(ImageProcessor ip,int[] current,int[] other,BitSet locked,boolean section,boolean sensitivity,int scale,boolean cells){
        this.cellComparison=cells;
        this.scale=scale;
        this.sensitivity=sensitivity;
        this.ip=ip;this.w=ip.getWidth();this.h=ip.getHeight();
        check(w>0&&h>0&&w*(long)h==current.length&&other.length==current.length,"两种核分割结果尺寸不一致");
        this.current=current;this.other=other;this.locked=locked;this.section=section;
        int maxA=0,maxB=0;
        for(int k=0;k<current.length;k++){maxA=Math.max(maxA,current[k]);maxB=Math.max(maxB,other[k]);}
        n=maxA;m=maxB;
        check(n<=100000&&m<=100000,"核数量过多，请按视野分开比较");
        area=new int[n+1];size=new int[m+1];right=new Top[n+1];left=new Top[m+1];
        for(int id=0;id<=n;id++)right[id]=new Top();
        for(int id=0;id<=m;id++)left[id]=new Top();
        for(int p=0;p<current.length;p++){area[current[p]]++;size[other[p]]++;}
        int[] sorted=Arrays.copyOfRange(area,1,n+1);Arrays.sort(sorted);
        typical=n==0?1:Math.max(12,sorted[n/2]);
        temporary=new int[25000];
    }
    private void match(DenseSplit d){
        int[] counts=new int[m+1];
        for(int id=1;id<=n;id++){
            if((id&63)==0)Segments.interrupted();
            if(d.count(id)<1)continue;
            int[] ps=d.pixels(id);
            for(int p:ps)counts[other[p]]++;
            for(int p:ps){
                int b=other[p],value=counts[b];
                if(b>0&&value>0){
                    right[id].put(b,value);left[b].put(id,value);
                    counts[b]=0;
                }
            }
        }
    }
    private boolean component(int[] labels,int id,int[] ps,BitSet seen){
        int count=0,seed=-1;
        for(int k:ps)if(labels[k]==id){count++;seed=k;}
        if(count<12)return false;
        int tail=1;temporary[0]=seed;seen.set(seed);
        for(int i=0;i<tail;i++){
            int k=temporary[i],x=k%w,y=k/w;
            for(int v=Math.max(0,y-1);v<=Math.min(h-1,y+1);v++)
                for(int u=Math.max(0,x-1);u<=Math.min(w-1,x+1);u++){
                    int p=v*w+u;
                    if(labels[p]==id&&!seen.get(p)){temporary[tail++]=p;seen.set(p);}
                }
        }
        for(int i=0;i<tail;i++)seen.clear(temporary[i]);
        return tail==count;
    }
    private void divide(DenseSplit source,int[] changed,int id,BitSet visited){
        Top t=right[id];if(!t.pair()||locked.get(id)||area[id]<30||area[id]>temporary.length)return;
        if(left[t.i].i!=id||left[t.j].i!=id)return;
        if(t.a*10<size[t.i]*4||t.b*10<size[t.j]*4||2*(t.a+t.b)<area[id])return;
        int[] ps=source.pixels(id);
        int tail=0;
        for(int k:ps){
            int b=other[k];
            if(b==t.i||b==t.j){temporary[tail++]=k;if(b==t.j)changed[k]=id+n;visited.set(k);}
        }
        // Expand both overlap regions using the same distance convention.
        // The stable raster seed order resolves ties without random relabeling.
        for(int i=0;i<tail;i++){
            int k=temporary[i],x=k%w,y=k/w;
            for(int v=Math.max(0,y-1);v<=Math.min(h-1,y+1);v++)
                for(int u=Math.max(0,x-1);u<=Math.min(w-1,x+1);u++){
                    int p=v*w+u;
                    if(current[p]==id&&!visited.get(p)){visited.set(p);temporary[tail++]=p;changed[p]=changed[k];}
                }
        }
        for(int k:ps)visited.clear(k);
        if(tail!=ps.length||!component(changed,id,ps,visited)||!component(changed,id+n,ps,visited))
            for(int k:ps)changed[k]=id;
    }
    List<Case> evaluate(){
        if(!cases.isEmpty()||n==0||m==0)return cases;
        DenseSplit source=new DenseSplit(ip,current,0,n,1);
        match(source);
        for(DenseMerge.Pair p:source.pairs()){
            if(locked.get(p.a)||locked.get(p.b))continue;
            int alt=right[p.a].i;if(alt==0||alt!=right[p.b].i)continue;
            Top t=left[alt];
            if(!t.pair()||!((t.i==p.a&&t.j==p.b)||(t.i==p.b&&t.j==p.a)))continue;
            if(t.a*10<area[t.i]*4||t.b*10<area[t.j]*4||2*(t.a+t.b)<size[alt])continue;
            add(p,source,null,t,size[alt],area[t.i],area[t.j]);
        }
        int[] changed=current.clone();BitSet touched=new BitSet(current.length);
        for(int id=1;id<=n;id++)divide(source,changed,id,touched);
        DenseSplit d=new DenseSplit(ip,changed,0,2*n,1);
        for(DenseMerge.Pair p:d.pairs()){
            if(p.a>n||p.b!=p.a+n)continue;
            Top t=right[p.a];
            DenseSplit.Cut cut=new DenseSplit.Cut(p.a);
            cut.x=p.x;cut.y=p.y;
            add(p,d,cut,t,area[p.a],size[t.i],size[t.j]);
        }
        return cases;
    }
    private void add(DenseMerge.Pair p,DenseSplit d,DenseSplit.Cut cut,Top t,int one,int u,int v){
        float[] features=InstanceLearner.features(p);if(features==null)return;
        String why=cut!=null?"另一种核分割在此分出两个核，请检查是否为同一核的亮斑":"另一种核分割把这两部分连在一起，请检查是否为接触的独立核";
        if(sensitivity)why=cut!=null?"调整同一模型的核中心判定后出现两个区域。请排除同一个核内的亮斑和截断。":"调整同一模型的核中心判定后两部分相连。请确认是否仍为两个相邻的核。";
        if(scale>0)why="按 "+scale+"% 复核时分界不同。"+(cut!=null?"只能据此定位。请检查粘连或核内亮斑，需要分开时手绘或点两个中心。":"两部分在另一尺度下相连。请检查是否仍为两个独立的核。");
        if(cellComparison)why=cut!=null?"调整细胞中心的判定后出现两个区域。请核对是否粘连或同一细胞内的信号起伏。":"调整细胞中心的判定后两部分相连。请核对有无连续的细胞分界。";
        BoundaryAdvisor.Hint hint=new BoundaryAdvisor.Hint(p,cut,w,h,.5,why,false,features);
        hint.viewScale=scale;
        hint.first=d.pixels(p.a);hint.second=d.pixels(p.b);
        double all=u+(double)v,hit=t.a+(double)t.b;
        int c=hint.first.length,b=hint.second.length;
        double[] z=new double[DIM];
        double[] stat={section?1:0,cut!=null?1:0,hit/one,hit/all,hit/(one+all-hit),t.a/(double)u,t.b/(double)v,
            Math.min(u,v)/(double)Math.max(u,v),t.b/(double)t.a,t.c/(double)t.b,Math.min(c,b)/(double)Math.max(c,b),
            Math.log1p(one/typical),Math.log1p(all/typical),Math.log1p(typical),Math.log1p(one),Math.log1p(all)};
        System.arraycopy(stat,0,z,0,stat.length);System.arraycopy(p.features,0,z,stat.length,p.features.length);
        if(stat.length+p.features.length!=DIM)throw new AssertionError("nucleus interface");
        for(int i=0;i<z.length;i++){
            if(!Double.isFinite(z[i]))return;
            z[i]=(double)(float)Math.max(-15,Math.min(15,z[i]));
        }
        cases.add(new Case(hint,z));
    }
}
