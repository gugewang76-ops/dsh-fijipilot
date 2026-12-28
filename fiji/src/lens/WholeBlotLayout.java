package lens;

import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Lattice cues are review-only. Never insert a synthetic band in the measurement. */
final class WholeBlotLayout {
    static final class Gap {
        final Rectangle rect;
        final int left, support;
        final String reason;
        Gap(Rectangle r,int left,int support,String reason){rect=r;this.left=left;this.support=support;this.reason=reason;}
    }
    final List<Gap> gaps=new ArrayList<>();
    final int[] matched;
    final double pitch;
    int agreed,irregular;
    WholeBlotLayout(Analysis a,int index){
        Row row=a.rows.get(index);
        int n=row.bands.size();
        matched=new int[n];pitch=pitch(row);
        if(row.gridCount>0)return; // Respect reviewed empty lanes, including edges.
        if(n==2){
            Rectangle l=row.bands.get(0).rect,r=row.bands.get(1).rect;
            double ratio=spacing(row,1)/((l.width+r.width)*.5);
            if(!row.manual&&ratio>=1.55&&ratio<=2.65&&Math.abs(l.getCenterY()-r.getCenterY())<Math.max(l.height,r.height)){
                int space=r.x-l.x-l.width;
                int width=Math.min((int)(spacing(row,1)*.44),space-2);
                int height=(l.height+r.height)/2;
                Rectangle hint=new Rectangle(l.x+l.width+(space-width)/2,(l.y+r.y)/2,width,height);
                if(width>=4&&inside(a,hint)&&clear(a,hint,null))gaps.add(new Gap(hint,1,0,"双峰中间待核实"));
            }
        }
        if(pitch<=0)return;
        int regular=0;
        List<Row> peers=new ArrayList<>();
        for(Row other:a.rows){
            if(other==row||other.bands.size()<3)continue;
            double p=pitch(other);
            if(Math.abs(p-pitch)>.18*pitch)continue;
            int hits=0;
            for(Band b:row.bands)if(at(other,b.rect.getCenterX(),pitch))hits++;
            if(hits>=Math.max(3,Math.min(n,other.bands.size())*.6)){
                peers.add(other);
                for(int j=0;j<n;j++)if(at(other,row.bands.get(j).rect.getCenterX(),pitch))matched[j]++;
            }
        }
        for(int count:matched)if(count>0)agreed++;
        for(int i=1;i<n;i++){
            double d=spacing(row,i)/pitch;
            if(Math.abs(d-1)<=.2)regular++;else irregular++;
        }
        if(regular<2&&peers.isEmpty())return;
        for(int i=1;i<n;i++){
            Rectangle l=row.bands.get(i-1).rect,r=row.bands.get(i).rect;
            double d=spacing(row,i)/pitch;
            int m=(int)Math.round(d);
            if(m<2||m>4||Math.abs(d-m)>.25)continue;
            for(int j=1;j<m;j++){
                double f=(double)j/m,x=l.getCenterX()*(1-f)+r.getCenterX()*f,y=l.getCenterY()*(1-f)+r.getCenterY()*f;
                int w=Math.min((int)(pitch*.92),(l.width+r.width+1)/2),h=(l.height+r.height+1)/2;
                w=Math.min(w,(int)(2*Math.min(x-l.getMaxX(),r.x-x)-1));
                Rectangle box=new Rectangle((int)Math.round(x-.5*w),(int)Math.round(y-.5*h),w,h);
                int count=0;
                for(Row peer:peers)if(at(peer,x,pitch))count++;
                if(w>=2&&inside(a,box)&&clear(a,box,null))gaps.add(new Gap(box,i,count,"内部空位"));
            }
        }
        for(int end=0;end<=1;end++){
            Rectangle edge=row.bands.get(end==0?0:n-1).rect;
            double x=edge.getCenterX()+(end==0?-pitch:pitch);
            int votes=0;
            for(Row peer:peers){
                if(at(peer,x,pitch)&&Math.abs(peer.bounds().getCenterY()-row.bounds().getCenterY())>=edge.height)votes++;
            }
            if(votes==0)continue;
            int w=Math.min(edge.width,(int)(pitch*.95));
            Rectangle box=new Rectangle((int)Math.round(x-.5*w),edge.y,w,edge.height);
            if(w>=2&&inside(a,box)&&clear(a,box,null))gaps.add(new Gap(box,end==0?0:n,votes,"跨排边缘待核实"));
        }
        gaps.sort(Comparator.comparingInt((Gap g)->-g.support));
    }
    static boolean inside(Analysis a,Rectangle b){
        return new Rectangle(a.plane.getWidth(),a.plane.getHeight()).contains(b);
    }
    static boolean clear(Analysis a,Rectangle box,Band ignore){
        for(Row r:a.rows)for(Band b:r.bands)
            if(b!=ignore&&(box.intersects(b.rect)||b.background!=null&&box.intersects(b.background)))return false;
        return true;
    }
    private static boolean at(Row row,double x,double pitch){
        for(Band b:row.bands)if(Math.abs(b.rect.getCenterX()-x)<.23*pitch)return true;
        return false;
    }
    private static double spacing(Row r,int i){
        return r.bands.get(i).rect.getCenterX()-r.bands.get(i-1).rect.getCenterX();
    }
    static double pitch(Row r){
        int n=r.bands.size();if(n<3)return 0;
        double[] d=new double[n-1];
        for(int j=1;j<n;j++)d[j-1]=spacing(r,j);
        Arrays.sort(d);
        double p=d[(n-2)/2];return p>=4?p:0;
    }
    String summary(){
        if(pitch<=0)return gaps.isEmpty()?"无可靠道距":"双峰间距较宽 · 检查中间是弱带还是空白";
        return "道距约 "+Math.round(pitch)+" px · 不规则 "+irregular+" · 跨排对齐 "+agreed+"/"+matched.length+" · 待查空位 "+gaps.size();
    }
}
