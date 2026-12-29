package lens;

import ij.ImagePlus;
import ij.gui.*;
import ij.process.ImageProcessor;
import java.io.IOException;
import java.util.*;
import static lens.Segments.check;

/** Read-only, ranked review queue. Descriptors and cut scores never authorize a measurement. */
final class BoundaryAdvisor {
    static final class Hint {
        final int a,b,x,y,w,h;
        final boolean split,personal;
        final String reason;
        final double score;
        final float[] vector;
        final DenseSplit.Cut cut;
        int[] first,second;
        float[] cue;
        double order,selection,visual=-1;
        double[] evidence;
        boolean caution,veto,repeat,lightHistory;
        // Only an interaction guard. Never used in selection, ranking or learning.
        boolean guardAvailable,limitedEvidence;
        String evidenceNote(){return limitedEvidence?" · 分合依据有限":"";}
        int viewScale;
        boolean locationOnly(){return orderOnly&&(!contrast||viewScale>0&&(split||deferred||visual<.70));}
        boolean explicitPreview(){return limitedEvidence||contrast&&split;}
        double feedback;
        VisitPreference.Input sample;
        VisitOrder.Place place;
        boolean deferred,extra,contrast,orderOnly,centreCheck;
        double risk;
        String prompt="";
        Hint(DenseMerge.Pair pair,DenseSplit.Cut cut,int w,int h,double score,String reason,boolean personal,float[] v){
            split=cut!=null;this.cut=cut;this.score=score;this.reason=reason;this.personal=personal;
            this.w=w;this.h=h;vector=v;a=pair.a;b=split?0:pair.b;
            x=split?cut.x:pair.x;y=split?cut.y:pair.y;
        }
        String title(){return (locationOnly()?"核对局部":split?"对照拆分":"对照合并")+"  ("+x+", "+y+")";}
        boolean stillFits(Result r){
            if(r==null||r.instances==null||r.instances.getWidth()!=w||r.instances.getHeight()!=h)return false;
            ImageProcessor ids=r.instances.getProcessor();
            int left=(int)ids.getf(first[0]),right=(int)ids.getf(second[0]);
            if(left<1||right<1||(left==right)!=split)return false;
            if(Integer.parseInt(r.rows.get(left-1).get("pixels"))!=first.length+(split?second.length:0))return false;
            if(!split&&Integer.parseInt(r.rows.get(right-1).get("pixels"))!=second.length)return false;
            for(int i:first)if(ids.getf(i)!=left)return false;
            for(int i:second)if(ids.getf(i)!=right)return false;
            return true;
        }
        Result apply(Analysis a){return apply(a.gray,a.p,a.regions,a.result);}
        Result apply(ImagePlus gray,Params p,List<Roi> regions,Result current){
            check(stillFits(current),"这一处已变动，请重新查找建议");
            int[] labels=DenseEdit.copy(gray,p,current);
            int left=labels[first[0]],right=labels[second[0]],n=current.rows.size();
            BitSet touched=new BitSet();touched.set(left);touched.set(right);
            int next=split?n+1:left;
            for(int i:second)labels[i]=next;
            return DenseEdit.finish(gray,p,regions,current,labels,n+(split?1:-1),split?"split":"merge",touched);
        }
        void accept(Analysis a){
            check(!locationOnly(),"这里只标出复核位置。如需变更，请手动画线或点选两个中心，并核对原图");
            a.commitEdit(new InstanceChange(a,this),split,"x="+x+" y="+y+" "+reason);
        }
        int[] pixels(boolean right){return right?second:first;}
    }

