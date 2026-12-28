package lens;

import ij.ImagePlus;
import ij.gui.Line;
import ij.gui.PointRoi;
import ij.process.ByteProcessor;
import java.io.IOException;
import java.util.*;

public final class InstanceLearnerTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static Analysis scene(int cx,boolean twoLobes){
        ByteProcessor bp=new ByteProcessor(120,80);
        for(int y=0;y<80;y++)for(int x=0;x<120;x++){
            int dx=Math.abs(x-cx),dy=y-40;
            if(twoLobes && ((dx-12)*(dx-12)+dy*dy<=144 || dx<=10 && Math.abs(dy)<=3))
                bp.set(x,y,dx<4?85:190);
            if(!twoLobes && dx*dx+dy*dy<=16*16)bp.set(x,y,190);
        }
        Params p=new Params();p.low=60;p.threshold="fixed";p.splitTouching=p.watershed=true;p.high=255;
        Analysis a=new Analysis(new ImagePlus("test",bp),p,null);
        int[] ids=DenseEdit.copy(a.gray,p,a.result);
        for(int i=0;i<ids.length;i++)if(ids[i]!=0)ids[i]=twoLobes||i%120<cx?1:2;
        a.result=Engine.recount(a.gray,p,a.regions,a.result,ids);
        check(a.result.rows.size()==(twoLobes?1:2));
        return a;
    }
    static byte[] teach(Analysis a,byte[] prior,boolean split) throws Exception{
        Result initial=a.result;
        if(split)a.fixCount(true,new Line(45,25,45,55));
        else a.fixCount(false,new PointRoi(new int[]{37,53},new int[]{40,40},2));
        byte[] model=InstanceLearner.learn(prior,a.gray,a.p,a.regions,initial,a.instanceEdits);
        check(Arrays.equals(model,InstanceLearner.learn(model,a.gray,a.p,a.regions,initial,a.instanceEdits)));
        a.undo();
        check(a.instanceEdits.isEmpty());
        try{
            InstanceLearner.learn(model,a.gray,a.p,a.regions,initial,a.instanceEdits);
            throw new AssertionError("undo");
        }catch(IllegalArgumentException ok){}
        return model;
    }
    public static void main(String[] args) throws Exception{
        byte[] model=teach(scene(45,true),null,true);
        model=teach(scene(45,false),model,false);
        check(InstanceLearner.describe(model).equals("分开 1 例，合并 1 例"));
        for(boolean split:new boolean[]{true,false}){
            Analysis a=scene(80,split);
            Result prev=a.result;
            Result r=InstanceLearner.apply(model,a.gray,a.p,a.regions,prev);
            System.out.println("split="+split+" before="+prev.rows.size()+" after="+r.rows.size());
            check(prev.rows.size()==(split?1:2));
            check(r.rows.size()==(split?2:1));
            check(r.summary.get(split?"learnedSplits":"learnedMerges").equals("1"));
            check(r.suspects.size()==1+prev.suspects.size());
            check(!prev.summary.containsKey("learnedSplits"));
            check(Arrays.equals((byte[])prev.mask.getProcessor().getPixels(),(byte[])r.mask.getProcessor().getPixels()));
            a.p.channel++;
            try{InstanceLearner.apply(model,a.gray,a.p,a.regions,prev);throw new AssertionError("channel");}
            catch(IllegalArgumentException ok){}
        }
        Analysis cancel=scene(45,true);
        Result before=cancel.result;
        cancel.fixCount(true,new Line(45,25,45,55));
        cancel.fixCount(false,new PointRoi(new int[]{34,57},new int[]{40,40},2));
        try{
            InstanceLearner.learn(model,cancel.gray,cancel.p,cancel.regions,before,cancel.instanceEdits);
            throw new AssertionError("cancelled");
        }catch(IllegalArgumentException ok){}
        try{InstanceLearner.describe(Arrays.copyOf(model,model.length-1));throw new AssertionError("truncated");}
        catch(IOException ok){}
        System.out.println("InstanceLearnerTest OK");
    }
}
