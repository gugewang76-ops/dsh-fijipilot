package lens;
import ij.process.ImageProcessor;
import java.util.Arrays;
import java.awt.Rectangle;
import static lens.WholeBlot.check;

/** Read-only geometric warning. Neither a low column nor a gap is a loading decision. */
final class LaneSpacing {
    final int current,position,hitsBefore,hitsAfter,offset;
    final double relative,prior,alternate;
    private LaneSpacing(int n,int slot,double level,int before,int after,double a,double b,int delta){
        current=n;offset=delta;position=slot;relative=level;hitsBefore=before;hitsAfter=after;prior=a;alternate=b;
    }
    static LaneSpacing inspect(WholeBlotGrid g){
        return inspect(g.owner.plane.getProcessor(),g.interior,g.slots.length,g.owner.dark);
    }
    static LaneSpacing inspect(ImageProcessor ip,Rectangle box,int n,boolean dark){
        if(n<6||n>40||box.width<(n+1)*10||box.height<18)return null;
        int w=Math.min(box.width,3072),h=Math.min(box.height,192);
        double[] trace=new double[w],p=new double[h],tmp=new double[h];
        int t=h/24,sign=dark?-1:1;
        for(int x=0;x<w;x++){
            int u=box.x+(int)((x+.5)*box.width/w);
            double sum=0;
            for(int j=-t;j<=t;j++){
                double v=sign*ip.getf(u,box.y+(int)((Math.max(0,j)+.5)*box.height/h));
                if(!Double.isFinite(v))return null;
                sum+=v;
            }
            double peak=-Double.MAX_VALUE;
            for(int j=0;j<h;j++){
                if(j>0){
                    double v=sign*ip.getf(u,box.y+(int)((Math.min(h-1,j+t)+.5)*box.height/h));
                    if(!Double.isFinite(v))return null;
                    sum+=v-sign*ip.getf(u,box.y+(int)((Math.max(0,j-1-t)+.5)*box.height/h));
                }
                p[j]=sum/(2*t+1);
                if(j>=h/8&&j<(7*h+7)/8)peak=Math.max(peak,p[j]);
            }
            System.arraycopy(p,0,tmp,0,h);
            trace[x]=Math.max(0,peak-median(tmp));
        }
        return inspect(trace,n,ip.getBitDepth()==32?1e-10:2);
    }
    private static double median(double[] copy){
        Arrays.sort(copy);return .5*(copy[copy.length/2]+copy[(copy.length-1)/2]);
    }
    private static double mean(double[] data,double start,double end){
        int l=(int)Math.round(start),r=(int)Math.round(end);
        double s=0;
        for(int i=l;i<r;i++)s+=data[i];
        return s/(r-l);
    }
    private static final class Measure {
        double[] center,weight;double level;
        Measure(double[] column,int n,int delta){
            double shift=.1*delta;
            center=new double[n];weight=new double[n-2];
            double pitch=column.length/(double)n;
            for(int j=0;j<n;j++)center[j]=mean(column,(j+shift+.25)*pitch,(j+shift+.75)*pitch);
            level=median(center.clone());
            if(level<=0)return;
            for(int j=1;j<n-1;j++){
                double between=.5*(mean(column,(j+shift-.10)*pitch,(j+shift+.10)*pitch)+mean(column,(j+shift+.90)*pitch,(j+shift+1.10)*pitch));
                weight[j-1]=(center[j]-between)/Math.max(.35*level,center[j]);
            }
        }
    }
    static LaneSpacing inspect(double[] p,int n,double floor){
        if(n<6||n>40||p.length<(n+1)*10)return null;
        for(double v:p)if(!Double.isFinite(v)||v<0)return null;
        // The end lanes are not scored. Test a small common shift on the same
        // trace, without reading outside the selected area or moving a single ROI.
        LaneSpacing best=null;
        for(int delta:new int[]{0,-1,1,-2,2}){
            LaneSpacing q=compare(p,n,floor,delta);
            if(q==null)continue;
            if(best!=null&&best.position!=q.position)return null;
            if(best==null||q.hitsAfter>best.hitsAfter||q.hitsAfter==best.hitsAfter&&
                q.alternate-.055*Math.abs(q.offset)>best.alternate-.055*Math.abs(best.offset))best=q;
        }
        return best;
    }
    private static LaneSpacing compare(double[] p,int n,double floor,int shift){
        Measure a=new Measure(p,n,shift),b=new Measure(p,n+1,shift);
        if(b.level<=floor)return null;
        int gap=2;
        for(int j=3;j<=n-2;j++)if(b.center[j]<b.center[gap])gap=j;
        double low=b.center[gap];
        if(low>.31*b.level||low>.47*Math.min(b.center[gap-1],b.center[gap+1]))return null;
        for(int j=0;j<=n;j++)if(j!=gap&&b.center[j]<Math.max(.36*b.level,1.7*low))return null;
        int before=0,after=0,k=0;double[] kept=new double[n-2];
        for(double v:a.weight)if(v>.15)before++;
        for(int j=0;j<b.weight.length;j++)if(j!=gap-1){
            kept[k++]=b.weight[j];if(b.weight[j]>.15)after++;
        }
        double prior=median(a.weight),now=median(kept);
        if(after<.70*(n-2)||after-before<.28*(n-2)||now<.20||now-prior<.25)return null;
        return new LaneSpacing(n,gap+1,low/b.level,before,after,prior,now,shift);
    }
    String alert(){
        return "道距提示    按 "+(current+1)+" 个位置划分时，第 "+position+" 位的相对信号较弱。请核对上样记录。";
    }
    String action(int actual,BlotLanes entries){
        check(entries!=null&&entries.n==actual&&(actual==current||actual==current+1),"上样总数已变化");
        String decision=actual==current?"沿用原分道":"增加一位，按最终上样表记录为"+entries.role(position).title;
        return "道距核对 · 输入 "+current+" 道，备选 "+(current+1)+" 道中的第 "+position+" 位信号偏低 · "+decision+" · 最终 "+actual+" 道";
    }
    BlotLanes insert(BlotLanes initial,BlotLanes.Role purpose){
        check(initial.n==current&&(purpose==BlotLanes.Role.EMPTY||purpose==BlotLanes.Role.SAMPLE),"请重新核对上样表");
        BlotLanes.Role[] roles=new BlotLanes.Role[current+1];String[] codes=new String[current+1];
        for(int j=1;j<=current+1;j++){
            int src=j<position?j:j-1;
            roles[j-1]=j==position?purpose:initial.role(src);
            codes[j-1]=j==position?"":initial.code(src);
        }
        return new BlotLanes(roles,codes);
    }
}
