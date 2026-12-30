package lens;

import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;

/** Whole-membrane row proposals and signed, raw-intensity band measurements.
 * No marker identification, inference of protein identity, or ratio pairing. */
final class WholeBlot {
    private WholeBlot() {}
    static void check(boolean valid,String message) {
        if(!valid)throw new IllegalArgumentException(message);
    }
    static final class Settings {
        int channel=1,polarity=0,minimum=15,gap=4,width=0,height=0;
        void validate() {
            check(channel>=1&&channel<=1024&&polarity>=-1&&polarity<=1,"通道或明暗方向无效");
            check(minimum>=1&&minimum<=95&&gap>=0&&gap<=50000,"行强度范围为 1–95%，背景间距不能为负");
            check(width>=0&&height>=0&&width<=50000&&height<=50000&&width!=1&&height!=1,
                "统一宽高请填写至少 2 像素，0 代表逐行估计");
        }
        Settings copy(){
            Settings s=new Settings();s.channel=channel;s.polarity=polarity;s.minimum=minimum;
            s.gap=gap;s.width=width;s.height=height;return s;
        }
    }
    static final class Band {
        Rectangle rect,background,lowerBackground;
        int reviewedSide; // -1 upper, +1 lower, 0 ordinary background
        boolean hitsBackground(Rectangle other){
            return background!=null&&background.intersects(other)||lowerBackground!=null&&lowerBackground.intersects(other);
        }
        void setBackground(Rectangle top,Rectangle bottom){
            check(bottom==null||top!=null,"两侧复核背景不完整");
            background=top==null?null:new Rectangle(top);
            lowerBackground=bottom==null?null:new Rectangle(bottom);reviewedSide=0;
        }
        boolean edited,personal,override;
        int clue=-1;
        // A row-wide application is intentionally not a human label.
        enum Choice { NONE, ACCEPT, KEEP, REDRAW }
        Choice choice=Choice.NONE;
        int gridLane;double gridScore=Double.NaN;
        boolean weakProposal;
        Rectangle detected;
        Band(Rectangle area,boolean manual){
            rect=new Rectangle(area);edited=manual;
            if(!manual)detected=new Rectangle(area);
        }
        Band adjust(Rectangle area){
            Band b=new Band(area,true);b.clue=clue;b.gridLane=gridLane;b.gridScore=gridScore;b.weakProposal=weakProposal;b.override=personal||override||choice!=Choice.NONE;
            if(b.override)b.choice=detected!=null&&detected.equals(area)?Choice.KEEP:Choice.REDRAW;
            b.detected=detected==null?null:new Rectangle(detected);return b;
        }
        Band copy(){Band b=new Band(rect,edited);b.clue=clue;
            b.detected=detected==null?null:new Rectangle(detected);b.personal=personal;b.override=override;b.choice=choice;b.gridLane=gridLane;b.gridScore=gridScore;b.weakProposal=weakProposal;
            b.setBackground(background,lowerBackground);b.reviewedSide=reviewedSide;return b;}
        String method(){
            return background==null?"strips":lowerBackground!=null?"reviewed_pair":reviewedSide<0?"reviewed_upper":reviewedSide>0?"reviewed_lower":"manual";
        }
    }
    static final class Row {
        final List<Band> bands=new ArrayList<>();
        final List<String> alerts=new ArrayList<>();
        double relative;
        boolean include,manual,reserve,frameRisk;
        int gridCount;
        Rectangle gridArea;
        final BitSet excluded=new BitSet();
        BlotLanes laneMap;
        BlotTarget target;
        boolean doublet(){return target!=null&&target.pair();}
        String sample(int lane){return laneMap==null||lane<=0?"":laneMap.code(lane);}
        int gridLaneOf(Rectangle rect){
            if(gridArea==null||!gridArea.contains(rect.getCenterX(),rect.getCenterY()))return 0;
            return 1+(int)((rect.getCenterX()-gridArea.x)*gridCount/gridArea.width);
        }
        Row copy(){
            Row row=new Row();row.laneMap=laneMap;row.target=target;row.include=include;row.manual=manual;row.reserve=reserve;row.frameRisk=frameRisk;row.excluded.or(excluded);row.gridCount=gridCount;row.gridArea=gridArea==null?null:new Rectangle(gridArea);row.relative=relative;row.alerts.addAll(alerts);
            for(Band b:bands)row.bands.add(b.copy());
            return row;
        }
        Rectangle bounds(){
            Rectangle r=new Rectangle(bands.get(0).rect);
            for(Band b:bands)r.add(b.rect);
            return r;
        }
        void sort(){bands.sort(Comparator.comparingDouble(b->b.rect.getCenterX()));}
    }
    static final class Analysis {
        final ImagePlus plane;
        final Settings settings;
        final boolean dark;
        boolean confirmDirection,printed;
        double slope;
        Rectangle panel;
        final List<Row> rows=new ArrayList<>();
        final List<BlotLead> leads=new ArrayList<>();
        final List<BlotWatch.Spot> spots=new ArrayList<>();
        final List<String> alerts=new ArrayList<>();
        final BlotColor marks;
        Analysis(ImagePlus plane,Settings s,boolean dark){
            this.plane=plane;this.settings=s.copy();this.dark=dark;
            marks=BlotColor.read(plane);if(marks!=null)alerts.add(marks.warning());
        }
        Analysis(Analysis a){
            plane=a.plane;settings=a.settings.copy();dark=a.dark;marks=a.marks;
            printed=a.printed;confirmDirection=a.confirmDirection;slope=a.slope;
            panel=a.panel==null?null:new Rectangle(a.panel);
            rows.addAll(a.snapshot());
        }
        int initialRow(){
            for(int i=0;i<rows.size();i++)if(!rows.get(i).reserve)return i;
            return -1;
        }
        int firstRow(){
            for(int i=0;i<rows.size();i++)if(!rows.get(i).reserve)return i;
            int best=0;
            for(int i=1;i<rows.size();i++)if(rows.get(i).relative>rows.get(best).relative)best=i;
            return best;
        }
        void validate(Rectangle box){
            check(box!=null&&box.width>=2&&box.height>=2&&
                new Rectangle(plane.getWidth(),plane.getHeight()).contains(box),"请在工作图内画一个完整矩形，宽高至少 2 像素");
        }
        List<Row> snapshot(){
            ArrayList<Row> copy=new ArrayList<>();for(Row r:rows)copy.add(r.copy());return copy;
        }
        Row manual(Rectangle area,int lanes){
            validate(area);check(lanes>0&&lanes<=128&&area.width>=lanes*2,"泳道数应为 1–128，每道至少 2 像素");
            Row row=new Row();row.manual=true;
            int bw=settings.width==0?area.width/lanes:settings.width;
            int bh=settings.height==0?area.height:settings.height;
            check(bw<=area.width/lanes&&bh<=area.height,"模板中的固定宽高无法放入手绘范围，请调小或设置为 0");
            for(int k=0;k<lanes;k++){
                int x=area.x+(int)Math.round((k+.5)*area.width/lanes-bw*.5);
                row.bands.add(new Band(new Rectangle(x,area.y+(area.height-bh)/2,bw,bh),true));
            }
            return row;
        }
    }
    static final class Grid {
        final int w,h,step;
        final float[] values;
        final boolean dark,ambiguous,frame,reversed,printed;
        final BlotMargin margin;
        final Rectangle panel;
        final int tilt;
        final double peak;
        Grid(ImagePlus plane,Settings s) {
            ImageProcessor ip=plane.getProcessor();
            int width=ip.getWidth(),height=ip.getHeight();
            step=(Math.max(width,height)+1499)/1500;
            w=(width+step-1)/step;h=(height+step-1)/step;
            check(w>=12&&h>=8,"图像过小，无法识别整膜");
            values=new float[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int y1=Math.min(height,(y+1)*step),x1=Math.min(width,(x+1)*step);
                double sum=0;
                for(int j=y*step;j<y1;j++)for(int i=x*step;i<x1;i++)sum+=ip.getf(i,j);
                check(Double.isFinite(sum),"整膜含非有限像素，请检查原图");
                values[y*w+x]=(float)(sum/((y1-y*step)*(x1-x*step)));
            }
            panel=BlotCaption.detect(values,w,h,step,ip.getBitDepth());
            int first=panel==null?0:panel.y/step,length=panel==null?h:panel.height/step;
            float[] column=new float[length];
            for(int x=0;x<w;x++){
                for(int y=0;y<length;y++)column[y]=values[(y+first)*w+x];
                Arrays.sort(column);
                for(int y=0;y<h;y++)values[y*w+x]=panel==null||panel.contains(x*step,y*step)?values[y*w+x]-column[length/2]:0;
            }
            float[] sorted=values.clone();Arrays.sort(sorted);
            int k=values.length/1000;
            double low=-sorted[k],high=sorted[sorted.length-1-k];
            BlotDirection choice=s.polarity==0?BlotDirection.detect(values,w,h,low,high):null;
            dark=choice==null?s.polarity<0:choice.dark;
            ambiguous=choice!=null&&choice.uncertain;
            reversed=choice!=null&&choice.reversed;
            double top=dark?low:high;
            for(int j=0;j<values.length;j++)values[j]=(float)Math.min(top*1.4,Math.max(0,dark?-values[j]:values[j]));
            List<Rectangle> strokes=BlotAnnotation.detect(ip,dark);
            printed=!strokes.isEmpty();
            if(printed)BlotAnnotation.omit(strokes,values,w,h,step);
            margin=BlotMargin.mask(values,w,h,top);
            frame=BlotTilt.clearFrame(values,w,h,top)||margin!=null;
            if(frame||printed){
                float[] masked=values.clone();Arrays.sort(masked);
                top=masked[masked.length-1-k];
            }
            peak=top;
            tilt=BlotTilt.fit(values,w,h);
            BlotTilt.align(values,w,h,tilt);
        }
    }
    static Analysis find(ImagePlus plane,Settings s){
        s.validate();
        check(plane!=null&&plane.getProcessor()!=null&&plane.getStackSize()==1&&plane.getBitDepth()!=24,"请选择单一灰度平面");
        Grid g=new Grid(plane,s);
        Analysis a=new Analysis(plane,s,g.dark);
        BlotLevels levels=BlotLevels.inspect(plane);
        if(levels.step>0)a.alerts.add(levels.alert());
        a.confirmDirection=g.ambiguous;a.slope=g.tilt/(double)g.w;
        a.printed=g.printed;a.panel=g.panel;
        if(g.panel!=null)a.alerts.add(BlotCaption.WARNING);
        if(g.printed)a.alerts.add(BlotAnnotation.WARNING);
        if(g.ambiguous)a.alerts.add(g.reversed?"极端像素与局部条带方向相反，按局部对比预览，请确认明暗":"明暗方向不确定，请核对原始像素");
        if(g.tilt!=0)a.alerts.add("斜排定位 · 全宽高度差约 "+(g.tilt*g.step)+" px，条带框及测量保留原坐标");
        if(g.margin!=null)a.alerts.add(g.margin.note(g.step));
        else if(g.frame)a.alerts.add("检测到近乎连续的图框，定位时已忽略外框线");
        if(g.peak>0){
            double[] vertical=new double[g.h];
            for(int j=0;j<g.values.length;j++)vertical[j/g.w]+=g.values[j]/g.w;
            double[] trend=smooth(vertical,Math.max(1,g.h/700));
            int radius=Math.max(8,g.h/18);
            for(int y=0;y<g.h;y++){
                double l=trend[y],r=l;
                for(int j=Math.max(0,y-radius);j<y;j++)l=Math.min(l,trend[j]);
                for(int j=y+1;j<Math.min(g.h,y+radius+1);j++)r=Math.min(r,trend[j]);
                vertical[y]=trend[y]-Math.max(l,r);
            }
            double strongest=Arrays.stream(vertical).max().orElse(0);
            List<Peak> candidates=peaks(vertical,Math.max(strongest*s.minimum/100.0,g.peak*.025),.38);
            candidates.sort(Comparator.comparingDouble((Peak p)->-p.value));
            for(Peak band:candidates){
                if(band.span()<2||band.span()>g.h*.18)continue;
                Row row=locate(g,band,s,plane.getWidth(),plane.getHeight(),band.value>=.40*strongest);
                if(row==null)continue;
                BlotPlateau.review(g,s,row,plane.getWidth());
                row.relative=band.value/strongest;
                if(row.relative<.3)row.alerts.add("弱候选行");
                a.rows.add(row);
                if(a.rows.size()==32){a.alerts.add("仅列出信号较强的 32 行");break;}
            }
            supplement(g,vertical,strongest,s,a);
            int streaks=0,marginRows=0;
            for(Iterator<Row> it=a.rows.iterator();it.hasNext();){
                Row row=it.next();
                if(g.margin!=null&&g.margin.followsEdge(g,row)){marginRows++;it.remove();continue;}
                if(uniformStripe(g,row)){
                    if(streaks++<4)a.alerts.add("Y≈"+(int)row.bounds().getCenterY()+" 近连续横纹，未分道。饱和条带请手动画排核对");
                    it.remove();
                }
            }
            if(marginRows>0)a.alerts.add("有 "+marginRows+" 处窄峰沿外框起伏，请检查原图边缘，必要时手绘");
            a.rows.sort(Comparator.comparingDouble(r->r.bounds().getCenterY()));
            for(int k=1;k<a.rows.size();k++){
                Row top=a.rows.get(k-1),bottom=a.rows.get(k);
                int near=0;
                for(Band src:top.bands)for(Band dst:bottom.bands){
                    Rectangle r=src.rect,t=dst.rect;
                    if(Math.abs(r.getCenterX()-t.getCenterX())<Math.min(r.width,t.width)*.55
                            &&Math.abs(r.getCenterY()-t.getCenterY())<=Math.max(r.height,t.height)*2.6){near++;break;}
                }
                if(near>=Math.max(2,.4*Math.min(top.bands.size(),bottom.bands.size()))){
                    String warning="同道附近有另一排峰，请分排确认并核对背景";
                    if(!top.alerts.contains(warning))top.alerts.add(warning);
                    if(!bottom.alerts.contains(warning))bottom.alerts.add(warning);
                }
            }
        }
        triage(g,a);
        BlotLead.inspect(g,a);
        if(a.rows.isEmpty())a.alerts.add("未找到可靠行，可降低行强度或手绘一排并指定泳道数");
        return a;
    }
    // A narrow scratch interrupting a nearly uniform horizontal streak should
    // not turn it into a row of bands. Examine broad support in the gaps on
    // the unsmoothed localization grid, not the raw measurement plane.
    private static boolean uniformStripe(Grid g,Row row){
        int checks=0;
        double variation=0;
        for(int j=1;j<row.bands.size();j++){
            Rectangle a=row.bands.get(j-1).rect,b=row.bands.get(j).rect;
            int lo=(int)(a.getCenterX()/g.step),hi=(int)(b.getCenterX()/g.step);
            int ay=(int)(a.getCenterY()/g.step)-BlotTilt.shift(lo,g.w,g.tilt);
            int by=(int)(b.getCenterY()/g.step)-BlotTilt.shift(hi,g.w,g.tilt);
            int step=hi-lo,half=Math.max(1,a.height/(g.step*2));
            if(step<8)continue;
            double[] stripe=new double[step+1];double sum=0;
            for(int x=lo;x<=hi;x++){
                int y=ay+(int)Math.round((by-ay)*(x-lo)/(double)step);
                sum+=stripe[x-lo]=average(g,x,y-half,y+half+1);
            }
            double mean=sum/stripe.length;
            if(mean<=0)continue;
            checks++;
            Arrays.sort(stripe);
            double p=stripe[stripe.length/2];
            int below=0;
            for(double v:stripe)if(v<p*.83)below++;
            if(below>=Math.max(2,step*.05))return false;
            double spread=(stripe[stripe.length*9/10]-stripe[stripe.length/10])/mean;
            variation+=spread;
        }
        return checks>=2&&checks==row.bands.size()-1&&variation<.13*checks;
    }
    // Prioritize rows with two-sided vertical relief and several supported
    // lanes. Keep weak rows visible in the table and as background exclusions.
    // These values are used for triage only, not to calculate intensity.
    private static void triage(Grid g,Analysis a){
        for(Row row:a.rows){
            double[] support=new double[row.bands.size()];
            int accepted=0;
            for(int i=0;i<support.length;i++){
                Rectangle r=row.bands.get(i).rect;
                int cx=(int)(r.getCenterX()/g.step);
                int y=(int)(r.getCenterY()/g.step)-BlotTilt.shift(cx,g.w,g.tilt);
                int h=Math.max(2,r.height/g.step),w=Math.max(2,r.width/g.step);
                int left=Math.max(0,cx-w/3),right=Math.min(g.w,cx+w/3+1);
                int inner=Math.max(1,h/3),offset=Math.max(inner+1,h*3/4);
                if(left>=right||y-offset<1||y+offset>=g.h-1)continue;
                double centre=0,above=0,below=0;
                for(int x=left;x<right;x++){
                    centre+=average(g,x,y-inner,y+inner+1);
                    above+=average(g,x,y-offset-h/2,y-offset);
                    below+=average(g,x,y+offset,y+offset+h/2);
                }
                support[i]=(centre-Math.max(above,below))/((right-left)*g.peak);
                if(support[i]>=.10)accepted++;
            }
            Arrays.sort(support);
            row.reserve=row.relative<.30||support.length<3||support[support.length/2]<.16||
                accepted<support.length*.5;
            String caution=row.reserve?null:BlotSeam.review(a.plane.getProcessor(),a.dark,row);
            if(caution!=null){row.reserve=true;row.alerts.add(caution);}
            if(row.reserve)row.alerts.add("备查行，核对背景、弱带和 Marker");
        }
    }
    /** Secondary, unselected proposals only if the expected lane spacing is present.
     * Respect a deliberately stricter user threshold. */
    private static void supplement(Grid g,double[] v,double strongest,Settings s,Analysis a){
        if(s.minimum>15||a.rows.isEmpty()||a.rows.size()>=32||strongest<=0)return;
        List<Row> anchors=new ArrayList<>(a.rows);
        for(Peak p:peaks(v,Math.max(strongest*.04,g.peak*.008),.43)){
            if(p.span()<2||p.span()>g.h*.16||p.value>=Math.max(strongest*s.minimum/100.,g.peak*.025))continue;
            Row weak=locate(g,p,s,a.plane.getWidth(),a.plane.getHeight(),false);
            if(weak==null||weak.bands.size()<3)continue;
            boolean overlap=false;
            for(Row old:a.rows)for(Band b:weak.bands)for(Band other:old.bands)
                if(b.rect.intersects(other.rect))overlap=true;
            if(overlap)continue;
            boolean aligned=false;
            for(Row r:anchors){
                if(r.bands.size()<4)continue;
                BitSet found=new BitSet();
                for(Band b:weak.bands){
                    int j=0;
                    for(Band t:r.bands){
                        if(Math.abs(t.rect.getCenterX()-b.rect.getCenterX())<.38*t.rect.width
                            &&b.rect.width>=.38*t.rect.width&&b.rect.width<=1.85*t.rect.width)found.set(j);
                        j++;
                    }
                }
                if(found.cardinality()>=3&&found.cardinality()>=.65*weak.bands.size()
                        &&found.cardinality()>=.48*r.bands.size()){aligned=true;break;}
            }
            if(!aligned)continue;
            weak.relative=p.value/strongest;
            weak.alerts.add("相邻行泳道对齐的弱行 · 低于主阈值，逐道核实");
            a.rows.add(weak);if(a.rows.size()==32)break;
        }
    }
    private static double[] smooth(double[] v,int r){
        double[] s=new double[v.length+1],out=new double[v.length];
        for(int j=0;j<v.length;j++)s[j+1]=s[j]+v[j];
        for(int j=0;j<v.length;j++){
            int l=Math.max(0,j-r),h=Math.min(v.length,j+r+1);
            out[j]=(s[h]-s[l])/(h-l);
        }
        return out;
    }
    private static final class Peak {
        final int center;
        final double value;
        int left,right;
        Peak(int j,double val){center=left=right=j;value=val;}
        int span(){return right-left+1;}
        double mid(){return (right+left+1)*.5;}
    }
    /** Topographic prominence on either side, with flat-topped peaks counted once. */
    private static List<Peak> peaks(double[] v,double minimum,double prominence){
        List<Peak> selected=new ArrayList<>();
        for(int i=1;i<v.length-1;i++){
            if(v[i]<=0||v[i]<minimum||v[i]<=v[i-1]||v[i]<v[i+1])continue;
            double l=v[i],r=v[i];
            for(int j=i-1;j>=0&&v[j]<v[i];j--)l=Math.min(l,v[j]);
            for(int j=i+1;j<v.length&&v[j]<=v[i];j++)r=Math.min(r,v[j]);
            if(Math.max(l,r)>v[i]*(1-prominence))continue;
            selected.add(new Peak(i,v[i]));
        }
        for(int i=0;i<selected.size();i++){
            Peak p=selected.get(i);
            int left=0,right=v.length-1;
            if(i>0)left=valley(v,selected.get(i-1).center,p.center);
            if(i+1<selected.size())right=valley(v,p.center,selected.get(i+1).center);
            while(p.left>left&&v[p.left-1]>.27*p.value)p.left--;
            while(p.right<right&&v[p.right+1]>.27*p.value)p.right++;
        }
        return selected;
    }
    private static int valley(double[] v,int a,int b){
        int at=a;for(int j=a+1;j<=b;j++)if(v[j]<v[at])at=j;return at;
    }
    private static double average(Grid g,int x,int a,int b){
        a=Math.max(0,a);b=Math.min(g.h,b);
        if(b<=a)return 0;
        double total=0;for(int j=a;j<b;j++)total+=g.values[j*g.w+x];
        return total/(b-a);
    }
    /**
     * Narrow valleys vanish if the smoothing radius follows the full scanner
     * canvas, particularly when two short groups share a wide blank border.
     * Revisit a well-supported row at a finer scale. Accept only peaks actually
     * in the trace and check spacing. Never create bands by extending a grid.
     */
    private static Row locate(Grid g,Peak row,Settings s,int width,int height,boolean prominent){
        Row coarse=project(g,row,s,width,height,0);
        if(!prominent||g.w<240||row.span()<4)return coarse;
        // Do not double a well-established lane frequency merely because a
        // shallow saddle divides a textured plateau. Check a second, sharper
        // trace while requiring an independently prominent valley.
        Row strong=project(g,row,s,width,height,.32);
        double oldPitch=reliablePitch(coarse),anchor=reliablePitch(strong);
        if(oldPitch>0&&anchor>0&&Math.abs(oldPitch-anchor)<=.18*oldPitch&&
                coarse.bands.size()==strong.bands.size())return coarse;
        Row best=null;double score=0;
        for(double depth:new double[]{.32,.17,.10,.06}){
            Row precise=depth==.32?strong:project(g,row,s,width,height,depth);
            double q=regularity(g,row,coarse,precise,anchor>0?anchor:oldPitch);
            if(q>score){score=q;best=precise;}
        }
        if(best==null)return coarse;
        if(BlotPlateau.prefersWide(g,s,coarse,best)){
            coarse.alerts.add("细分峰之间信号连续，保留宽带。核对泳道数和弱带，必要时点整排查漏");
            return coarse;
        }
        best.alerts.add("窄间隙分峰，请核对粘连或拖尾");
        return best;
    }
    private static double reliablePitch(Row r){
        if(r==null||r.bands.size()<4)return 0;
        double[] gaps=new double[r.bands.size()-1];
        for(int j=1;j<r.bands.size();j++)gaps[j-1]=r.bands.get(j).rect.getCenterX()-r.bands.get(j-1).rect.getCenterX();
        Arrays.sort(gaps);
        double p=gaps[(gaps.length-1)/2];
        int aligned=0;
        for(double d:gaps)if(Math.abs(d-p)<.23*p)aligned++;
        return aligned>=.73*gaps.length?p:0;
    }
    private static double regularity(Grid g,Peak row,Row coarse,Row precise,double anchor){
        if(precise==null||precise.bands.size()<3)return Double.NEGATIVE_INFINITY;
        int n=precise.bands.size();
        double[] gap=new double[n-1];
        for(int j=1;j<n;j++)gap[j-1]=precise.bands.get(j).rect.getCenterX()-precise.bands.get(j-1).rect.getCenterX();
        Arrays.sort(gap);
        double pitch=gap[(n-2)/2];
        if(pitch<Math.max(10*g.step,row.span()*g.step*.74)||pitch<.76*anchor)return Double.NEGATIVE_INFINITY;
        int regular=0;
        for(double d:gap)if(Math.abs(d-pitch)<=.24*pitch)regular++;
        if(regular<Math.max(2,.60*gap.length))return Double.NEGATIVE_INFINITY;
        if(coarse!=null){
            if(coarse.bands.size()>=n)return Double.NEGATIVE_INFINITY;
            // Fine-scale evidence should explain the same signal, even if a
            // single old peak contains several of the new candidate centres.
            int covered=0;
            for(Band b:coarse.bands){
                for(Band c:precise.bands)if(Math.abs(c.rect.getCenterX()-b.rect.getCenterX())<Math.max(.72*pitch,.6*b.rect.width)){
                    covered++;break;
                }
            }
            if(covered<.60*coarse.bands.size())return Double.NEGATIVE_INFINITY;
        }
        return regular-.45*(gap.length-regular)+.16*n;
    }
    private static Row project(Grid g,Peak row,Settings s,int width,int height,double depth){
        boolean fine=depth>0;
        double[] trace=new double[g.w];int h=row.span();
        int margin=Math.max(2,h/3);
        for(int i=0;i<g.w;i++){
            double upper=average(g,i,row.left-h-margin,row.left-margin);
            double lower=average(g,i,row.right+margin,row.right+margin+h);
            trace[i]=Math.max(0,average(g,i,row.left,row.right+1)-Math.min(upper,lower));
        }
        trace=smooth(trace,fine?1:Math.max(1,g.w/245));
        double max=Arrays.stream(trace).max().orElse(0);
        List<Peak> peaks=peaks(trace,max*(fine?.17:.04),fine?depth:.36);
        peaks.removeIf(p->p.span()<Math.max(4,h*(fine?.57:.65))||p.span()>g.w*.56);
        if(peaks.size()<2||peaks.size()>128)return null;
        int[] widths=peaks.stream().mapToInt(Peak::span).sorted().toArray();
        int median=widths[widths.length/2];
        peaks.removeIf(p->p.span()<median*.39||p.span()>median*2.5);
        if(peaks.size()<2)return null;
        double[] spacing=new double[peaks.size()-1];
        for(int j=1;j<peaks.size();j++)spacing[j-1]=peaks.get(j).mid()-peaks.get(j-1).mid();
        Arrays.sort(spacing);double pitch=spacing[(spacing.length-1)/2];
        if(pitch<5)return null;
        Row out=new Row();
        if(peaks.size()>=6){
            int recurrent=0;
            for(double d:spacing)if(Math.abs(d-pitch)<(fine?.25:.18)*pitch)recurrent++;
            if(recurrent>=(fine?.45:.55)*spacing.length){
                ArrayList<Peak> keep=new ArrayList<>();
                for(Peak p:peaks){
                    if(!keep.isEmpty()){
                        Peak last=keep.get(keep.size()-1);
                        if(p.mid()-last.mid()<(fine?.67:.62)*pitch){
                            // Compare localized integrated support, not just a single bright pixel.
                            if(p.span()*p.value>last.span()*last.value)keep.set(keep.size()-1,p);
                            continue;
                        }
                    }
                    keep.add(p);
                }
                if(keep.size()!=peaks.size()){
                    out.alerts.add("近距离双峰按一个候选显示，请核实是否为相邻带");
                    peaks=keep;
                }
            }
        }
        if(spacing[0]<.72*pitch||spacing[spacing.length-1]>1.33*pitch)out.alerts.add("间距不均，检查空道、Marker 或混样");
        if(peaks.size()==2)out.alerts.add("仅 2 个候选，核对干扰点");
        if(peaks.stream().anyMatch(p->p.value<max*.18))out.alerts.add("含较弱条带");
        int bw=s.width>0?s.width:(int)Math.round(Math.min(pitch*.95,median*1.1)*g.step);
        int bh=s.height>0?s.height:(int)Math.round(h*1.14*g.step);
        if(s.width==0){
            int minimum=bw;
            for(int j=1;j<peaks.size();j++)minimum=Math.min(minimum,
                (int)Math.floor(g.step*(peaks.get(j).mid()-peaks.get(j-1).mid())));
            if(minimum>=2&&minimum<bw){
                if(minimum<.90*bw)out.alerts.add("相邻峰距离小，已统一收窄框，请复核条带两端");
                bw=minimum;
            }
        }
        check(bw<=width&&bh<=height,"模板框尺寸超过本图，请改用自动宽高");
        for(Peak p:peaks) {
            int x0=(int)Math.round(p.mid()*g.step-bw*.5);
            int left=Math.max(0,p.left),right=Math.min(g.w,p.right+1);
            double weight=0,ySum=0;
            for(int y=Math.max(0,row.left-h/4);y<=Math.min(g.h-1,row.right+h/4);y++){
                for(int x=left;x<right;x++){
                    double value=g.values[y*g.w+x];weight+=value;ySum+=(y+.5+BlotTilt.shift(x,g.w,g.tilt))*value;
                }
            }
            int y0=(int)Math.round((weight==0?row.mid():ySum/weight)*g.step-bh*.5);
            out.bands.add(new Band(new Rectangle(Math.max(0,Math.min(width-bw,x0)),Math.max(0,Math.min(height-bh,y0)),bw,bh),false));
        }
        return out;
    }
}
