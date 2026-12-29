package lens;

import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.plugin.filter.ThresholdToSelection;
import ij.process.ByteProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/**
 * A manually selected, single connected outline from the other tissue segmentation.
 * The reference is a suggestion only. Do not overwrite touching, reviewed or redrawn cells.
 */
final class ReferenceOutline {
    static boolean available(MethodTrial t){
        return t.current!=null&&t.other!=null&&PointContour.supported(t.current)&&PointContour.supported(t.other)
            &&ProSpc.usesTissue(MethodTrial.algorithm(t.current))&&ProSpc.usesTissue(MethodTrial.algorithm(t.other))
            &&PointContour.editable(t.current)&&t.current.program==null&&t.current.instanceModel==null;
    }
    static ImageProcessor omissions(Analysis a){
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        FloatProcessor map=new FloatProcessor(w,h);
        int k=0;
        for(CellCheck q:a.cellOutput.checks){
            if(q.id!=0||q.missed==null)continue;
            ++k;
            for(int p:q.missed)map.setf(p,k);
        }
        return map;
    }
    private static boolean touched(Analysis a,CellCheck q){
        if(q==null)return false;
        for(CellCheck.Edit e:a.cellEdits)
            if(e.origin==q||q.id>0&&e.origin!=null&&e.origin.id==q.id)return true;
        return false;
    }
    /** Convert only this exact pixel set. Compare every rasterized pixel before the user can stage it. */
    private static Roi shape(int[] cells,int w){
        int x0=w,x1=-1,y0=Integer.MAX_VALUE,y1=-1;
        for(int p:cells){
            x0=Math.min(x0,p%w);x1=Math.max(x1,p%w);y0=Math.min(y0,p/w);y1=Math.max(y1,p/w);
        }
        int bw=x1-x0+1,bh=y1-y0+1;
        check((long)bw*bh<=1000000,"面积过大，请放大局部手绘");
        ByteProcessor tmp=new ByteProcessor(bw,bh);
        for(int p:cells)tmp.set(p%w-x0,p/w-y0,255);
        tmp.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
        Roi roi=new ThresholdToSelection().convert(tmp);
        check(roi!=null&&roi.isArea(),"轮廓不完整，请重选");
        roi.setLocation(x0,y0);
        for(int y=0;y<bh;y++)for(int x=0;x<bw;x++)
            check(roi.contains(x0+x,y0+y)==(tmp.get(x,y)==255),"轮廓转换前后不一致，请改为手绘");
        roi.setStrokeColor(new java.awt.Color(255,233,78));
        return roi;
    }
    private static int oldNumber(ImageProcessor labels,int at){return (int)labels.getf(at);}
    static PointContour prepare(MethodTrial t,int x,int y,boolean reserve){
        check(available(t),"当前复核状态仅支持查看。请在完成分合前核对单个轮廓");
        Analysis a=t.current,b=t.other;
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        check(x>=0&&y>=0&&x<w&&y<h,"请点右图轮廓内部");
        int seed=x+y*w;
        PointRoi point=new PointRoi(x,y);
        CellCheck source=CellCheck.point(b,point);
        check(source!=null&&(source.id==0)==reserve,reserve?"请点紫色备选轮廓内部":"请点青色已计入轮廓内部");
        int[] cells;
        if(reserve)cells=source.missed;
        else{
            int n=0;
            for(int id:b.cellOutput.labels)if(id==source.id)n++;
            check(n>=4&&n<=1000000,"请选单个完整轮廓");
            cells=new int[n];int i=0;
            for(int p=0;p<b.cellOutput.labels.length;p++)if(b.cellOutput.labels[p]==source.id)cells[i++]=p;
        }
        check(cells!=null&&cells.length>=4&&Arrays.binarySearch(cells,seed)>=0,"未找到完整对照轮廓");
        return draft(a,point,cells,reserve);
    }
    static PointContour draft(Analysis a,PointRoi point,int[] cells,boolean reserve){
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        int seed=point.getBounds().x+point.getBounds().y*w;
        check(cells!=null&&cells.length>=4&&Arrays.binarySearch(cells,seed)>=0,"未找到完整试画轮廓");
        PixelGuard.check(a);
        CellCheck q=CellCheck.point(a,point);
        check(!touched(a,q),"此处已经复核。请先撤销相关操作再改画");
        ImageProcessor actual=a.result.instances.getProcessor();
        if(a.survey!=null&&oldNumber(actual,seed)>0)
            check(!a.survey.checks.contains(oldNumber(actual,seed)),"已在逐块查漏中核定此对象。如需改画，请先取消该对象核定");
        int oldId=q==null?0:q.id;
        int common=0;
        BitSet footprint=new BitSet(w*h);
        for(int p:cells){
            footprint.set(p);
            int id=a.cellOutput.labels[p];
            if(id>0&&id!=oldId)throw new IllegalArgumentException(oldId==0?"轮廓与当前对象相交，请点两轮廓重叠处或手绘":"试画轮廓跨越相邻对象，请先核对分合");
            if(actual.getf(p)>0)check(oldId>0&&id==oldId,"试画轮廓与已修改对象相交，保留当前结果");
            if(q!=null&&(oldId>0?id==oldId:Arrays.binarySearch(q.missed,p)>=0))common++;
        }
        for(CellCheck.Edit e:a.cellEdits){
            if(e.pixels!=null)for(int p:e.pixels)check(!footprint.get(p),"将覆盖已核定的区域，保留当前结果");
            if(e.origin!=null&&e.origin.id==0)for(int p:e.origin.missed)
                check(!footprint.get(p),"与已处理备选相交，请核对后手绘");
        }
        // Reject ambiguous associations with uncounted neighbours. Minor border contact
        // with a different omitted proposal is allowed only below half of either object.
        for(CellCheck c:a.cellOutput.checks)if(c!=q&&c.id==0&&c.missed!=null){
            int k=0;
            for(int p:c.missed)if(footprint.get(p))k++;
            check(k*2<Math.min(cells.length,c.missed.length),"此处有其他漏检备选，请点重叠处选中对应轮廓或改为手绘");
        }
        ImageProcessor measure=a.gray.getProcessor();
        int count=0;FloatIntegral sum=new FloatIntegral();
        if(q!=null){
            if(oldId==0){
                count=q.missed.length;
                for(int p:q.missed)sum.add(measure.getf(p));
            }else for(int p=0;p<w*h;p++)if(a.cellOutput.labels[p]==oldId){count++;sum.add(measure.getf(p));}
            check(common*2>=Math.min(count,cells.length),"两条轮廓的重叠过少，请核对是否同一目标");
            check(oldId==0||count!=cells.length||count!=common,"两轮廓完全相同，无需替换");
        }
        Roi roi=shape(cells,w);
        return PointContour.reference(a,q,roi,point,cells.length,count,sum.value(),common,reserve);
    }
}