package lens;

import java.util.*;
import java.nio.file.*;
import ij.*;
import ij.process.*;
import static lens.ExperimentTest.*;

/** Pure geometry and replay guards, plus optional checks on independent
 * public input planes staged in a private test workspace. */
public final class NuclearPairsTest {
    static List<BoundaryAdvisor.Hint> queue(Analysis a)throws Exception{return NuclearPairs.review(a,null);}
    static void artificial(){
        int w=66,h=54;int[] one=new int[w*h],two=one.clone();
        ShortProcessor im=new ShortProcessor(w,h);
        for(int y=18;y<32;y++)for(int x=20;x<44;x++){
            int p=y*w+x;one[p]=1;two[p]=x<32?1:2;
            im.set(p,800+(x-20)*(44-x));
        }
        for(boolean split:new boolean[]{true,false}){
            int[] left=split?one:two,right=split?two:one;
            int[] frozen=left.clone();int[] ref=right.clone();
            NuclearPairs search=new NuclearPairs(im,left,right,new BitSet(),split);
            List<NuclearPairs.Case> cases=search.evaluate();check(cases.size()==1,"missed contact");
            BoundaryAdvisor.Hint q=cases.get(0).hint;
            check(q.split==split&&q.first.length==168&&q.second.length==168,"wrong partition");
            check(cases.get(0).stats.length==34,"evidence size");
            BitSet union=new BitSet();
            for(int j:q.first)union.set(j);for(int j:q.second)union.set(j);
            check(union.cardinality()==336,"pixel loss");
            BitSet held=new BitSet();held.set(1);
            check(new NuclearPairs(im,left,right,held,split).evaluate().isEmpty(),"ignored lock");
            check(new NuclearPairs(im,left,left,held,split).evaluate().isEmpty(),"invented contact");
            for(BoundaryAdvisor.Hint item:search.rank(null,null))check(item.contrast&&(!item.split||item.deferred),"unsafe queue");
            check(Arrays.equals(frozen,left)&&Arrays.equals(ref,right),"mutation");
        }
        for(int i=0;i<one.length;i++)if(i%w==32)two[i]=0;
        check(new NuclearPairs(im,two,one,new BitSet(),false).evaluate().isEmpty(),"gap merged");
    }
    static void flow(Path root)throws Exception{
        ImagePlus src=CompactNucleiTest.grid(2,false);
        Analysis a=CompactNucleiTest.run(src,0);
        check(NuclearPairs.supported(a)&&!NuclearPairs.supported(SectionNucleiTest.run(src,1)),"scope");
        Workflow f=Workflow.start(a);
        while(f.steps.get(f.steps.size()-1).key.equals("CHECK"))f.steps.remove(f.steps.size()-1);
        f.add("NUCDIFF");f.add("MEASURE");f.validate();
        Path saved=root.resolve("nuclear-comparison.fpflow");f.save(saved);
        Analysis b=Workflow.load(saved).begin(src,false);
        check(b.needsReview&&b.nuclearDisagreement&&!b.hold.isEmpty()&&b.advisory!=null&&!b.hasFeedback(),"missing hold");
        check(PixelGuard.same(a.result.instances,b.result.instances),"auto apply during replay");
        Workflow bad=Workflow.start(SectionNucleiTest.run(src,3));bad.add("NUCDIFF");bad.add("MEASURE");reject(bad::validate);
        Workflow plain=Workflow.start(CompactNucleiTest.plain(src));plain.add("NUCDIFF");plain.add("MEASURE");reject(plain::validate);
        reject(()->new Workflow.Step("NUCDIFF unexpected"));
        ImagePlus blank=new ImagePlus("blank",new ShortProcessor(72,90));
        check(queue(SectionNucleiTest.run(blank,0)).isEmpty(),"empty nuclei");
    }
    static void sameSupport(Result initial,Result edited,int delta){
        check(edited.rows.size()==initial.rows.size()+delta,"count");
        ImageProcessor a=initial.instances.getProcessor(),b=edited.instances.getProcessor();
        for(int p=0;p<a.getPixelCount();p++)
            if((a.getf(p)>0)!=(b.getf(p)>0))throw new AssertionError("foreground changed");
    }
    static boolean exists(List<BoundaryAdvisor.Hint> rest,BoundaryAdvisor.Hint h){
        for(BoundaryAdvisor.Hint y:rest)if(y.split==h.split&&y.x==h.x&&y.y==h.y)return true;
        return false;
    }
    static void field(String name,boolean split)throws Exception{
        ImagePlus im=IJ.openImage(name);
        ImageStack st=new ImageStack(im.getWidth(),im.getHeight());
        st.addSlice(im.getProcessor());ImageProcessor other=im.getProcessor().duplicate();
        for(int k=0;k<other.getPixelCount();k++)other.set(k,k%229);
        st.addSlice(other);ImagePlus orig=new ImagePlus("paired",st);orig.setDimensions(2,1,1);
        Analysis a=split?SectionNucleiTest.run(orig,0):CompactNucleiTest.run(orig,0);
        Result r=a.result;List<BoundaryAdvisor.Hint> list=queue(a);
        check(list.size()>0&&list.size()<=24&&a.result==r&&!a.hasFeedback(),"empty/corrupt queue");
        BoundaryAdvisor.Hint h=list.stream().filter(q->q.split==split).findFirst().get();
        check(h.stillFits(r)&&h.contrast&&(!h.split||h.deferred),"fit");
        check(split||!h.deferred,"expected priority");
        a.keep(h);
        check(!exists(queue(a),h),"kept shown again");
        byte[] no=InstanceLearner.feedback(null,a);a.undo();
        check(!exists(NuclearPairs.review(a,no),h),"ignored feedback");
        Path home=Files.createTempDirectory("nuclear-votes");
        PersonalLibrary lib=new PersonalLibrary(home);
        String key=ShapeModel.key(a);lib.select("分歧复核");
        lib.save(key,null,no,"保留原状，不生成自动编辑");
        PersonalLibrary restored=new PersonalLibrary(home);
        restored.select("另一实验");
        check(restored.read(key)==null,"cross experiment");
        restored.select("分歧复核");byte[] frozen=restored.read(key);
        check(Arrays.equals(no,frozen),"reopen");
        Analysis clean=split?SectionNucleiTest.run(orig,0):CompactNucleiTest.run(orig,0);
        check(!exists(NuclearPairs.review(clean,frozen),h)&&exists(queue(clean),h),"reopened decision");
        Workflow replay=Workflow.start(clean);
        while(replay.steps.get(replay.steps.size()-1).key.equals("CHECK"))replay.steps.remove(replay.steps.size()-1);
        replay.add("NUCDIFF "+key+" "+restored.current(key).version+" "+Base64.getEncoder().encodeToString(frozen));
        replay.add("MEASURE");
        Path plan=home.resolve("old.fpflow");replay.save(plan);
        Analysis run=Workflow.load(plan).begin(orig,false);
        check(run.nuclearDisagreement&&!run.hold.isEmpty()&&run.advisory!=null&&!exists(run.advisory,h)&&
            PixelGuard.same(run.result.instances,a.result.instances),"frozen rejection");
        check(InstanceLearner.describe(no).contains("拒绝 1")&&
            PixelGuard.same(InstanceLearner.apply(no,a.gray,a.p,a.regions,a.result).instances,a.result.instances),"veto modified geometry");
        check(exists(queue(a),h),"lost after undo");
        h.accept(a);sameSupport(r,a.result,split?1:-1);
        check(a.result.boundaryReview.get(0).contains("nuclear_comparison"),"origin missing");
        int[] id=DenseEdit.copy(a.gray,a.p,a.result);BitSet locked=NuclearPairs.protect(a,id);
        check(locked.get(id[h.first[0]])&&locked.get(id[h.second[0]]),"edited object was not locked");
        byte[] yes=InstanceLearner.feedback(null,a);a.undo();
        check(PixelGuard.same(r.instances,a.result.instances)&&!a.hasFeedback(),"undo");
        List<BoundaryAdvisor.Hint> accepted=NuclearPairs.review(a,yes);
        check(exists(accepted,h),"missed prior acceptance");
        for(BoundaryAdvisor.Hint q:accepted)if(q.split==h.split&&q.x==h.x&&q.y==h.y)
            check(q.repeat&&(!q.split||q.deferred),"feedback not ranked");
        System.out.println("verified "+(split?"split":"merge")+" "+h.x+","+h.y+" count="+r.rows.size()+" queue="+list.size());
    }
    public static void main(String[] args)throws Exception{
        artificial();flow(Paths.get(args[0]));
        if(args.length>1){field(args[1],false);field(args[1],true);}
        System.out.println("NuclearPairsTest OK "+tests);
    }
}
