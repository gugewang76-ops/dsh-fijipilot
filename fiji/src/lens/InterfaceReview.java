package lens;

/**
 * Rank locations separately from the direction of a hypothetical edit.
 * Visual evidence is an ordering feature. It is not a probability of a correct edit.
 * All preferences are bounded per-experiment and can only reorder the audit list.
 */
final class InterfaceReview {
    private final EvidenceForest forest,direction;
    private final boolean tissue;
    InterfaceReview(SeedCells.Output output){
        String method=output.summary.get("seedAlgorithm");
        tissue="FP-Tissue-2".equals(method);
        forest=tissue?new EvidenceForest("tissue-contact.bin",ContactEvidence.DIM):
            "FP-Culture-1".equals(method)?new EvidenceForest("culture-contact.bin",ContactEvidence.DIM):null;
        direction=!tissue&&forest!=null?new EvidenceForest("culture-direction.bin",ContactEvidence.DIM):null;
    }
    boolean active(){return forest!=null;}
    void rank(BoundaryAdvisor.Hint q){
        q.caution=true;
        if(!active()||q.evidence==null||q.evidence[59]!=1)return;
        double context=forest.score(q.evidence);
        // In sparse sections there are few examples of a supported split. Give
        // the weaker instance support more influence than the interface estimate.
        double weaker=1-q.evidence[27],share=tissue?.70:.25;
        q.visual=(1-share)*context+share*weaker;
        double local=Math.max(-.20,Math.min(.20,q.feedback));
        q.order=q.visual+local+.05*(Math.max(0,Math.min(1,q.selection))-.5);
        double gate=tissue?.47:.61;
        // Only the culture cohort provided sufficient directional examples.
        // Keep uncertainty separate from review value; serious boundary risks
        // stay visible even when the suggested edit is an unlikely solution.
        if(direction!=null){
            double plausibility=direction.score(q.evidence);
            q.order+=.35*(plausibility-.20);
            if(plausibility<.16&&q.visual<gate+.12&&q.feedback<=.10&&!q.repeat)
                q.order=Math.min(q.order,gate-.01);
        }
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