    private static double unit(double n){return Math.max(0,Math.min(1,n));}
    private static double strength(double d){return Math.exp(-1.65*d*d);}
    static List<Hint> suggest(Analysis a,byte[] bytes)throws IOException{
        return build(a,bytes,false,false);
    }
    static List<Hint> review(Analysis a,byte[] bytes)throws IOException{
        return build(a,bytes,true,false);
    }
    static List<Hint> inspect(Analysis a,byte[] bytes)throws IOException{
        return build(a,bytes,true,true);
    }
    private static List<Hint> build(Analysis a,byte[] bytes,boolean smart,boolean all)throws IOException{
        check(!a.wb()&&a.result.instances!=null,"请先运行核引导或启用粘连核、密集核");
        InstanceLearner model=InstanceLearner.forField(bytes,a);
        int w=a.gray.getWidth(),h=a.gray.getHeight(),n=a.result.rows.size();
        if(n==0)return new ArrayList<>();
        int[] ids=DenseEdit.copy(a.gray,a.p,a.result);

        if(!all&&CellContacts.active(a))return CellContacts.review(a,model,ids);
        DenseSplit d=InstanceLearner.objects(a.gray,a.p,ids,a.result);
        List<Hint> raw=new ArrayList<>();
        boolean extra=smart&&a.cellOutput!=null&&a.cellPlan!=null;
        ReviewProfile.Field view=smart?new ReviewProfile.Field(a,ids):null;
        ContactEvidence evidence=extra?new ContactEvidence(a,ids,view):null;
        InterfaceReview review=extra&&!all?new InterfaceReview(a.cellOutput):null;
        Nuclei nu=a.cellOutput==null?null:new Nuclei(ids,n,w,a.cellOutput.nuclearCore);
        for(DenseMerge.Pair pair:d.pairs())rank(model,pair,null,nu,w,h,raw,extra);
        DenseSplit.Cut[] cuts=new DenseSplit.Cut[n+1];
        for(int id=1;id<=n;id++){
            if((id&31)==0)Segments.interrupted();
            DenseSplit.Cut cut=extra?d.guided(id,view.core,view.typical):null;
            if(cut!=null){cuts[id]=cut;continue;}
            cut=d.candidate(id);
            if(cut!=null&&d.connected(cut))cuts[id]=cut;
        }
        int[] divided=ids.clone();
        for(int i=0;i<ids.length;i++){
            DenseSplit.Cut c=cuts[ids[i]];
            if(c!=null&&c.right(i%w,i/w))divided[i]+=n;
        }
        DenseSplit sep=new DenseSplit(a.gray.getProcessor(),divided,InstanceLearner.floor(a.gray,a.p,ids),n*2,1);
        if(nu!=null)nu=new Nuclei(divided,n*2,w,a.cellOutput.nuclearCore);
        for(DenseMerge.Pair p:sep.pairs()){
            if(p.a<=n&&p.b==p.a+n)rank(model,p,cuts[p.a],nu,w,h,raw,extra);
        }
        raw.sort(Comparator.<Hint>comparingInt(x->x.extra?1:0).thenComparingDouble(x->-x.score).thenComparingInt(x->x.a));
        List<Hint> out=new ArrayList<>();BitSet occupied=new BitSet();
        Map<Integer,int[]> cache=new HashMap<>();
        int tried=0;
        if(!all&&extra)for(Hint keep:a.kept)if(keep.stillFits(a.result)){
            // Renumbering can change after edits. Reserve current ids, never stale ids.
            occupied.set(ids[keep.first[0]]);occupied.set(ids[keep.second[0]]);
        }
        for(Hint q:raw){
            if(!extra&&q.extra&&++tried>24)break;
            if(!extra&&(occupied.get(q.a)||occupied.get(q.b)))continue;
            if(extra&&out.size()>=192)break;
            DenseSplit src=q.split?sep:d;
            int next=q.split?q.a+n:q.b;
            if(src.count(q.a)<12||src.count(next)<12)continue;
            if(q.split){
                q.first=src.pixels(q.a);q.second=src.pixels(next);
            }else{
                q.first=cache.computeIfAbsent(q.a,src::pixels);
                q.second=cache.computeIfAbsent(next,src::pixels);
            }
            if(smart){
                q.cue=view.describe(q);
                // Compute the personal ranking only after choosing a disjoint list.
                // Exact repeats keep their own earlier treatment.
                if(extra){
                    q.evidence=evidence.describe(q);
                }
                boolean measured=review!=null&&review.active()&&q.evidence!=null&&q.evidence[59]==1;
                model.reviews.assess(q,model.compare(q.vector,q.split),extra,measured);
                if(review!=null)review.rank(q);
                if(!all&&q.extra&&!InterfaceReview.retain(q))continue;
            }
            if(!extra){occupied.set(q.a);if(!q.split)occupied.set(q.b);}
            out.add(q);if(!extra&&out.size()==12)break;
        }
        if(smart)out.sort(Comparator.<Hint>comparingInt(x->x.deferred?1:0).thenComparingDouble(x->-x.order));
        if(!extra||all)return out;
        List<Hint> chosen=new ArrayList<>();
        for(Hint q:out){
            if(occupied.get(q.a)||occupied.get(q.b))continue;
            occupied.set(q.a);if(!q.split)occupied.set(q.b);
            if(chosen.size()>=6&&!q.deferred){
                q.deferred=true;q.prompt="备查"+q.prompt.substring(2);
            }
            chosen.add(q);if(chosen.size()==(review.active()?24:12))break;
        }
        if(review.active())VisitOrder.attach(chosen,model.reviews.compare(review.family));
        return chosen;
    }

