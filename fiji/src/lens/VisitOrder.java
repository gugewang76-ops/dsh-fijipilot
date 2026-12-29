package lens;
import java.util.*;
import static lens.BoundaryAdvisor.Hint;

/** Rerank the very same disjoint positions. No edits, deduplication, or increased quota. */
final class VisitOrder {
    static final class Place {
        final VisitPreference history;
        final int before;
        int now;
        final boolean wasLater,protectedFirst,eligible;
        final double baseline,adjustment;
        Place(VisitPreference history,Hint q,int pos){
            this.history=history;before=now=pos;baseline=q.order;wasLater=q.deferred;
            boolean valid=q.sample!=null&&q.sample.group==history.group;
            double protection=history.group==VisitPreference.CULTURE?.73:.50;
            protectedFirst=!wasLater&&(!valid||q.repeat||q.visual>=protection);
            eligible=valid&&!q.veto&&!q.repeat;
            adjustment=eligible?history.adjustment(q.sample):0;
        }
        double value(){return baseline+adjustment;}
        boolean moved(){return before!=now;}
        String movement(){return now<before?"提前":now>before?"后移":"未变";}
        String reason(Hint h){
            if(h.veto)return "相同特征曾保留";
            if(h.repeat)return "相同特征曾修订";
            if(h.sample==null)return "无可比特征";
            if(protectedFirst)return "原图依据较强，保留优先";
            if(!history.active())return history.state();
            if(moved())return "个人排序 · "+movement();
            return "次序未变";
        }
        String log(boolean later){
            return "原序 "+before+(wasLater?" 备查":" 优先")+" → "+now+(later?" 备查":" 优先");
        }
    }
    private static int compare(Hint a,Hint b){
        int c=Double.compare(b.place.value(),a.place.value());
        return c==0?Integer.compare(a.place.before,b.place.before):c;
    }
    static void attach(List<Hint> list,VisitPreference history){
        int slots=0;
        for(int i=0;i<list.size();i++){
            Hint q=list.get(i);
            q.place=new Place(history,q,i+1);
            if(!q.deferred)slots++;
        }
        if(!history.active()||list.size()<2)return;
        // If a contact is already marked by an independent visual check, it
        // stays in the priority group. A prior explicit veto is never promoted.
        Set<Hint> required=Collections.newSetFromMap(new IdentityHashMap<Hint,Boolean>());
        for(Hint q:list)if(q.place.protectedFirst)required.add(q);
        list.sort(VisitOrder::compare);
        for(Hint q:list){
            if(required.size()>=slots)break;
            if(q.place.eligible)required.add(q);
        }
        if(required.size()!=slots)throw new IllegalStateException("优先复核数变化，请重新查找");
        for(Hint q:list){
            q.deferred=!required.contains(q);
            if(q.deferred!=q.place.wasLater){
                String t=q.prompt;
                if(t.startsWith("优先")||t.startsWith("备查"))t=t.substring(2);
                q.prompt=(q.deferred?"备查":"优先")+t;
            }
        }
        // Stable grouping preserves the comparison order within both groups.
        list.sort(Comparator.comparingInt(q->q.deferred?1:0));
        for(int i=0;i<list.size();i++){
            Hint q=list.get(i);Place p=q.place;p.now=i+1;
            q.order=p.value();
            if(p.moved())q.prompt+=" · "+p.log(q.deferred);
        }
    }
    static int changes(List<Hint> queue){
        int n=0;for(Hint q:queue)if(q.place!=null&&q.place.moved())n++;return n;
    }
    static String summary(List<Hint> queue){
        if(queue.isEmpty()||queue.get(0).place==null)return "";
        VisitPreference profile=queue.get(0).place.history;
        return profile.state()+" · "+(profile.active()?"同一清单中 "+changes(queue)+" 处次序改变":"保持初始顺序");
    }
}