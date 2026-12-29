package lens;
import ij.*;
import ij.process.*;
import java.nio.file.*;
import static lens.ExperimentTest.*;

public final class SectionNucleiTest {
    static Analysis run(ImagePlus im,int r){
        Analysis a=CompactNucleiTest.plain(im);
        new CellPlan(1,1,true,0,"section"+r).run(a);
        return a;
    }
    public static void main(String[] args)throws Exception{
        reject(()->new CellPlan(1,2,true,0,"section2"));
        reject(()->new CellPlan(1,1,true,0,"section9"));
        reject(()->new CellPlan(1,1,true,0,"section01"));
        reject(()->new CellPlan(1,1,false,0,"section0"));
        ImagePlus im=CompactNucleiTest.grid(1,false);
        Analysis a=run(im,0),b=run(im,2),c=CompactNucleiTest.run(im,2);
        check(a.result.rows.size()>15,"synthetic detector");
        check(a.result.rows.size()==b.result.rows.size(),"expansion created a nucleus");
        check(ShapeModel.key(a).equals(ShapeModel.key(run(CompactNucleiTest.grid(2,false),0))),"same method different view");
        check(!ShapeModel.key(c).equals(ShapeModel.key(b))&&!ShapeModel.key(a).equals(ShapeModel.key(b)),"library not isolated");
        check(a.result.summary.get("seedAlgorithm").equals(CompactNuclei.SECTION)&&a.result.summary.get("priorityModel").equals("FP-Section-Order-1"),"model");
        check(CellPlan.explain(b.result.summary).contains("切片亮核")&&b.cellPlan.label().contains("外扩 2 px"),"unclear output");
        check(!b.result.summary.containsKey("cellPercent")&&!b.result.summary.containsKey("bodyChannel"),"incorrect measurement family");
        CompactNucleiTest.verify(a);CompactNucleiTest.verify(b);
        MethodTrial scales=new MethodTrial(b),modes=new MethodTrial(b,true);
        check(PixelGuard.same(a.result.instances,scales.other.result.instances),"radius switch");
        check(PixelGuard.same(c.result.instances,modes.other.result.instances),"detector comparison");
        check(PixelGuard.same(b.result.instances,new MethodTrial(c,true).other.result.instances),"reverse detector comparison");
        check(!ReferenceOutline.available(modes)&&!BoxContour.supported(a),"tissue edit exposed");
        Workflow f=Workflow.start(b);f.add("MEASURE");
        Path path=Paths.get(args[0],"section.fpflow");f.save(path);
        Analysis replay=Workflow.load(path).begin(CompactNucleiTest.grid(2,false),false);
        check(!replay.hold.isEmpty()&&replay.needsReview&&replay.cellEdits.isEmpty(),"unattended workflow");
        check(PixelGuard.same(replay.result.instances,run(CompactNucleiTest.grid(2,false),2).result.instances),"wrong detector replay");
        Analysis empty=run(new ImagePlus("background",new ShortProcessor(116,116)),0);
        check(empty.result.rows.isEmpty()&&empty.result.warnings.size()>0,"imaginary nuclei");
        System.out.println("SectionNucleiTest OK "+tests);
    }
}
