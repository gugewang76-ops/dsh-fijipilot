package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.check;

/** Independent per-lane intensity profiles. Decisions never modify a WB row
 * or reuse a candidate as an accepted measurement. All intervals are inclusive. */
final class LanePeaks {
    enum State { PENDING, CONFIRMED, SKIPPED, EXCLUDED }
    static final int MAX=32;
    static final class Sum {
        double total,tail;
        void add(double x){
            double v=total+x;
            tail+=Math.abs(total)>=Math.abs(x)?(total-v)+x:(x-v)+total;
            total=v;
        }
        double value(){return total+tail;}
    }
    static final class Peak {
        final int first,last,apex,marked,extreme,fromLane;
        final double raw,base0,base1,net,area;
        final boolean proposed,edge,printed;
        final PeakInterpolation guide;
        Peak(Trace t,int a,int b,boolean proposed){this(t,a,b,proposed,0);}
        Peak(Trace t,int a,int b,boolean proposed,int copyFrom){this(t,a,b,proposed,copyFrom,null);}
        Peak(Trace t,int a,int b,boolean proposed,int copyFrom,PeakInterpolation guide){
            check(guide==null||(!proposed&&copyFrom==0&&guide.valid(t)),"推算边界与当前泳道不符，请重新预览");
            this.guide=guide;
            fromLane=copyFrom;
            check(a>=0&&a+2<=b&&b<t.n,"每个区间至少选择连续 3 行，且不能超出泳道");
            first=a;last=b;this.proposed=proposed;edge=a==0||b+1==t.n;
            printed=t.touches(a,b);
            base0=t.endpoint(a);base1=t.endpoint(b);
            int k=a,clipped=0,ink=0;double largest=-Double.MAX_VALUE;
            Sum s=new Sum(),adjusted=new Sum();
            for(int j=a;j<=b;j++){
                double over=t.sign*(t.mean[j]-base(j));
                if(over>largest){largest=over;k=j;}
                s.add(t.raw[j]);adjusted.add(over);clipped+=t.extreme[j];ink+=t.marks[j];
            }
            apex=k;raw=s.value();extreme=clipped;marked=ink;
            // Keep the sign and all below-baseline contributions. No clipping to zero.
            area=adjusted.value();net=area*t.span.width;
            check(Double.isFinite(net)&&Double.isFinite(raw),"读数超出数值范围，请核对原始通道");
        }
        double base(int j){return base0+(base1-base0)*((j-first)/(double)(last-first));}
        int size(){return last-first+1;}
        boolean contains(int y){return first<=y&&y<=last;}
        boolean overlaps(Peak p){return p.first<=last&&p.last>=first;}
        String origin(){return guide!=null?(guide.changed(this)?"interpolated-edited":"interpolated"):proposed?"proposal":fromLane!=0?"copied":"manual";}
        String warning(){
            StringJoiner q=new StringJoiner(" · ");
            if(guide!=null&&!guide.current())q.add("推算参照已改，需复核");
            if(printed)q.add("印刷框线邻近或交叠");
            if(edge)q.add("靠框边");
            if(marked>0)q.add("疑似色标");
            if(extreme>0)q.add("位深极值");
            if(net<=0)q.add("非正净值");
            if(apex==first||apex==last)q.add("峰顶靠边");
            return q.toString();
        }
    }
    static final class Snapshot {
        final State state;
        final List<Peak> items;
        final int offset;
        Snapshot(Trace t){state=t.state;items=new ArrayList<>(t.items);offset=t.offset;}
    }
    final class Trace {
        final int lane,n,sign;
        final Rectangle span;
        final double[] mean,raw;
        final int[] extreme,marks;
        final List<Peak> items=new ArrayList<>(),hints=new ArrayList<>();
        final Deque<Snapshot> changes=new ArrayDeque<>();
        final int minOffset,maxOffset,centered;
        int offset;
        double noise,lo,hi;
        State state;
        Trace(int lane){
            this.lane=lane;
            n=region.height;sign=source.dark?-1:1;
            int left=region.x+(int)Math.round((lane-1)*pitch);
            int right=region.x+(int)Math.round(lane*pitch);
            int w=Math.max(2,(int)Math.floor(pitch*percent/100.));
            centered=left+(right-left-w)/2;
            minOffset=left-centered;maxOffset=right-centered-w;
            span=new Rectangle(centered,region.y,w,n);
            mean=new double[n];raw=new double[n];extreme=new int[n];marks=new int[n];
            state=map.omit(lane)?State.EXCLUDED:State.PENDING;
            if(state!=State.EXCLUDED)read(0);
        }
        private void read(int shift){
            int px=centered+shift;
            ImageProcessor p=source.plane.getProcessor();
            int ceiling=p.getBitDepth()==8?255:p.getBitDepth()==16?65535:-1;
            // Check into separate storage: a failed reposition must preserve the old trace.
            double[] next=new double[n];int[] low=new int[n],colored=new int[n];
            for(int j=0;j<n;j++){
                if((j&127)==0)Segments.interrupted();
                int y=span.y+j;Sum s=new Sum();
                for(int x=px;x<px+span.width;x++){
                    double v=p.getf(x,y);
                    if(!Double.isFinite(v))throw new IllegalArgumentException("第 "+lane+" 道含非有限像素，请缩小范围或标为排除道");
                    s.add(v);if(ceiling>0&&(v==0||v==ceiling))low[j]++;
                }
                next[j]=s.value();
                if(source.marks!=null)colored[j]=source.marks.count(new Rectangle(px,y,span.width,1));
            }
            span.x=px;offset=shift;
            lo=Double.POSITIVE_INFINITY;hi=Double.NEGATIVE_INFINITY;
            for(int i=0;i<n;i++){
                raw[i]=next[i];mean[i]=raw[i]/span.width;
                extreme[i]=low[i];marks[i]=colored[i];
                lo=Math.min(lo,mean[i]);hi=Math.max(hi,mean[i]);
            }
            hints.clear();suggest();
        }
        boolean touches(int a,int b){
            if(strokes.isEmpty())return false;
            int top=Math.max(0,a-1),bottom=Math.min(n-1,b+1);
            for(Rectangle line:strokes)if(line.intersects(span.x,span.y+top,span.width,bottom-top+1))return true;
            return false;
        }
        double endpoint(int k){
            if(k==0||k==n-1)return mean[k];
            double a=mean[k-1],b=mean[k],c=mean[k+1];
            return Math.max(Math.min(a,b),Math.min(Math.max(a,b),c));
        }
        private int valley(double[] profile,int pos,int limit,int direction){
            int best=pos;
            for(int d=1;d<=limit;d++){
                int i=pos+direction*d;if(i<0||i>=n||profile[i]>profile[pos])break;
                if(profile[i]<profile[best])best=i;
            }
            return best;
        }
        private void suggest(){
            double[] diff=new double[n-1],p=new double[n];
            for(int j=0;j<diff.length;j++)diff[j]=mean[j+1]-mean[j];
            Arrays.sort(diff);double med=diff[diff.length/2];
            for(int i=0;i<diff.length;i++)diff[i]=Math.abs(diff[i]-med);
            Arrays.sort(diff);noise=1.4826*diff[diff.length/2]/Math.sqrt(2);
            int r=Math.max(1,Math.min(10,Math.min(n/24,span.width/25)));
            for(int j=0;j<n;j++){
                double s=0,w=0;
                for(int i=Math.max(0,j-r);i<=Math.min(n-1,j+r);i++){
                    double a=r+1-Math.abs(j-i);s+=mean[i]*a;w+=a;
                }
                p[j]=sign*s/w;
            }
            double threshold=Math.max(1e-12,Math.max(5*noise,0.025*(hi-lo)));
            int reach=Math.min(n-1,Math.max(8,Math.min(600,(int)Math.round(span.width*1.1))));
            List<double[]> found=new ArrayList<>();
            for(int j=1;j<n-1;j++){
                if(!(p[j]>p[j-1]&&p[j]>=p[j+1]))continue;
                int a=valley(p,j,reach,-1),b=valley(p,j,reach,1);
                double prominence=p[j]-Math.max(p[a],p[b]);
                if(prominence<threshold||b-a<3||j-a<2||b-j<2)continue;
                int l=j,u=j;
                double floor=p[j]-.94*prominence;
                while(l>a&&p[l]>floor)l--;
                while(u<b&&p[u]>floor)u++;
                if(u-l<3)continue;
                found.add(new double[]{l,u,j,prominence*Math.sqrt(u-l)});
            }
            found.sort((a,b)->Double.compare(b[3],a[3]));
            for(double[] item:found){
                int left=(int)item[0],right=(int)item[1],at=(int)item[2];
                for(Peak other:hints){
                    if(other.contains(at)){left=right;break;}
                    if(other.last<at)left=Math.max(left,other.last+1);
                    if(other.first>at)right=Math.min(right,other.first-1);
                }
                if(at-left<2||right-at<2)continue;
                Peak peak=new Peak(this,left,right,true);
                if(peak.area>threshold&&peak.apex>left&&peak.apex<right&&!touches(peak.apex,peak.apex))hints.add(peak);
                if(hints.size()==12)break;
            }
            hints.sort(Comparator.comparingInt(x->x.first));
        }
        private void before(){
            check(state!=State.EXCLUDED,"此道已排除");
            if(changes.size()>=40)changes.removeFirst();
            changes.addLast(new Snapshot(this));revision++;
        }
        int edit(int index,int first,int last,boolean proposal){
            return edit(index,first,last,proposal,null);
        }
        int edit(int index,int first,int last,boolean proposal,PeakInterpolation guide){
            check(guide==null||guide.current(),"两端参照已经改变，请重新选择推算范围");
            check(state==State.PENDING,"请先重新打开该道");
            check(index>=-1&&index<items.size()&&(index>=0||items.size()<MAX),"位置无效，或本道已有 32 个峰");
            if(proposal)check(hints.stream().anyMatch(h->h.first==first&&h.last==last),"请重新选择待核实的峰");
            Peak peak=new Peak(this,first,last,proposal,0,guide);
            for(int i=0;i<items.size();i++)if(index!=i)check(!items.get(i).overlaps(peak),"峰区有重复行，请改边界或选中原峰再替换");
            before();state=State.PENDING;
            if(index>=0)items.remove(index);
            items.add(peak);items.sort(Comparator.comparingInt(p->p.first));
            record((index<0?"加入":"替换")+(guide==null?"":" · 两端推算 "+guide.source()+" · 初稿 Y "+(span.y+guide.start)+"–"+(span.y+guide.end)));
            return items.indexOf(peak);
        }
        void copyIntervals(Trace other){
            check(other!=null&&other!=this&&other.lane<=lanes.length&&lanes[other.lane-1]==other&&
                other.state==State.CONFIRMED&&!other.items.isEmpty(),"请先核定本图中的参照泳道");
            check(state==State.PENDING&&items.isEmpty(),"仅可向未选峰的待核道复制区间");
            List<Peak> drafts=new ArrayList<>();
            for(Peak p:other.items)drafts.add(new Peak(this,p.first,p.last,false,other.lane));
            before();items.addAll(drafts);
            record("沿用第 "+other.lane+" 道的边界，重新计算");
        }
        private void record(String what){
            StringJoiner rows=new StringJoiner("、");
            for(Peak p:items)rows.add((span.y+p.first)+"–"+(span.y+p.last)+" "+p.origin()+(p.fromLane>0?" L"+p.fromLane:""));
            log.add(revision+"  L"+lane+"  "+what+"  X="+span.x+"  "+state+"  "+rows);
        }
        void shift(int dx){
            check(dx>=minOffset&&dx<=maxOffset,"请将取样窗口保留在本泳道内");
            check(items.isEmpty()&&state==State.PENDING,"已有选择，请先撤销或删除本道峰区");
            if(dx==offset)return;
            Snapshot old=new Snapshot(this);read(dx);
            if(changes.size()>=40)changes.removeFirst();
            changes.addLast(old);revision++;record("移动取样窗");
        }
        void remove(int index){
            check(state==State.PENDING,"请先重新打开该道");
            check(index>=0&&index<items.size(),"请先选中已加入的峰区");
            before();items.remove(index);state=State.PENDING;record("移除第 "+(index+1)+" 峰");
        }
        void confirm(){
            check(!items.isEmpty(),"没有选定峰区，请框选或跳过。跳过保留空值");
            if(state==State.CONFIRMED)return;
            before();state=State.CONFIRMED;record("人工核定");
        }
        void skip(){
            check(items.isEmpty(),"本道已有选择，请先移除峰区，或核实后确认");
            if(state==State.SKIPPED)return;
            before();state=State.SKIPPED;record("跳过留空");
        }
        void reopen(){
            if(state==State.PENDING)return;
            before();state=State.PENDING;record("重新打开");
        }
        void undo(){
            check(!changes.isEmpty(),"本道没有可撤销的决定");
            Snapshot old=changes.getLast();if(offset!=old.offset)read(old.offset);
            changes.removeLast();items.clear();items.addAll(old.items);state=old.state;revision++;record("撤销本道上一步");
        }
        double total(boolean integrated){
            Sum s=new Sum();
            for(Peak p:items)s.add(integrated?p.net:p.area);
            return items.isEmpty()?Double.NaN:s.value();
        }
        String title(){
            return state==State.EXCLUDED?map.role(lane).title:state==State.CONFIRMED?"已核定 "+items.size()+" 峰":
                state==State.SKIPPED?"跳过 · 留空":items.isEmpty()?"待核 "+hints.size()+" 峰":"草稿 "+items.size()+" 峰";
        }
    }
    final WholeBlot.Analysis source;
    final BlotLanes map;
    final List<Rectangle> strokes;
    final double pitch;
    final int percent;
    final Trace[] lanes;
    final Rectangle region;
    final List<String> log=new ArrayList<>();
    int revision;
    LanePeaks(WholeBlot.Analysis data,Rectangle box,BlotLanes lanes,int percent){
        data.validate(box);check(percent>=40&&percent<=100,"取样宽度应为道距的 40–100%");
        check(box.width>=lanes.n*8&&box.height>=12&&box.height<=8000&&(long)box.width*box.height<=32000000L,
                "请框住全部泳道。每道至少宽 8 px，高 12–8000 px，框内不超过 3200 万像素");
        source=data;region=new Rectangle(box);map=lanes;this.percent=percent;
        strokes=data.printed?BlotAnnotation.detect(data.plane.getProcessor(),data.dark):Collections.emptyList();
        pitch=region.width/(double)map.n;
        this.lanes=new Trace[map.n];for(int i=0;i<map.n;i++)this.lanes[i]=new Trace(i+1);
    }
    int pending(){int n=0;for(Trace t:lanes)if(t.state==State.PENDING)n++;return n;}
    int accepted(){int n=0;for(Trace t:lanes)if(t.state==State.CONFIRMED)n++;return n;}
    // Re-read every exported row against the frozen pixel plane and re-create
    // the exact intervals. Never round or recalculate from display strings.
    void verify(){
        check(pending()==0&&accepted()>0,"请核定或跳过所有待核道，并至少保留一道");
        for(Trace t:lanes){
            check((t.state==State.EXCLUDED)==map.omit(t.lane),"排除记录不一致");
            check((t.state==State.CONFIRMED)==!t.items.isEmpty(),"有尚未核定的峰");
            if(t.state!=State.CONFIRMED)continue;
            Trace fresh=new Trace(t.lane);
            if(t.offset!=0){
                check(t.offset>=fresh.minOffset&&t.offset<=fresh.maxOffset,"泳道偏移超限");
                fresh.read(t.offset);
            }
            String msg="第 "+t.lane+" 道原始像素或读数已变，请重新取样";
            check(t.span.equals(fresh.span)&&Arrays.equals(t.raw,fresh.raw)&&Arrays.equals(t.mean,fresh.mean)
                &&Arrays.equals(t.extreme,fresh.extreme)&&Arrays.equals(t.marks,fresh.marks),msg);
            int last=-1;
            for(Peak p:t.items){
                check(p.guide==null||p.guide.valid(t),"推算位置与导出不符");
                Peak q=new Peak(fresh,p.first,p.last,p.proposed,p.fromLane);
                check(p.first>last&&q.raw==p.raw&&q.net==p.net&&q.area==p.area&&q.base0==p.base0&&q.base1==p.base1
                    &&q.apex==p.apex&&q.marked==p.marked&&q.extreme==p.extreme,msg);
                if(p.proposed)check(fresh.hints.stream().anyMatch(h->h.first==p.first&&h.last==p.last),msg);
                last=p.last;
            }
        }
    }
    int next(int index){
        for(int j=1;j<=lanes.length;j++){
            int i=(index+j)%lanes.length;if(lanes[i].state==State.PENDING)return i;
        }
        return -1;
    }
}
