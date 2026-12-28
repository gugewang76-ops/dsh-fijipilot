package lens;
import ij.gui.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;

public class PriorityTest{
    static int n=0;
    static void check(boolean ok,String reason){n++;if(!ok)throw new AssertionError(reason);}
    static void exercise(boolean split)throws Exception{
        Analysis a=InstanceLearnerTest.scene(80,split);
        byte[] old=BoundaryTest.teach(split);Result initial=a.result;
        BoundaryAdvisor.Hint h=BoundaryAdvisor.review(a,old).get(0);
        check(a.result==initial&&h.cue!=null&&!h.deferred,"legacy migration");
        a.keep(h);
        byte[] rejected=InstanceLearner.feedback(old,a);
        check(Arrays.equals(rejected,InstanceLearner.feedback(rejected,a)),"no duplicate");
        check(InstanceLearner.describe(rejected).contains("拒绝 1"),"declined");
        InstanceLearner m=InstanceLearner.forField(rejected,a);
        m.reviews.assess(h,m.compare(h.vector,split),true);
        check(h.deferred&&h.prompt.contains("拒绝"),"reject rank");
        a=InstanceLearnerTest.scene(80,split);
        h=BoundaryAdvisor.review(a,old).get(0);
        double before=h.order;h.accept(a);
        byte[] positive=InstanceLearner.feedback(old,a);
        check(InstanceLearner.describe(positive).contains("复核采纳 1"),"positive");
        Analysis b=InstanceLearnerTest.scene(80,split);
        BoundaryAdvisor.Hint updated=BoundaryAdvisor.review(b,positive).get(0);
        check(updated.order>before,"accepted rank");
        b.adjust(updated,split?new Line(79,24,79,57):new PointRoi(new int[]{70,90},new int[]{40,40},2));
        byte[] redraw=InstanceLearner.feedback(positive,b);
        check(InstanceLearner.describe(redraw).contains("改画 1"),"edited rank");
        check(InstanceLearner.describe(redraw).contains("复核采纳 0"),"exact correction replaces acceptance");
        check(b.instanceEdits.get(0).hint==null&&b.instanceEdits.get(0).original!=null,"stroke preserved");
        check(b.result.boundaryReview.get(0).contains("优先"),"decision trail");
        for(int j=1;j<=2;j++){
            try{InstanceLearner.describe(Arrays.copyOf(redraw,redraw.length-j));throw new AssertionError("truncation");}
            catch(IOException expected){n++;}
        }
        byte[] invalid=redraw.clone();Arrays.fill(invalid,invalid.length-4,invalid.length,(byte)255);
        try{InstanceLearner.describe(invalid);throw new AssertionError("non-finite");}
        catch(IOException expected){n++;}
    }
    public static void main(String[] args)throws Exception{
        exercise(false);exercise(true);
        boolean bad=false;try{new CellPlan(1,2,false,0,true);}catch(IllegalArgumentException e){bad=true;}
        check(bad,"inconsistent flags");
        Workflow p=new Workflow("IF",2,16);
        p.add("CELLS 1 2 true 0 irregular");p.add("TRIAGE");p.add("MEASURE");
        Path f=Files.createTempFile(Paths.get(args[0]),"check-",".fpflow");Files.write(f,p.code().getBytes("UTF-8"));
        Workflow loaded=Workflow.load(f);
        check(loaded.steps.get(0).cells.irregular&&loaded.steps.get(1).isReview(),"new flow");
        Workflow invalid=new Workflow("IF",1,8);invalid.add("TRIAGE");invalid.add("TRIAGE");
        try{invalid.validate();throw new AssertionError("duplicate");}catch(IllegalArgumentException expected){n++;}
        System.out.println("PriorityTest PASS "+n);
    }
}