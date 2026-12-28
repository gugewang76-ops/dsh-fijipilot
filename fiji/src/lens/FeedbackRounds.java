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
    static boolean improves(List<Item> data){
        Map<Integer,List<Item>> rounds=new HashMap<>();
        int useful=0;
        for(Item v:data)if(v.round>0){
            rounds.computeIfAbsent(v.round,x->new ArrayList<>()).add(v);
            if(v.useful)useful++;
        }
        if(rounds.size()<5||useful<5||data.size()-useful<5)return false;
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
        return comparable>=4&&helpful>=2&&helpful>harmful&&improved>=2*worse+2;
    }
}
