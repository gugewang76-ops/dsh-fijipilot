package lens;

import ij.gui.*;
import ij.process.ImageProcessor;
import java.util.*;
import static lens.ExperimentTest.*;

public final class ContourBrushTest{
    static Analysis scene()throws Exception{
        Analysis a=PointContourTest.trialScene();
        sync(a,1,a.cellOutput.nuclearImage);sync(a,2,a.cellOutput.bodyImage);
        PixelGuard.check(a);return a;
    }
    static void sync(Analysis a,int c,ImageProcessor src){
        ImageProcessor dest=a.src.getStack().getProcessor(c);
        for(int i=0;i<src.getPixelCount();i++)dest.set(i,src.get(i));
    }
    static void stroke(ContourBrush edit,int x,int y,int size,boolean paint,boolean snap){
        edit.begin(edit.index(x,y),paint,size,snap);edit.end();
    }
    static void checkOverlay(ContourBrush brush,Roi out){
        int area=0;long sum=0;
        ImageProcessor ip=brush.owner.gray.getProcessor();
        for(int k=0;k<ip.getPixelCount();k++){
            int x=k%ip.getWidth(),y=k/ip.getWidth();
            if(out.contains(x,y)){
                area++;sum+=ip.get(k);
                if(!brush.inside(brush.index(x,y)))throw new AssertionError("position drift");
            }
        }
        check(brush.area()==area&&brush.sum()==sum,"measure from original");
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        Analysis a=scene();Result before=a.result;
        reject(()->new ContourBrush(a,null,new Roi(2,2,3,4)));
        reject(()->new ContourBrush(a,null,PointContourTest.points(80,42)));
        ContourBrush box=new ContourBrush(a,null,new Roi(112,70,24,16));
        check(box.startRadius==6&&box.x==124&&box.y==78&&!box.changed(),"box guides, manual action required");
        stroke(box,box.x,box.y,box.startRadius,true,false);
        PointContour plan=box.result(box.selection());
        check(plan.retryBox()&&plan.drawn()&&!plan.fromBox()&&plan.retrySelection().getBounds().equals(box.guide),"manual box provenance");
        checkOverlay(box,box.selection());
        ContourBrush fresh=new ContourBrush(a,null,new PointRoi(123,78));
        check(fresh.area()==1&&fresh.oldArea==0&&!fresh.issue().isEmpty(),"new point");
        reject(fresh::selection);
        stroke(fresh,123,78,4,true,false);
        check(fresh.area()==49&&fresh.issue().isEmpty(),"circle area");
        stroke(fresh,123,78,0,false,false);check(fresh.area()==49,"fixed target");
        fresh.begin(fresh.index(123,78),true,0,false);
        fresh.drag(fresh.index(139,88));fresh.end();
        check(fresh.detached()==0&&fresh.area()>49,"interpolated diagonal");
        int n=fresh.area();
        stroke(fresh,135,20,3,true,true);
        check(fresh.detached()>0&&!fresh.issue().isEmpty(),"detached");
        reject(fresh::selection);
        fresh.undo();check(fresh.area()==n,"undo");fresh.redo();check(fresh.detached()>0,"redo");
        fresh.undo();fresh.begin(fresh.index(141,80),true,7,false);fresh.cancel();
        check(fresh.area()==n&&fresh.canRedo(),"stroke cancel");
        stroke(fresh,125,77,0,false,false);
        check(fresh.area()==n-1&&!fresh.canRedo(),"paint single-pixel hole");
        Roi area=fresh.selection();checkOverlay(fresh,area);
        check(!area.contains(125,77),"hole changed");
        PointContour manual=fresh.result(area);
        check(!a.hasFeedback()&&a.result==before&&manual.drawn()&&!manual.canKeep()&&"brush".equals(manual.draftKind()),"temporary only");
        reject(()->manual.commit(a,new Roi(104,60,4,4)));
        manual.commit(a,area);check(a.result.rows.size()==2&&!a.cellEdits.get(0).prompted,"manual addition");
        check(Integer.parseInt(a.result.rows.get(1).get("pixels"))==fresh.area()&&Double.parseDouble(a.result.rows.get(1).get("rawSum"))==fresh.sum(),"exact new raw sum");
        CellAudit.verify(a.gray,a.result);
        reject(fresh::selection);
        reject(()->new ContourBrush(a,null,new PointRoi(123,78)));
        a.undo();check(!a.hasFeedback()&&a.result.rows.equals(before.rows)&&PixelGuard.same(a.result.instances,before.instances),"undo commit");
        ContourBrush counted=new ContourBrush(a,null,new PointRoi(38,48));
        check(counted.area()==counted.oldArea&&counted.oldArea>1,"existing");
        int start=counted.oldArea;
        stroke(counted,46,48,2,false,false);
        check(counted.area()==start-13,"erase");
        area=counted.selection();checkOverlay(counted,area);
        counted.result(area).commit(a,area);check(a.result.rows.size()==1&&Integer.parseInt(a.result.rows.get(0).get("pixels"))==start-13,"edit existing");
        reject(()->new ContourBrush(a,null,new PointRoi(38,48)));a.undo();
        ContourBrush omitted=new ContourBrush(a,null,new PointRoi(85,48));
        check(omitted.target!=null&&omitted.target.id==0,"omitted target");
        stroke(omitted,38,48,3,true,false);
        check(!omitted.changed()&&omitted.skipped>0,"protected neighbor");
        omitted.begin(omitted.seed,true,4,false);omitted.drag(omitted.index(38,48));omitted.end();
        check(omitted.skipped>0&&omitted.changed(),"brush through neighbor");
        area=omitted.selection();
        for(int k=0;k<a.cellOutput.labels.length;k++)if(a.cellOutput.labels[k]>0&&area.contains(k%144,k/144))throw new AssertionError("overlap");
        omitted.result(area).commit(a,area);CellAudit.verify(a.gray,a.result);
        check(a.result.rows.size()==2&&a.result.rows.get(0).equals(before.rows.get(0)),"neighbor changed");
        a.undo();
        PointContour ai=OutlineTrial.preview(a,a.cellOutput.checks.get(1),PointContour.network(a));
        ContourBrush revise=new ContourBrush(a,ai,ai.roi);
        check(revise.area()==ai.count&&revise.sum()>0&&!revise.changed(),"AI draft");
        stroke(revise,88,48,0,false,false);
        area=revise.selection();check(revise.result(area)==ai,"keep original draft for judgement");
        ai.commit(a,area);check(a.cellEdits.get(0).preset==2&&a.cellEdits.get(0).prompted,"revised trial attribution");a.undo();
        PointContour click=PointContour.prepare(a,PointContourTest.points(85,38),null);
        ContourBrush negative=new ContourBrush(a,click,click.roi);
        check(negative.excluded.get(negative.index(38,48)),"excluded point");
        reject(()->new ContourBrush(a,click,new Roi(34,5,81,80)));
        ContourBrush partial=new ContourBrush(a,null,new PointRoi(1,1));
        stroke(partial,1,1,9,true,true);checkOverlay(partial,partial.selection());
        partial.reset();check(!partial.changed()&&partial.canUndo(),"reset");partial.undo();check(partial.changed(),"undo reset");
        ImageProcessor live=a.src.getStack().getProcessor(2);int was=live.get(12);live.set(12,was^1);
        reject(partial::selection);live.set(12,was);PixelGuard.check(a);
        for(int k=0;k<14400;k++)a.cellOutput.bodyImage.set(k,k%144<105?140:60000);
        sync(a,2,a.cellOutput.bodyImage);
        ContourBrush edge=new ContourBrush(a,null,new PointRoi(102,81));
        stroke(edge,102,81,10,true,true);
        check(edge.inside(edge.index(94,81))&&!edge.inside(edge.index(107,81)),"edge guides marker");
        checkOverlay(edge,edge.selection());
        edge.reset();stroke(edge,102,81,10,true,false);
        check(edge.inside(edge.index(107,81)),"round brush bypass");
        for(int i=0;i<50;i++)stroke(edge,103,82,0,(i&1)==1,false);
        int times=0;while(edge.canUndo()){edge.undo();times++;}
        check(times==ContourBrush.DEPTH,"bounded undo");
        Analysis compact=CompactNucleiTest.run(CompactNucleiTest.grid(0,false),0);
        CellCheck current=compact.cellOutput.checks.stream().filter(q->q.id>0).findFirst().get();
        ContourBrush nuclear=new ContourBrush(compact,null,new PointRoi(current.x,current.y));
        check(nuclear.area()>0&&nuclear.oldArea==nuclear.area()&&nuclear.target==current,"compact");
        System.out.println("ContourBrushTest "+tests+" assertions passed");
    }
}
