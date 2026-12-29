package lens;

import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** Inspect sensitivity to four alternate seed settings on the same raw
 * channel. All resulting suggestions are optional and require a preview. */
final class MosaicPairs {
    static final double LOW=.30,HIGH=.30;
    static final class Ranking {
        static final EvidenceForest gain=new EvidenceForest("mosaic-pair-benefit.bin",MosaicProfile.DIM);
        static final EvidenceForest risk=new EvidenceForest("mosaic-pair-risk.bin",MosaicProfile.DIM);
    }
    static boolean current(Analysis a){
        return a!=null&&a.cellPlan!=null&&CompactNuclei.mosaic(a.cellPlan.method);
    }
    private static int[] labels(MosaicProfile profile,int v,int minimum){
        int[] alt=new int[profile.w*profile.h];
        int count=0;
        MosaicRegions regions=new MosaicRegions(profile.w,profile.h,profile.z,MosaicProfile.VARIANTS[v]);
        for(MosaicRegions.Part p:regions.parts())if(p.seeded&&p.pixels.length>=minimum){
            check(count<100000,"核中心候选超过上限，请裁小视野核对");
            count++;for(int k:p.pixels)alt[k]=count;
        }
        return alt;
    }
    static List<BoundaryAdvisor.Hint> review(Analysis a,InstanceLearner learner,ImageProcessor nuclei,int[] ids,BitSet locked){
        check(current(a)&&NuclearPairs.supported(a),"核中心分歧仅限 DAPI 组织核的仅核范围");
        check(Segments.room(128L*ids.length+96L*1024*1024+1),
            "比较核中心的内存不足。请裁小视野或调高 Fiji 内存后重试");
        MosaicMap.Maps prediction=MosaicMap.predict(nuclei);
        if(prediction.half==null)return new ArrayList<>();
        MosaicProfile profile=new MosaicProfile(nuclei.getWidth(),nuclei.getHeight(),MosaicNuclei.full(prediction));
        ReviewProfile.Field context=new ReviewProfile.Field(a,ids);
        ArrayList<BoundaryAdvisor.Hint> queue=new ArrayList<>();
        int min=a.cellPlan.min==0?MosaicNuclei.MIN:a.cellPlan.min;
        BitSet protectedIds=(BitSet)locked.clone();
        for(int v=0;v<MosaicProfile.VARIANTS.length;v++){
            Segments.interrupted();
            int[] other=labels(profile,v,min);
            NuclearPairs scan=new NuclearPairs(nuclei,ids,other,locked,false,true);
            for(NuclearPairs.Case c:scan.evaluate()){
                double[] x=profile.features(c,v);
                BoundaryAdvisor.Hint q=c.hint;
                q.visual=Ranking.gain.score(x);q.risk=Ranking.risk.score(x);
                if(q.visual<LOW||q.risk>HIGH)continue;
                check(q.stillFits(a.result),"实例已变动，请重新核对");
                q.contrast=true;q.orderOnly=true;
                q.cue=context.describe(q);
                learner.reviews.assess(q,new double[]{1,1,1},false);
                // Avoid immediately presenting an almost identical second cut
                // on the very same nucleus after an exact rejection.
                if(q.veto){protectedIds.set(q.a);if(!q.split)protectedIds.set(q.b);continue;}
                q.deferred=true;q.limitedEvidence=true;
                q.selection=q.visual-.8*q.risk;
                q.order=q.selection+Math.max(-.19,Math.min(.19,q.feedback*.40));
                q.prompt="备查 · 核中心分歧"+(q.repeat?" · 同特征曾处理":q.feedback<0?" · 相似建议曾拒绝":q.feedback>0?" · 采纳经验参与排序":"");
                queue.add(q);
            }
        }
        return NuclearPairs.unique(queue,protectedIds);
    }
}
