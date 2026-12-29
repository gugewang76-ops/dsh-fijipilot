package lens;
import ij.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

/** No inferred boundary can silently change the foreground or bypass a pause. */
public final class ScaleContactTest {
    static void hints()throws Exception{
        int w=144,h=128;int[] one=new int[w*h],two=one.clone();
        ShortProcessor image=new ShortProcessor(w,h);
        for(int y=50;y<78;y++)for(int x=55;x<95;x++){
            int p=y*w+x;one[p]=1;two[p]=x<75?1:2;image.set(p,2300+(x-55)*(95-x));
        }
        for(boolean split:new boolean[]{true,false}){
            int[] before=split?one:two,other=split?two:one;
            NuclearPairs model=new NuclearPairs(image,before,other,new BitSet(),false,true,67);
            List<NuclearPairs.Case> cases=model.evaluate();check(cases.size()==1,"dual");
            NuclearPairs.Case item=cases.get(0);
            BoundaryAdvisor.Hint q=item.hint;q.orderOnly=q.contrast=q.limitedEvidence=true;q.visual=.75;
            check(q.viewScale==67&&q.first.length+q.second.length==1120&&q.split==split,"shape and scale");
            check(q.locationOnly()==split&&q.explicitPreview(),"must inspect original");
            check(Analysis.decision("keep",q).contains("nuclear_scale_67"),"provenance");
            if(split)reject(()->q.accept(null));
            else{
                q.deferred=true;check(q.locationOnly(),"nonpriority risk");reject(()->q.accept(null));
                q.deferred=false;q.visual=.69;q.repeat=true;check(q.locationOnly(),"feedback cannot unlock direction");
                reject(()->q.accept(null));
            }
            double[] f=new double[28];
            double score=ScaleContacts.rank(split,item.stats,f);
            check(score>=0&&score<=1,"score");
            f[2]=Double.NaN;reject(()->ScaleContacts.rank(split,item.stats,f));
            reject(()->ScaleContacts.rank(split,item.stats,new double[19]));
        }
    }
    static void flow(Path root)throws Exception{
        ImagePlus src=ScaleCellsTest.scene(32,0,false);
        Analysis a=ScaleCellsTest.run(src,"scales0",0);
        check(ScaleContacts.active(a)&&NuclearPairs.supported(a),"scales");
        Workflow f=Workflow.start(a);
        while(f.steps.get(f.steps.size()-1).key.equals("CHECK"))f.steps.remove(f.steps.size()-1);
        f.add("NUCDIFF");f.add("MEASURE");f.validate();
        Path saved=root.resolve("multiscale-confirm.fpflow");f.save(saved);
        Analysis b=Workflow.load(saved).begin(src,false);
        check(b.needsReview&&b.nuclearDisagreement&&!b.hold.isEmpty()&&b.advisory!=null&&!b.hasFeedback(),"mandatory pause");
        check(PixelGuard.same(a.result.instances,b.result.instances),"mutated counts");
        FloatCellsTest.audit(b);CellAudit.verify(b.gray,b.result);
        for(String mode:new String[]{"scales1","u2os"}){
            Analysis other=ScaleCellsTest.run(src,mode,0);
            check(!NuclearPairs.supported(other)&&!ScaleContacts.active(other),"wrong experiment");
            Workflow bad=Workflow.start(other);bad.add("NUCDIFF");bad.add("MEASURE");reject(bad::validate);
        }
        check(!ScaleView.fits(94,400,false,67)&&ScaleView.fits(95,400,false,67),"width rounding");
        Analysis join=ScalePromptTest.joined(false);
        int[] ids=DenseEdit.copy(join.gray,join.p,join.result);
        check(NuclearPairs.protect(join,ids).isEmpty(),"eligible");
        Result start=join.result;
        PointSplit trial=PointSplit.prepare(join,ScalePromptTest.markers(false),null,null);
        trial.commit(join,null);
        ids=DenseEdit.copy(join.gray,join.p,join.result);
        check(NuclearPairs.protect(join,ids).cardinality()==2,"manual decision protected");
        check(NuclearPairs.review(join,null).isEmpty(),"overwrote manual split");
        join.undo();check(PixelGuard.same(start.instances,join.result.instances),"undo");
    }
    public static void main(String[] args)throws Exception{
        tests=0;hints();flow(Paths.get(args[0]));
        System.out.println("ScaleContactTest OK "+tests);
    }
}
