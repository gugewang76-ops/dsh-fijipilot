package lens;

import java.util.*;
import ij.gui.*;
import ij.process.ByteProcessor;
import ij.plugin.filter.ThresholdToSelection;
import static lens.Segments.check;

/** A missing nucleus can lie in the halo of a different instance.
 * Explicit user acceptance lets it compete with automatic halos, never with
 * another core or a confirmed contour. Distance and ties match CompactNuclei.
 */
final class RimReview {
    static int[] region(Analysis a,CellCheck q){
        check(q.rimConflict&&a.cellPlan!=null&&a.cellPlan.compact&&q.id==0,"请选择外扩重叠的备选核");
        int w=a.gray.getWidth(),h=a.gray.getHeight(),r=CompactNuclei.radius(a.cellPlan.method);
        int x0=w,x1=0,y0=h,y1=0;
        for(int i:q.missed){
            x0=Math.min(x0,i%w);x1=Math.max(x1,i%w);y0=Math.min(y0,i/w);y1=Math.max(y1,i/w);
        }
        // Crop with enough room for competitor cores and use unmodified nuclear masks.
        x0=Math.max(0,x0-2*r);y0=Math.max(0,y0-2*r);x1=Math.min(w-1,x1+2*r);y1=Math.min(h-1,y1+2*r);
        int dx=x1-x0+1,dy=y1-y0+1;
        BitSet seeds=new BitSet(dx*dy);
        int[] map=new int[dx*dy];
        for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){
            if(a.cellOutput.nuclearCore.get(y*w+x)){
                int i=(y-y0)*dx+x-x0;seeds.set(i);map[i]=1;
            }
        }
        for(int p:q.missed){
            int i=(p/w-y0)*dx+p%w-x0;
            check(map[i]==0,"新核与已有的核相交，请复核定位");
            map[i]=2;seeds.set(i);
        }
        CompactNuclei.expand(dx,dy,map,seeds,r);
        int n=0;
        for(int i=0;i<map.length;i++)if(map[i]==2)map[n++]=(i/dx+y0)*w+i%dx+x0;
        check(n>=q.missed.length,"拟重分区域不完整");
        return Arrays.copyOf(map,n);
    }
    static String detail(Analysis a,CellCheck q){
        int[] footprint=region(a,q);
        List<CellCheck.Edit> edits=new ArrayList<>(a.cellEdits);
        edits.add(new CellCheck.Edit(q,1,footprint));
        CellCheck.labels(a.cellOutput,edits);
        Set<Integer> affected=new TreeSet<>();int count=0;FloatIntegral sum=new FloatIntegral();
        for(int k:footprint){
            int id=(int)a.result.instances.getProcessor().getf(k);
            if(id>0){affected.add(id);count++;}
            sum.add(a.gray.getProcessor().getf(k));
        }
        return "将增加 1 个区域（含核 "+footprint.length+" px²，C"+a.p.channel+" 原始积分 "+Desk.num(sum.value())+"）。\n"+
            (affected.isEmpty()?"当前区域已空出。":"将从编号 "+affected+" 的自动外扩区重新分配 "+count+" 个像素。")+
            "\n将重新计算受影响的面积、积分和均值，原始核边界保留。\n可用「撤销修正」回退。确认纳入并重分？";
    }
    static BitSet shifted(Analysis a,Result r){
        BitSet moved=new BitSet();
        if(a.cellPlan==null||!a.cellPlan.compact||a.cellEdits.isEmpty())return moved;
        int total=0,ops=0;BitSet excluded=new BitSet();
        for(CellCheck.Edit op:a.cellEdits)if(op.origin!=null&&op.origin.id>0&&op.choice!=1)excluded.set(op.origin.id);
        for(CellCheck.Edit op:a.cellEdits)if(op.reallocates()){
            ops++;
            for(int i:op.pixels){
                int id=a.cellOutput.labels[i];
                if(id>0&&!excluded.get(id)){moved.set(id);total++;}
            }
        }
        if(ops>0){
            r.summary.put("acceptedRimConflicts",""+ops);
            r.summary.put("reallocatedRimPixels",""+total);
            r.summary.put("reallocatedRimNeighbours",""+moved.cardinality());
            r.warnings.add("人工确认补入 "+ops+" 个相交备选。已重分 "+total+" 个外扩像素，涉及 "+moved.cardinality()+" 个自动对象，请复核面积和积分");
        }
        return moved;
    }
    static Roi outline(int[] pixels,int w){
        int x0=w,y0=Integer.MAX_VALUE,x1=0,y1=0;
        for(int i:pixels){
            x0=Math.min(x0,i%w);x1=Math.max(x1,i%w);y0=Math.min(y0,i/w);y1=Math.max(y1,i/w);
        }
        ByteProcessor mask=new ByteProcessor(x1-x0+1,y1-y0+1);
        for(int i:pixels)mask.set(i%w-x0,i/w-y0,255);
        mask.setThreshold(255,255,0);
        Roi out=new ThresholdToSelection().convert(mask);
        if(out!=null)out.setLocation(x0,y0);
        return out;
    }
}
