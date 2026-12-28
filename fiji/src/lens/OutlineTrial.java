package lens;
import ij.gui.PointRoi;
import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** A second look at one pending region. The anchor is computed from the
 * proposed mask alone, never from a reference annotation or previous field. */
final class OutlineTrial {
    static final String MANUAL="这里缺少稳定的内部点，请点选细胞中心或直接改画";
    static PointContour preview(Analysis a,CellCheck q,CellMap cached){
        check(PointContour.supported(a)&&PointContour.editable(a),"当前分析不支持试画");
        List<PointRoi> points=anchors(a,q);
        check(!points.isEmpty(),MANUAL);
        PointContour estimate=PointContour.prepare(a,points.get(0),cached,q);
        check(estimate.agreement>.20,"试画与原候选差异过大，请直接点选或手绘");
        return estimate;
    }
    static List<PointRoi> anchors(Analysis a,CellCheck q){
        check(q!=null&&a.cellOutput.checks.contains(q),"先点「下个疑点」或「查漏检候选」，定位本图的待核细胞");
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        int x0=Math.max(0,q.x-92),x1=Math.min(w,q.x+93),y0=Math.max(0,q.y-92),y1=Math.min(h,q.y+93);
        int sw=x1-x0+2,sh=y1-y0+2;
        int[] d=new int[sw*sh];
        ImageProcessor ids=a.result.instances.getProcessor();
        for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){
            int k=y*w+x;
            if(q.id>0?a.cellOutput.labels[k]!=q.id||ids.getf(k)==0:
                q.missed==null||Arrays.binarySearch(q.missed,k)<0||ids.getf(k)!=0)continue;
            d[(y-y0+1)*sw+x-x0+1]=10000;
        }
        for(int k=sw+1;k<d.length-sw-1;k++)if(d[k]>0)
            d[k]=Math.min(3+Math.min(d[k-1],d[k-sw]),4+Math.min(d[k-sw-1],d[k-sw+1]));
        int best=-1;double high=-1;
        for(int k=d.length-sw-2;k>sw;k--)if(d[k]>0){
            d[k]=Math.min(d[k],Math.min(3+Math.min(d[k+1],d[k+sw]),4+Math.min(d[k+sw+1],d[k+sw-1])));
            int dx=x0-1+k%sw-q.x,dy=y0-1+k/sw-q.y;
            double score=d[k]-.35*Math.sqrt(dx*dx+dy*dy);
            if(score>high&&d[k]>=15){best=k;high=score;}
        }
        List<PointRoi> anchors=new ArrayList<>();
        if(best>=0)anchors.add(new PointRoi(x0-1+best%sw,y0-1+best/sw));
        int center=(q.y-y0+1)*sw+q.x-x0+1;
        if(d[center]>=9&&best!=center)anchors.add(new PointRoi(q.x,q.y));
        return anchors;
    }
}
