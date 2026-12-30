package lens;

import ij.gui.Roi;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Transactions shared by the large preview and the native Fiji canvas. */
final class BandEdits {
    private BandEdits(){}
    static int count(Analysis a){return a==null||!a.wb()||a.wbPlaceholder()?0:a.p.rows*a.p.lanes;}
    static void check(boolean test,String why){if(!test)throw new IllegalArgumentException(why);}
    static void valid(Analysis a,Rectangle r){
        check(r!=null&&r.width>=2&&r.height>=2&&r.width<=50000&&r.height<=50000,"框太小，请拉开至少 2 像素");
        check(new Rectangle(0,0,a.gray.getWidth(),a.gray.getHeight()).contains(r),"请在图内调整");
    }
    static void commit(Analysis a,String log,Runnable edit){
        check(a!=null&&a.wb(),"请先打开 WB 图");
        a.saveUndo();
        try{
            edit.run();a.manualBands=true;a.compute();a.needsReview=true;a.events.add(log);
        }catch(RuntimeException ex){a.undo();throw ex;}
    }
    static void replace(Analysis a,HorizontalBands.Plan plan,Rectangle where){
        check(plan!=null&&plan.lanes()>0,"未找到可靠的横带，请扩大范围，保留上下背景");
        commit(a,"重新定位 "+(where==null?"全图":where.toString()),()->{
            a.locked.clear();a.rowMoved.clear();
            plan.apply(a);a.p.autoBands=true;
            if(where!=null)a.recognitionWarnings.add("仅检测框选的一排，模板不保存本图坐标");
        });
    }
    static void validatePosition(Analysis a,int k,Rectangle r){
        int n=count(a);
        boolean background=k>=n;
        for(int j=0;j<n;j++){
            Rectangle b=a.regions.get(j).getBounds();
            if(j!=k&&b.intersects(r))
                throw new IllegalArgumentException((background?"背景":"条带")+"不能和 "+a.regions.get(j).getName()+" 重叠");
        }
        if(!background)for(int i=n;i<2*n;i++)if(a.locked.contains(i)&&a.regions.get(i).getBounds().intersects(r))
            throw new IllegalArgumentException("不能与手动背景框重叠，请先移动背景框");
        if(!background&&k>=0){
            int lane=k%a.p.lanes;
            if(lane>0&&r.getCenterX()<=a.regions.get(k-1).getBounds().getCenterX()||
               lane+1<a.p.lanes&&r.getCenterX()>=a.regions.get(k+1).getBounds().getCenterX())
                throw new IllegalArgumentException("请保留泳道左右顺序。要补带可直接在空处拖框");
        }
    }
    static void change(Analysis a,int k,Rectangle r){
        int n=count(a);
        check(k>=0&&k<2*n,"请先点选条带");
        valid(a,r);validatePosition(a,k,r);
        Roi current=a.regions.get(k);
        if(current.getBounds().equals(r))return;
        Roi mark=new Roi(new Rectangle(r));mark.setName(current.getName());
        commit(a,"原图调框并锁定 "+mark.getName()+" "+r,()->{
            a.regions.set(k,mark);a.locked.add(k);a.rowMoved.remove(k);
        });
    }
    static void unlockBackground(Analysis a,int k){
        check(k>=count(a)&&k<2*count(a)&&a.locked.contains(k),"当前使用自动背景");
        commit(a,"恢复自动背景 "+a.regions.get(k).getName(),()->a.locked.remove(k));
    }
    static int append(Analysis a,Rectangle r){
        valid(a,r);
        check(a.p.rows==1,"配对图请先框选一排，再补带，以免错配内参");
        int n=count(a);
        check(n<128,"一排最多 128 条");
        validatePosition(a,-1,r);
        int index=0;
        while(index<n&&a.regions.get(index).getBounds().getCenterX()<r.getCenterX())index++;
        final int at=index;
        commit(a,"手工补带 T"+(at+1)+"，按横坐标重编号 "+r,()->splice(a,at,r));
        return index;
    }
    static int remove(Analysis a,int k){
        int n=count(a);
        check(k>=0&&k<n,"请选择要移除的条带");
        check(a.p.rows==1,"配对图请先框选一排，避免删除后内参错位");
        commit(a,"移除 T"+(k+1)+"，按横坐标重编号",()->splice(a,k,null));
        return Math.min(k,count(a)-1);
    }
    static void splice(Analysis a,int at,Rectangle add){
        int n=count(a),size=n+(add!=null?1:-1);
        List<Roi> before=Analysis.cloneAll(a.regions);
        Set<Integer> locks=new HashSet<>(a.locked),group=new HashSet<>(a.rowMoved);
        a.locked.clear();a.rowMoved.clear();a.recognitionWarnings.clear();
        if(size==0){
            a.recognitionWarnings.add(Analysis.WB_PLACEHOLDER);
            return;
        }
        a.p.lanes=size;
        if(n==0){a.p.boxW=add.width;a.p.boxH=add.height;}
        a.regions.clear();
        for(int row=0;row<2;row++)for(int i=0;i<size;i++){
            int k=i+row*size;
            Roi item;
            if(add!=null&&i==at){
                item=new Roi(new Rectangle(add));if(row==0)a.locked.add(k);
            }else{
                int old=row*n+(i<at?i:add==null?i+1:i-1);
                item=before.get(old);
                if(locks.contains(old))a.locked.add(k);
                if(group.contains(old))a.rowMoved.add(k);
            }
            item.setName((row==1?"BG-":"")+"T"+(i+1));a.regions.add(item);
        }
    }
    static void dismiss(Analysis a,Rectangle gap){
        check(a.gaps.contains(gap),"候选已过期，请重新核对");
        commit(a,"忽略间距提示 "+gap,()->a.gaps.remove(gap));
    }
    static void keep(Analysis a,int k){
        check(a.dividers.containsKey(k),"分界提示已过期，请重新核对");
        commit(a,"按一条保留 T"+(k+1),()->a.locked.add(k));
    }
    static void split(Analysis a,int k,int... seams){
        int n=count(a);
        check(a.p.rows==1&&k>=0&&k<n&&seams.length>0&&n+seams.length<=128,"仅支持单排拆分，总数不超过 128 条");
        check(!a.locked.contains(n+k),"请先将该带背景恢复为自动");
        Rectangle b=a.regions.get(k).getBounds();
        List<Rectangle> boxes=new ArrayList<>();
        int x=b.x;
        for(int i=0;i<=seams.length;i++){
            int to=i==seams.length?b.x+b.width:seams[i];
            Rectangle part=new Rectangle(x,b.y,to-x,b.height);
            valid(a,part);validatePosition(a,k,part);
            boxes.add(part);x=to;
        }
        commit(a,"拆分 T"+(k+1)+" 于 x="+java.util.Arrays.toString(seams)+"，按横坐标重编号",()->{
            Roi r=new Roi(boxes.get(0));r.setName("T"+(k+1));a.regions.set(k,r);
            a.locked.add(k);a.rowMoved.remove(k);
            for(int i=1;i<boxes.size();i++)splice(a,k+i,boxes.get(i));
        });
    }
    static void merge(Analysis a,int left){
        int n=count(a);
        check(a.p.rows==1&&left>=0&&left+1<n,"请选择相邻的两个条带");
        check(!a.locked.contains(n+left)&&!a.locked.contains(n+left+1),"请先将两条带的背景恢复为自动");
        Rectangle r=a.regions.get(left).getBounds().union(a.regions.get(left+1).getBounds());
        valid(a,r);
        for(int i=0;i<n;i++){
            if(i!=left&&i!=left+1)check(!a.regions.get(i).getBounds().intersects(r),"合并会覆盖其他条带");
            if(a.locked.contains(n+i))check(!a.regions.get(n+i).getBounds().intersects(r),"合并会覆盖手动背景");
        }
        commit(a,"合并 T"+(left+1)+" 和 T"+(left+2)+"，按横坐标重编号",()->{
            Roi roi=new Roi(r);roi.setName("T"+(left+1));a.regions.set(left,roi);
            a.locked.add(left);a.rowMoved.remove(left);splice(a,left+1,null);
        });
    }
    /** Change only box sizes. Never discard a manually positioned background. */
    static void uniform(Analysis a,int index){
        int n=count(a);
        check(index>=0&&index<n,"请选择一个条带作为尺寸参照");
        Rectangle model=a.regions.get(index).getBounds();
        List<Roi> proposed=new ArrayList<>();
        for(int i=0;i<n;i++){
            Roi old=a.regions.get(i);Rectangle b=old.getBounds();
            Rectangle next=new Rectangle(HorizontalBands.clamp((int)Math.round(b.getCenterX()-model.width*.5),0,a.gray.getWidth()-model.width),
                HorizontalBands.clamp((int)Math.round(b.getCenterY()-model.height*.5),0,a.gray.getHeight()-model.height),model.width,model.height);
            valid(a,next);
            for(Roi prev:proposed)check(!next.intersects(prev.getBounds()),"会有相邻框重叠，请选较窄的框作为参照");
            for(int j=n;j<2*n;j++)if(a.locked.contains(j))check(!next.intersects(a.regions.get(j).getBounds()),"统一尺寸会碰到手动背景框");
            Roi item=new Roi(next);item.setName(old.getName());proposed.add(item);
        }
        commit(a,"统一尺寸 "+model.width+" × "+model.height+" px，保留各带中心",()->{
            for(int i=0;i<n;i++){a.regions.set(i,proposed.get(i));a.locked.add(i);a.rowMoved.remove(i);}
            a.p.boxW=model.width;a.p.boxH=model.height;
        });
    }
}
