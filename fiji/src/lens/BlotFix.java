package lens;

import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Resolve a local clue against the current, possibly hand-corrected, sheet.
 * Never use a row index cached at scan time. A preview owns a detached copy. */
final class BlotFix {
    final Analysis source,preview;
    final int index,row,lane;
    final Rectangle area,previous;
    final boolean replaces;
    final WholeBlotQuant.Item sample;
    private final Row owner;
    private final Band target;

    static boolean applied(Analysis a,int index){
        for(Row r:a.rows)for(Band b:r.bands)if(b.clue==index)return true;
        return false;
    }
    static BitSet open(Analysis a,BitSet declined){
        BitSet free=new BitSet();
        if(a!=null){
            free.set(0,a.spots.size());free.andNot(declined);
            for(Row r:a.rows)for(Band b:r.bands)if(b.clue>=0)free.clear(b.clue);
        }
        return free;
    }
    // One local peak may be a missing band, or a narrower alternative to a
    // single oversized automatic box. Ambiguity must be resolved by hand.
    BlotFix(Analysis a,int k,Rectangle box){
        source=a;index=k;
        check(k>=0&&k<a.spots.size()&&!applied(a,k),"这处提示已经处理，请重新选择");
        Rectangle r=a.spots.get(k).rect;
        a.validate(box);area=new Rectangle(box);
        check(r.intersects(area),"调整框需要与提示相交。其他位置请退出后手绘");
        check(a.panel==null||a.panel.contains(area),"超出蓝色图版范围。请换用无标记原图或退出后手动处理");
        Row line=null;Band old=null;
        for(Row l:a.rows){
            check(l.gridArea==null||!l.gridArea.intersects(area)&&!l.gridArea.intersects(r),
                "涉及已核定的排框，请退出并到「整排查漏」核对上样与排除道");
            for(Band b:l.bands){
                check(!b.hitsBackground(area),"与已定背景相交。请先核对背景，不能直接补入");
                if(!b.rect.intersects(r))continue;
                check(old==null,"跨越多个带框，只标出位置。请退出后手动分排核对");
                old=b;line=l;
            }
        }
        owner=line;target=old;replaces=old!=null;
        previous=old==null?null:new Rectangle(old.rect);
        if(replaces){
            check(!line.include&&!line.manual&&line.gridCount==0&&line.laneMap==null&&line.target==null&&line.excluded.isEmpty()&&
                !old.edited&&!old.personal&&!old.override&&old.choice==Band.Choice.NONE&&old.gridLane==0&&
                old.background==null&&old.lowerBackground==null&&old.reviewedSide==0&&old.clue<0,
                "该位置已有勾选、手动或逐道决定。仅标位置，请退出后核对原框");
            check(previous.contains(r.getCenterX(),r.getCenterY())||r.contains(previous.getCenterX(),previous.getCenterY()),
                "仅与原框边缘相交，请退出后核对是否属于同道");
            check(previous.intersects(area)&&Math.abs(previous.getCenterX()-area.getCenterX())<=.65*Math.max(previous.width,area.width),
                "改框超出原道，请退出后手动排框");
            check(area.width>=.44*previous.width||area.height>=.55*previous.height,
                "调整框只覆盖原框的一小部分，请核对带宽。需要分排时请退出后手动处理");
            check(!previous.equals(area),"与当前带框一致，可直接保留原框");
        }
        for(Row l:a.rows)for(Band b:l.bands)if(b!=old)
            check(!b.rect.intersects(area),"与另一条带重叠，请缩小或移动矩形");
        preview=new Analysis(a);
        int[] at=place(preview);
        row=at[0];lane=at[1];
        sample=WholeBlotQuant.measure(preview,row,lane);
    }
    private int[] place(Analysis data){
        int i;Row l;Band b;
        if(replaces){
            i=source.rows.indexOf(owner);int j=owner.bands.indexOf(target);
            check(i>=0&&j>=0,"目标行已变动，请重看提示");
            l=data.rows.get(i);
            b=l.bands.get(j).adjust(area);l.bands.set(j,b);l.sort();
        }else{
            i=data.rows.size();l=new Row();l.manual=true;
            l.alerts.add("补入单带 · 尚无上样编号，配对前请核对原泳道");
            b=new Band(area,true);l.bands.add(b);data.rows.add(l);
        }
        b.clue=index;
        for(Row r:data.rows)r.include=false;
        return new int[]{i,l.bands.indexOf(b)};
    }
    double priorNet(){
        if(!replaces)return Double.NaN;
        int i=source.rows.indexOf(owner),j=owner.bands.indexOf(target);
        check(i>=0&&j>=0,"原框已变动，请重新查看");
        return WholeBlotQuant.measure(source,i,j).net;
    }
    String label(){return replaces?"改 R"+(row+1)+" 的第 "+(lane+1)+" 框":"新增一条单带行（未配对）";}
    void commit(){
        BlotFix live=new BlotFix(source,index,area);
        check(live.owner==owner&&live.target==target&&Objects.equals(live.previous,previous)&&live.row==row&&live.lane==lane,
            "表中原框已变动，请重看提示");
        place(source);
    }
}
