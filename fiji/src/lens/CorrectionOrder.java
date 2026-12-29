package lens;

import java.util.*;
import lens.ObjectVotes.Example;

/** Guarded ranking of explicit edits, separately for counted and omitted objects.
 * A submission contributes one mean pairwise loss, irrespective of cell density.
 * No target is inferred from an image, a skip or an unreviewed suggestion. */
final class CorrectionOrder {
    private static final int D=17;
    private static final double SCALE=3, RIDGE=1.5;
    static final class Round {
        final List<Example> items=new ArrayList<>();
        final double[][] moment=new double[D][D+1];
        final double[] mid=new double[D];
        int pairs;
        void prepare(){
            double[] delta=new double[D];
            for(Example a:items)if(a.changed())for(Example b:items)if(!b.changed()){
                // Fit only the part the original rank has not already explained.
                double target=Math.max(-.18,Math.min(.48,.24-(a.prior-b.prior)));
                for(int i=0;i<D;i++){
                    delta[i]=SCALE*(a.x[i]-b.x[i]);mid[i]+=.5*(a.x[i]+b.x[i]);
                }
                for(int i=0;i<D;i++){
                    for(int j=0;j<D;j++)moment[i][j]+=delta[i]*delta[j];
                    moment[i][D]+=delta[i]*target;
                }
                pairs++;
            }
            if(pairs>0)for(int i=0;i<D;i++){
                for(int j=0;j<=D;j++)moment[i][j]/=pairs;
                mid[i]/=pairs;
            }
        }
    }
    static final class Fit {
        final double[] center=new double[D],weight=new double[D];
        int count;
        Fit(List<Round> rounds,int limit,int skip){
            double[][] x=new double[D][D+1];
            for(int k=0;k<limit;k++)if(k!=skip){
                Round r=rounds.get(k);if(r.pairs==0)continue;
                count++;
                for(int i=0;i<D;i++){
                    center[i]+=r.mid[i];
                    for(int j=0;j<=D;j++)x[i][j]+=r.moment[i][j];
                }
            }
            if(count==0)return;
            for(int i=0;i<D;i++){
                center[i]/=count;
                x[i][i]+=RIDGE;
            }
            // The normal equations are positive definite after regularization.
            for(int i=0;i<D;i++){
                double diagonal=x[i][i];
                if(!(diagonal>0&&Double.isFinite(diagonal)))return;
                for(int j=i+1;j<=D;j++)x[i][j]/=diagonal;
                for(int k=0;k<D;k++)if(k!=i){
                    double z=x[k][i];
                    for(int j=i+1;j<=D;j++)x[k][j]-=z*x[i][j];
                }
            }
            for(int i=0;i<D;i++)weight[i]=x[i][D];
        }
        double adjustment(float[] x){
            double a=0;
            for(int i=0;i<D;i++)a+=weight[i]*SCALE*(x[i]-center[i]);
            if(!Double.isFinite(a))return 0;
            return Math.min(.12,Math.max(-.06,a));
        }
    }
    // Fractional credit for a tie at the boundary of the first three places.
    static double top(List<FeedbackRounds.Item> set,boolean after){
        if(set.isEmpty())return 0;
        ArrayList<FeedbackRounds.Item> ordered=new ArrayList<>(set);
        ordered.sort((a,b)->Double.compare(after?b.after:b.before,after?a.after:a.before));
        int n=Math.min(3,(ordered.size()+1)/2);
        double cut=after?ordered.get(n-1).after:ordered.get(n-1).before;
        int taken=0,hit=0,ties=0,tiedHits=0;
        for(FeedbackRounds.Item v:ordered){
            double score=after?v.after:v.before;
            if(score>cut){taken++;if(v.useful)hit++;}
            else if(score==cut){ties++;if(v.useful)tiedHits++;}
        }
        return hit+tiedHits*(double)(n-taken)/Math.max(1,ties);
    }
    final FeedbackRounds.Report held,forward;
    final double first,latest;
    final Fit model;
    CorrectionOrder(List<Example> data){
        TreeMap<Integer,Round> groups=new TreeMap<>();
        for(Example v:data)groups.computeIfAbsent(v.round,k->new Round()).items.add(v);
        List<Round> rounds=new ArrayList<>(groups.values());
        for(Round r:rounds)r.prepare();
        ArrayList<FeedbackRounds.Item> all=new ArrayList<>(),past=new ArrayList<>();
        double diff=0,next=0;
        for(int k=0;k<rounds.size();k++){
            Round r=rounds.get(k);
            Fit hold=new Fit(rounds,rounds.size(),k);
            Fit recent=new Fit(rounds,k,-1);
            ArrayList<FeedbackRounds.Item> a=new ArrayList<>(),b=new ArrayList<>();
            for(Example v:r.items){
                a.add(new FeedbackRounds.Item(v.round,v.changed(),v.prior,hold.adjustment(v.x)));
                if(recent.count>=3)b.add(new FeedbackRounds.Item(v.round,v.changed(),v.prior,recent.adjustment(v.x)));
            }
            diff+=top(a,true)-top(a,false);next+=top(b,true)-top(b,false);
            all.addAll(a);past.addAll(b);
        }
        held=FeedbackRounds.report(all);forward=FeedbackRounds.report(past);
        first=diff;latest=next;
        model=held.passes()&&first>=-1.e-8&&latest>=-1.e-8&&forward.comparable>=2&&
            forward.helpful>forward.harmful&&forward.improved>forward.worse?
            new Fit(rounds,rounds.size(),-1):null;
    }
    boolean improvedOver(FeedbackRounds.Report old){
        return model!=null&&(!old.passes()||held.improved-held.worse>old.improved-old.worse+2&&held.harmful<=old.harmful);
    }
    String detail(){
        return held.detail()+"\n按原提交顺序回放 "+forward.comparable+" 轮，改善 "+forward.helpful+"，变差 "+forward.harmful+
            "。每轮先看前半组，最多 3 个，累计多找到 "+String.format(Locale.ROOT,"%.1f",Math.max(0,latest))+" 个需修改对象（并列按比例计）";
    }
}
