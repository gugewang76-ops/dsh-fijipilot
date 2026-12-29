package lens;

import java.util.*;
import java.nio.file.Path;
import java.io.*;
import lens.LanePeaks.*;
import static lens.WholeBlot.check;
import static lens.WholeBlotStore.row;

/** Interpolate bounds only. Every intensity is read from the target's actual
 * sampling window. Keep immutable anchor coordinates for an auditable export. */
final class PeakInterpolation {
    final Trace left,right,target;
    final int number,count,ax,bx,x,loA,hiA,loB,hiB,start,end;
    private PeakInterpolation(Trace a,Trace t,Trace b,int i){
        left=a;right=b;target=t;number=i+1;count=a.items.size();
        ax=a.span.x;bx=b.span.x;x=t.span.x;
        check(ax<x&&x<bx&&a.span.width==t.span.width&&b.span.width==t.span.width,"请核对左右泳道位置");
        Peak p=a.items.get(i),q=b.items.get(i);
        loA=p.first;hiA=p.last;loB=q.first;hiB=q.last;
        start=value(loA,loB);end=value(hiA,hiB);
    }
    // The width is fixed for the book. Differences of left edges equal differences of centres.
    private int value(int a,int b){
        return (int)Math.round(a+((double)b-a)*(x-ax)/(bx-ax));
    }
    static boolean direct(Trace t){
        if(t.state!=State.CONFIRMED||t.items.isEmpty())return false;
        for(Peak p:t.items)if(p.guide!=null||p.fromLane!=0)return false;
        return true;
    }
    boolean current(){
        if(!direct(left)||!direct(right)||left.span.x!=ax||right.span.x!=bx||
                left.items.size()!=count||right.items.size()!=count)return false;
        Peak a=left.items.get(number-1),b=right.items.get(number-1);
        return a.first==loA&&a.last==hiA&&b.first==loB&&b.last==hiB;
    }
    boolean valid(Trace t){
        return t==target&&t.span.x==x&&left.lane<t.lane&&t.lane<right.lane&&
               start==value(loA,loB)&&end==value(hiA,hiB)&&start>=0&&end<t.n&&start+2<=end;
    }
    String source(){return "L"+left.lane+" 至 L"+right.lane+" · P"+number;}
    boolean changed(Peak p){return p.first!=start||p.last!=end;}
    static final class Options {
        final List<PeakInterpolation> list=new ArrayList<>();
        String tip="先在两侧各核定一道，使用相同数量、相同顺序的峰。复制或推算过的道不作参照。";
        Options(LanePeaks b,Trace t){
            if(t.state!=State.PENDING){tip="只为待核道预览。需要改界请先重新打开。";return;}
            Trace left=null,right=null;
            for(int i=t.lane-2;i>=0;i--)if(direct(b.lanes[i])){left=b.lanes[i];break;}
            for(int i=t.lane;i<b.lanes.length;i++)if(direct(b.lanes[i])){right=b.lanes[i];break;}
            if(left==null||right==null)return;
            if(left.items.size()!=right.items.size()){tip="左右两道峰数不同，请逐峰手动选择。";return;}
            for(int i=0;i<left.items.size();i++)list.add(new PeakInterpolation(left,t,right,i));
            tip="按第 "+left.lane+" 和 "+right.lane+" 道的上下边界推算。须核实两侧相同序号确实对应同一条带。";
        }
    }
    static int stale(LanePeaks book){
        int n=0;
        for(Trace t:book.lanes)for(Peak p:t.items)if(p.guide!=null&&!p.guide.current())n++;
        return n;
    }
    static void export(Path root,LanePeaks b)throws IOException{
        boolean has=false;
        for(Trace t:b.lanes)for(Peak p:t.items)if(p.guide!=null)has=true;
        if(!has)return;
        try(Writer w=PeakStore.sheet(root,"interpolation")){
            row(w,"lane","peak","sourcePeak","sourceCount","leftLane","leftX","leftStart","leftEnd",
                "rightLane","rightX","rightStart","rightEnd","x","width","suggestedStart","suggestedEnd",
                "confirmedStart","confirmedEnd","userEdited","anchorsUnchanged");
            for(Trace t:b.lanes)for(int i=0;i<t.items.size();i++){
                Peak p=t.items.get(i);PeakInterpolation v=p.guide;
                if(v==null)continue;
                int y=t.span.y;
                row(w,t.lane,i+1,v.number,v.count,v.left.lane,v.ax,y+v.loA,y+v.hiA,
                    v.right.lane,v.bx,y+v.loB,y+v.hiB,v.x,t.span.width,y+v.start,y+v.end,
                    y+p.first,y+p.last,v.changed(p),v.current());
            }
        }
    }
}
