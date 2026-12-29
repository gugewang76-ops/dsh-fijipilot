package lens;

import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** A user-selected row or pair of existing rows, frozen in raw pixel coordinates.
 * Never match different images or infer a protein identity from signal strength.
 * Row indices are provenance at review time, not live indices after a merge. */
final class BlotTarget {
    enum Mode {
        SEARCH("排内寻峰"), FOLLOW("跟随所选行"), DOUBLET("双带同框");
        final String title;
        Mode(String title){this.title=title;}
        public String toString(){return title;}
    }
    final Mode mode;
    final int first,second,n,outside;
    private final Rectangle[] one,two,boxes;
    private final boolean[] ambiguous;
    static List<Integer> rows(Analysis a,Rectangle area){
        List<Integer> matches=new ArrayList<>();
        for(int j=0;j<a.rows.size();j++)for(Band b:a.rows.get(j).bands){
            if(area.contains(b.rect.getCenterX(),b.rect.getCenterY())){matches.add(j);break;}
        }
        return matches;
    }
    static int outside(Row r,Rectangle area){
        int n=0;
        for(Band b:r.bands)if(!area.contains(b.rect.getCenterX(),b.rect.getCenterY()))n++;
        return n;
    }
    static String replacementWarning(int n){
        return n==0?"":"有 "+n+" 个原框的中心在排框外。替换整排会把它们从结果表移除。";
    }
    static boolean pristine(Row r){
        if(r.manual||r.gridCount>0||r.target!=null)return false;
        for(Band b:r.bands)if(b.edited||b.personal||b.background!=null||b.choice!=Band.Choice.NONE||!b.rect.equals(b.detected))return false;
        return true;
    }
    boolean pair(){return mode==Mode.DOUBLET;}
    private int collect(Row r,Rectangle area,Rectangle[] dest){
        int beyond=0;
        for(Band b:r.bands){
            double x=b.rect.getCenterX(),y=b.rect.getCenterY();
            if(!area.contains(x,y)){beyond++;continue;}
            int i=(int)((x-area.x)*n/area.width);
            if(dest[i]!=null)ambiguous[i]=true;
            else dest[i]=new Rectangle(b.rect);
        }
        return beyond;
    }
    BlotTarget(WholeBlotGrid g,Mode m){
        check(m==Mode.FOLLOW||m==Mode.DOUBLET,"请选择对照方式");
        mode=m;first=g.replace;n=g.slots.length;
        List<Integer> rows=rows(g.owner,g.area);
        check(rows.contains(first),"请在候选表先选中目标行，再框住所需泳道");
        Row a=g.owner.rows.get(first);
        check(a.target==null||!a.target.pair(),"请在双带合框行直接编辑带框。重新选排时先撤销合框或重新识别");
        if(pair()){
            check(rows.size()==2,"双带要求排框内恰有两行候选。请核对其他排或改画范围");
            second=rows.get(0)==first?rows.get(1):rows.get(0);
            check(pristine(a)&&pristine(g.owner.rows.get(second)),"双带同框只合并两行尚未手调的候选，避免覆盖复核和手动背景");
        }else second=-1;
        one=new Rectangle[n];two=new Rectangle[n];boxes=new Rectangle[n];ambiguous=new boolean[n];
        outside=collect(a,g.area,one)+(pair()?collect(g.owner.rows.get(second),g.area,two):0);
        int usable=0;
        for(int i=0;i<n;i++){
            if(ambiguous[i]||one[i]==null||pair()&&two[i]==null)continue;
            Rectangle r=one[i];
            if(pair()){
                Rectangle p=two[i];
                if(r.intersects(p)||Math.abs(r.getCenterX()-p.getCenterX())>.42*g.area.width/n||
                   Math.abs(r.getCenterY()-p.getCenterY())<.6*Math.max(r.height,p.height))continue;
                r=r.union(p);
            }
            Rectangle slot=g.slots[i].candidate;
            // Keep the same horizontal span per lane. The selected peaks
            // determine vertical bounds. Never silently truncate a target.
            Rectangle box=new Rectangle(slot.x,r.y,slot.width,r.height);
            if(!g.interior.contains(box)||!covers(i,box))continue;
            boxes[i]=box;
            if(!g.slots[i].excluded)usable++;
        }
        check(usable>0,pair()?"目标范围内没有成对且可分辨的上下带，可重画排框或分排复核":"所选行没有可跟随的独立带框，请调整范围或排内寻峰");
    }
    void verify(WholeBlotGrid g){
        BlotTarget current=new BlotTarget(g,mode);
        check(current.second==second&&current.outside==outside&&Arrays.equals(current.one,one)&&Arrays.equals(current.two,two)
            &&Arrays.equals(current.boxes,boxes),"候选或上样表已变化，请退出后重新开始");
    }
    private boolean covers(int i,Rectangle b){
        return b.contains(one[i].getCenterX(),one[i].getCenterY())&&
            (!pair()||b.contains(two[i].getCenterX(),two[i].getCenterY()));
    }
    boolean available(int lane){return boxes[lane-1]!=null;}
    Rectangle box(int lane){return available(lane)?new Rectangle(boxes[lane-1]):null;}
    String centers(int lane){
        int i=lane-1;if(!available(lane))return "";
        return one[i].getCenterX()+" "+one[i].getCenterY()+(pair()?" | "+two[i].getCenterX()+" "+two[i].getCenterY():"");
    }
    void validate(int lane,Rectangle b){
        check(lane>=1&&lane<=n,"复核泳道号与目标排不符");
        if(!pair())return; // A single outline may always be redrawn in its assigned lane.
        check(available(lane),"此道未能唯一配对，请忽略该道或退出后分排核对");
        check(covers(lane-1,b),"合框需包含同道两处中心，单带请分排复核");
    }
    String sourceRows(){return "R"+(first+1)+(pair()?" + R"+(second+1):"");}
    String label(int d){
        if(!available(d))return pair()?"配对不确定，需跳过或退出分排复核":"所选行此道缺失或不唯一，回退排内寻峰";
        return (pair()?"两峰合框，含峰间背景":"沿所选行取框")+" · "+sourceRows();
    }
    String summary(){return mode.title+" "+sourceRows()+(outside==0?"":" · 排框外 "+outside+" 个原候选将移出表格");}
}
