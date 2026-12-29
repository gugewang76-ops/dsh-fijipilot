package lens;

import java.awt.Rectangle;
import java.util.*;
import ij.process.ImageProcessor;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import lens.WholeBlotQuant.Item;

/** A ledger of selected, measured and explicitly unmeasured slots.
 * Never infer sample numbers from detector position or export missing as zero. */
final class BlotAudit {
    static final class Slot {
        final int row,index,loaded;
        final boolean excluded;
        final Item item;
        Slot(int row,int index,int loaded,boolean excluded,Item item){
            this.row=row;this.index=index;this.loaded=loaded;this.excluded=excluded;this.item=item;
        }
        String state(){
            if(excluded)return "excluded";
            if(item==null)return "unmeasured";
            return Double.isFinite(item.net)?"measured":"raw_only";
        }
    }
    final List<Slot> slots=new ArrayList<>();
    final List<List<Item>> values=new ArrayList<>();
    final Map<Integer,BlotShift> trials=new HashMap<>();
    int sensitive,partial;
    int rows,boxes,blocked,negative,clipped,omitted,excluded,weak,review,unmapped;
    static void require(boolean ok){
        check(ok,"整膜上样编号、带框或灰度核对不一致，已停止导出。请在工作副本复核");
    }
    static void integral(Analysis a,double bg,double raw,double net,long n){
        if(Double.isNaN(net))return;
        require(Double.isFinite(bg)&&Double.isFinite(net)&&n>0);
        double reference=(a.dark?-1.:1.)*(raw-n*bg);
        require(Math.abs(reference-net)<=1e-10*Math.max(1,Math.abs(reference)));
    }
    static void verify(Analysis a,int r,int j,Item m){
        Rectangle b=m.band.rect;
        require(m.band==a.rows.get(r).bands.get(j)&&m.row==r+1&&m.lane==j+1);
        require(m.n==(long)b.width*b.height&&m.n>0&&Double.isFinite(m.raw)&&m.mean==m.raw/m.n);
        ImageProcessor ip=a.plane.getProcessor();
        if(ip.getBitDepth()!=32){
            long sum=0;
            for(int y=b.y;y<b.y+b.height;y++){
                int start=y*ip.getWidth()+b.x;
                for(int k=start;k<start+b.width;k++)sum+=ip.get(k);
            }
            require(sum==m.raw);
        }
        if(m.band.lowerBackground!=null)require(BlotBalance.valid(a.rows.get(r),m.band));
        if(m.band.reviewedSide!=0)require(BlotBalance.validSide(a.rows.get(r),m.band,a.settings.gap));
        if(m.strips.size()==2&&Double.isFinite(m.net)){
            require(Double.isFinite(m.upperNet)&&Double.isFinite(m.lowerNet));
            integral(a,m.upperBg,m.raw,m.upperNet,m.n);
            integral(a,m.lowerBg,m.raw,m.lowerNet,m.n);
        }
        boolean collision=WholeBlotQuant.clash(a,b,m.band);
        require(Double.isFinite(m.net)==(!collision&&!m.strips.isEmpty()));
        long n=0;
        for(Rectangle s:m.strips){
            a.validate(s);require(!WholeBlotQuant.clash(a,s,null));n+=(long)s.width*s.height;
        }
        require(n==m.bgPixels);
        integral(a,m.bg,m.raw,m.net,m.n);
        integral(a,m.columnBg,m.raw,m.columnNet,m.n);
        integral(a,m.localBg,m.raw,m.localNet,m.n);
        if(Double.isFinite(m.profileNet)){
            require(m.profileRect!=null&&Double.isFinite(m.profileRaw)&&Double.isFinite(m.profileBg));
            integral(a,m.profileBg,m.profileRaw,m.profileNet,(long)m.profileRect.width*m.profileRect.height);
        }
    }
    static BlotAudit inspect(Analysis a){
        BlotAudit report=new BlotAudit();a.settings.validate();
        for(int r=0;r<a.rows.size();r++){
            Row row=a.rows.get(r);List<Item> list=new ArrayList<>();report.values.add(list);
            if(!row.include)continue;
            report.rows++;
            require(!row.bands.isEmpty()&&row.gridCount>=0&&row.gridCount<=128&&!row.excluded.get(0)&&row.excluded.length()<=row.gridCount+1);
            require(row.laneMap==null||row.laneMap.n==row.gridCount&&row.laneMap.omitted().equals(row.excluded));
            require(row.target==null||row.target.n==row.gridCount);
            int[] loaded=new int[row.gridCount];
            if(row.gridCount>0)a.validate(row.gridArea);else report.unmapped++;
            for(int j=0;j<row.bands.size();j++){
                Band b=row.bands.get(j);int d=b.gridLane;
                if(row.gridCount>0){
                    require(d>0&&d<=row.gridCount&&!row.excluded.get(d)&&loaded[d-1]==0&&row.gridLaneOf(b.rect)==d);
                    if(row.target!=null)row.target.validate(d,b.rect);
                    loaded[d-1]=j+1;
                }else require(d==0);
                Item m=WholeBlotQuant.measure(a,r,j);
                verify(a,r,j,m);list.add(m);report.boxes++;
                if(!Double.isFinite(m.net))report.blocked++;else if(m.net<=0)report.negative++;
                if(m.clipped>0)report.clipped++;
                if(b.weakProposal)report.weak++;
                if(!m.flags.isEmpty())report.review++;
                if(row.gridCount==0)report.slots.add(new Slot(r+1,j+1,0,false,m));
            }
            BlotShift shifts=new BlotShift(a,r,list);
            report.trials.put(r+1,shifts);report.sensitive+=shifts.sensitive;report.partial+=shifts.incomplete;
            for(int i=0;i<loaded.length;i++){
                int p=loaded[i];boolean exclude=row.excluded.get(i+1);
                report.slots.add(new Slot(r+1,p,i+1,exclude,p==0?null:list.get(p-1)));
                if(exclude)report.excluded++;else if(p==0)report.omitted++;
            }
        }
        check(report.rows>0,"请先勾选已核对的行");return report;
    }
    String summary(){
        return "勾选 "+rows+" 行，共 "+boxes+" 个带框，"+review+" 个带框有质控提示。"+
            "\n常规净积分留空 "+blocked+"，非正 "+negative+"，含位深极值 "+clipped+"，保留弱峰 "+weak+"。"+
            "\n"+BlotShift.summary(sensitive,partial)+" 试移不改变读数和比值。"+
            (excluded+omitted==0?"":"\n上样表排除 "+excluded+" 道，另有 "+omitted+" 道未测。均不填零。")+
            (unmapped==0?"":"\n"+unmapped+" 行无上样表编号。请按原图核对位置和样本号。");
    }
}
