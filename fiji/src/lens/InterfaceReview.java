package lens;

/**
 * Rank locations separately from the direction of a hypothetical edit.
 * Visual evidence is an ordering feature. It is not a probability of a correct edit.
 * All preferences are bounded per-experiment and can only reorder the audit list.
 */
final class InterfaceReview {
    private final EvidenceForest forest,direction,guard;
    static boolean limited(boolean split,double score){
        // Separate development cutoffs. These values are not calibrated probabilities.
        return !Double.isFinite(score)||score<(split?.29:.15);
    }
    private final boolean tissue,shore,scale;
    final int family;
    InterfaceReview(SeedCells.Output output){
        String method=output.summary.get("seedAlgorithm");
        tissue=ProSpc.usesTissue(method);
        shore=ShoreCells.NAME.equals(method);
        scale=ScaleOrder.active(method);
        family=shore||ProSpc.NAME.equals(method)?VisitPreference.PROSPC:tissue?VisitPreference.TISSUE:VisitPreference.CULTURE;
        forest=shore?null:tissue?new EvidenceForest("tissue-contact.bin",ContactEvidence.DIM):
            "FP-Culture-1".equals(method)?new EvidenceForest("culture-contact.bin",ContactEvidence.DIM):null;
        direction=!tissue&&forest!=null?new EvidenceForest("culture-direction.bin",ContactEvidence.DIM):null;
        guard=direction==null?null:new EvidenceForest("culture-caution.bin",ContactEvidence.DIM);
    }
    boolean active(){return forest!=null;}
    void rank(BoundaryAdvisor.Hint q){
        q.caution=true;
        q.guardAvailable=q.limitedEvidence=false;
        if(shore||scale){
            q.guardAvailable=q.limitedEvidence=q.deferred=q.orderOnly=true;
            int at=q.prompt.indexOf(" · ");
            q.prompt=(scale?"备查 · 新方法分合仅提示位置":"备查 · proSPC 分合依据有限")+(at<0?"":q.prompt.substring(at));
            return;
        }
        if(!active()||q.evidence==null||q.evidence[59]!=1)return;
        double context=forest.score(q.evidence);
        // In sparse sections there are few examples of a supported split. Give
        // the weaker instance support more influence than the interface estimate.
        double weaker=1-q.evidence[27],share=tissue?.70:.25;
        q.visual=(1-share)*context+share*weaker;
        double local=Math.max(-.20,Math.min(.20,q.feedback));
        double base=q.visual+.05*(Math.max(0,Math.min(1,q.selection))-.5);
        q.order=base+local;
        double plausibility=0;
        double gate=tissue?.47:.61;
        // Only the culture cohort provided sufficient directional examples.
        // Keep uncertainty separate from review value; serious boundary risks
        // stay visible even when the suggested edit is an unlikely solution.
        if(direction!=null){
            plausibility=direction.score(q.evidence);
            q.guardAvailable=true;
            q.limitedEvidence=limited(q.split,guard.score(q.evidence));
            base+=.35*(plausibility-.20);
            if(plausibility<.16&&q.visual<gate+.12)base=Math.min(base,gate-.01);
            q.order+=.35*(plausibility-.20);
            if(plausibility<.16&&q.visual<gate+.12&&q.feedback<=.10&&!q.repeat)
                q.order=Math.min(q.order,gate-.01);
        }
        q.sample=VisitPreference.Input.from(q,family,base,plausibility);
        // Sparse feedback must not suppress regions with independent visual support.
        if(!q.veto&&q.feedback<0&&q.visual>=gate+(tissue?.03:.12))q.order=Math.max(q.order,gate);
        q.deferred=q.veto||!q.repeat&&q.order<gate;
        if(q.repeat&&!q.veto)q.order=Math.max(q.order,1.01);
        String note=q.prompt.indexOf(" · ")<0?"核对两侧轮廓":q.prompt.substring(q.prompt.indexOf(" · ")+3);
        q.prompt=(q.deferred?"备查":"优先")+" · "+(weaker>.43?"原轮廓待核对":"核对接触边界")+" · "+note;
    }
    static boolean retain(BoundaryAdvisor.Hint q){
        return q.visual>=0||ReviewProfile.worthKeeping(q);
    }
}
