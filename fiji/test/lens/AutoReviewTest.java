package lens;
import ij.*;
import ij.gui.*;
import ij.process.ByteProcessor;
import java.nio.file.*;
import java.util.*;

public class AutoReviewTest {
    static int count;
    static void check(boolean ok,String msg){count++;if(!ok)throw new AssertionError(msg);}
    static ImagePlus blob(){
        ByteProcessor p=new ByteProcessor(130,130);
        p.setColor(230);p.fillOval(40,40,50,50);return new ImagePlus("simple",p);
    }
    static Params rules(){
        Params p=new Params();p.threshold="fixed";p.low=50;p.high=255;
        p.watershed=true;p.splitTouching=true;p.dense=true;return p;
    }
    public static void main(String[] args)throws Exception{
        Path out=Paths.get(args[0]);ImagePlus im=Samples.make(false,7);
        int[] source=im.getProcessor().getHistogram().clone();
        for(int mode=0;mode<7;mode++){
            VisionRecipe v=new VisionRecipe(1,16,50,6,false,new CorrectionModel(),mode);
            check(VisionRecipe.decode(v.code()).mode==mode,"roundtrip "+mode);
            MethodChoice.Pick p=VisionRecipe.infer(im,mode);
            check((p.disputed!=null)==(mode>=3),"automatic "+mode);
            check(p.base.length==im.getProcessor().getPixelCount(),"length");
            for(float x:p.base)if(!Float.isFinite(x)||x<0||x>1)throw new AssertionError("score");
        }
        check(Arrays.equals(source,im.getProcessor().getHistogram()),"read only");
        MethodChoice.Pick test=VisionRecipe.infer(im,3);
        BitSet scoped=new BitSet(test.base.length);
        ReviewNotes empty=ReviewNotes.from(test,test.base,50,im.getWidth(),im.getHeight(),scoped);
        check(empty.zones.isEmpty(),"outside ROI");
        Workflow prog=new Workflow("IF",1,16);prog.add("VISION FP-AutoN-1|1|16|50|6|0|-");
        prog.add("CHECK");prog.add("MEASURE");
        Analysis s=prog.begin(im,false);
        check(s.position==2&&s.vision.mode==3,"manual checkpoint");
        check(s.reviewInfo!=null&&s.result.summary.get("selectedMethod").equals(test.actual),"method trace");
        check(!s.result.visionChecks.isEmpty()&&s.result.visionChecks.size()<=12,"review list");
        check(s.fork().result.visionChecks.size()==s.result.visionChecks.size(),"fork review");
        Store.export(out.resolve("review-output"),"qc",s.gray,s.p,s.regions,s.result,s.events);
        check(Files.readAllLines(out.resolve("review-output/Sample-qc/review.tsv")).size()==1+s.result.visionChecks.size(),"review export");
        Params p=rules();
        check(new Workflow.Step(Workflow.filter(p)).p.dense,"dense filter");
        check(!new Workflow.Step("FILTER 6 false true false true").p.dense,"old filter");
        Store.saveTemplate(out.resolve("dense.properties"),p);
        check(Store.loadTemplate(out.resolve("dense.properties")).dense,"dense persisted");
        Analysis a=new Analysis(blob(),p,null);
        check(a.result.rows.size()==1,"one blob");
        byte[] mask=(byte[])a.result.mask.getProcessor().getPixelsCopy();
        a.fixCount(true,new Line(65,32,65,102));
        check(a.result.rows.size()==2&&a.instanceEdits.size()==1,"split");
        check(a.fork().result.rows.size()==2,"workflow continuation");
        a.compute();check(a.result.rows.size()==2,"recompute");
        a.p.low+=5;
        try{a.compute();throw new AssertionError("stale changes");}catch(IllegalArgumentException expected){count++;}
        a.p.low-=5;
        a.fixCount(false,new Roi(59,56,13,14));
        check(a.result.rows.size()==1&&a.instanceEdits.size()==2,"merge");
        check(Arrays.equals(mask,(byte[])a.result.mask.getProcessor().getPixels()),"area preserved");
        a.undo();check(a.result.rows.size()==2,"undo merge");
        a.undo();check(a.result.rows.size()==1&&a.instanceEdits.size()==0,"undo split");
        System.out.println("PASS AutoReviewTest "+count);
    }
}