    // Distinct concentrated nuclear signals on both sides support a split.
    // A single continuous nuclear footprint can be cut artificially by a watershed.
    static final class Nuclei{
        final int[] count;
        final double[] sx,sy;
        final int typical;
        Nuclei(int[] labels,int n,int w,BitSet core){
            count=new int[n+1];sx=new double[n+1];sy=new double[n+1];
            for(int i=core.nextSetBit(0);i>=0;i=core.nextSetBit(i+1)){
                int k=labels[i];if(k==0)continue;
                count[k]++;sx[k]+=i%w;sy[k]+=i/w;
            }
            int[] sizes=count.clone();Arrays.sort(sizes);typical=Math.max(16,sizes[(n+1)/2]);
        }
        double distance(DenseMerge.Pair p){
            int i=p.a,j=p.b,u=count[i],v=count[j];
            if(Math.min(u,v)<Math.max(5,typical*.09))return 0;
            return Math.hypot(sx[i]/u-sx[j]/v,sy[i]/u-sy[j]/v)/Math.sqrt(u+v);
        }
    }
    private static void rank(InstanceLearner model,DenseMerge.Pair p,DenseSplit.Cut cut,Nuclei nuclei,int w,int h,List<Hint> out,boolean expand){
        boolean cells=nuclei!=null;
        double separation=cells?nuclei.distance(p):0;
        boolean split=cut!=null;
        float[] vector=InstanceLearner.features(p);if(vector==null)return;
        double[] dist=model.compare(vector,split);
        // Keep the physical candidate pool independent of feedback while
        // evaluating the review queue. Do not silently pre-filter negatives.
        if(expand&&!model.reviews.empty())Arrays.fill(dist,Double.POSITIVE_INFINITY);
        boolean reserve=dist[2]<.18||dist[2]<.40&&dist[2]<dist[0]+.035;
        if(reserve&&!expand)return;
        boolean personal=dist[0]<.92;
        double same=strength(dist[0]),opposite=strength(dist[1]),negative=strength(dist[2]);
        double[] f=p.features;
        double shape;
        String why;
        if(split){
            double[] z=cut.feature;
            double narrow=unit((1.03-z[9])/.73),valley=unit((1.02-z[10])/.62);
            double large=unit((z[1]-.03)/.88),balance=unit((z[8]-.09)/.31);
            shape=.28*narrow+.28*valley+.26*large+.12*balance+.06*unit((z[2]-.25)/.55);
            if(cells){
                boolean twin=separation>.85;
                if(!twin&&(shape<.56||narrow+valley<.74)||twin&&(shape<.43||narrow+valley<.42)||!personal&&shape<.60)reserve=true;
                if(reserve&&(!expand||!cut.guided&&(shape<.34||narrow+valley<.36)))return;
                shape+=twin?.11:0;
            }else if(!personal&&(shape<.60||narrow+valley<.76))return;
            why=cut.guided?"检出两团核信号，请排除多核细胞":separation>.85?"两侧有分离的核信号":narrow>.62?"局部连接较窄":valley>.55?"分界信号偏低":large>.55?"面积高于同图典型对象":"候选切线两侧均有前景";
        }else{
            double longTouch=unit((f[8]-.35)/1.05),continuity=unit((f[15]-.53)/.55);
            double small=unit((.82-f[1])/.98),compact=unit((.86-f[4])/.62);
            shape=.29*longTouch+.29*continuity+.24*small+.18*compact;
            if(!personal&&(shape<.75||continuity<.48||longTouch<.48))reserve=true;
            if(reserve&&!expand)return;
            if(cells){
                if(separation>1.38||shape<.63||continuity<.31||longTouch<.36)reserve=true;
                if(reserve&&(!expand||shape<.48||continuity<.27||longTouch<.29||separation>1.7))return;
                shape+=separation>0&&separation<.75?.08:0;
            }
            why=continuity>.75?"接触处信号连续":longTouch>.67?"共享边界较长":"相邻小片可能同属一个对象";
        }
        double priority=.54*shape+.55*same-.23*opposite-.45*negative;
        if(!personal)priority=.57*shape-.24*opposite-.45*negative;
        if(cells){
            priority=.8*shape+(personal?.28*same:0)-.10*opposite-.14*negative;
            if(priority<(split?.45:.51))reserve=true;
            if(reserve&&!expand)return;
        }else if(priority<(personal?.39:.315))return;
        String origin=personal?"相似手工经验":"形态筛查";
        String caution=dist[1]<dist[0]+.07&&dist[1]<.72?"，两类经验接近":"";
        if(cells)caution+=split?"。请核对是否有两个核":"。请排除相邻双核";
        Hint next=new Hint(p,cut,w,h,priority,origin+" · "+why+caution,personal,vector);
        next.extra=reserve;out.add(next);
    }
}
