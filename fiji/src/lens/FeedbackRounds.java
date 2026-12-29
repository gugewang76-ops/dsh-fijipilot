package lens;

import java.util.*;

/** Are the saved revisions better prioritized when their whole submission
 * is excluded? Compare within a submission, never between unrelated fields.
 * This is a local ranking guard, not a calibrated estimate of error rates. */
final class FeedbackRounds {
    static final class Item {
        final int round;
        final boolean useful;
        final double before,after;
        Item(int round,boolean useful,double before,double adjustment){
            this.round=round;this.useful=useful;this.before=before;after=before+adjustment;
        }
    }
    static boolean improves(List<Item> data){return report(data).passes();}
    static final class Report {
        int total,rounds,edits,helpful,harmful,comparable,improved,worse;
        boolean enough(){return rounds>=5&&edits>=5&&total-edits>=5&&comparable>=4;}
        boolean passes(){return enough()&&helpful>=2&&helpful>harmful&&improved>=2*worse+2;}
        String detail(){
            String basic=total+" 例 · "+rounds+" 轮 · 修正 "+edits+" · 保留 "+(total-edits);
            if(total==0)return "尚无带轮次的反馈";
            if(!enough())return basic+"\n可对照 "+comparable+" 轮，尚缺"+
                (rounds<5?"反馈轮次":Math.min(edits,total-edits)<5?"修正或保留的例数":"同轮包含修正和保留的记录");
            return basic+"\n逐轮留出 "+comparable+" 轮，改善 "+helpful+"，变差 "+harmful+"，持平 "+(comparable-helpful-harmful)+
                "。成对排序改善 "+half(improved)+"，变差 "+half(worse);
        }
        private String half(int n){return n/2+(n%2==0?"":".5");}
    }
    static Report report(List<Item> data){
        Map<Integer,List<Item>> rounds=new HashMap<>();
        int useful=0;
        for(Item v:data)if(v.round>0){
            rounds.computeIfAbsent(v.round,x->new ArrayList<>()).add(v);
            if(v.useful)useful++;
        }
        Report result=new Report();result.rounds=rounds.size();result.edits=useful;result.total=rounds.values().stream().mapToInt(List::size).sum();
        int helpful=0,harmful=0,comparable=0,improved=0,worse=0;
        for(List<Item> set:rounds.values()){
            int ahead=0,behind=0,terms=0;
            for(Item v:set)if(v.useful)for(Item u:set)if(!u.useful){
                terms++;
                int delta=Double.compare(v.after,u.after)-Double.compare(v.before,u.before);
                ahead+=Math.max(0,delta);behind+=Math.max(0,-delta);
            }
            if(terms>0)comparable++;
            if(ahead>behind)helpful++;
            if(ahead<behind)harmful++;
            improved+=ahead;worse+=behind;
        }
        result.helpful=helpful;result.harmful=harmful;result.comparable=comparable;result.improved=improved;result.worse=worse;
        return result;
    }
}
