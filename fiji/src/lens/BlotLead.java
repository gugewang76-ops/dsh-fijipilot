package lens;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Extra regions to visit, separate from measured bands and never used as background exclusions.
 * A lead needs centre-to-gutter contrast AND vertical relief. A uniform stain, single hot
 * pixel or an extrapolated lane coordinate alone is insufficient. */
final class BlotLead {
    final Rectangle region;
    final int count;
    final int[] lanes;
    final String reason;
    final boolean extension;
    BlotLead(Rectangle r,int n,int[] hits,boolean ext){
        region=r;count=n;lanes=hits;extension=ext;
        reason=ext?"排外有同间距弱峰，请核对首末道及 Marker":"多道在相近高度出现弱峰，请核对是否漏了一排";
    }
    int replace(Analysis a){
        int row=-1;
        for(int i=0;i<a.rows.size();i++){
            Row r=a.rows.get(i);
            int inside=0;
            for(Band b:r.bands)if(region.contains(b.rect.getCenterX(),b.rect.getCenterY()))inside++;
            if(inside==0)continue;
            if(!extension||row>=0||inside!=r.bands.size()||r.manual||r.gridCount>0||inside>=count)return -2;
            for(Band b:r.bands)if(b.edited||b.personal||b.background!=null)return -2;
            row=i;
        }
        return extension&&row<0?-2:row;
    }
    private static final class Track {
        final int n;
        final double step,x0,mid;
        final Row row;
        Track(Row r,Grid g){
            row=r;n=r.bands.size();double span=0,height=0;
            for(int j=0;j<n;j++){
                Rectangle b=r.bands.get(j).rect;
                span+=((j-.5*(n-1))*b.getCenterX());
                height+=b.getCenterY()/g.step-BlotTilt.shift((int)(b.getCenterX()/g.step),g.w,g.tilt);
            }
            step=12*span/(n*(n*n-1.)*g.step);mid=height/n;
            double avg=0;
            for(int j=0;j<n;j++)avg+=r.bands.get(j).rect.getCenterX()/g.step-step*j;
            x0=avg/n;
        }
        boolean regular(Grid g){
            if(step<13||step>g.h*1.25||step>240||n>120)return false;
            for(int j=0;j<n;j++){
                Rectangle b=row.bands.get(j).rect;
                if(Math.abs(b.getCenterX()/g.step-x(j))>.155*step
                        ||b.height/g.step>.60*step||b.width/g.step<.28*step)return false;
            }
            return true;
        }
        double x(int j){return x0+step*j;}
        BlotLead review(Analysis a,Grid g,int start,int stop,List<Integer> found,int lo,int hi,boolean ext){
            int first=Math.max(0,(int)Math.round((x(start)-step*.5)*g.step));
            int last=Math.min(a.plane.getWidth(),(int)Math.round((x(stop)+step*.5)*g.step));
            int n=stop-start+1,pad=(int)Math.max(9,Math.round(step*.23));
            int top=Math.max(0,(lo-pad)*g.step);
            int bot=Math.min(a.plane.getHeight(),(hi+pad+1)*g.step);
            int[] ids=found.stream().mapToInt(i->i-start+1).toArray();
            Rectangle r=new Rectangle(first,top,last-first,bot-top);
            if(r.width<n*8||r.height<18||r.height>8000||(long)r.width*r.height>32000000L)return null;
            BlotLead lead=new BlotLead(r,n,ids,ext);
            return lead.replace(a)==-2?null:lead;
        }
    }
    private static final class Trace{
        final double[] score;
        final int shift;
        Trace(Grid g,Track line,int lane){
            int h=g.h;
            score=new double[h];
            double center=line.x(lane),pitch=line.step;
            shift=BlotTilt.shift((int)center,g.w,g.tilt);
            int left=Math.max(0,(int)Math.round(center-pitch*.5));
            int right=Math.min(g.w,(int)Math.round(center+pitch*.5));
            int l=(int)Math.round(center-.23*pitch),r=(int)Math.round(center+.23*pitch);
            int gl=(int)Math.round(center-.37*pitch),gr=(int)Math.round(center+.37*pitch);
            if(gl-left<1||right-gr<1||r-l<4)return;
            double[] value=new double[h],buf=new double[h-1];
            for(int y=0;y<h;y++){
                double first=0,second=0,inner=0;
                int start=g.w*y;
                for(int x=left;x<gl;x++)first+=g.values[start+x];
                for(int x=gr;x<right;x++)second+=g.values[start+x];
                for(int x=l;x<r;x++)inner+=g.values[start+x];
                value[y]=inner/(r-l)-.5*(first/(gl-left)+second/(right-gr));
                if(y>0)buf[y-1]=Math.abs(value[y]-value[y-1]);
            }
            Arrays.sort(buf);
            double need=Math.max(g.peak*.017,4.2*buf[buf.length/2]);
            int radius=Math.max(1,(int)Math.round(.027*pitch));
            int gap=Math.max(3,(int)Math.round(.17*pitch));
            double[] smooth=new double[h];
            for(int y=radius;y<h-radius;y++){
                double sum=0;for(int j=y-radius;j<=y+radius;j++)sum+=value[j];
                smooth[y]=sum/(radius*2+1);
            }
            for(int y=radius+2;y<h-radius-2;y++){
                double s=smooth[y];
                if(s<need||s<smooth[y-1]||s<=smooth[y+1])continue;
                double low=s,high=s;
                for(int j=Math.max(radius,y-gap);j<y;j++)low=Math.min(low,smooth[j]);
                for(int j=y+1;j<=Math.min(h-1-radius,y+gap);j++)high=Math.min(high,smooth[j]);
                double p=s-Math.max(low,high);
                if(p<Math.max(need*.73,.40*s))continue;
                // Central support across the band, independent of adjacent lanes.
                int n=0;
                for(int x=l;x<r;x++)if(g.values[g.w*y+x]>.38*s)n++;
                if(n>=.58*(r-l))score[y]=p;
            }
        }
        int at(double center,double tolerance){
            int k=-1;double best=0;
            for(int y=Math.max(0,(int)Math.ceil(center-tolerance));y<=Math.min(score.length-1,center+tolerance);y++)
                if(score[y]>best){best=score[y];k=y;}
            return k;
        }
    }
    static void inspect(Grid g,Analysis a){
        if(a.rows.isEmpty()||a.settings.minimum>15||g.peak<=0)return;
        List<Track> tracks=new ArrayList<>();
        for(Row r:a.rows)if(r.bands.size()>=5){
            Track t=new Track(r,g);
            if(t.regular(g))tracks.add(t);
        }
        tracks.sort(Comparator.<Track>comparingInt(t->-t.n).thenComparingDouble(t->-t.row.relative));
        for(Track t:tracks){
            Segments.interrupted();
            int first=0,last=t.n-1,top=Integer.MAX_VALUE,bottom=0;
            for(Band b:t.row.bands){
                top=Math.min(top,(int)(b.rect.getCenterY()/g.step));bottom=Math.max(bottom,(int)(b.rect.getCenterY()/g.step));
            }
            ArrayList<Integer> hit=new ArrayList<>();
            for(int side:new int[]{-1,1})for(int k=1;k<=2;k++){
                int lane=side<0?-k:t.n-1+k;
                if(t.x(lane)<.425*t.step||t.x(lane)>g.w-.425*t.step)break;
                Trace z=new Trace(g,t,lane);int y=z.at(t.mid,.19*t.step);
                if(y<0)break;
                hit.add(lane);
                first=Math.min(first,lane);last=Math.max(last,lane);
                top=Math.min(top,y+z.shift);bottom=Math.max(bottom,y+z.shift);
            }
            if(hit.isEmpty())continue;
            Collections.sort(hit);
            BlotLead lead=t.review(a,g,first,last,hit,top,bottom,true);
            if(lead!=null)a.leads.add(lead);
        }
        if(tracks.isEmpty()||g.h<36)return;
        Track t=tracks.get(0);
        Trace[] traces=new Trace[t.n];
        for(int lane=0;lane<t.n;lane++)traces[lane]=new Trace(g,t,lane);
        for(int y=6;y<g.h-6&&a.leads.size()<12;y++){
            if((y&63)==0)Segments.interrupted();
            int low=g.h,high=0;double sum=0;
            List<Integer> hit=new ArrayList<>();
            for(int lane=0;lane<t.n;lane++){
                Trace z=traces[lane];
                int k=z.at(y,Math.max(2,t.step*.13));
                if(k<0)continue;
                low=Math.min(low,k+z.shift);high=Math.max(high,k+z.shift);sum+=k;
                hit.add(lane);
            }
            if(hit.size()<Math.max(4,t.n*.68)||Math.abs(sum/hit.size()-y)>1.1)continue;
            BlotLead lead=t.review(a,g,0,t.n-1,hit,low,high,false);
            if(lead==null)continue;
            boolean overlaps=false;
            for(BlotLead old:a.leads)if(old.region.intersects(lead.region))overlaps=true;
            if(!overlaps)a.leads.add(lead);
        }
    }
}
