package lens;
import ij.gui.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;
import static java.nio.charset.StandardCharsets.UTF_8;
public final class ReviewQueueTest {
    public static void main(String[] args)throws Exception{
        tests=0;
        Analysis a=CellReviewTest.scene();
        CellCheck omitted=a.cellOutput.checks.remove(1);
        for(int i=0;i<315;i++){
            int x=i%21*6,y=i/21*2;
            int[] points={y*144+x,y*144+x+1,y*144+x+144,y*144+x+145};
            a.cellOutput.checks.add(new CellCheck(x,y,new double[17],.16,0,points,true,"可能漏检"));
        }
        a.cellOutput.checks.add(omitted);a.compute();
        Result r=a.result;
        check(r.suspects.size()==317&&"316".equals(r.summary.get("possibleMisses")),"incomplete queue");
        check(ReviewPins.nextMiss(r.suspects,-1)==1&&CellCheck.lookup(a,1)==omitted,"first miss");
        check(ReviewPins.nextMiss(r.suspects,1)==2&&ReviewPins.nextMiss(r.suspects,316)==1,"miss cycling");
        check(CellCheck.lookup(a,316).x==120&&CellCheck.lookup(a,316).y==28,"lost last page");
        Overlay ov=new Overlay();ReviewNotes.paint(ov,r.suspects,316,144,100);
        check(ov.size()==17&&ov.get(16).getStrokeColor().equals(java.awt.Color.YELLOW),"active page");
        check(r.summary.get("cellPercent").equals(r.summary.get("positivePercent"))&&
                "instance_coverage".equals(r.summary.get("percentMeaning")),"coverage label");
        Path d=Files.createTempDirectory(Paths.get(args[0]),"pins-");
        Store.export(d,"test",a.gray,a.p,a.regions,r,a.events);
        List<String> rows=Files.readAllLines(d.resolve("Sample-test/review.tsv"),UTF_8);
        check(rows.size()==318&&rows.get(317).contains("317\t120\t28")&&rows.get(317).endsWith("no\t"),"lost export");
        check(rows.get(1).endsWith("yes\t1")&&rows.get(2).endsWith("no\t"),"wrong status");
        CellCheck.edit(a,CellCheck.lookup(a,316),1,null);
        check(a.result.rows.size()==2&&a.result.suspects.size()==316,"late edit");
        a.undo();check(a.result.suspects.size()==317,"lost pins after undo");
        a.fixCount(true,new Line(38,15,38,78));
        check(a.result.suspects.size()==316&&a.result.rows.size()==2,"stale changed pin");
        check("0".equals(a.result.summary.get("pendingCells")),"manual split pending");
        for(Map<String,String> row:a.result.rows)check("boundary_changed".equals(row.get("cellReview")),"manual status");
        a.undo();
        Result projected=Engine.recount(a.gray,a.p,a.regions,a.result,DenseEdit.copy(a.gray,a.p,a.result));
        for(Map<String,String> row:projected.rows)row.put("cellReview","boundary_changed");
        ReviewPins.recount(projected,true);
        check("model_boundary".equals(projected.rows.get(0).get("cellReview"))&&"1".equals(projected.summary.get("pendingCells")),"model mark");
        ReviewPins.recount(projected,false);
        check("1".equals(projected.summary.get("pendingModelCells")),"lost model review after unrelated manual edit");
        Analysis b=InstanceLearnerTest.scene(45,true);
        byte[] known=InstanceLearnerTest.teach(InstanceLearnerTest.scene(45,true),null,true);
        b.result.summary.put("pendingCells","1");b.result.summary.put("instanceSeparation","cells");
        for(Map<String,String> row:b.result.rows)row.put("cellReview","review");
        Result preview=InstanceLearner.apply(known,b.gray,b.p,b.regions,b.result);
        check(preview.rows.size()==2&&"2".equals(preview.summary.get("pendingCells")),"one split is two instances");
        System.out.println("ReviewQueueTest PASS "+tests);
    }
}
