package lens;

import java.util.*;
import static lens.BoundaryAdvisor.Hint;

/** Same evidence, two additional centre settings. Disagreements are locations
 * for inspection. No alternate pixels are ever sent to the measurement path. */
final class CellContacts {
    private CellContacts(){}
    static boolean room(SeedCells.Output x){
        boolean ok=Segments.room(80L*x.labels.length+32L*1024*1024);
        x.summary.put("cellCentreCheck",ok?"local_disagreement":"insufficient_memory");
        if(!ok)x.warnings.add("当前可用内存不足，未比较细胞中心判定。请分块复查相邻轮廓");
        return ok;
    }
    static boolean active(Analysis a){
        return a!=null&&a.cellPlan!=null&&a.cellOutput!=null&&
            (a.cellPlan.membrane||ShoreCells.METHOD.equals(a.cellPlan.method))&&
            a.cellOutput.summary.containsKey("cellCentreCheck");
    }
    // Evaluate both sides as positive-only clicks. Mutual capture of the
    // opposite centre argues against a split. A join must also span both sides.
    static boolean agrees(boolean membrane,boolean split,double[] z){
        if(z==null||z[2]<.80)return false;
        if(!split)return z[4]>=.50&&z[16]>=.35;
        return membrane?z[12]>=.65:z[16]<.50;
    }
    static List<Hint> review(Analysis a,InstanceLearner model,int[] ids){
        List<Hint> locations=positions(a,model,ids);
        if(locations.isEmpty())return locations;
        boolean membrane=a.cellPlan.membrane;
        int group=membrane?VisitPreference.MEMBRANE:VisitPreference.PROSPC;
        locations.sort(Comparator.comparingDouble(q->-q.order));
        List<Hint> queue=new ArrayList<>();
        int split=0,merge=0;
        PromptContact probe=new PromptContact(new ScalePrompt(a));
        for(Hint q:locations){
            Segments.interrupted();
            if(q.split?++split>24:++merge>12)continue;
            double[] z=probe.features(q);
            if(!agrees(membrane,q.split,z))continue;
            double direction=q.split?(membrane?z[12]:1-z[16]):z[16];
            q.visual=.55*q.visual+.45*direction;
            q.selection=q.visual;
            q.order=q.selection+Math.max(-.20,Math.min(.20,q.feedback));
            q.sample=VisitPreference.Input.from(q,group,q.order,direction);
            queue.add(q);
        }
        List<Hint> chosen=NuclearPairs.unique(queue,new BitSet());
        if(chosen.size()>12)chosen=new ArrayList<>(chosen.subList(0,12));
        VisitOrder.attach(chosen,model.reviews.compare(group));
        PixelGuard.check(a);
        return chosen;
    }
    static List<Hint> positions(Analysis a,InstanceLearner model,int[] ids){
        PixelGuard.check(a);
        SeedCells.Output x=a.cellOutput;
        boolean membrane=a.cellPlan.membrane;
        int group=membrane?VisitPreference.MEMBRANE:VisitPreference.PROSPC;
        List<Hint> queue=new ArrayList<>();
        if(x.fineLabels==null||x.coarseLabels==null)return queue;
        BitSet locked=NuclearPairs.protect(a,ids);
        if(locked.cardinality()>=a.result.rows.size())return queue;
        Segments.check(Segments.room(60L*ids.length+32L*1024*1024),"复核空间不足，请分块比较相邻细胞");
        ReviewProfile.Field field=new ReviewProfile.Field(a,ids);
        double[] prior=new double[a.result.rows.size()+1];
        for(CellCheck t:x.checks)if(t.id>0){
            int at=t.x+t.y*field.w;
            if(ids[at]>0&&x.labels[at]==t.id)prior[ids[at]]=t.rank;
        }
        for(boolean fine:new boolean[]{true,false}){
            Segments.interrupted();
            NuclearPairs pair=new NuclearPairs(field.body,ids,fine?x.fineLabels:x.coarseLabels,locked,false,false,0,true);
            for(NuclearPairs.Case v:pair.evaluate()){
                Hint q=v.hint;
                if(q.split!=fine)continue;
                // Reject weak overlap, slivers and three-way contacts. The pair
                // engine already checks connectivity of both simulated pieces.
                double[] f=v.stats;
                if(f[4]<.57||f[10]<.135||f[9]>.35)continue;
                q.cue=field.describe(q);
                double left=prior[q.a],right=q.split?left:prior[q.b];
                q.evidence=new double[ContactEvidence.DIM];
                q.evidence[27]=Math.min(left,right);q.evidence[28]=Math.max(left,right);
                model.reviews.assess(q,new double[]{1,1,1},false,true);
                if(q.veto)continue;
                double gap=membrane?ReviewProfile.clip(1.5*(f[31]-.88)):
                    ReviewProfile.clip(.70*(1.-q.cue[17])+.30*(1.-f[31]));
                double direction=q.split?gap:1.-gap;
                double size=q.split?ReviewProfile.clip(f[11]-.55):ReviewProfile.clip(1.25-f[11]);
                q.visual=.32*f[4]+.16*f[10]+.20*size+.20*direction+.12*(1.-q.evidence[27]);
                q.selection=q.visual;
                q.order=q.selection+Math.max(-.20,Math.min(.20,q.feedback));
                q.guardAvailable=q.limitedEvidence=q.caution=q.orderOnly=q.deferred=true;
                q.sample=VisitPreference.Input.from(q,group,q.order,direction);
                q.centreCheck=true;
                q.prompt="备查 · 细胞中心判定有分歧 · 仅提示位置"+(q.repeat?" · 同特征曾修订":"");
                queue.add(q);
            }
        }
        PixelGuard.check(a);
        return queue;
    }
}
