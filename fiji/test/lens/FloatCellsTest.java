package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import java.util.stream.IntStream;
import static lens.ExperimentTest.*;

/** Test the actual 32-bit paired input, including editing and verification. */
public final class FloatCellsTest {
    static ImagePlus adapt(ImagePlus source,boolean units){
        ImageStack stack=new ImageStack(source.getWidth(),source.getHeight());
        for(int c=1;c<=source.getNChannels();c++){
            ImageProcessor plane=source.getStack().getProcessor(c).convertToFloatProcessor();
            for(int i=0;i<plane.getPixelCount();i++){
                if(c==3)plane.setf(i,(i%41-20)*.0000741f);
                else if(units)plane.setf(i,plane.getf(i)/65535f);
            }
            if(c==3){
                // Huge opposite readings and one subnormal separated by a
                // cell boundary. A rounded sum of sums loses the small signal.
                for(int i=0;i<plane.getPixelCount();i++)if(i/144<70)plane.setf(i,0);
                plane.setf(48,48,Float.MAX_VALUE);plane.setf(49,48,Float.MIN_VALUE);
                plane.setf(88,48,-Float.MAX_VALUE);
            }
            plane.setMinAndMax(-4,4);
            stack.addSlice(plane);
        }
        ImagePlus im=new ImagePlus("Float pair",stack);im.setDimensions(source.getNChannels(),1,1);return im;
    }
    static void audit(Analysis a)throws Exception{
        Result r=a.result;
        CellAudit.verify(a.gray,r);
        ImageProcessor raw=a.gray.getProcessor(),mask=r.instances.getProcessor();
        BigDecimal[] sums=new BigDecimal[r.rows.size()+1];Arrays.fill(sums,BigDecimal.ZERO);
        BigDecimal all=BigDecimal.ZERO,positive=BigDecimal.ZERO;
        for(int i=0;i<mask.getPixelCount();i++){
            int id=(int)mask.getf(i);BigDecimal v=new BigDecimal((double)raw.getf(i));
            sums[id]=sums[id].add(v);all=all.add(v);if(id>0)positive=positive.add(v);
        }
        for(int j=1;j<sums.length;j++){
            Map<String,String> row=r.rows.get(j-1);
            check(Double.parseDouble(row.get("rawSum"))==sums[j].doubleValue(),"instance sum "+j);
            check(Double.parseDouble(row.get("mean"))==sums[j].doubleValue()/Integer.parseInt(row.get("pixels")),"instance mean "+j);
        }
        check(all.doubleValue()==Double.parseDouble(r.summary.get("rawSum")),"whole field");
        if(!r.rows.isEmpty())check(positive.doubleValue()/Integer.parseInt(r.summary.get("positivePixels"))==
            Double.parseDouble(r.summary.get("positiveMean")),"foreground mean");
    }
    static Analysis run(ImagePlus src,int ch,String method){
        Params p=new Params();p.channel=ch;p.threshold="fixed";p.low=0;p.high=65535;
        Analysis a=new Analysis(src,p,null);new CellPlan(1,2,true,0,method).run(a);return a;
    }
    static void compare(Analysis orig,Analysis a,boolean unit)throws Exception{
        check(PixelGuard.same(orig.result.instances,a.result.instances),"localization drift");
        check(!ShapeModel.key(orig).equals(ShapeModel.key(a)),"separate personal models");
        for(boolean n:new boolean[]{true,false}){
            String k=n?"nuclear":"body";
            check((unit?"unit_uint16":"exact_uint16").equals(a.result.summary.get(k+"Input")),"mapping "+k);
            check(PixelGuard.same(CellPlan.reference(orig,n),CellPlan.locator(a,n)),"detector "+k);
            check(CellPlan.reference(a,n).getBitDepth()==32,"original "+k);
        }
        check(a.needsReview&&a.result.summary.get("intensitySource").equals("raw_float32"),"review and units");
        audit(a);
    }
    static int[] support(Analysis a,int id){
        ImageProcessor p=a.result.instances.getProcessor();
        return IntStream.range(0,p.getPixelCount()).filter(i->p.getf(i)==id).toArray();
    }
    static void paired(Path dir)throws Exception{
        ImagePlus src=pair();Analysis base=run(src,3,"classic");
        check(base.result.rows.size()==2,"expected two");
        for(int i=1;i<=3;i++)compare(run(src,i,"classic"),run(adapt(src,false),i,"classic"),false);
        ImagePlus im=adapt(src,true);Analysis a=run(im,3,"classic");compare(base,a,true);
        check(BoundaryReadout.available(a)&&ContourBrush.supported(a),"32-bit tools");
        BoundaryAdvisor.Hint merge=new BoundaryAdvisor.Hint(new DenseMerge.Pair(1,2),null,144,100,0,"local",false,null);
        merge.first=support(a,1);merge.second=support(a,2);
        BoundaryReadout preview=new BoundaryReadout(a,merge);
        BigDecimal full=BigDecimal.ZERO;
        for(int[] region:new int[][]{merge.first,merge.second})for(int i:region)
            full=full.add(new BigDecimal((double)a.gray.getProcessor().getf(i)));
        check(preview.joint.integral==full.doubleValue()&&preview.first.integral+preview.second.integral!=preview.joint.integral,
            "preview must combine original samples");
        a.fixCount(false,new PointRoi(new int[]{48,88},new int[]{48,48},2));
        check(a.result.rows.size()==1&&Double.parseDouble(a.result.rows.get(0).get("rawSum"))==preview.joint.integral,"committed merge");
        audit(a);a.undo();audit(a);
        Result before=a.result;
        ContourBrush brush=new ContourBrush(a,null,new PointRoi(120,83));
        ContourBrushTest.stroke(brush,120,83,4,true,false);Roi roi=brush.selection();
        PointContour manual=brush.result(roi);BigDecimal sum=BigDecimal.ZERO;
        for(int i=0;i<14400;i++)if(roi.contains(i%144,i/144))sum=sum.add(new BigDecimal((double)a.gray.getProcessor().getf(i)));
        check(sum.doubleValue()==brush.sum()&&brush.sum()!=0&&manual.readout(roi).contains("积分 "+Desk.num(brush.sum())),"signed brush");
        manual.commit(a,roi);audit(a);check(a.result.rows.size()==3,"addition");
        int id=(int)a.result.instances.getProcessor().getf(120,83);
        check(Double.parseDouble(a.result.rows.get(id-1).get("rawSum"))==brush.sum(),"accepted outline");
        a.undo();audit(a);check(a.result.rows.equals(before.rows),"undo");
        Workflow flow=Workflow.start(a);flow.add("MEASURE");Path file=dir.resolve("paired-32.fpflow");flow.save(file);
        Analysis next=Workflow.load(file).begin(adapt(src,false),false);
        compare(base,next,false);
        check(next.cellEdits.isEmpty()&&next.instanceEdits.isEmpty()&&!next.hold.isEmpty(),"no coordinates reused");
        reject(()->Workflow.load(file).begin(src,false));
        String key=a.result.summary.remove("bodyInput");
        reject(()->CellAudit.verify(a.gray,a.result));a.result.summary.put("bodyInput",key);
        double prior=a.p.high;a.p.high=.5;reject(()->a.cellPlan.measure(a));a.p.high=prior;
        im.getStack().getProcessor(2).setf(0,.5f);reject(()->PixelGuard.check(a));
        for(int chan=1;chan<=3;chan++){
            ImagePlus bad=adapt(src,true);bad.getStack().getProcessor(chan).setf(11,42,Float.NaN);
            reject(()->run(bad,3,"classic"));
        }
        ImagePlus blank=adapt(src,true);
        Arrays.fill((float[])blank.getStack().getPixels(2),0);reject(()->run(blank,3,"classic"));
        blank.getStack().setPixels(blank.getStack().getProcessor(1).duplicate().getPixels(),2);
        reject(()->run(blank,3,"classic"));
        im=adapt(src,true);
        for(int ch=1;ch<=2;ch++){
            ImageProcessor p=im.getStack().getProcessor(ch);
            for(int i=0;i<p.getPixelCount();i++)p.setf(i,ch==1?p.getf(i)-.4f:p.getf(i)*1e-7f);
        }
        Analysis stretched=run(im,2,"classic");
        check("linear_uint16".equals(stretched.result.summary.get("nuclearInput"))&&
              "linear_uint16".equals(stretched.result.summary.get("bodyInput")),"non-unit and narrow range");
        audit(stretched);
    }
    static void routes()throws Exception{
        ImagePlus im=MethodTrialTest.synthetic();
        for(String mode:new String[]{"auto","broad","auto-tissue","auto-tissue-check"}){
            Analysis original=run(im,2,mode),fp=run(adapt(im,true),2,mode);
            compare(original,fp,true);
            if(PointContour.supported(fp)){PointContour.network(fp);check(true,"point network");}
            List<BoundaryAdvisor.Hint> suggestions=BoundaryAdvisor.review(fp,null);
            for(BoundaryAdvisor.Hint h:suggestions)new BoundaryReadout(fp,h);
        }
    }
    public static void main(String[] args)throws Exception{
        tests=0;paired(Paths.get(args[0]));routes();
        System.out.println("FloatCellsTest OK "+tests);
    }
}
