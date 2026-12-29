package lens;

import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import lens.WholeBlotQuant.Item;

/**
 * Sensitivity of conventional net integration to a small translation of one
 * complete row.  This is a numerical stress test, not an uncertainty interval.
 * Other rows and hand-picked background boxes stay fixed.  Never change the
 * actual band positions, trial status, QC used for ratios or training data.
 */
final class BlotShift {
    static final int STEP=2;
    static final double LIMIT=.15;
    static final class Trial {
        private static final String[] LABELS={"右","下","左","上"};
        final double base;
        final double[] net={Double.NaN,Double.NaN,Double.NaN,Double.NaN};
        final String[] reason=new String[4];
        double max=Double.NaN;
        int worst=-1,valid;
        Trial(Item item){base=item.net;}
        void note(int i,double value,String problem){
            if(!problem.isEmpty()){reason[i]=problem;return;}
            double delta=Math.abs((value-base)/base);
            if(!Double.isFinite(delta)){reason[i]="变化超量程";return;}
            net[i]=value;valid++;
            if(worst<0||delta>max){max=delta;worst=i;}
        }
        boolean sensitive(){return valid>0&&max>LIMIT;}
        String state(){
            if(!Double.isFinite(base)||base<=0)return "no_baseline";
            if(sensitive())return valid<4?"sensitive_partial":"sensitive";
            return valid<4?"incomplete":"within_limit";
        }
        String percent(){
            return valid==0?"未比较":max>99.99?">9999%":String.format(Locale.ROOT,"%.1f%%",100*max);
        }
        String direction(){return worst<0?"":LABELS[worst];}
        String notes(){
            StringJoiner j=new StringJoiner(" / ");
            if(!Double.isFinite(base))return "常规净积分不可用";
            if(base<=0)return "净积分非正，未计算相对变化";
            if(sensitive())j.add("变化超过 15%，检查带边缘和背景");
            for(int i=0;i<4;i++)if(reason[i]!=null)j.add(LABELS[i]+reason[i]);
            return j.toString();
        }
        String label(){
            return "整排试移 "+STEP+" px · "+(valid==0?"未比较":"最大变化 "+percent()+"（向"+direction()+"，有效 "+valid+"/4）")+
                (notes().isEmpty()?"":" · "+notes());
        }
    }
    final Trial[] lanes;
    int sensitive,incomplete;
    BlotShift(Analysis a,int r,List<Item> measured){
        Row original=a.rows.get(r);
        int n=original.bands.size();lanes=new Trial[n];
        check(measured.size()==n,"带框数已更改，请重新试算");
        for(int j=0;j<n;j++){
            Item q=measured.get(j);
            check(q.band==original.bands.get(j)&&q.row==r+1&&q.lane==j+1,"本排位置已改变，无法比较");
            lanes[j]=new Trial(q);
        }
        // The row, its rectangles and backgrounds are copies. Other rows are only
        // read by the same collision tests used by the normal integrator.
        Analysis tmp=new Analysis(a.plane,a.settings,a.dark);
        tmp.rows.addAll(a.rows);
        Rectangle extent=new Rectangle(a.plane.getWidth(),a.plane.getHeight());
        for(int i=0;i<4;i++){
            int dx=i==0?STEP:i==2?-STEP:0,dy=i==1?STEP:i==3?-STEP:0;
            Row shifted=original.copy();tmp.rows.set(r,shifted);
            for(Band b:shifted.bands)b.rect.translate(dx,dy);
            for(int j=0;j<n;j++){
                Trial t=lanes[j];
                if(!Double.isFinite(t.base)||t.base<=0)continue;
                Rectangle b=shifted.bands.get(j).rect;
                if(!extent.contains(b)){t.reason[i]="越界";continue;}
                if(shifted.gridCount>0&&shifted.gridLaneOf(b)!=shifted.bands.get(j).gridLane){
                    t.reason[i]="越过泳道中心范围";continue;
                }
                try{
                    Item candidate=WholeBlotQuant.conventional(tmp,r,j);
                    String why=!Double.isFinite(candidate.net)?"冲突或背景不可用":
                        candidate.strips.size()!=measured.get(j).strips.size()?"背景侧数改变":"";
                    if(why.isEmpty()&&candidate.band.background==null){
                        for(int k=0;k<candidate.strips.size();k++){
                            Rectangle moved=new Rectangle(measured.get(j).strips.get(k));
                            moved.translate(dx,dy);
                            if(!moved.equals(candidate.strips.get(k))){why="背景侧改变";break;}
                        }
                    }
                    t.note(i,candidate.net,why);
                }catch(IllegalArgumentException ex){
                    // A shifted band may encounter an invalid float just outside the original box.
                    t.reason[i]="无法试算";
                }
            }
        }
        for(Trial t:lanes){if(t.valid<4)incomplete++;if(t.sensitive())sensitive++;}
    }
    static BlotShift inspect(Analysis a,int r){
        List<Item> m=new ArrayList<>();
        for(int j=0;j<a.rows.get(r).bands.size();j++)m.add(WholeBlotQuant.conventional(a,r,j));
        return new BlotShift(a,r,m);
    }
    int next(int current){
        int n=lanes.length;
        for(int i=1;i<=n;i++){
            int k=(current+i)%n;
            if(lanes[k].sensitive()||lanes[k].valid<4)return k;
        }
        return -1;
    }
    static String summary(int risks,int incomplete){
        return "整排试移 "+STEP+" px · "+risks+" 框净积分变化 >15%，"+incomplete+" 框未能完整比较（可重叠）。";
    }
}
