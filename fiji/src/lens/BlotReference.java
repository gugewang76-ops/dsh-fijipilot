package lens;

import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import lens.WholeBlotQuant.Item;

/** Optional, explicit comparison of one registered row to another in the same
 * raw plane. Skip a missing or doubtful lane without renumbering other lanes.
 * Never learn a housekeeping identity or a row number from this selection. */
final class BlotReference {
    static final class Pair {
        final int target,reference,lane;
        final Item top,base;
        final String reason;
        final double ratio;
        Pair(int target,int reference,int lane,Item top,Item base,String reason){
            this.target=target;this.reference=reference;this.lane=lane;
            this.top=top;this.base=base;this.reason=reason;
            ratio=reason.isEmpty()?top.net/base.net:Double.NaN;
        }
    }
    final List<Pair> lines=new ArrayList<>();
    final int reference;
    int valid,ignored;
    static List<Integer> choices(Analysis a){
        List<Integer> rows=new ArrayList<>();
        for(int i=0;i<a.rows.size();i++){
            Row r=a.rows.get(i);if(r.include&&r.gridCount>=2&&r.gridArea!=null)rows.add(i+1);
        }
        return rows.size()>=2?rows:Collections.emptyList();
    }
    static String geometry(Row target,Row reference){
        if(target.gridCount!=reference.gridCount)return "两排泳道总数不符";
        Rectangle a=target.gridArea,b=reference.gridArea;
        if(a.intersects(b))return "两排复核范围重叠";
        double pitch=Math.min(a.width,b.width)/(double)reference.gridCount;
        if(Math.max(Math.abs(a.x-b.x),Math.abs(a.getMaxX()-b.getMaxX()))>.2*pitch)return "上样范围左右错位";
        if(target.frameRisk||reference.frameRisk)return "排框边缘有贯穿横线";
        return "";
    }
    static String problem(BlotAudit.Slot slot){
        if(slot.excluded)return "上样表排除";
        Item m=slot.item;
        if(m==null)return "未测量";
        if(!Double.isFinite(m.net))return "净积分不可用";
        if(m.net<=0)return "净积分非正";
        if(m.clipped!=0)return "存在位深极值";
        if(!m.flags.isEmpty())return m.notes();
        return "";
    }
    static String compare(BlotAudit.Slot a,BlotAudit.Slot b,double pitch){
        String s=problem(a);if(!s.isEmpty())return "目标排"+s;
        s=problem(b);if(!s.isEmpty())return "内参排"+s;
        Item target=a.item,ref=b.item;
        if(Math.abs(target.band.rect.getCenterX()-ref.band.rect.getCenterX())>.22*pitch)return "两排带框横向偏移";
        if((target.band.background==null)!=(ref.band.background==null))return "两排背景取法不同";
        if(!Double.isFinite(target.net/ref.net))return "比值超出数值范围";
        return "";
    }
    BlotReference(Analysis a,BlotAudit report,int reference){
        this.reference=reference;
        if(reference==0)return;
        check(choices(a).contains(reference),"内参须为已勾选的逐道复核行，目标排也需完成逐道复核");
        Row base=a.rows.get(reference-1);
        Map<Integer,BlotAudit.Slot> controls=new HashMap<>();
        for(BlotAudit.Slot v:report.slots)if(v.row==reference)controls.put(v.loaded,v);
        BlotAudit.require(controls.size()==base.gridCount);
        for(int i=1;i<=a.rows.size();i++){
            Row target=a.rows.get(i-1);
            if(!target.include||i==reference)continue;
            if(target.gridCount==0){ignored++;continue;}
            String reason=geometry(target,base);
            double pitch=base.gridArea.width/(double)base.gridCount;
            for(BlotAudit.Slot slot:report.slots)if(slot.row==i){
                BlotAudit.Slot ref=controls.get(slot.loaded);
                if(reason.isEmpty())BlotAudit.require(ref!=null);
                String fail=reason.isEmpty()?compare(slot,ref,pitch):reason;
                if(fail.isEmpty()&&!target.sample(slot.loaded).equals(base.sample(slot.loaded)))
                    fail="上样代号不一致或仅一排有代号";
                lines.add(new Pair(i,reference,slot.loaded,slot.item,ref==null||!reason.isEmpty()?null:ref.item,fail));
                if(fail.isEmpty())valid++;
            }
        }
    }
    String summary(){
        return "内参 R"+reference+"，使用常规净积分。可计算 "+valid+" 道，留空 "+(lines.size()-valid)+" 道。"+
            (ignored==0?"":"另有 "+ignored+" 行未逐道复核，不参与比值。");
    }
}