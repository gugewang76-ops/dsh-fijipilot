package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;

/** Tentative cuts through an unusually wide signal. They are annotations
 * only. No new lane, background, measurement, or training example exists
 * until the researcher chooses to split the box. */
final class BandDividers {
    private BandDividers(){}
    static boolean regular(Rectangle b,double typical){
        return b.width>=typical*.71&&b.width<=typical*1.34;
    }
    static void update(Analysis a){
        a.dividers.clear();
        int n=BandEdits.count(a);
        if(n<3||n>=128||a.p.rows!=1)return;
        Rectangle[] boxes=new Rectangle[n];
        int[] widths=new int[n];
        for(int k=0;k<n;k++){
            boxes[k]=a.regions.get(k).getBounds();widths[k]=boxes[k].width;
        }
        Arrays.sort(widths);
        double unit=widths[(n-1)/3];
        if(unit<6)return;
        double[] steps=new double[n-1];int samples=0,normal=0;
        for(int k=0;k<n;k++){
            if(!regular(boxes[k],unit))continue;
            normal++;
            if(k>0&&regular(boxes[k-1],unit)){
                double dx=boxes[k].getCenterX()-boxes[k-1].getCenterX();
                if(dx>=unit*.82&&dx<=unit*1.90)steps[samples++]=dx;
            }
        }
        if(normal<2)return;
        Arrays.sort(steps,0,samples);
        double pitch=samples==0?unit:steps[(samples-1)/2];
        if(pitch>unit*1.46)return;
        for(int k=0;k<n;k++){
            Rectangle b=boxes[k];
            if(a.locked.contains(k)||b.width<unit*1.66||b.width<3*b.height)continue;
            int pieces=(int)Math.round(b.width/pitch);
            if(pieces<2||pieces>3||n+pieces-1>128||Math.abs(b.width/(pieces*pitch)-1)>.19)continue;
            double dx=(pieces+1)*pitch*.5;
            int supported=0;
            for(int step:new int[]{-1,1}){
                if(k+step<0||k+step>=n)continue;
                Rectangle neighbor=boxes[k+step];
                if(regular(neighbor,unit)&&Math.abs(neighbor.getCenterY()-b.getCenterY())<=Math.max(neighbor.height,b.height)&&
                    Math.abs(step*(neighbor.getCenterX()-b.getCenterX())-dx)<.30*pitch)supported++;
            }
            if(supported==0||samples==0&&supported<2)continue;
            int[] cuts=propose(a.gray.getProcessor(),b,pieces,a.p.dark);
            a.dividers.put(k,cuts);
            String note="T"+(k+1)+" 框较宽，可能含 "+pieces+" 条带。虚线为建议分界，当前仍按一框计量";
            a.result.warnings.add(note);
            Map<String,String> row=a.result.rows.get(k);
            String prior=row.get("status");
            row.put("status","OK".equals(prior)?note:prior+" / "+note);
        }
    }
    static int[] propose(ImageProcessor ip,Rectangle b,int count,boolean dark){
        double[] profile=new double[b.width];
        int inset=b.height/5;
        for(int x=0;x<b.width;x++)
            for(int y=b.y+inset;y<b.y+b.height-inset;y++)
                profile[x]+=(dark?-1:1)*ip.getf(b.x+x,y);
        int stride=b.width/count;
        profile=HorizontalBands.filter(profile,Math.max(1,stride/28));
        int[] cuts=new int[count-1];
        for(int j=1;j<count;j++){
            int mid=(int)Math.round((double)b.width*j/count);
            int near=Math.max(1,stride/7),at=HorizontalBands.valley(profile,mid-near,mid+near);
            // A monotone shoulder has no reliable valley. Keep the geometric
            // midpoint as a proposal, avoid choosing the end of the interval.
            if(at==mid-near||at==mid+near)at=mid;
            cuts[j-1]=b.x+at;
        }
        return cuts;
    }
}
