package lens;
import java.awt.Rectangle;
import java.util.Objects;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import lens.WholeBlotQuant.Item;

/** A user-initiated comparison on a single band. Only rectangular geometry
 * determines the two-sided proposal; the resulting intensities never rank it. */
final class BlotBalance {
    enum Kind { CURRENT, ORIGINAL, DRAWN, PAIR, UPPER, LOWER }
    static final class Trial {
        final Kind kind;
        final Rectangle above,below;
        final int gap;
        final Item value;
        final String issue;
        Trial(Kind kind,Rectangle top,Rectangle bottom,int gap,Item item,String issue){
            this.kind=kind;above=copy(top);below=copy(bottom);this.gap=gap;value=item;this.issue=issue;
        }
        boolean available(){return value!=null&&issue.isEmpty()&&Double.isFinite(value.net);}
        int side(){return kind==Kind.UPPER?-1:kind==Kind.LOWER?1:0;}
        String method(){
            switch(kind){
                case ORIGINAL:return "自动背景";
                case DRAWN:return "手绘单框";
                case PAIR:return "排内双侧";
                case UPPER:return "仅取上侧";
                case LOWER:return "仅取下侧";
                default:return "当前结果";
            }
        }
        String evidence(){
            if(!issue.isEmpty())return issue;
            if(value==null)return "没有可用背景";
            if(side()!=0)return "自动背景 · "+(side()<0?"上":"下")+"侧 "+above.height+" px 高";
            if(value.band.reviewedSide!=0)return "已核定"+(value.band.reviewedSide<0?"上":"下")+"侧背景";
            return value.strips.isEmpty()?"背景不可用":kind==Kind.PAIR?"间距 "+gap+" px · 每侧 "+above.height+" px 高":
                value.strips.size()==2?"两侧背景":value.band.background!=null?"指定单框":"仅单侧背景";
        }
    }
    private static Rectangle copy(Rectangle box){return box==null?null:new Rectangle(box);}
    final Analysis owner;
    final int row,index;
    final Row group;
    final Band original;
    private final Band frozen;
    private final Rectangle hand;
    final Trial current,automatic,manual,upper,lower;
    final int up,down;
    BlotBalance(Analysis a,int row,int index,Rectangle drawn){
        owner=a;this.row=row;this.index=index;group=a.rows.get(row);
        original=group.bands.get(index);frozen=original.copy();hand=copy(drawn);
        Rectangle box=frozen.rect,span=group.gridArea;
        current=calculate(Kind.CURRENT,frozen.background,frozen.lowerBackground,-1);
        automatic=calculate(Kind.ORIGINAL,null,null,-1);
        manual=drawn==null?null:calculate(Kind.DRAWN,drawn,null,-1);
        boolean both=automatic.value.strips.size()==2;
        upper=both?calculate(Kind.UPPER,automatic.value.strips.get(0),null,a.settings.gap):null;
        lower=both?calculate(Kind.LOWER,automatic.value.strips.get(1),null,a.settings.gap):null;
        int top=0,bottom=0;
        if(span!=null&&span.contains(box)){
            top=box.y-span.y;bottom=span.y+span.height-box.y-box.height;
            for(Row r:a.rows)for(Band b:r.bands)if(b!=original){
                Rectangle p=b.rect;
                if(p.x>=box.x+box.width||p.x+p.width<=box.x)continue;
                if(p.y+p.height<=box.y)top=Math.min(top,box.y-p.y-p.height);
                else if(p.y>=box.y+box.height)bottom=Math.min(bottom,p.y-box.y-box.height);
                else{top=bottom=0;}
            }
        }
        up=top;down=bottom;
    }
    private Trial unavailable(int gap,String why){return new Trial(Kind.PAIR,null,null,gap,null,why);}
    Trial pair(int gap){
        check(gap>=1&&gap<=50000,"单框预览的背景间距为 1–50000 px");
        if(group.gridArea==null)return unavailable(gap,"请先框定排并完成逐道复核");
        if(group.frameRisk)return unavailable(gap,"排框边缘有贯穿横线，请手绘背景");
        Rectangle box=frozen.rect;
        if(!group.gridArea.contains(box))return unavailable(gap,"带框越出排框，请先调整");
        int height=Math.min(Math.max(3,(box.height+1)/2),Math.min(up,down)-gap);
        if(height<3||(long)height*box.width<16)return unavailable(gap,"每侧至少 3 行、16 px，空间不足");
        if((long)height*box.width>1000000)return unavailable(gap,"单侧超过 100 万像素");
        Rectangle above=new Rectangle(box.x,box.y-gap-height,box.width,height);
        Rectangle below=new Rectangle(box.x,box.y+box.height+gap,box.width,height);
        return calculate(Kind.PAIR,above,below,gap);
    }
    private Trial calculate(Kind kind,Rectangle top,Rectangle bottom,int gap){
        Analysis view=new Analysis(owner.plane,owner.settings,owner.dark);
        view.printed=owner.printed;view.rows.addAll(owner.rows);
        Row r=group.copy();view.rows.set(row,r);
        Band b=r.bands.get(index);b.setBackground(top,bottom);
        b.reviewedSide=kind==Kind.CURRENT?frozen.reviewedSide:kind==Kind.UPPER?-1:kind==Kind.LOWER?1:0;
        if(top!=null)view.validate(top);if(bottom!=null)view.validate(bottom);
        if(bottom!=null)check(valid(r,b),"两侧复核背景宽度、高度或位置不一致");
        Item v=WholeBlotQuant.measure(view,row,index);
        String issue="";
        if(!Double.isFinite(v.net))issue="与条带冲突或没有可用背景";
        else if(kind!=Kind.CURRENT&&(v.backgroundMarked>0||v.marked>0))issue="条带或背景含彩色标记";
        else if(kind==Kind.DRAWN&&v.bgPixels<16)issue="手绘背景不足 16 px";
        else if((kind==Kind.UPPER||kind==Kind.LOWER)&&!validSide(group,b,gap))
            issue=group.frameRisk?"框边有横线，仅作对照":gap<1?"无背景间距，仅作对照":
                top.height<3||v.bgPixels<16||v.bgPixels>1000000?"取样面积不合适，仅作对照":"超出排框，仅作对照";
        return new Trial(kind,top,bottom,gap,v,issue);
    }
    static boolean validSide(Row r,Band b,int gap){
        Rectangle x=b.rect,t=b.background,span=r.gridArea;
        int h=Math.max(2,(x.height+1)/2);
        if(t==null||gap<1||gap>50000||h<3||b.lowerBackground!=null||r.frameRisk||
            Math.abs(b.reviewedSide)!=1||span!=null&&(!span.contains(x)||!span.contains(t)))return false;
        return t.width==x.width&&t.x==x.x&&t.height==h&&t.y==(b.reviewedSide<0?x.y-gap-h:x.y+x.height+gap)
            &&(long)t.height*t.width>=16&&(long)t.height*t.width<=1000000;
    }
    static boolean valid(Row r,Band b){
        Rectangle x=b.rect,t=b.background,u=b.lowerBackground,span=r.gridArea;
        if(t==null||u==null||span==null||r.frameRisk||!span.contains(t)||!span.contains(u)||!span.contains(x))return false;
        int gap=x.y-t.y-t.height;
        return t.width==x.width&&u.width==x.width&&t.x==x.x&&u.x==x.x&&t.height==u.height&&
            t.height>=3&&t.height<=Math.max(3,(x.height+1)/2)&&gap>=1&&gap<=50000&&
            u.y-x.y-x.height==gap&&(long)t.height*t.width>=16&&(long)t.height*t.width<=1000000;
    }
    private boolean used;
    void apply(Trial trial){
        check(!used&&trial!=null&&trial.kind!=Kind.CURRENT&&trial.available(),"尚未选择可用的背景或已有修改");
        check(row<owner.rows.size()&&owner.rows.get(row)==group&&index<group.bands.size()&&group.bands.get(index)==original&&
            frozen.rect.equals(original.rect)&&frozen.reviewedSide==original.reviewedSide&&Objects.equals(frozen.background,original.background)&&
            Objects.equals(frozen.lowerBackground,original.lowerBackground),"带框或背景已变化，请重新核对");
        BlotBalance fresh=new BlotBalance(owner,row,index,hand);
        Trial check=trial.kind==Kind.DRAWN?fresh.manual:trial.kind==Kind.PAIR?fresh.pair(trial.gap):
            trial.side()<0?fresh.upper:trial.side()>0?fresh.lower:fresh.automatic;
        if(trial.side()!=0)WholeBlot.check(fresh.automatic.value.strips.equals(automatic.value.strips)&&
            fresh.automatic.value.upperNet==automatic.value.upperNet&&fresh.automatic.value.lowerNet==automatic.value.lowerNet,
            "两侧对照值已变化，请重新查看");
        WholeBlot.check(check!=null&&check.available()&&Objects.equals(check.above,trial.above)&&
            Objects.equals(check.below,trial.below)&&check.value.strips.equals(trial.value.strips)&&
            check.value.raw==trial.value.raw&&check.value.bg==trial.value.bg&&check.value.net==trial.value.net,
            "图像或邻道背景已变化，请重新预览");
        original.setBackground(check.above,check.below);original.reviewedSide=check.side();used=true;
        for(Row r:owner.rows)r.include=false;
    }
}
