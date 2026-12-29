package lens;

import java.awt.image.BufferedImage;
import java.util.*;
import static lens.BoundaryAdvisor.Hint;
import static lens.BoundaryTest.*;

public final class LimitedEvidenceTest {
    static int[] colors(BufferedImage image){
        int n=image.getWidth();
        return image.getRGB(0,0,n,n,null,0,n);
    }
    static Hint contact(Analysis a,boolean split)throws Exception{
        Hint row=BoundaryAdvisor.review(a,teach(split)).get(0);
        row.guardAvailable=true;row.limitedEvidence=true;row.deferred=false;
        VisitOrder.attach(Collections.singletonList(row),new ReviewProfile().compare(VisitPreference.CULTURE));
        return row;
    }
    static void testCrops(boolean split)throws Exception{
        Analysis a=InstanceLearnerTest.scene(80,split);
        Hint q=contact(a,split);
        Result old=a.result;
        int[] ids=DenseEdit.copy(a.gray,a.p,a.result);
        BoundaryCrops z=new BoundaryCrops(a,q,0,480);
        int[] unchanged=colors(z.signal());
        ok(!z.clipped(),"small view");
        ok(Arrays.equals(unchanged,colors(new ReviewCrop(a,z.x0,z.y0,z.side).image(0))),"raw signal");
        int[] current=colors(z.outline(false)),other=colors(z.outline(true));
        ok(!Arrays.equals(current,other)&&!Arrays.equals(unchanged,current)&&!Arrays.equals(unchanged,other),"distinct overlays");
        ok(Arrays.equals(unchanged,colors(z.signal())),"stable raw");
        ok(Arrays.equals(ids,DenseEdit.copy(a.gray,a.p,a.result))&&a.result==old&&!a.hasFeedback(),"read only");
        final int gold=BoundaryCrops.GOLD.getRGB();
        ok(Arrays.stream(current).anyMatch(v->v==gold)!=split,"original separation");
        ok(Arrays.stream(other).anyMatch(v->v==gold)==split,"alternate separation");
        ok(q.explicitPreview(),"requires action");
        q.limitedEvidence=false;ok(!q.explicitPreview(),"ordinary");
        q.contrast=true;ok(q.explicitPreview()==split,"nucleus contrast");
        q.contrast=false;q.limitedEvidence=true;
        a.keep(q);
        ok(a.result.boundaryReview.size()==1&&a.result.boundaryReview.get(0).split("\t",-1).length==6,"audit schema");
        ok(a.result.boundaryReview.get(0).contains("依据有限"),"explicit decision note");
        a.undo();ok(a.kept.isEmpty()&&a.result.boundaryReview.isEmpty(),"undo clears effective feedback");
    }
    public static void main(String[] args)throws Exception{
        checks=0;
        ok(!InterfaceReview.limited(true,.29)&&!InterfaceReview.limited(false,.15),"strict boundaries");
        ok(InterfaceReview.limited(true,.16)&&!InterfaceReview.limited(false,.16),"different floors");
        ok(InterfaceReview.limited(true,Double.NaN)&&InterfaceReview.limited(false,Double.NEGATIVE_INFINITY),"non-finite");
        for(String method:new String[]{"FP-Culture-1","FP-Tissue-2","FP-Seed-1","FP-proSPC-1"}){
            SeedCells.Output image=new SeedCells.Output(64);image.summary.put("seedAlgorithm",method);
            InterfaceReview review=new InterfaceReview(image);
            Hint q=VisitPreferenceTest.make(8,true);
            q.guardAvailable=q.limitedEvidence=true;review.rank(q);
            ok(!q.guardAvailable&&!q.limitedEvidence,"missing features");
            q.evidence[59]=1;review.rank(q);
            ok(q.guardAvailable==method.equals("FP-Culture-1"),"eligibility "+method);
            if(!q.guardAvailable)ok(!q.limitedEvidence,"transfer "+method);
            else{
                double guard=new EvidenceForest("culture-caution.bin",80).score(q.evidence);
                ok(q.limitedEvidence==InterfaceReview.limited(q.split,guard),"locked guard");
            }
        }
        for(boolean split:new boolean[]{false,true})testCrops(split);
        System.out.println("LimitedEvidenceTest PASS "+checks);
    }
}
