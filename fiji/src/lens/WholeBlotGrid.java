package lens;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Prompted recovery: known loaded span and lane count, explicit decision for every slot.
 * Neither image data nor the established detections are changed while reviewing. */
final class WholeBlotGrid {
    static final class Slot {
        final Rectangle candidate;
        final double snr,spread;
        final boolean signal;
        boolean detected,weak,excluded,tracked,edge,spill,multiple,bend,faint,conflict,noBackground;
        BlotNearby localPeak,nearby;
        boolean usedNearby;
        boolean extra(){return !excluded&&nearby!=null&&!suggested();}
        String source;
        boolean guided,unpaired;
        boolean suggested(){return !excluded&&!unpaired&&(guided||signal||detected||weak);}
        boolean priority(){return !excluded&&(extra()||unpaired||source!=null&&!guided||conflict||noBackground||faint||weak||edge||spill||multiple||bend||signal!=detected);}
        int decision;
        Rectangle chosen;
        Slot(Rectangle rect,double z,double support){
            candidate=rect;snr=z;spread=support;
            signal=z>=3.5&&support>=.42;
        }
        String confidence(){
            if(excluded)return "上样表已排除";
            if(guided||unpaired)return source+(noBackground?" · 背景不足":conflict?" · 整框净信号弱":"");
            return (extra()?"近峰可查 · ":nearby!=null&&conflict?"可对照近峰 · ":"")+(source==null?"":source+" · ")+(multiple?"同道多峰，确认目标排 · ":bend?"偏离斜率 · ":spill?"邻道侧信号较高 · ":edge?"靠近排框边缘 · ":tracked?"沿斜排定位 · ":"")+(noBackground?"整框背景不足，请重框":conflict?"峰值与整框不符，净信号靠近或低于背景":faint?"远弱于同行，需核对空道或残影":weak?"同行弱峰，需复核":detected?(signal?"原有带，信号支持":"原有带，低信号"):signal?"可能漏带":extra()?"常规信号不足，请排除邻带或背景":"证据不足，核实空道");}
        String status(){return excluded?"已排除":decision==0?"待核":decision<0?"已略过":usedNearby?"已核定近峰":chosen.equals(candidate)?"已确认":"已改框";}
    }
    final Rectangle area,interior;
    final Slot[] slots;
    final int replace;
    int index;
    final Analysis owner;
    BlotLanes laneMap;
    String spacingLog="";
    BlotTarget target;
    boolean replaces(int row){return row==replace||target!=null&&target.second==row;}
    void aim(BlotTarget.Mode mode){
        check(target==null,"本轮已经选定目标");
        for(Slot s:slots)check(s.decision==0||s.excluded,"请在逐道复核前选择目标");
        if(mode==BlotTarget.Mode.SEARCH)return;
        target=new BlotTarget(this,mode);
        for(int i=0;i<slots.length;i++){
            Slot s=slots[i];s.nearby=null;s.source=target.label(i+1);s.guided=target.available(i+1);
            s.unpaired=target.pair()&&!s.guided;
            if(!s.guided)continue;
            s.candidate.setBounds(target.box(i+1));
            s.conflict=s.noBackground=s.faint=s.weak=s.bend=s.edge=s.spill=s.tracked=false;
            s.multiple=target.pair();
        }
        checkPeakArea();index=choose(0,false);
    }
    WholeBlotGrid(Analysis a,Rectangle bounds,int count,int replace){
        owner=a;area=new Rectangle(bounds);a.validate(area);
        check(count>=2&&count<=128&&area.width>=count*8&&area.height>=18,"复核 2–128 道，每道至少宽 8 px，整排高至少 18 px");
        this.replace=replace;check(replace>=-1&&replace<a.rows.size(),"所选行已变化");
        check((long)area.width*area.height<=32_000_000L&&area.height<=8000,"复核框过大，请框住一排并保留上下少量背景");
        ImageProcessor ip=a.plane.getProcessor();
        interior=BlotFrame.interior(ip,area,a.dark,a.settings.height);
        int w=interior.width,h=interior.height;
        double pitch=(double)w/count;
        int bw=a.settings.width>0?a.settings.width:(int)Math.floor(pitch*.94);
        int bh=a.settings.height>0?a.settings.height:(int)Math.floor(h*.44);
        check(bw<=Math.floor(pitch)&&bh<=h,"请恢复自动宽高，或调小固定尺寸");
        slots=new Slot[count];
        double floor=integerValues(ip,area)?.60:1e-10;
        int edge=Math.max(3,h/6),dir=a.dark?-1:1,rad=Math.max(1,h/24);
        BlotTrack track=new BlotTrack(ip,interior,count,dir,floor);
        if(a.settings.height==0)bh=track.height(bh);
        boolean[] spill=new boolean[count];
        double[] position=new double[count],score=new double[count],support=new double[count],height=new double[count];
        for(int lane=0;lane<count;lane++){
            int x0=area.x+(int)Math.round((lane+.12)*pitch),x1=area.x+(int)Math.round((lane+.88)*pitch);
            int n=x1-x0;
            double[] ref=new double[n*edge],ref2=new double[n*edge],profile=new double[h];
            for(int j=0;j<edge;j++)for(int x=x0;x<x1;x++){
                ref[j*n+x-x0]=ip.getf(x,interior.y+j);ref2[j*n+x-x0]=ip.getf(x,interior.y+h-edge+j);
            }
            for(int j=0;j<ref.length;j++)check(Double.isFinite(ref[j])&&Double.isFinite(ref2[j]),"查漏背景含非有限像素");
            double top=median(ref),bottom=median(ref2);
            for(int j=0;j<ref.length;j++){ref[j]=Math.abs(ref[j]-top);ref2[j]=Math.abs(ref2[j]-bottom);}
            double sigma=Math.max(floor,1.4826*Math.max(median(ref),median(ref2)));
            double[] bg=new double[h];
            for(int y=edge;y<h-edge;y++){
                bg[y]=top+(bottom-top)*(y-(edge-1)*.5)/(h-edge);
                for(int x=x0;x<x1;x++){
                    double value=ip.getf(x,interior.y+y);
                    check(Double.isFinite(value),"图中存在非有限值");
                    profile[y]+=dir*(value-bg[y])/n;
                }
            }
            int cy=h/2;double max=Double.NEGATIVE_INFINITY;
            for(int y=edge+rad;y<h-edge-rad;y++){
                double sum=0;for(int j=y-rad;j<=y+rad;j++)sum+=profile[j];
                if(sum>max){max=sum;cy=y;}
            }
            height[lane]=max/(2*rad+1);
            score[lane]=height[lane]/sigma;
            int supported=0;
            for(int x=x0;x<x1;x++){
                double sum=0;
                for(int j=cy-rad;j<=cy+rad;j++)sum+=dir*(ip.getf(x,interior.y+j)-bg[j]);
                if(sum>1.4*sigma*(2*rad+1))supported++;
            }
            support[lane]=(double)supported/n;
            if((score[lane]>=1.75||score[lane]>=1.35&&support[lane]>=.58)&&score[lane]<5&&pitch>=12){
                double[] energy=new double[3];
                int[] lengths=new int[3];
                for(int x=area.x+(int)Math.round(lane*pitch);x<area.x+(int)Math.round((lane+1)*pitch);x++){
                    double at=(x+.5-area.x)/pitch-lane;
                    int part=at<.14?0:at>.86?2:1;
                    for(int j=cy-rad;j<=cy+rad;j++){
                        energy[part]+=dir*(ip.getf(x,interior.y+j)-bg[j]);
                        lengths[part]++;
                    }
                }
                for(int m=0;m<3;m++)energy[m]/=Math.max(1,lengths[m]);
                spill[lane]=Math.max(energy[0],energy[2])>Math.max(2.5*sigma,1.7*energy[1])&&
                     Math.abs(energy[0]-energy[2])>1.5*sigma;
            }
            double total=0,ySum=0;
            for(int j=Math.max(edge,cy-h/5);j<Math.min(h-edge,cy+h/5+1);j++){
                double v=Math.max(0,profile[j]-.5*sigma);total+=v;ySum+=v*(j+.5);
            }
            position[lane]=total>0?ySum/total:h*.5;
        }
        ArrayList<Double> strong=new ArrayList<>();
        for(int j=0;j<count;j++)if(score[j]>=4&&support[j]>=.42)strong.add(position[j]);
        Collections.sort(strong);double anchor=strong.isEmpty()?h*.5:strong.get(strong.size()/2);
        double primary=0;
        if(strong.size()>=3){
            double[] values=new double[strong.size()];int cursor=0;
            for(int j=0;j<count;j++)if(score[j]>=4&&support[j]>=.42)values[cursor++]=height[j];
            primary=median(values);
        }
        int safe=Math.min((h-bh)/2,(bh+1)/2+a.settings.gap);
        for(int j=0;j<count;j++){
            double y=score[j]>=2?position[j]:anchor;
            int inset=safe;
            // A sparse, sloping row may lack enough occupied lanes to infer
            // one line. Allow a strong, broad, unambiguous local maximum to
            // move the box. Keep the size and flag any reduced background.
            boolean moved=false;
            if(!track.tilted&&strong.size()>=2&&strong.size()*2<=count&&score[j]>=5&&support[j]>=.60
                    &&track.z[j]>=4&&!track.multiple[j]&&track.width[j]>=2&&track.width[j]<=.47*h
                    &&Math.abs(track.y[j]-position[j])<=.12*h){
                double clamped=Math.max(safe+.5*bh,Math.min(h-safe-.5*bh,position[j]));
                if(Math.abs(clamped-position[j])>Math.max(1.5,.04*h)){
                    y=track.y[j];inset=Math.min(safe,h/20);moved=true;
                }
            }
            if(track.tilted){
                double expected=track.at(j);
                boolean local=track.z[j]>=2.5&&score[j]>=2.7&&support[j]>=.45
                        &&track.width[j]>=2&&track.width[j]<=.47*h;
                y=track.good[j]||local?track.y[j]:score[j]>=2&&Math.abs(position[j]-expected)<=track.tolerance?position[j]:expected;
                inset=0;
            }
            int top=interior.y+Math.max(inset,Math.min(h-bh-inset,(int)Math.round(y-.5*bh)));
            int left=area.x+(int)Math.round((j+.5)*pitch-.5*bw);
            slots[j]=new Slot(new Rectangle(left,top,bw,bh),score[j],support[j]);
            slots[j].tracked=track.tilted;slots[j].spill=spill[j];
            slots[j].edge=moved||top-interior.y<3||interior.y+h-top-bh<3||track.tilted&&Math.abs(top-interior.y+.5*bh-y)>1.5;
            slots[j].bend=track.tilted&&Math.abs(y-track.at(j))>track.tolerance;
            slots[j].multiple=track.multiple[j];
            int present=0;
            for(int row=0;row<a.rows.size();row++)for(Band b:a.rows.get(row).bands){
                double x=b.rect.getCenterX(),by=b.rect.getCenterY();
                if(area.contains(x,by)&&(int)((x-area.x)/pitch)==j){
                    present++;
                    if(row==replace)slots[j].detected=true;
                }
            }
            if(present>1)slots[j].multiple=true;
        }
        // Keep secondary evidence distinct from strong peaks. Require a row reference,
        // distributed horizontal support and alignment, never one isolated hot pixel.
        for(int j=0;j<count;j++){
            Slot s=slots[j];
            s.weak=!s.detected&&!s.signal&&strong.size()>=2&&s.snr>=1.8&&s.spread>=.48
                &&Math.abs(position[j]-(track.tilted?track.at(j):anchor))<=Math.max(2,h*.14);
            if(!s.signal&&!s.detected&&track.tilted&&track.good[j]&&track.z[j]>=5)
                s.weak=true;
            if(!s.signal&&!s.detected&&!s.weak&&strong.size()>=Math.max(3,count*.6)
                    &&s.snr>=1.80&&s.spread>=.46&&Math.abs(position[j]-anchor)<=Math.max(3,h*.19))
                s.weak=true;
            if(s.bend&&s.snr>=3.0&&s.spread>=.55&&track.z[j]>=2.5&&!s.detected&&!s.signal)s.weak=true;
            // In a well populated row only: a broad, very faint aligned peak can
            // warrant a closer look. Refuse isolated, multiple and one-sided peaks.
            if(!s.signal&&!s.detected&&!s.weak&&!s.multiple&&pitch>=12
                    &&strong.size()>=Math.max(4,count*.6)&&s.snr>=1.35&&s.spread>=.58
                    &&Math.abs(position[j]-(track.tilted?track.at(j):anchor))<=Math.max(2,h*.12))
                s.weak=true;
            if(s.spill)s.weak=false;
            s.faint=primary>0&&(s.signal||s.weak||s.detected)&&height[j]<.15*primary;
        }
        checkPeakArea();
        if(a.settings.height==0&&area.equals(interior))BlotNearby.inspect(ip,interior,dir,floor,slots);
        index=choose(0,false);
    }
    // Peak support can come from a thin streak. Compare the full candidate
    // with the same signed, local readout used at export. Old proposals in
    // other rows are not final measurements. Recalculate after every edit.
    private void checkPeakArea(){
        Analysis trial=new Analysis(owner.plane,owner.settings,owner.dark);
        Row row=new Row();trial.rows.add(row);
        for(Slot s:slots)row.bands.add(new Band(s.candidate,false));
        for(int i=0;i<slots.length;i++){
            Slot s=slots[i];
            if(!s.suggested())continue;
            WholeBlotQuant.Item m=WholeBlotQuant.measure(trial,0,i);
            s.noBackground=!Double.isFinite(m.net)||!Double.isFinite(m.sigma);
            s.conflict=!s.noBackground&&(trial.dark?-1:1)*(m.mean-m.bg)<=3*m.sigma;
        }
    }
    private int choose(int start,boolean onlyPriority){
        for(int pass=0;pass<(onlyPriority?1:2);pass++){
            for(int i=0;i<slots.length;i++){
                int k=(start+i)%slots.length;
                if(slots[k].decision==0&&(pass==1||slots[k].priority()))return k;
            }
        }
        return -1;
    }
    void priorityNext(){
        int k=choose(index+1,true);
        check(k>=0&&k!=index,"没有其他未处理的疑点，请继续逐道复核");index=k;
    }
    void exclude(String specification){
        map(BlotLanes.simple(slots.length,specification));
    }
    void map(BlotLanes sheet){
        check(target==null,"请先设置上样表再选择目标");
        check(sheet!=null&&sheet.n==slots.length,"上样表与本排道数不一致");
        for(Slot s:slots)check(s.decision==0||s.excluded,"请退出本轮查漏后再调整上样表");
        for(int i=0;i<slots.length;i++){
            Slot s=slots[i];s.excluded=sheet.omit(i+1);s.decision=s.excluded?-1:0;
        }
        BlotNearby.refresh(slots,interior.height);
        laneMap=sheet;index=choose(0,false);
    }
    void advance(){
        for(int i=1;i<=slots.length;i++){
            int k=(index+i)%slots.length;
            if(!slots[k].excluded){index=k;return;}
        }
    }
    // A float copy of an integer image is still quantised. A smooth margin can
    // have a zero MAD; do not amplify a single grey step into a strong peak.
    private static boolean integerValues(ImageProcessor ip,Rectangle area){
        if(ip.getBitDepth()!=32)return true;
        boolean integer=true;
        for(int y=area.y;y<area.y+area.height;y++){
            if((y&31)==0)Segments.interrupted();
            for(int x=area.x;x<area.x+area.width;x++){
                double v=ip.getf(x,y);
                check(Double.isFinite(v),"查漏范围存在非有限值，请核对原始像素");
                if(v!=Math.rint(v))integer=false;
            }
        }
        return integer;
    }
    private static double median(double[] x){
        Arrays.sort(x);return (x[(x.length-1)/2]+x[x.length/2])*.5;
    }
    int todo(){int n=0;for(Slot s:slots)if(s.decision==0)n++;return n;}
    int kept(){int n=0;for(Slot s:slots)if(s.decision>0)n++;return n;}
    int blockingRow(Rectangle drawn,BlotTarget plan){
        for(int row=0;row<owner.rows.size();row++){
            if(row==replace||plan!=null&&plan.second==row)continue;
            for(Band b:owner.rows.get(row).bands)
                if(b.rect.intersects(drawn)||b.hitsBackground(drawn))return row;
        }
        return -1;
    }
    private void validateChoice(Rectangle drawn){
        Slot s=slots[index];
        check(!s.excluded,"上样表已排除该道。如需更改，请退出查漏并修改排除道");
        if(drawn!=null){
            owner.validate(drawn);
            if(target!=null)target.validate(index+1,drawn);
            double pos=(drawn.getCenterX()-area.x)*slots.length/area.width;
            check(pos>=index&&pos<index+1&&area.contains(drawn),"新框需在复核范围内且中心位于当前泳道");
            for(Slot other:slots)if(other!=s&&other.chosen!=null){
                check(!other.chosen.intersects(drawn),"与刚确认的条带重叠，请缩小框");
                if(other.usedNearby)check(!other.nearby.above.intersects(drawn)&&!other.nearby.below.intersects(drawn),"与已核定近峰背景重叠，请调整");
            }
            int collision=blockingRow(drawn,target);
            check(collision<0,"与 R"+(collision+1)+" 的带框或手动背景重叠。请改框或在「上样与目标」中重新选行");
        }
    }
    private BlotNearby validateNearby(Rectangle drawn){
        Slot s=slots[index];
        BlotNearby proposal=s.nearby;
        check(proposal!=null&&target==null&&!s.excluded&&proposal.box.equals(drawn),"近峰试框已变化，请重新查看或按普通手绘框试算");
        check(owner.marks==null||owner.marks.count(drawn)+owner.marks.count(proposal.above)+owner.marks.count(proposal.below)==0,
            "近峰带框或背景含疑似彩色标记，请对照原图后手动复核");
        for(Rectangle bg:new Rectangle[]{proposal.above,proposal.below}){
            check(area.contains(bg)&&!bg.intersects(drawn)&&blockingRow(bg,target)<0,"近峰背景与其他排冲突，请另行框选");
            for(Slot other:slots)if(other!=s&&other.chosen!=null)
                check(!bg.intersects(other.chosen),"近峰背景与已核定条带重叠，请另行框选");
        }
        return proposal;
    }
    WholeBlotQuant.Item preview(Rectangle drawn){return preview(drawn,false);}
    WholeBlotQuant.Item preview(Rectangle drawn,boolean nearby){
        check(drawn!=null,"请先选择待测框");validateChoice(drawn);
        Analysis view=new Analysis(owner.plane,owner.settings,owner.dark);view.printed=owner.printed;
        for(int j=0;j<owner.rows.size();j++)if(!replaces(j))view.rows.add(owner.rows.get(j));
        Row temp=new Row();temp.frameRisk=!area.equals(interior);temp.gridArea=new Rectangle(area);view.rows.add(temp);
        Band active=new Band(new Rectangle(drawn),false);
        if(nearby){BlotNearby q=validateNearby(drawn);active.setBackground(new Rectangle(q.above),new Rectangle(q.below));}
        temp.bands.add(active);
        for(Slot slot:slots)if(slot!=slots[index]&&slot.chosen!=null)temp.bands.add(new Band(slot.chosen,false));
        return WholeBlotQuant.measure(view,view.rows.size()-1,0);
    }
    void decide(Rectangle drawn){decide(drawn,false);}
    void decide(Rectangle drawn,boolean nearby){
        validateChoice(drawn);Slot s=slots[index];
        if(nearby)validateNearby(drawn);
        s.usedNearby=nearby;
        s.chosen=drawn==null?null:new Rectangle(drawn);s.decision=drawn==null?-1:1;
        int next=choose(index+1,false);if(next>=0)index=next;
    }
    private boolean committed;
    int commit(){
        check(!committed,"本轮复核已经应用");
        Row accepted=reviewed();
        int pos=replace;
        if(pos<0){pos=owner.rows.size();owner.rows.add(accepted);}
        else{
            owner.rows.set(pos,accepted);
            if(target!=null&&target.pair()){
                owner.rows.remove(target.second);
                if(target.second<pos)pos--;
            }
        }
        for(Row r:owner.rows)r.include=false;
        committed=true;return pos;
    }
    Row reviewed(){
        if(target!=null)target.verify(this);
        check(todo()==0,"请逐道确认或忽略，尚有 "+todo()+" 道");
        check(kept()>0,"未保留任何条带，请取消复核或重新确认");
        int nearbyCount=0;
        Row row=new Row();row.laneMap=laneMap;row.target=target;row.manual=true;row.gridCount=slots.length;row.gridArea=new Rectangle(area);
        for(int i=0;i<slots.length;i++){
            Slot s=slots[i];if(s.excluded)row.excluded.set(i+1);
            if(s.decision<0)continue;
            if(target!=null){
                target.validate(i+1,s.chosen);
                if(target.available(i+1))check(s.candidate.equals(target.box(i+1)),"引导框已改变，请退出并重新选择");
            }
            Band b=new Band(s.candidate,false);
            if(!s.candidate.equals(s.chosen))b=b.adjust(s.chosen);
            if(s.usedNearby){
                check(s.nearby!=null&&s.chosen.equals(s.nearby.box),"近峰试框已过期，请重新核定");
                b.setBackground(new Rectangle(s.nearby.above),new Rectangle(s.nearby.below));
                b.choice=Band.Choice.ACCEPT;nearbyCount++;
            }
            b.gridLane=i+1;b.gridScore=s.guided||s.usedNearby?Double.NaN:s.snr;
            b.weakProposal=s.weak||s.faint||s.usedNearby;row.bands.add(b);
        }
        row.alerts.add("逐道复核，按上样表核对原泳道号");
        if(nearbyCount>0)row.alerts.add("已核定 "+nearbyCount+" 道近峰框及两侧背景。请核对框宽与相邻峰，改框后重新确认背景");
        if(!area.equals(interior)){row.frameRisk=true;row.alerts.add(BlotFrame.CAUTION);}
        if(target!=null)row.alerts.add(target.mode.title+" · 原 "+target.sourceRows()+(target.pair()?"，两峰间隙计入总框，不能作单带定量":""));
        if(slots[0].tracked)row.alerts.add("按同行斜率定位，灰度来自原始像素");
        for(Slot slot:slots)if(slot.multiple&&!slot.guided&&slot.decision>0){row.alerts.add("同道检测到不同高度的峰，已由用户指定目标带");break;}
        for(Slot slot:slots)if(slot.bend&&slot.decision>0){row.alerts.add("部分条带偏离同行斜率，按局部信号核对");break;}
        for(Slot slot:slots)if(slot.spill&&slot.decision>0){row.alerts.add("有泳道外侧信号偏高，请检查邻道串入");break;}
        for(Slot slot:slots)if(slot.edge&&slot.decision>0){row.alerts.add("有条带靠近排框边缘，请排查截断和背景污染");break;}
        if(!row.excluded.isEmpty())row.alerts.add("上样表排除 "+row.excluded);
        return row;
    }
}
