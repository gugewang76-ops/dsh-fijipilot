package lens;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Layout checks only. Positions inferred from regular spacing may really be
 * empty lanes. No placeholder ROI, reading or sample number is assigned. */
final class BandGaps {
    private BandGaps(){}
    static List<Rectangle> copy(List<Rectangle> before){
        List<Rectangle> list=new ArrayList<>();
        for(Rectangle r:before)list.add(new Rectangle(r));
        return list;
    }
    static void offer(List<Rectangle> hints,Rectangle area,List<Rectangle> boxes,
                      double x,double y,int width,int height){
        if(boxes.size()+hints.size()>=128||width<3||height<2)return;
        Rectangle r=new Rectangle((int)Math.round(x-width*.5),(int)Math.round(y-height*.5),width,height);
        if(!area.contains(r)){
            // Never present a beyond-image measurement. Preserve the
            // inferred centre if a narrow crop touches an outer position.
            r=r.intersection(area);
            if(r.width<width*.78||r.height<height*.95)return;
        }
        for(Rectangle b:boxes)if(r.intersects(b))return;
        for(Rectangle b:hints)if(r.intersects(b))return;
        hints.add(r);
    }
    static List<Rectangle> find(HorizontalBands.Plan p,Rectangle area,boolean entire){
        List<Rectangle> hints=new ArrayList<>();
        if(p==null||p.paired||p.lanes()<4||p.lanes()>=128)return hints;
        List<Rectangle> boxes=p.boxes;int n=boxes.size();
        double[] spacing=new double[n-1];
        for(int i=1;i<n;i++)spacing[i-1]=boxes.get(i).getCenterX()-boxes.get(i-1).getCenterX();
        double[] sorted=spacing.clone();Arrays.sort(sorted);
        double pitch=sorted[(sorted.length-1)/2];
        if(pitch<6||p.width()>pitch*1.12||p.width()<pitch*.22)return hints;
        int stable=0;
        for(double dx:spacing)if(Math.abs(dx-pitch)<pitch*.19)stable++;
        if(stable<Math.max(2,(int)Math.ceil(spacing.length*.62)))return hints;
        int bw=Math.min(p.width(),(int)Math.floor(.86*pitch)),bh=p.height();
        for(int k=1;k<n;k++){
            Rectangle a=boxes.get(k-1),b=boxes.get(k);
            double dx=spacing[k-1];int steps=(int)Math.round(dx/pitch);
            if(steps<2||steps>4||Math.abs(dx/steps-pitch)>pitch*.15||
                Math.abs(b.getCenterY()-a.getCenterY())>Math.max(bh*2,dx*.17))continue;
            for(int i=1;i<steps;i++){
                double u=i/(double)steps;
                offer(hints,area,boxes,a.getCenterX()+dx*u,
                    a.getCenterY()+(b.getCenterY()-a.getCenterY())*u,
                    Math.min(bw,(int)(dx/steps*.82)),bh);
            }
        }
        // Only consider missing end positions on a tight, full-width strip.
        // Never extrapolate into the wide white border of a camera image.
        if(entire&&n>=6&&area.width>=6L*area.height&&bw>=pitch*.48&&stable>=n-2){
            Rectangle first=boxes.get(0),last=boxes.get(n-1);
            double left=(first.getCenterX()-area.x)/pitch,right=(area.getMaxX()-last.getCenterX())/pitch;
            for(boolean start:new boolean[]{true,false}){
                double gap=start?left:right,opposite=start?right:left;
                int count=(int)Math.floor(gap);
                if(opposite<.30||opposite>.72||gap-count<.31||gap-count>.70||count<1||count>3)continue;
                Rectangle near=start?first:last;
                for(int i=1;i<=count;i++)offer(hints,area,boxes,
                    near.getCenterX()+(start?-1:1)*pitch*i,near.getCenterY(),bw,bh);
            }
        }
        hints.sort((a,b)->Integer.compare(a.x,b.x));
        return hints;
    }
    static void reconcile(Analysis a){
        int n=BandEdits.count(a);
        if(n==0||a.p.rows!=1){a.gaps.clear();return;}
        a.gaps.removeIf(g->{
            for(int k=0;k<n;k++)if(a.regions.get(k).getBounds().intersects(g))return true;
            return false;
        });
        if(!a.gaps.isEmpty())a.result.warnings.add("按间距推测有 "+a.gaps.size()+" 处空道或漏带，未计量。请核对上样顺序，T 编号只表示已框出的条带");
    }
}
