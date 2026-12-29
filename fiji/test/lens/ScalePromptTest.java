package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.awt.Polygon;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class ScalePromptTest {
    static void checkModel(boolean pair)throws Exception{
        String resource=pair?ScalePrompt.CELL_PATH:ScalePrompt.NUC_PATH;
        try(InputStream stream=ScalePrompt.class.getResourceAsStream(resource)){
            MosaicMap.Model m=new MosaicMap.Model(stream,pair?ScalePrompt.CELL_TYPE:ScalePrompt.NUC_TYPE);
            check(m.inputs[0]==(pair?16:12)&&m.outputs[14]==4,"point network parameters");
        }
        try(InputStream stream=ScalePrompt.class.getResourceAsStream(resource)){
            new MosaicMap.Model(stream,pair?ScalePrompt.NUC_TYPE:ScalePrompt.CELL_TYPE);
            throw new AssertionError("wrong point model accepted");
        }catch(IOException ok){tests++;}
    }
    static void field(boolean pair)throws Exception{
        String method=pair?"u2os":"scales0";
        Analysis a=ScaleCellsTest.run(ScaleCellsTest.scene(32,0,false),method,0);
        ScalePrompt ctx=new ScalePrompt(a);
        ImagePlus frozen=a.result.instances.duplicate();
        PromptContact contact=new PromptContact(ctx);
        int[] shape={0,1,2,337,338,339,674,675,676};
        check(contact.center(shape)==338&&contact.center(new int[]{1})==1&&contact.center(shape)==338,"anchor reuse");
        for(int z:contact.depth)if(z!=0)throw new AssertionError("contact leaked");
        Result prior=a.result;
        PointRoi reference=new PointRoi(52,51);
        PointRoi other=new PointRoi(new int[]{52,52+(pair?112:33)},new int[]{51,51},2);
        PointRoi close=new PointRoi(new int[]{52,52+(pair?7:4)},new int[]{51,51},2);
        reject(()->PointContour.prepare(a,close,null));
        reject(()->PointContour.prepare(a,new PointRoi(110,110),null));
        reject(()->PointContour.prepare(a,new PointRoi(-1,0),null));
        reject(()->PointContour.prepare(a,new PointRoi(337,22),null));
        reject(()->PointContour.network(a));
        ScalePrompt.Patch p=ctx.new Patch(reference.getPolygon());
        ScalePrompt.Outline raw=ctx.new Outline(p,null,0);
        System.out.printf(Locale.ROOT,"%s center %.4f valid %.4f first %d strong %.4f fg %.4f body %.4f rejected %s%n",method,raw.center,p.valid,raw.initial,raw.strong,raw.foreground,raw.body,!raw.likely());
        PointContour q=PointContour.prepare(a,reference,null,null,ctx);
        check(q.target!=null&&q.target.id>0&&q.count>0&&q.roi.contains(52,51),"click on patch");
        check(!q.preset&&!q.drawn()&&!q.tissue&&q.canKeep()&&q.draftKind().equals("outline"),"prompt provenance");
        check(a.result==prior&&!a.hasFeedback(),"changed by preview");
        PointContour two=PointContour.prepare(a,other,null);
        check(two.avoided==1&&!two.roi.contains(other.getPolygon().xpoints[1],51),"excluded point");
        reject(()->two.commit(a,new Roi(12,12,210,80)));
        check(a.result==prior&&!a.hasFeedback(),"failure committed");
        q.commit(a,(Roi)q.roi.clone());
        check("1".equals(a.result.summary.get("clickAccepted"))&&a.cellEdits.get(0).preset==9,"assisted outcome");
        FloatCellsTest.audit(a);CellAudit.verify(a.gray,a.result);
        byte[] update=InstanceLearner.feedback(null,a);
        check(InstanceLearner.describe(update).contains("改画 1"),"point replacement vote");
        reject(()->PointContour.prepare(a,reference,null));
        a.undo();
        check(PixelGuard.same(frozen,a.result.instances)&&a.cellEdits.isEmpty(),"restored");
        reject(()->q.commit(a,(Roi)q.roi.clone()));
        PointContour changed=PointContour.prepare(a,reference,null);
        changed.commit(a,new OvalRoi(43,41,21,21));
        check("1".equals(a.result.summary.get("clickAdjusted"))&&a.result.boundaryReview.get(0).contains("手改点选"),"edited decision");
        CellAudit.verify(a.gray,a.result);FloatCellsTest.audit(a);
        a.undo();PointContour kept=PointContour.prepare(a,reference,null);
        kept.keepOriginal(a);
        check("1".equals(a.result.summary.get("draftDeclined"))&&PixelGuard.same(frozen,a.result.instances),"declined changed original");
        a.undo();
        PointContour center=OutlineTrial.preview(a,CellCheck.point(a,reference),null);
        check(center.preset&&center.target.id>0,"anchor");
        center.commit(a,center.roi);
        check("1".equals(a.result.summary.get("anchorAccepted"))&&!a.result.summary.containsKey("clickAccepted"),"anchor outcome");
        a.undo();
        Analysis otherFrame=ScaleCellsTest.run(ScaleCellsTest.scene(16,6,false),method,0);
        reject(()->PointContour.prepare(otherFrame,reference,null,null,ctx));
        PointContour obsolete=PointContour.prepare(a,reference,null);
        ImageProcessor unbound=a.src.getStack().getProcessor(1);
        unbound.setf(27,unbound.getf(27)+10);
        reject(()->obsolete.commit(a,obsolete.roi));
        check(a.cellEdits.isEmpty()&&PixelGuard.same(frozen,a.result.instances),"changed source must not commit");
    }
    static Analysis joined(boolean pair){
        ImagePlus image=ScaleCellsTest.scene(16,0,false);
        int w=image.getWidth(),h=image.getHeight();
        ImageProcessor a=image.getStack().getProcessor(1),b=image.getStack().getProcessor(2);
        Random rnd=new Random(91205);
        int[] region=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double plus=Math.hypot((x-86)*.92,(y-128)*1.03),minus=Math.hypot((x-(pair?160:115))*.96,(y-131)*1.08);
            double d=Math.min(plus,minus);
            double ct=rnd.nextInt(200)+540+45000/(1.+Math.exp((plus-15)/1.8))+34000/(1.+Math.exp((minus-15)/2.1));
            double cy=rnd.nextInt(390)+570+23000/(1+Math.exp((d-47)/2.8))+6700*Math.exp(-Math.pow((d-22)/7,2));
            a.set(x,y,(int)Math.min(65534,ct));b.set(x,y,(int)cy);
            if(d<=(pair?46:17))region[y*w+x]=1;
        }
        Analysis r=ScaleCellsTest.run(image,pair?"u2os":"scales0",0);
        r.cellOutput.checks.clear();
        System.arraycopy(region,0,r.cellOutput.labels,0,region.length);
        r.cellOutput.checks.add(new CellCheck(86,128,new double[17],.65,1,null,true,"synthetic join"));
        r.compute();return r;
    }
    static PointRoi markers(boolean pair){
        return new PointRoi(new int[]{86,pair?160:115},new int[]{128,131},2);
    }
    static void alternatives(boolean pair)throws Exception{
        Analysis a=joined(pair);Result start=a.result;
        check(start.rows.size()==1,"joined fixture");
        PointSplit first=PointSplit.prepare(a,markers(pair),null,null);
        System.out.println("trial "+first.describe());
        check(first.alternate!=null&&first.changed>0&&first.assisted==pair,"initial and alternate");
        PointSplit second=first.otherDraft(a);
        check(second.otherDraft(a)==first&&second.assisted!=first.assisted&&!a.hasFeedback(),"switched");
        PointSplitTest.checkShape(a,first);PointSplitTest.checkShape(a,second);
        int overlap=0;
        for(int i:first.parts.a)if(second.other.contains(i%first.parts.w,i/first.parts.w))overlap++;
        for(int i:first.parts.b)if(second.roi.contains(i%first.parts.w,i/first.parts.w))overlap++;
        check(overlap==first.changed&&second.changed==overlap,"boundary preview pixels");
        second.commit(a,null);reject(()->first.otherDraft(a));
        NuclearPairsTest.sameSupport(start,a.result,1);
        check(a.result.boundaryReview.get(0).contains(second.parts.evidence),"audit selected version");
        a.undo();check(a.result.rows.size()==1&&!a.hasFeedback(),"restored");
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        for(boolean pair:new boolean[]{false,true}){checkModel(pair);field(pair);alternatives(pair);}
        Analysis expanded=ScaleCellsTest.run(ScaleCellsTest.scene(8,0,false),"scales3",0);
        reject(()->new ScalePrompt(expanded));
        System.out.println("ScalePromptTest OK "+tests);
    }
}