package lens;
import ij.*;
import ij.process.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class FloatNucleiTest {
    static void exact()throws Exception{
        Random rnd=new Random(8217);
        for(int i=0;i<24;i++){
            FloatIntegral a=new FloatIntegral(),b=new FloatIntegral();
            BigDecimal ref=BigDecimal.ZERO;
            for(int j=0;j<301;j++){
                float f=Float.intBitsToFloat(rnd.nextInt());
                if(!Float.isFinite(f))continue;
                ref=ref.add(new BigDecimal((double)f));
                (rnd.nextBoolean()?a:b).add(f);
                if(j%3!=0){b.add(-f);ref=ref.subtract(new BigDecimal((double)f));}
            }
            a.include(b);
            check(a.value()==ref.doubleValue(),"exact cancellation");a.clear();check(a.value()==0,"clear");
            a.add(Float.MAX_VALUE);a.add(Float.MIN_VALUE);a.add(-Float.MAX_VALUE);
            check(a.value()==Float.MIN_VALUE,"subnormal lost");
        }
        reject(()->new FloatIntegral().add(Float.NaN));
    }
    static ImagePlus channels(int shift,boolean integer){
        ImagePlus dapi=CompactNucleiTest.grid(shift,true);
        FloatProcessor n=dapi.getProcessor().convertToFloatProcessor();
        FloatProcessor signal=new FloatProcessor(n.getWidth(),n.getHeight());
        for(int i=0;i<n.getPixelCount();i++){
            if(!integer)n.setf(i,(n.getf(i)-105)*.00031f);
            signal.setf(i,i%43==0?81234.125f:i%2==0?-1.125f*i:.0112f*i);
        }
        n.setMinAndMax(0,1);signal.setMinAndMax(0,100);
        ImageStack s=new ImageStack(n.getWidth(),n.getHeight());
        s.addSlice("核",n);s.addSlice("定量",signal);
        ImagePlus im=new ImagePlus("负值与小数",s);im.setDimensions(2,1,1);return im;
    }
    static void verify(Analysis a)throws Exception{
        Result r=a.result;
        check(r.rows.size()>20&&r.instances!=null,"detection");
        CellAudit.verify(a.gray,r);
        ImageProcessor raw=a.gray.getProcessor(),mask=r.instances.getProcessor();
        check(raw.getBitDepth()==32&&CellPlan.reference(a,true).getBitDepth()==32,"originals");
        BigDecimal[] data=new BigDecimal[r.rows.size()+1];Arrays.fill(data,BigDecimal.ZERO);
        BigDecimal total=BigDecimal.ZERO;
        for(int i=0;i<mask.getPixelCount();i++){
            int id=(int)mask.getf(i);
            BigDecimal v=new BigDecimal((double)raw.getf(i));
            data[id]=data[id].add(v);total=total.add(v);
        }
        for(int j=1;j<data.length;j++){
            Map<String,String> row=r.rows.get(j-1);
            check(Double.parseDouble(row.get("rawSum"))==data[j].doubleValue(),"raw signed sum");
            check(Double.parseDouble(row.get("mean"))==data[j].doubleValue()/Integer.parseInt(row.get("pixels")),"raw mean");
        }
        check(total.doubleValue()==Double.parseDouble(r.summary.get("rawSum")),"full plane");
        check(total.subtract(data[0]).doubleValue()/Integer.parseInt(r.summary.get("positivePixels"))==Double.parseDouble(r.summary.get("positiveMean")),"foreground");
        String before=r.rows.get(0).put("mean","0.000");
        reject(()->CellAudit.verify(a.gray,r));r.rows.get(0).put("mean",before);
    }
    public static void main(String[] args)throws Exception{
        tests=0;exact();Path home=Paths.get(args[0]);
        ImagePlus field=channels(0,true);
        Analysis a=CompactNucleiTest.run(field,8);
        verify(a);CellAuditTest.save(home,a);
        check("exact_uint16".equals(a.result.summary.get("nuclearInput"))&&a.p.low<0&&a.p.high>65535,"bounds");
        Analysis old=CompactNucleiTest.run(CompactNucleiTest.grid(0,false),8);
        check(PixelGuard.same(a.result.instances,old.result.instances)&&!ShapeModel.key(a).equals(ShapeModel.key(old)),"float identity and isolation");
        CellCheck conflict=a.cellOutput.checks.stream().filter(q->q.rimConflict).findFirst().get();
        BigDecimal sum=BigDecimal.ZERO;
        for(int k:RimReview.region(a,conflict))sum=sum.add(new BigDecimal((double)a.gray.getProcessor().getf(k)));
        check(RimReview.detail(a,conflict).contains("原始积分 "+Desk.num(sum.doubleValue())),"rim preview");
        CellCheck.edit(a,conflict,1,null);verify(a);a.undo();verify(a);
        Workflow f=Workflow.start(a);f.add("MEASURE");
        Path path=home.resolve("32-bit.fpflow");f.save(path);
        ImagePlus next=channels(1,false);Analysis b=Workflow.load(path).begin(next,false);verify(b);
        check("linear_uint16".equals(b.result.summary.get("nuclearInput"))&&b.needsReview&&!b.hold.isEmpty()&&b.cellEdits.isEmpty(),"remap and stop");
        Analysis c=SectionNucleiTest.run(next,0);verify(c);NuclearPairs.review(c,null);
        Analysis alt=new MethodTrial(c,true).other;
        check(PixelGuard.same(alt.result.instances,CompactNucleiTest.run(next,0).result.instances),"alternate nuclear input");verify(alt);
        double before=c.p.low;c.p.low=0;reject(()->c.cellPlan.measure(c));c.p.low=before;
        field.getStack().getProcessor(1).setf(0,.001f);reject(()->PixelGuard.check(a));
        next.getStack().getProcessor(2).setf(0,Float.NEGATIVE_INFINITY);reject(()->PixelGuard.check(c));
        reject(()->CompactNucleiTest.run(next,0));
        ImagePlus bad=channels(0,false);bad.getStack().getProcessor(1).setf(0,Float.NaN);
        reject(()->SectionNucleiTest.run(bad,0));
        reject(()->CompactNucleiTest.run(new ImagePlus("zero",new FloatProcessor(64,64)),0));
        Workflow paired=new Workflow("IF",2,32);paired.add("CELLS 1 2 true 0");paired.add("CHECK");paired.add("MEASURE");paired.validate();
        new PairPlan("1 otsu li 0").validate(2,32);
        reject(()->new PairPlan("1 otsu li 0").validate(1,32));
        check("9.223372036854776E18".equals(Desk.num(Math.scalb(1.,63))),"long overflow");
        System.out.println("FloatNucleiTest OK "+tests);
    }
}
