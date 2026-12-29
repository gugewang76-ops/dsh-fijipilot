package lens;

import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.util.*;
import lens.LanePeaks.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

public final class PeakStabilityTest {
    static int checks;
    static void need(boolean ok,String reason){
        checks++;if(!ok)throw new AssertionError(reason);
    }
    static double endpoint(double[] v,int j){
        if(j==0||j==v.length-1)return v[j];
        double[] t={v[j-1],v[j],v[j+1]};Arrays.sort(t);return t[1];
    }
    static double sum(Trace t,int a,int b){
        double s=0;
        for(int i=a;i<=b;i++){
            double base=((b-i)*endpoint(t.mean,a)+(i-a)*endpoint(t.mean,b))/(b-a);
            s+=(t.mean[i]-base)*t.sign;
        }
        return s*t.span.width;
    }
    static LanePeaks profile(int level,boolean dark,int seed){
        ByteProcessor p=new ByteProcessor(74,68);
        Random random=new Random(81076L+seed);
        for(int j=0;j<68;j++)for(int i=0;i<74;i++)
            p.set(i,j,level<0?random.nextInt(256):level);
        Analysis a=new Analysis(new ImagePlus("stress",p),new Settings(),dark);
        return new LanePeaks(a,new Rectangle(2,4,70,51),BlotLanes.simple(2,"2"),71);
    }
    public static void main(String[] args){
        for(boolean dark:new boolean[]{true,false}){
            LanePeaks b=profile(103,dark,0);
            Trace t=b.lanes[0];t.edit(-1,10,26,false);
            PeakStability flat=new PeakStability(t,t.items.get(0),0);
            need(flat.valid==8&&Double.isNaN(flat.maxChange)&&!flat.crossing&&flat.review(),"flat");
            t.edit(-1,27,41,false);
            PeakStability adjacent=new PeakStability(t,t.items.get(0),0);
            need(adjacent.valid==5&&adjacent.sensitive(),"overlap removed");
            t.edit(0,0,2,false);
            PeakStability tiny=new PeakStability(t,t.items.get(0),0);
            need(tiny.valid==2,"tiny "+tiny.valid);
            t.edit(0,0,26,false);tiny=new PeakStability(t,t.items.get(0),0);
            need(tiny.valid==3,"adjacent at edge");
        }
        int crossed=0,quiet=0;
        for(int seed=0;seed<256;seed++){
            LanePeaks b=profile(-1,seed%2==0,seed);Trace t=b.lanes[0];t.edit(-1,6,40,false);
            Peak p=t.items.get(0);PeakStability study=new PeakStability(t,p,0);
            need(study.valid==8&&b.revision==1&&t.items.get(0)==p,"changed");
            double lo=p.net,hi=p.net,max=0;
            for(PeakStability.Trial q:study.trials){
                double v=sum(t,p.first+q.left,p.last+q.right);
                need(Math.abs(v-q.net)<1e-8,"raw sum mismatch");
                lo=Math.min(lo,v);hi=Math.max(hi,v);
                max=Math.max(max,Math.abs((q.net-p.net)/p.net));
            }
            need(Math.abs(lo-study.low)<1e-8&&Math.abs(hi-study.high)<1e-8,"range");
            if(Math.abs(lo)>1e-7&&Math.abs(hi)>1e-7)need(study.crossing==(lo<0&&hi>0),"crossing");
            if(study.crossing)crossed++;else quiet++;
            if(p.net!=0)need(Math.abs(max-study.maxChange)<1e-10,"largest");
            need(t.state==State.PENDING&&b.log.size()==1&&b.accepted()==0,"uncommitted");
        }
        need(crossed>0&&quiet>0,"test coverage");
        System.out.println("PeakStabilityTest OK "+checks+" zero cases="+crossed);
    }
}
