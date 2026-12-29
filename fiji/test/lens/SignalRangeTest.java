package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.*;
import java.nio.file.*;
import java.util.*;

/** Descriptive metadata must not alter what is counted, paired or exported. */
public final class SignalRangeTest {
    static int checks;
    static void need(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    static void field(Map<String,String> m,String key,String value){
        need(value.equals(m.get(key)),key+" expected "+value+" got "+m.get(key));
    }
    static Params settings(){
        Params p=new Params();p.minArea=0;p.threshold="fixed";p.low=-65535;p.high=65535;return p;
    }
    static void flat(ImageProcessor ip,int limit)throws Exception{
        boolean integer=limit>0;
        ImagePlus im=new ImagePlus("range",ip);
        Params p=settings();
        Roi focus=new Roi(1,1,4,4);
        ip.setf(0,7f);
        List<Roi> chosen=Collections.singletonList(focus);
        Result full=Engine.analyze(im,p,Collections.emptyList());
        field(full.summary,"signalState","varied");field(full.summary,"signalMax","7");
        field(full.summary,"zeroPixels","63");
        Result r=Engine.analyze(im,p,chosen);
        for(Map<String,String> item:Arrays.asList(r.summary,r.rows.get(0))){
            field(item,"signalState","all_zero");field(item,"signalMin","0");field(item,"signalMax","0");
            field(item,"zeroPixels","16");field(item,"ceilingPixels",integer?"0":"");
            field(item,"rawSum","0");field(item,"mean","0");field(item,"ctcf","0");
        }
        field(r.summary,"zeroObjects","1");field(r.summary,"flatObjects","0");
        field(r.summary,"ceilingObjects",integer?"0":"");
        need(r.warnings.stream().anyMatch(w->w.contains("实测零值")),"no message for zero");
        ip.setValue(integer?limit:-1);ip.fill();
        r=Engine.analyze(im,p,chosen);field(r.summary,"signalState","constant");field(r.summary,"zeroPixels","0");
        field(r.summary,"ceilingPixels",integer?"16":"");field(r.summary,"ceilingObjects",integer?"1":"");
        field(r.summary,"flatObjects","1");field(r.summary,"zeroObjects","0");
        need(r.warnings.stream().anyMatch(w->w.contains("读数相同")),"no message for constant");
        Result single=Engine.analyze(im,p,Collections.singletonList(new Roi(2,2,1,1)));
        field(single.summary,"signalState","single_pixel");field(single.summary,"flatObjects","0");
        p.low=0;p.high=0;r=Engine.analyze(im,p,chosen);
        field(r.summary,"positiveMean","");field(r.summary,"count","0");field(r.summary,"zeroObjects","0");
    }
    static void raw()throws Exception{
        FloatProcessor f=new FloatProcessor(8,4);
        f.setf(0,-1f);f.setf(1,1f);f.setf(2,-0.0f);
        Params p=settings();
        Result r=Engine.analyze(new ImagePlus("signed",f),p,Collections.emptyList());
        for(Map<String,String> item:Arrays.asList(r.summary,r.rows.get(0))){
            field(item,"signalState","varied");field(item,"rawSum","0");field(item,"zeroPixels","30");
            field(item,"signalMin","-1");field(item,"signalMax","1");field(item,"ceilingPixels","");
        }
        field(r.summary,"zeroObjects","0");
        need(r.warnings.stream().noneMatch(w->w.contains("全为 0")),"cancellation is not black");
    }
    static void mixed()throws Exception{
        Params p=settings();p.watershed=true;p.splitTouching=true;p.low=0;
        ImageProcessor ip=new ShortProcessor(12,6);
        ImagePlus im=new ImagePlus("subset",ip);
        int[] ids=new int[72];
        for(int k=0;k<6;k++){
            ids[12+k]=k/2+1;
            if(k>=2)ip.set(12+k,k==5?65535:22);
        }
        List<Roi> regions=Collections.emptyList();
        Result prior=Engine.recount(im,p,regions,null,ids);
        field(prior.summary,"zeroObjects","1");field(prior.summary,"flatObjects","1");field(prior.summary,"ceilingObjects","1");
        field(prior.rows.get(0),"signalState","all_zero");field(prior.rows.get(1),"signalState","constant");
        field(prior.rows.get(2),"signalState","varied");field(prior.rows.get(2),"ceilingPixels","1");
        Arrays.fill(ids,12,18,1);Result edited=Engine.recount(im,p,regions,prior,ids);
        field(edited.summary,"zeroObjects","0");field(edited.summary,"flatObjects","0");field(edited.summary,"ceilingObjects","1");
        field(edited.rows.get(0),"rawSum","65601");field(edited.rows.get(0),"zeroPixels","2");
        Arrays.fill(ids,14,18,0);Result subset=Engine.recount(im,p,regions,null,ids);
        field(subset.summary,"signalState","varied");field(subset.summary,"zeroObjects","1");
        need(subset.warnings.stream().anyMatch(q->q.contains("是否对齐")),"object-only warning");
    }
    static void paired(Path root)throws Exception{
        Analysis t=PairTest.area(true);
        PairPlan.set(t,"2 8 20 50",true);
        field(t.result.summary,"pairSignalStateB","all_zero");
        field(t.result.rows.get(0),"pairSignalStateB","all_zero");
        field(t.result.summary,"pairZeroObjectsB","1");field(t.result.summary,"pairZeroPixelsB","4");
        field(t.result.summary,"pairSumB","0");field(t.result.summary,"pairMeanB","0");field(t.result.summary,"pairPearson","");
        field(t.result.summary,"pairTM2","");field(t.result.summary,"pairCTCFB","-20");
        need(t.result.warnings.stream().anyMatch(w->w.contains("实测零值")),"second channel");
        Path export=Files.createTempDirectory(root,"signal-range-");
        CellAuditTest.save(export,t);
        String head=Files.readAllLines(export.resolve("measurements.csv")).get(0);
        need(head.contains("signalState")&&head.contains("pairSignalStateB")&&head.contains("ceilingPixels"),"export");
        String summary=Files.readAllLines(export.resolve("summary.csv")).get(1);
        need(summary.contains("all_zero")&&summary.contains("实测零值"),"export caution");
        t.undo();need(!t.result.summary.containsKey("pairSignalStateB"),"stale second plane");
    }
    public static void main(String[] args)throws Exception{
        flat(new ByteProcessor(8,8),255);flat(new ShortProcessor(8,8),65535);flat(new FloatProcessor(8,8),-1);
        raw();mixed();paired(Paths.get(args[0]));System.out.println("SignalRangeTest OK "+checks);
    }
}
