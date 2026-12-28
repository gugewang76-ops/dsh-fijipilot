package lens;
import ij.ImagePlus;
import ij.process.ImageProcessor;
import static lens.ExperimentTest.*;

public final class SourceDriftTest {
    private static void duplicate(ImagePlus im){
        System.arraycopy(im.getStack().getPixels(1),0,im.getStack().getPixels(2),0,im.getWidth()*im.getHeight());
    }
    private static Analysis culture(ImagePlus im){
        Params p=new Params();p.channel=3;p.threshold="fixed";p.low=0;p.high=65535;return new Analysis(im,p,null);
    }
    static boolean warning(Analysis a,String term){
        return a.result.warnings.stream().anyMatch(w->w.contains(term));
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        ImagePlus im=PairTest.fixture(false,1);duplicate(im);
        Analysis d=new Analysis(im,new Params(),null);
        PairPlan.set(d,"2 25 25 50",false);
        check(warning(d,"完全一致"),"duplicated channel passed without warning");
        im=pair();duplicate(im);Analysis f=culture(im);
        CellPlan cp=new CellPlan(1,2,true,0,"auto");cp.run(f);
        check(warning(f,"完全相同"),"duplicated nuclear channel passed without warning");
        Analysis a=PairTest.area(false);
        ReviewGate before=new ReviewGate(a,0,0,false);
        check(before.change.isEmpty()&&PixelGuard.change(a).isEmpty(),"unexpected initial change");
        a.src.setTitle("renamed");
        check(!a.sourceName.equals(a.src.getTitle())&&PixelGuard.change(a).isEmpty(),"name changed pixels");
        reject(()->before.record(a));
        ReviewGate rename=new ReviewGate(a,0,0,false);
        check(rename.change.contains("改名"),"undetected rename");rename.record(a);
        check("saved_snapshot_acknowledged".equals(a.result.summary.get("sourceCheck")),"missing acknowledgement");
        a.src.setTitle(a.sourceName);before.record(a);
        check("measurement_snapshot_verified".equals(a.result.summary.get("sourceCheck")),"missing verification");
        ImageProcessor ip=a.src.getStack().getProcessor(1);int v=ip.get(4);
        ip.set(4,v+1);reject(()->before.record(a));reject(()->PixelGuard.read(a,2));
        check(a.gray.getProcessor().get(4)==v,"snapshot was edited");
        ip.set(4,v);PixelGuard.check(a);
        a.src.getCalibration().pixelWidth=2;
        check(PixelGuard.change(a).contains("标尺"),"undetected scale change");
        reject(()->PixelGuard.read(a,2));reject(()->PairPlan.set(a,"2 25 25 50",false));
        a.p.structureChannel=2;reject(a::propose);
        VisionRecipe recipe=new VisionRecipe(2,8,50,4,false,new CorrectionModel());
        reject(()->recipe.source(a));
        a.src.getCalibration().pixelWidth=.5;PixelGuard.check(a);
        check(recipe.source(a).getWidth()==10,"restored scale rejected");
        PairPlan.set(a,"2 25 25 50",false);
        check(!warning(a,"完全一致"),"false duplicate");PixelGuard.check(a);
        ImageProcessor other=a.src.getStack().getProcessor(2);other.set(1,82);
        check(PixelGuard.change(a).contains("B 平面"),"B drift undetected");
        check(a.second.image.getProcessor().get(1)!=82,"B channel snapshot changed");
        Analysis b=culture(pair());ImageProcessor target=b.src.getStack().getProcessor(3);
        int orig=target.get(1);target.set(1,290);reject(()->cp.run(b));target.set(1,orig);
        cp.run(b);PixelGuard.check(b);
        b.src.getStack().getProcessor(1).set(0,2800);check(PixelGuard.change(b).contains("核通道"),"nuclear drift");
        b.src.getStack().getProcessor(1).set(0,6);b.src.getStack().getProcessor(2).set(0,2900);
        check(PixelGuard.change(b).contains("胞质通道"),"body drift");
        System.out.println("SourceDriftTest OK "+tests);
    }
}
