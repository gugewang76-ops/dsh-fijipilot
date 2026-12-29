package lens;

import lens.LanePeaks.Trace;
import lens.LanePeaks.Peak;
import java.util.*;
import static lens.WholeBlotPanel.shorten;

/** Perturb the two endpoints of ONE peak at a time without changing the
 * measured book, the source or neighbouring intervals. Not a confidence interval. */
final class PeakStability {
    static final int STEP=2;
    final Peak original;
    final Trial[] trials=new Trial[8];
    int valid;boolean crossing;
    double low,high,maxChange=Double.NaN;
    static final class Trial {
        final int left,right;
        final String reason;
        final double net;
        Trial(Trace t,Peak p,int replace,int l,int r){
            left=l;right=r;
            int a=p.first+l,b=p.last+r;String why="";
            if(a<0||b>=t.n)why="超出泳道范围";
            else if(b-a<2)why="少于三行";
            else for(int i=0;i<t.items.size();i++)if(i!=replace){
                Peak other=t.items.get(i);
                if(a<=other.last&&b>=other.first){why="与其他已选峰重叠";break;}
            }
            if(why.isEmpty()&&t.touches(a,b))why="靠近已识别的印刷框线";
            reason=why;net=why.isEmpty()?new Peak(t,a,b,false).net:Double.NaN;
        }
    }
    PeakStability(Trace t,Peak p,int replace){
        original=p;low=high=p.net;
        int k=0;
        for(int l=-STEP;l<=STEP;l+=STEP)for(int r=-STEP;r<=STEP;r+=STEP){
            if(l==0&&r==0)continue;
            Trial q=trials[k++]=new Trial(t,p,replace,l,r);
            if(!q.reason.isEmpty())continue;
            valid++;low=Math.min(low,q.net);high=Math.max(high,q.net);
            if((q.net<=0&&p.net>0)||(q.net>=0&&p.net<0)||(p.net==0&&q.net!=0))crossing=true;
            if(p.net!=0){
                double change=Math.abs((q.net-p.net)/p.net);
                if(Double.isFinite(change)&&(!Double.isFinite(maxChange)||change>maxChange))maxChange=change;
            }
        }
    }
    boolean sensitive(){return crossing||valid<8||maxChange>BlotShift.LIMIT;}
    boolean review(){return sensitive()||!original.warning().isEmpty();}
    String flag(){
        StringJoiner alert=new StringJoiner(" · ");
        if(crossing)alert.add("变号或触零");
        else if(maxChange>BlotShift.LIMIT)alert.add("变动超 15%");
        if(valid<8)alert.add("可试 "+valid+"/8");
        return alert.toString();
    }
    String label(){
        String q="端点 ±2 行   ";
        if(valid==0)return q+"没有可比较的区间";
        String pct=Double.isFinite(maxChange)?maxChange>99.99?">9999%":String.format(Locale.ROOT,"%.1f%%",100*maxChange):"未比较";
        return q+"含原值 "+shorten(low)+" 至 "+shorten(high)+"   最大变动 "+pct+
            (flag().isEmpty()?"":"   ·   "+flag());
    }
}
