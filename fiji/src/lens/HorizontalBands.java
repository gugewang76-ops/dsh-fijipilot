package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Find horizontal band footprints in image coordinates. The reduced curves
 * are only for positioning. Measurements always use the untouched plane.
 */
final class HorizontalBands {
    private HorizontalBands(){}
    static final class Plan {
        final List<Rectangle> boxes=new ArrayList<>();
        final List<String> notes=new ArrayList<>();
        boolean dark,paired;
        Rectangle crop;
        int lanes(){return paired?boxes.size()/2:boxes.size();}
        int width(){return medianSize(true);}
        int height(){return medianSize(false);}
        boolean strongerThan(Plan current){
            if(current==null||boxes.size()!=current.boxes.size())return current==null||boxes.size()>current.boxes.size();
            if(dark!=current.dark||boxes.size()<3)return false;
            // Prefer the equal-count trace that restores a clipped end band
            // without expanding a normal footprint or changing polarity.
            return narrowest()>=current.narrowest()+.15&&width()<=current.width()*1.22;
        }
        double narrowest(){
            int middle=width(),n=middle;
            for(Rectangle r:boxes)n=Math.min(n,r.width);
            return n/(double)middle;
        }
        private int medianSize(boolean x){
            int[] a=new int[boxes.size()];
            for(int i=0;i<a.length;i++)a[i]=x?boxes.get(i).width:boxes.get(i).height;
            Arrays.sort(a);return a[(a.length-1)/2];
        }
        void note(String message){if(!notes.contains(message))notes.add(message);}
        void apply(Analysis a){
            Params p=a.p;
            p.lanes=lanes();p.rows=paired?2:1;p.dark=dark;
            p.boxW=width();p.boxH=height();p.validate();
            a.regions.clear();a.recognitionWarnings.clear();
            a.gaps.clear();a.gaps.addAll(BandGaps.find(this,crop==null?new Rectangle(0,0,a.gray.getWidth(),a.gray.getHeight()):crop,crop==null));
            a.recognitionWarnings.addAll(notes);
            for(int i=0;i<boxes.size();i++){
                Roi mark=new Roi(boxes.get(i));
                mark.setName(name(i,p.lanes));a.regions.add(mark);
            }
            a.needsReview=true;
            a.events.add("WB 横带定位 · "+p.rows+" 排 × "+p.lanes+" 道 · "+(dark?"暗带":"亮带")+" · 请按原图核定");
        }
    }
    static String name(int index,int count){return (index<count?"T":"R")+(index%count+1);}
    static int clamp(int x,int a,int b){return Math.min(b,Math.max(a,x));}
    static double[] filter(double[] in,int rad){
        if(rad<=0)return in;
        double[] prefix=new double[in.length+1],v=new double[in.length];
        for(int i=0;i<in.length;i++)prefix[i+1]=prefix[i]+in[i];
        for(int i=0;i<v.length;i++){
            int a=Math.max(0,i-rad),b=Math.min(in.length,i+rad+1);
            v[i]=(prefix[b]-prefix[a])/(b-a);
        }
        return v;
    }
    static double percentile(double[] v,int lo,int hi,double q){
        double[] t=Arrays.copyOfRange(v,lo,hi);Arrays.sort(t);
        return t[(int)Math.floor((t.length-1)*q)];
    }
    static int best(double[] a,int lo,int hi){
        int k=lo;
        for(int i=lo+1;i<hi;i++)if(a[i]>a[k])k=i;
        return k;
    }
    static int valley(double[] a,int lo,int hi) {
        int k=lo;
        for(int i=lo+1;i<=hi;i++)if(a[i]<a[k])k=i;
        int e=k;while(e<hi&&a[e+1]==a[k])e++;
        return (k+e+1)/2;
    }
    static int edge(double[] curve,int from,int step,double floor,int limit){
        int i=from;
        while(i!=limit && curve[i+step]>=floor)i+=step;
        return i;
    }
    /** One byte/short/float plane, optionally limited to a hand-drawn strip.
        No changes to the original ROI, the LUT, or its calibration. */
    static Plan find(ImagePlus plane,Rectangle selection,int polarity){
        ImageProcessor ip=plane.getProcessor();
        Rectangle all=new Rectangle(0,0,ip.getWidth(),ip.getHeight());
        Rectangle area=selection==null?all:all.intersection(selection);
        if(area.width<9||area.height<6)return null;
        Scan scan=new Scan(ip,area,polarity);
        Plan straight=scan.trace(0);
        if(selection!=null&&straight!=null){straight.crop=area;return straight;}
        // Densely occupied or exceptionally tall signals can leave too little
        // vertical margin for the full-membrane search. Keep the local trace.
        if(selection!=null||area.height<9||area.width<12)return straight;
        WholeBlot.Settings s=new WholeBlot.Settings();s.polarity=polarity;
        WholeBlot.Analysis membrane=WholeBlot.find(plane,s);
        if(Math.abs(membrane.slope)>.009){
            // Re-project along the membrane's fitted axis. The trace can use
            // more evidence than a few isolated initial candidate centres.
            Plan tilted=scan.trace(membrane.slope);
            if(Math.abs(membrane.slope)*area.width>area.height*.29&&Math.abs(membrane.slope)<.112){
                // The membrane fitter limits total rise near the edges. A
                // short scan of oversized strips can need a slightly larger rise.
                for(double extra:new double[]{.02,.04,.06}){
                    double slope=Math.copySign(Math.min(.126,Math.abs(membrane.slope)+extra),membrane.slope);
                    Plan more=scan.trace(slope);
                    if(more!=null&&more.strongerThan(tilted))tilted=more;
                    if(Math.abs(slope)>=.126)break;
                }
            }
            if(tilted!=null&&tilted.boxes.size()>1&&
                 tilted.strongerThan(straight)){
                straight=tilted;straight.note("沿斜排定位，请核对条带边缘");
            }
        }
        List<Plan> lines=new ArrayList<>();
        for(WholeBlot.Row r:membrane.rows){
            if(r.bands.size()<2||r.reserve||r.frameRisk)continue;
            Rectangle span=r.bounds();
            if(span.width<span.height*2||r.relative<.23)continue;
            int n=r.bands.size();Rectangle left=r.bands.get(0).rect,right=r.bands.get(n-1).rect;
            double mid=(left.getCenterX()+right.getCenterX())*.5;
            double tilt=(right.getCenterY()-left.getCenterY())/Math.max(1,right.getCenterX()-left.getCenterX());
            if(Math.abs(tilt)>.24)continue;
            double center=0;
            for(WholeBlot.Band b:r.bands)center+=b.rect.getCenterY()-tilt*(b.rect.getCenterX()-mid);
            center/=n;
            Plan line=scan.line(center-tilt*mid,tilt,Math.max(2,(int)Math.round(left.height*.66)),membrane.dark);
            if(line!=null&&line.boxes.size()>=2&&line.boxes.size()>=n*.58){
                if(membrane.confirmDirection)line.note("明暗方向不确定，请核对");
                lines.add(line);
            }
        }
        if(lines.size()==2&&aligned(lines.get(0),lines.get(1))){
            Plan a=lines.get(0),b=lines.get(1);
            a.paired=true;a.boxes.addAll(b.boxes);
            equalizePair(a,area);
            for(String note:b.notes)a.note(note);
            a.note("上排暂作目标，下排暂作内参，请核对配对顺序");
            return a;
        }
        if(straight!=null&&area.width>4L*area.height&&membrane.slope==0)return straight;
        if(straight==null&&!lines.isEmpty())straight=lines.get(0);
        if(straight!=null){
            if(lines.size()==1&&lines.get(0).boxes.size()>straight.boxes.size()&&
                    (Math.abs(membrane.slope)>.028||lines.get(0).boxes.size()<=Math.max(3,straight.boxes.size()*1.6)))straight=lines.get(0);
            if(membrane.rows.size()>1)straight.note("存在多排或邻近信号，当前仅显示一排。请框定目标排或打开整膜工具");
        }
        return straight;
    }
    // Expand paired boxes to a common size only if every original
    // footprint still fits without overlap. Never trim an automatic box
    // just to obtain a ratio.
    static void equalizePair(Plan plan,Rectangle area){
        int w=2,h=2;
        for(Rectangle b:plan.boxes){w=Math.max(w,b.width);h=Math.max(h,b.height);}
        if(w>plan.width()*1.36||h>plan.height()*1.65)return;
        List<Rectangle> next=new ArrayList<>();
        for(Rectangle b:plan.boxes){
            int x=clamp((int)Math.round(b.getCenterX()-w*.5),area.x,area.x+area.width-w);
            int y=clamp((int)Math.round(b.getCenterY()-h*.5),area.y,area.y+area.height-h);
            Rectangle r=new Rectangle(x,y,w,h);
            if(!r.contains(b)||!area.contains(r))return;
            for(Rectangle other:next)if(other.intersects(r))return;
            next.add(r);
        }
        plan.boxes.clear();plan.boxes.addAll(next);
    }
    static boolean aligned(Plan a,Plan b){
        if(a.dark!=b.dark||a.boxes.size()!=b.boxes.size())return false;
        int n=a.boxes.size();
        for(int i=0;i<n;i++){
            Rectangle r=a.boxes.get(i),s=b.boxes.get(i);
            if(Math.abs(r.getCenterX()-s.getCenterX())>.6*Math.max(r.width,s.width)||
                    s.getCenterY()-r.getCenterY()<Math.max(r.height,s.height)*1.36)return false;
        }
        return true;
    }
    static final class Peak {
        int x,left,right; double value;
        Peak(int x,double value,int l,int r){this.x=x;this.value=value;left=l;right=r;}
    }
    static final class Scan {
        final ImageProcessor ip;
        final int w,h,ox,oy,polarity;
        Scan(ImageProcessor ip,Rectangle r,int force){
            this.ip=ip;w=r.width;h=r.height;ox=r.x;oy=r.y;polarity=force;
        }
        double at(int x,int y){return ip.getf(x+ox,y+oy);}
        double mean(int x,int a,int b){
            a=Math.max(0,a);b=Math.min(h,b);
            if(a>=b)return Double.NaN;
            double v=0;for(int y=a;y<b;y++)v+=at(x,y);
            return v/(b-a);
        }
        /** Vertical relief of a horizontally supported row. Border text and
            one-pixel scanner frames are not valid row centers. */
        Plan trace(double slope){
            double[] ysum=new double[h];
            int trim=Math.min(w/10,Math.max(1,Math.min(h/14,w/60)));
            for(int y=0;y<h;y++){
                double s=0;
                for(int x=trim;x<w-trim;x++){
                    int shift=slope==0?0:(int)Math.round(slope*(x+.5-w*.5));
                    s+=at(x,clamp(y+shift,0,h-1));
                }
                if(!Double.isFinite(s))throw new IllegalArgumentException("请检查 WB 中的非有限像素");
                ysum[y]=s/(w-2*trim);
            }
            int margin=Math.max(1,Math.min(h/8,Math.max(2,w/120)));
            int blur=Math.max(0,Math.min(6,Math.min(h/46,w/460)));
            double[] mean=filter(ysum,blur);
            // Contrast at several heights, with background estimated separately
            // on the two sides. A smooth dark paper edge alone has no support.
            double max=0,second=0;int peak=0,rad=0,dir=0;
            int maxR=Math.max(3,Math.min(h/2,Math.min(w/3,Math.max(16,w/7))));
            for(int r=3;r<=maxR;r=r==maxR?maxR+1:Math.min(maxR,(int)(r*1.55)+1)){
                for(int i=margin;i<h-margin;i++){
                    int t=Math.min(r,Math.min(i-margin+1,h-margin-i));
                    if(t<2||t*2<r)continue;
                    double above=mean[i-t],below=mean[i+t],m=mean[i];
                    int side=above>m&&below>m?-1:above<m&&below<m?1:0;
                    if(side==0||polarity!=0&&polarity!=side)continue;
                    double c=Math.min(Math.abs(m-above),Math.abs(m-below));
                    c/=(1+.18*r/(double)Math.max(3,maxR));
                    if(c>max){
                        if(side!=dir)second=max;
                        max=c;peak=i;rad=t;dir=side;
                    }else if(dir!=side&&c>second)second=c;
                }
            }
            if(!(max>1e-16))return null;
            double[] contrast=new double[h];
            double base=.5*(mean[peak-rad]+mean[peak+rad]);
            for(int y=0;y<h;y++)contrast[y]=dir*(mean[y]-base);
            double cutoff=contrast[peak]*.48;
            int low=edge(contrast,peak,-1,cutoff,Math.max(0,peak-rad));
            int high=edge(contrast,peak,1,cutoff,Math.min(h-1,peak+rad));
            int wide=high-low+1;
            if(wide<2||wide>w/2||wide>h*.82)return null;
            Plan p=line((low+high+1-slope*w)*.5,slope,wide,dir<0);
            if(p!=null&&second>max*.78)p.note("亮暗对比接近，请核对条带方向");
            return p;
        }
        /** A repeating light/dark screen across most candidate columns
         * has no unique band row. Check off-row contrast against its own
         * column average, not against an arbitrary intensity level. */
        boolean repeating(Plan p){
            int repetitive=0,seen=0;
            for(int i=0;i<p.boxes.size();i+=Math.max(1,p.boxes.size()/9)){
                Rectangle b=p.boxes.get(i);int low=b.x-ox+b.width/4,high=b.x-ox+b.width*3/4;
                double[] line=new double[h];
                int step=Math.max(1,(high-low)/10),samples=0;
                for(int x=low;x<high;x+=step){
                    samples++;
                    for(int y=0;y<h;y++)line[y]+=at(x,y);
                }
                if(samples==0)continue;
                double[] v=filter(line,Math.max(1,b.height/6));
                int a=Math.max(1,h/28),z=h-a;
                double median=percentile(v,a,z,.5);
                double amp=Math.abs(v[clamp((int)b.getCenterY()-oy,0,h-1)]-median);
                int flips=0,last=0;
                for(int y=a;y<z;y++){
                    int code=v[y]<median-.7*amp?-1:v[y]>median+.7*amp?1:0;
                    if(code!=0&&last!=code){last=code;flips++;}
                }
                seen++;if(flips>=8)repetitive++;
            }
            return seen>=2&&repetitive*4>=seen*3;
        }
        // A faint or noisy band can leave only one shoulder in the row
        // projection. Re-evaluate its own vertical centre for every column.
        // Never widen a box based on spacing alone.
        void recoverEdges(Plan p){
            int typical=p.width();
            for(int i=0;i<p.boxes.size();i++){
                Rectangle b=p.boxes.get(i);
                if(b.width>=typical*.76||b.height<3)continue;
                int start=Math.max(0,b.x-ox-(int)Math.ceil(typical*.8));
                int end=Math.min(w,b.x+b.width-ox+(int)Math.ceil(typical*.8));
                if(i>0){Rectangle prev=p.boxes.get(i-1);start=Math.max(start,prev.x+prev.width-ox);}
                if(i+1<p.boxes.size())end=Math.min(end,p.boxes.get(i+1).x-ox);
                if(end-start<=b.width)continue;
                int cy=(int)b.getCenterY()-oy,r=Math.max(1,(int)Math.round(b.height*.28));
                int margin=Math.max(r+1,(int)Math.round(.66*b.height));
                if(cy-margin<=0||cy+margin+1>=h)continue;
                double[] profile=new double[end-start];
                for(int x=start;x<end;x++){
                    double base=(mean(x,cy-b.height,cy-margin)+mean(x,cy+margin+1,cy+b.height+1))*.5;
                    profile[x-start]=(p.dark?-1:1)*(mean(x,cy-r,cy+r+1)-base);
                }
                profile=filter(profile,Math.max(1,typical/15));
                int left=b.x-ox-start,right=left+b.width-1,k=best(profile,left,right+1);
                if(profile[k]<=0||!Double.isFinite(profile[k]))continue;
                double cutoff=.29*profile[k];
                int lo=edge(profile,k,-1,cutoff,0),hi=edge(profile,k,1,cutoff,profile.length-1);
                lo=Math.min(left,lo);hi=Math.max(right,hi);
                if(hi-lo+1<b.width*1.10||hi-lo+1>1.17*typical)continue;
                b.x=ox+start+lo;b.width=hi-lo+1;
                p.note("局部信号偏弱或不匀，请检查条带边缘");
            }
        }
        // A small lobe near a broad peak often comes from curvature. Do not
        // count the lobe as another lane if there is no separating valley,
        // the union fits one band, and the neighbours support a regular row.
        void joinShoulders(Plan p,double[] trace){
            List<Rectangle> boxes=p.boxes;
            if(boxes.size()<5)return;
            int width=p.width();
            double[] steps=new double[boxes.size()-1];
            for(int i=0;i<steps.length;i++)steps[i]=boxes.get(i+1).getCenterX()-boxes.get(i).getCenterX();
            Arrays.sort(steps);double pitch=steps[steps.length/2];
            if(pitch<width*.86||pitch>width*2.25)return;
            for(int i=1;i<boxes.size();i++){
                Rectangle a=boxes.get(i-1),b=boxes.get(i);
                if(Math.min(a.width,b.width)>width*.54||Math.max(a.width,b.width)<.62*width||
                   b.getCenterX()-a.getCenterX()>=.59*pitch||b.x-a.x-a.width>Math.max(1,width*.047)||
                   Math.abs(a.getCenterY()-b.getCenterY())>Math.max(a.height,b.height)*.46)continue;
                Rectangle joined=a.union(b);
                if(joined.width<width*.78||joined.width>width*1.39||joined.width>pitch*1.04)continue;
                if(i>=2&&Math.abs(joined.getCenterX()-boxes.get(i-2).getCenterX()-pitch)>.23*pitch)continue;
                if(i+1<boxes.size()&&Math.abs(boxes.get(i+1).getCenterX()-joined.getCenterX()-pitch)>.23*pitch)continue;
                int l=best(trace,a.x-ox,a.x-ox+a.width),r=best(trace,b.x-ox,b.x-ox+b.width);
                if(trace[valley(trace,l,r)]<.14*Math.min(trace[l],trace[r]))continue;
                boxes.set(i-1,joined);boxes.remove(i);i--;
                p.note("相邻小峰已并入同一框，请检查边界");
            }
        }
        Plan line(double center,double slope,int thickness,boolean dark){
            double[] trace=new double[w],back=new double[w],roughness=new double[w];
            int core=Math.max(1,(int)Math.round(thickness*.44));
            int start=Math.max(core+1,(int)Math.round(thickness*.98));
            int end=Math.max(start+1,(int)Math.round(thickness*1.49));
            int border=Math.min(h/10,Math.max(1,h/50));
            for(int x=0;x<w;x++){
                int cy=(int)Math.floor(center+slope*x);
                double top=mean(x,Math.max(border,cy-end),cy-start);
                double bottom=mean(x,cy+start+1,Math.min(h-border,cy+end+1));
                if(!Double.isFinite(top))top=mean(x,border,Math.max(border+1,cy-core*2));
                if(!Double.isFinite(bottom))bottom=mean(x,Math.min(h-border-1,cy+core*2),h-border);
                back[x]=.5*(top+bottom);
                double signal=mean(x,cy-core,cy+core+1);
                trace[x]=Double.isFinite(signal)?(dark?-1:1)*(signal-back[x]):0;
                if(x>0)roughness[x]=Math.abs(trace[x]-trace[x-1]);
            }
            double noise=percentile(roughness,0,w,.55);
            int sm=Math.max(1,Math.min(w/55,(int)Math.round(thickness*.12)));
            trace=filter(trace,sm);
            int hi=best(trace,0,w);
            double biggest=trace[hi];
            if(!(biggest>Math.max(1e-16,noise*1.8)))return null;
            double floor=Math.max(biggest*.042,noise*1.85/Math.sqrt(sm));
            List<Peak> peaks=new ArrayList<>();
            int looseWidth=Math.max(5,thickness*12);
            for(int x=1;x<w-1;){
                if(trace[x]<floor||trace[x]<=trace[x-1]){x++;continue;}
                int stop=x;
                while(stop+1<w&&trace[stop+1]==trace[x])stop++;
                if(stop+1<w&&trace[stop+1]>trace[x]){x=stop+1;continue;}
                double v=trace[x];int mid=(x+stop)/2;
                x=stop+1;
                // Only accept a mode if the trace drops on both sides before
                // reaching a stronger neighbor. Flat tops count once.
                int l=mid,r=mid;double minL=v,minR=v;
                for(;l>0&&l>mid-looseWidth&&trace[l]<=v;l--)minL=Math.min(minL,trace[l]);
                for(;r<w-1&&r<mid+looseWidth&&trace[r]<=v;r++)minR=Math.min(minR,trace[r]);
                if(l<=1)minL=Math.min(0,minL);
                if(r>=w-2)minR=Math.min(0,minR);
                double relief=v-Math.max(minL,minR);
                if(relief<Math.max(v*.29,floor*.63))continue;
                // Horizontal support is measured separately from inter-peak
                // prominence, so weak neighbors of strong bands stay eligible.
                double level=v-.66*relief;
                int u=edge(trace,mid,-1,level,0),z=edge(trace,mid,1,level,w-1);
                if(z-u+1<Math.max(4,thickness*.88)||z-u+1>w*.78)continue;
                if(!peaks.isEmpty()){
                    Peak prev=peaks.get(peaks.size()-1);
                    if(mid-prev.x<Math.max(3,thickness*.97)){
                        if(prev.value>=v)continue;
                        peaks.remove(peaks.size()-1);
                    }
                }
                peaks.add(new Peak(mid,v,u,z));
            }
            if(peaks.isEmpty()||peaks.size()>128)return null;
            int n=peaks.size();int[] cuts=new int[n+1];cuts[n]=w;
            for(int i=1;i<n;i++)cuts[i]=valley(trace,peaks.get(i-1).x,peaks.get(i).x);
            Plan out=new Plan();out.dark=dark;

            for(int i=0;i<n;i++){
                Peak peak=peaks.get(i);
                double cut=Math.max(floor*.4,peak.value*.194);
                int l=edge(trace,peak.x,-1,cut,cuts[i]);
                int r=edge(trace,peak.x,1,cut,cuts[i+1]-1);
                int bw=r-l+1;
                if(bw<Math.max(4,thickness*1.12)||bw>Math.min(w*.83,thickness*21))continue;
                if(i==0&&l==0&&peak.x<3&&bw<thickness*1.5)continue;
                int begin=l+bw/9,finish=r-bw/9+1;
                int py=(int)Math.floor(center+slope*(l+r)*.5);
                int rowLo=Math.max(0,py-(int)Math.ceil(thickness*1.6));
                int rowHi=Math.min(h,py+(int)Math.ceil(thickness*1.6)+1);
                if(rowHi-rowLo<3)continue;
                double[] vertical=new double[rowHi-rowLo];
                for(int y=rowLo;y<rowHi;y++){
                    double val=0;
                    for(int u=begin;u<finish;u++)val+=dark?back[u]-at(u,y):at(u,y)-back[u];
                    vertical[y-rowLo]=val/(finish-begin);
                }
                vertical=filter(vertical,thickness/15);
                int lo=clamp(py-thickness*3/4-rowLo,0,vertical.length-1);
                int to=clamp(py+thickness*3/4-rowLo+1,lo+1,vertical.length);
                int k=best(vertical,lo,to);
                if(vertical[k]<floor*.58)continue;
                double stop=vertical[k]*.18;
                int top=rowLo+edge(vertical,k,-1,stop,0),bottom=rowLo+edge(vertical,k,1,stop,vertical.length-1);
                if(bottom-top+1<2||bottom-top+1>bw*1.05)continue;
                if(bottom-top+1>=h*.82)out.note("上下余量少，请核对背景");
                if(peak.value<biggest*.27)out.note("含弱带，核对浅色和相邻区域");
                if(cuts[i]>0&&trace[cuts[i]]>.43*peak.value||cuts[i+1]<w&&trace[cuts[i+1]]>.43*peak.value)
                    out.note("相邻条带分界较浅，请检查左右边界");
                Rectangle box=new Rectangle(ox+l,oy+top,bw,bottom-top+1);
                out.boxes.add(box);
            }
            if(out.boxes.isEmpty())return null;
            // A single band can have two lobes but no gap down to the local
            // floor. Combine only supported fragments about one band wide.
            if(out.boxes.size()>=4){
                double[] widths=out.boxes.stream().mapToDouble(b->b.width).toArray();
                double upper=percentile(widths,0,widths.length,.88);
                int spaced=0;
                for(int i=1;i<out.boxes.size();i++){
                    Rectangle a=out.boxes.get(i-1),b=out.boxes.get(i);
                    if(b.x-a.x-a.width>upper*.05)spaced++;
                }
                double typical=spaced*4>=out.boxes.size()-1?upper:percentile(widths,0,widths.length,.48);
                int joined=0;
                for(int i=1;i<out.boxes.size();i++){
                    Rectangle a=out.boxes.get(i-1),b=out.boxes.get(i);
                    int space=b.x-a.x-a.width;
                    if(space>typical*.13||Math.max(a.width,b.width)>typical*.84||
                       Math.abs(a.getCenterY()-b.getCenterY())>Math.max(a.height,b.height)*.41)continue;
                    Rectangle both=a.union(b);
                    if(both.width>typical*1.26||both.width<typical*.64)continue;
                    int u=best(trace,a.x-ox,a.x-ox+a.width);
                    int v=best(trace,b.x-ox,b.x-ox+b.width);
                    if(space>typical*.035||trace[valley(trace,u,v)]<.13*Math.min(trace[u],trace[v])){
                        if(i<2||i+1>=out.boxes.size())continue;
                        Rectangle prev=out.boxes.get(i-2),next=out.boxes.get(i+1);
                        double pitch=(next.getCenterX()-prev.getCenterX())*.5;
                        if(Math.abs(both.getCenterX()-prev.getCenterX()-pitch)>.12*pitch||
                            pitch<.9*typical||pitch>1.52*typical)continue;
                    }
                    out.boxes.set(i-1,both);out.boxes.remove(i);i--;joined++;
                }
                if(joined>0)out.note("带内有双峰，请检查分界");
            }
            int middleHeight=out.height();
            if(out.width()<(middleHeight*3>=h?1.17:1.55)*middleHeight)return null;
            if(out.boxes.size()>=2&&h>out.height()*7&&repeating(out))return null;
            if(out.boxes.size()>=3){
                // Test a doublet only inside an anomalously wide footprint.
                // A shallow notch in a normal-width band never creates a lane.
                int typical=out.width(),split=0;
                for(int i=0;i<out.boxes.size()&&out.boxes.size()<128;i++){
                    Rectangle box=out.boxes.get(i);
                    if(box.width<typical*1.68||box.width>typical*2.4)continue;
                    int x1=box.x-ox,x2=x1+box.width;
                    int left=best(trace,x1+box.width/10,x1+box.width*4/10);
                    int right=best(trace,x2-box.width*4/10,x2-box.width/10);
                    int seam=valley(trace,x1+box.width*4/10,x2-box.width*4/10);
                    double shoulder=Math.min(trace[left],trace[right]);
                    if(shoulder<Math.max(floor*2.5,biggest*.13)||trace[seam]>shoulder*.89){
                        out.note("有较宽的框，请检查是否包含相邻条带");continue;
                    }
                    Rectangle a=new Rectangle(box.x,box.y,seam-x1,box.height);
                    Rectangle b=new Rectangle(ox+seam,box.y,x2-seam,box.height);
                    out.boxes.set(i,a);out.boxes.add(++i,b);split++;
                }
                if(split>0)out.note("宽框内有相邻峰，已分开，请核对分界");
            }
            if(out.boxes.size()==1){
                Rectangle b=out.boxes.get(0);
                if(b.width<b.height*1.95||b.width>=w*.78||b.width<Math.min(18,w/6))return null;
                out.note("仅见一个横带候选，请核对范围");
            }
            if(out.boxes.size()>=3){
                recoverEdges(out);
                joinShoulders(out,trace);
                double[] intervals=new double[out.boxes.size()-1];
                for(int i=0;i<intervals.length;i++)intervals[i]=out.boxes.get(i+1).getCenterX()-out.boxes.get(i).getCenterX();
                Arrays.sort(intervals);
                double pitch=intervals[(intervals.length-1)/2];
                if(intervals[intervals.length-1]>pitch*1.45||intervals[0]<pitch*.57)
                    out.note("泳道间距不均，核对空道或漏带");
            }
            return out;
        }
    }
}
