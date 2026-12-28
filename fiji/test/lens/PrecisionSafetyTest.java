package lens;
import ij.*;
import ij.process.*;
import java.util.*;
import java.nio.file.*;
import static lens.ExperimentTest.*;

public final class PrecisionSafetyTest {
    static void paired(Path root)throws Exception{
        ImagePlus image=pair();
        Params p=new Params();p.channel=3;p.threshold="fixed";p.low=0;p.high=65535;
        Analysis a=new Analysis(image,p,null);
        check(new ReviewGate(a,0,0,false).message.isEmpty(),"unexpected prompt");
        CellPlan task=new CellPlan(1,2,true,0,"auto-tissue-check");
        task.run(a);
        check(a.needsReview&&"all".equals(a.p.review),"unsafe unattended batch");
        check(task.label().contains("非商业"),"missing model notice");
        check(!a.cellOutput.summary.containsKey("seedSecondary")&&a.result.warnings.toString().contains("未执行额外"),"wrong tissue route");
        Workflow f=Workflow.start(a);f.add("MEASURE");
        f.save(root.resolve("check.fpflow"));
        Workflow loaded=Workflow.load(root.resolve("check.fpflow"));
        Analysis b=loaded.begin(pair(),false);
        check(b.cellPlan.method.equals(task.method)&&b.position==2&&b.position<loaded.steps.size(),"check point not preserved");
        check(b.needsReview&&b.result.rows.size()==a.result.rows.size(),"inference mismatch");
        loaded.advance(b,false);
        check(b.position==loaded.steps.size()&&b.needsReview,"did not reach measurement");
        ImageProcessor nu=CellPlan.reference(a,true),body=CellPlan.reference(a,false);
        int k=48*image.getWidth()+48;
        check(nu.get(k)==1900&&body.get(k)==9000,"wrong test location");
        ReviewCrop crop=new ReviewCrop(a,-8,-8,124);
        check(crop.rgb(3,-1,30)==0&&crop.image(1).getWidth()==124,"clipping problem");
        int purple=crop.rgb(1,48,48),green=crop.rgb(2,48,66);
        check((purple&255)>210&&(green&255)>210,"wrong planes");
        int color=crop.rgb(3,48,66);
        check(((color>>8)&255)>210&&(color>>16)==0,"composite mislabeled");
        check(a.result.rows.size()==b.result.rows.size()&&!a.hasFeedback(),"thumbnail transaction");
        for(int j=1;j<=3;j++)image.getStack().getProcessor(j).set(k,64111);
        ImageProcessor pinned=new ReviewProfile.Field(a,a.cellOutput.labels).body;
        check(pinned.get(k)==9000&&CellPlan.reference(a,true).get(k)==1900,"review drifted after a source edit");
        image.flush();
        a.compute();
        check(a.gray.getProcessor().get(k)==55&&CellPlan.reference(a,true).get(k)==1900,"review drifted after closing");
        Analysis fork=a.fork();
        check(CellPlan.reference(fork,false).get(k)==9000,"resumed on the wrong plane");
        reject(()->new CellPlan(1,2,false,0,"auto-tissue-check"));
        reject(()->new CellPlan(1,2,true,0,"auto-invalid"));
        a.cellOutput.nuclearImage=null;
        reject(()->CellPlan.reference(a,true));
    }
    static void gates()throws Exception{
        Analysis a=CellReviewTest.scene();Result r=a.result;
        ReviewGate gate=new ReviewGate(a,2,7,true);
        check(gate.message.contains("计入 1")&&gate.message.contains("1 处可能漏检")&&gate.message.contains("2 处优先"),"wrong prompt");
        check(!r.summary.containsKey("exportReview")&&!a.hasFeedback(),"cancel mutated review");
        gate.record(a);
        check(!a.hasFeedback()&&r.rows.size()==1&&"warnings_acknowledged".equals(r.summary.get("exportReview"))
                &&"7".equals(r.summary.get("unappliedDeferred")),"export implied learning");
        CellCheck.edit(a,a.cellOutput.checks.get(1),1,null);
        check(a.result.rows.size()==2&&!"warnings_acknowledged".equals(a.result.summary.get("exportReview")),"stale acknowledgment");
        check(new ReviewGate(a,0,0,false).message.contains("0 处可能漏检"),"stale review count");
        a.undo();
        check(new ReviewGate(a,0,0,false).message.contains("1 处可能漏检"),"lost warning after undo");
    }
    static void glare(boolean eight){
        ImageProcessor ip=eight?new ByteProcessor(300,300):new ShortProcessor(300,300);
        int high=eight?255:65535;
        for(int y=130;y<150;y++)for(int x=20;x<260;x++)ip.set(x,y,high);
        int[] before=new int[ip.getPixelCount()];for(int i=0;i<before.length;i++)before[i]=ip.get(i);
        NuclearGlare g=NuclearGlare.find(ip);
        check(g!=null&&g.marks.size()==1,"large clipped patch not flagged");
        ImagePlus src=new ImagePlus("clipped",ip);
        check(g.copy(src).getProcessor().get(188,141)==0,"seed guard not effective");
        SeedCells.Output out=SeedCells.run(src,new ImagePlus("body",ip.duplicate()),true,0,"auto");
        for(int i=0;i<before.length;i++)if(before[i]!=ip.get(i))throw new AssertionError("changed original");
        check(out.summary.containsKey("seedClippedZone")&&!out.suspects.isEmpty(),"missing warning");
        ip.setValue(0);ip.fill();ip.set(10,90,high);
        check(NuclearGlare.find(ip)==null,"ignored size");
    }
    public static void main(String[] args)throws Exception{
        tests=0;paired(Files.createTempDirectory(Paths.get(args[0]),"safety-"));
        gates();glare(true);glare(false);
        System.out.println("PrecisionSafetyTest PASS "+tests);
    }
}
