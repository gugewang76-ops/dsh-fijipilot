package lens;
import java.nio.file.*;
import java.util.*;
import ij.gui.*;
public final class BoundaryTest {
    static int checks;
    static void ok(boolean b,String msg){checks++;if(!b)throw new AssertionError(msg);}
    static void reject(Runnable r){
        try{r.run();throw new AssertionError("invalid operation accepted");}catch(IllegalArgumentException good){checks++;}
    }
    static byte[] teach(boolean split)throws Exception{
        return InstanceLearnerTest.teach(InstanceLearnerTest.scene(45,split),null,split);
    }
    static void exercise(boolean split)throws Exception{
        Analysis a=InstanceLearnerTest.scene(80,split);
        Result base=a.result;byte[] lib=teach(split);
        List<BoundaryAdvisor.Hint> hints=BoundaryAdvisor.suggest(a,lib);
        ok(hints.size()==1,"one hint "+split+" count "+hints.size());
        BoundaryAdvisor.Hint h=hints.get(0);
        ok(h.split==split&&h.personal&&h.stillFits(base),"transfer");
        ok(a.result==base&&a.instanceEdits.isEmpty()&&a.history.isEmpty(),"read only");
        Result after=h.apply(a);ok(a.result==base&&after.rows.size()==(split?2:1),"preview");
        ok(base.summary.get("positivePixels").equals(after.summary.get("positivePixels")),"area preserved");
        byte[] negative=InstanceLearner.withNegatives(lib,a,hints);
        ok(BoundaryAdvisor.suggest(a,negative).isEmpty(),"do not repeat rejected suggestion");
        ok(InstanceLearner.apply(negative,a.gray,a.p,a.regions,base).rows.size()==base.rows.size(),"no auto after negative");
        ok(InstanceLearner.describe(negative).contains("保留 1"),"version");
        ok(Arrays.equals(negative,InstanceLearner.withNegatives(negative,a,hints)),"deduplicate");
        ok(InstanceLearner.describe(InstanceLearner.withNegatives(null,a,hints)).contains("保留 1"),"negative without positive");
        h.accept(a);ok(a.result.rows.equals(after.rows)&&a.result.boundaryReview.get(0).startsWith("accept"),"confirm");
        reject(()->h.accept(a));
        byte[] learned=InstanceLearner.learn(null,a.gray,a.p,a.regions,a.instanceStart,a.instanceEdits);
        ok(InstanceLearner.describe(learned).contains(split?"分开 1":"合并 1"),"positive");
        Analysis b=InstanceLearnerTest.scene(80,split);
        reject(()->b.adjust(h,new Line(5,3,5,33)));ok(b.result.rows.size()==base.rows.size(),"invalid redraw retained");
        b.adjust(h,split?new Line(79,24,79,57):new PointRoi(new int[]{70,90},new int[]{40,40},2));
        ok(b.result.boundaryReview.get(0).startsWith("redraw")&&b.result.rows.size()==after.rows.size(),"redraw");
        ok(b.instanceEdits.get(0).hint==null,"use manual correction");
    }
    public static void main(String[] args)throws Exception{
        exercise(true);exercise(false);
        Workflow f=new Workflow("IF",3,16);f.add("CELLS 1 2 true 0");f.add("ADVISE");f.add("MEASURE");
        Path flow=Files.createTempFile(Paths.get(args[0]),"advice",".fpflow");
        Files.write(flow,f.code().getBytes("UTF-8"));f=Workflow.load(flow);
        Analysis a=f.begin(ExperimentTest.pair(),false);
        ok(a.advisory!=null&&a.position==2&&a.stages.isEmpty()&&a.result.rows.size()==2,"pause");
        f.advance(a,false);ok(a.stages.size()==1&&a.result.rows.size()==2,"unchanged when skipped");
        Workflow bad=new Workflow("IF",1,8);bad.add("ADVISE");reject(()->bad.begin(AutoReviewTest.blob(),false));
        System.out.println("BoundaryTest PASS "+checks);
    }
}