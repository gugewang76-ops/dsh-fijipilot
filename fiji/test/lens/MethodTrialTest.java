package lens;
import ij.*;
import ij.process.*;
import java.util.Arrays;
import static lens.ExperimentTest.*;

public final class MethodTrialTest {
    static ImagePlus synthetic(){
        int w=309,h=205;
        ImageStack raw=new ImageStack(w,h);
        ShortProcessor nucleus=new ShortProcessor(w,h),cytoplasm=new ShortProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double d=Math.hypot((x+4)%78-39,(y+17)%78-39);
            nucleus.set(x,y,(int)(45+((x+4*y)%5)+Math.max(0,Math.min(1,(14-d)/2))*2500));
            cytoplasm.set(x,y,(int)(38+(y+x*7)%19+Math.max(0,Math.min(1,(31-d)/4))*1800));
        }
        raw.addSlice(nucleus);raw.addSlice(cytoplasm);ImagePlus im=new ImagePlus("Grid",raw);
        im.setDimensions(2,1,1);return im;
    }
    static Analysis run(ImagePlus im,String method){
        Params p=new Params();p.channel=2;p.threshold="fixed";p.low=0;p.high=65535;
        Analysis a=new Analysis(im,p,null);
        new CellPlan(1,2,true,0,method).run(a);return a;
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        Analysis a=run(synthetic(),"broad");
        check(MethodTrial.algorithm(a).equals("FP-Broad-1")&&ShapeModel.key(a).contains("broad1"),"broad strategy");
        reject(()->new CellPlan(1,2,false,0,"broad"));
        Workflow f=new Workflow("IF",2,16);f.add("CELLS 1 2 true 0 broad");f.add("CHECK");f.add("MEASURE");
        Analysis replay=f.begin(synthetic(),false);
        check(replay.cellPlan.code().equals(a.cellPlan.code())&&PixelGuard.same(a.result.instances,replay.result.instances),"replay diverged");
        PairPlan.set(a,"1 10 20 50",false);
        Result src=a.result;
        MethodTrial t=new MethodTrial(a);
        check(t.other!=t.current&&a.result==src&&a.survey==null,"trial touched analysis");
        check(t.other.second!=null&&t.other.p.pair.equals(a.p.pair),"pair not retained");
        check(t.changed>0&&t.changed<=t.grid.total,"no contrast");
        for(int i=1;i<t.order.length;i++)check(t.difference[t.order[i]]<=t.difference[t.order[i-1]],"wrong order");
        check(Arrays.stream(t.grid.differences(a.result.instances.getProcessor())).sum()==0,"same masks");
        a.src.getStack().getProcessor(1).set(2,1904);reject(()->new MethodTrial(a));
        System.out.println("MethodTrialTest OK "+tests+" "+t.current.result.rows.size()+" vs "+t.other.result.rows.size()+" "+MethodTrial.algorithm(t.other));
    }
}
