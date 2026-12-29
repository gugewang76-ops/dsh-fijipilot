package lens;

import java.util.*;
import lens.ObjectVotes.Example;

/** Audit a single decision state independently. Only the opt-in two-channel
 * model defines these six feature meanings. No pixel arrays or source IDs. */
final class CellOrder {
    private static final String[] GROUPS={"触边","弱标记","未见核像素","填充率低","多中心","无中心"};
    private static boolean belongs(float[] x,int j){
        switch(j){
            case 0:return x[6]>0;  // log1p(edge)/9
            case 1:return x[14]<.22;
            case 2:return x[4]==0;
            case 3:return x[11]<.36;
            case 4:return x[7]>.10; // log1p(1)/9 < .10 < log1p(2)/9
            case 5:return x[7]==0;
            default:throw new IllegalArgumentException("无效特征");
        }
    }
    static final class Counts {
        int inside,other;
        double hi,lo;
        void add(Example e,int j){
            double residual=(e.changed()?1.:0.)-e.prior;
            if(belongs(e.x,j)){inside++;hi+=residual;}else{other++;lo+=residual;}
        }
        double effect(){return hi/inside-lo/other;}
    }
    static final class Rule {
        final double[] raise=new double[GROUPS.length];
        boolean active;
        Rule(Map<Integer,Counts[]> rounds,int except){
            for(int j=0;j<raise.length;j++){
                int yes=0,no=0,n=0,support=0;double sum=0;
                for(Map.Entry<Integer,Counts[]> row:rounds.entrySet()){
                    if(row.getKey()==except)continue;
                    Counts v=row.getValue()[j];yes+=v.inside;no+=v.other;
                    if(v.inside==0||v.other==0)continue;
                    double d=v.effect();n++;sum+=d;if(d>.05)support++;
                }
                if(n<3||Math.min(yes,no)<5||support*4<3*n||sum/n<.20)continue;
                raise[j]=Math.min(.12,.20*sum/n);active=true;
            }
        }
        double adjustment(float[] x){
            double v=0;
            for(int j=0;j<raise.length;j++)if(raise[j]>v&&belongs(x,j))v=raise[j];
            return v;
        }
        String names(){
            StringJoiner s=new StringJoiner("、");
            for(int j=0;j<raise.length;j++)if(raise[j]>0)s.add(GROUPS[j]);
            return s.toString();
        }
    }
    final FeedbackRounds.Report similar;
    FeedbackRounds.Report trial;
    Rule rule;
    boolean unstable;
    CorrectionOrder personal;
    CellOrder(ObjectVotes votes,int state,boolean shore){
        List<Example> valid=new ArrayList<>();Set<Integer> ids=new HashSet<>();
        int changes=0;
        for(Example e:votes.bank)if(e.state==state&&e.round>0){
            ids.add(e.round);valid.add(e);if(e.changed())changes++;
        }
        boolean possible=ids.size()>=5&&Math.min(changes,valid.size()-changes)>=5;
        List<FeedbackRounds.Item> pairs=new ArrayList<>();
        for(Example v:valid)pairs.add(new FeedbackRounds.Item(v.round,v.changed(),v.prior,
            possible?votes.evaluate(v.x,state,v.round):0));
        similar=FeedbackRounds.report(pairs);
        if(!similar.enough())return;
        RoundSignal gate=new RoundSignal(17);
        for(Example v:valid)gate.add(v.round,v.changed(),v.x);
        if(!gate.passes()){unstable=true;return;}
        if(shore)tryGroups(valid,pairs);
        if(rule==null){
            CorrectionOrder ranked=new CorrectionOrder(valid);
            if(ranked.improvedOver(similar))personal=ranked;
        }
    }
    private void tryGroups(List<Example> valid,List<FeedbackRounds.Item> pairs){
        Map<Integer,Counts[]> rounds=new TreeMap<>();
        for(Example e:valid){
            Counts[] c=rounds.computeIfAbsent(e.round,k->new Counts[GROUPS.length]);
            for(int j=0;j<c.length;j++){
                if(c[j]==null)c[j]=new Counts();
                c[j].add(e,j);
            }
        }
        Rule candidate=new Rule(rounds,-1);
        if(!candidate.active)return;
        // Relearn group membership effects from scratch for each omitted round.
        // The full fit never supplies weights or a choice of feature to a fold.
        Map<Integer,Rule> folds=new HashMap<>();
        pairs.clear();
        for(Example e:valid){
            Rule t=folds.computeIfAbsent(e.round,k->new Rule(rounds,k));
            pairs.add(new FeedbackRounds.Item(e.round,e.changed(),e.prior,t.adjustment(e.x)));
        }
        trial=FeedbackRounds.report(pairs);
        if(trial.passes())rule=candidate;
    }
    boolean active(){return !unstable&&(personal!=null||rule!=null||similar.passes());}
    String status(){
        return unstable?"各轮特征差异未通过打乱对照，只匹配相同特征":personal!=null?"按多轮纠错提前或后移":rule!=null?"优先查看"+rule.names():similar.passes()?"可调整相似对象的顺序":
            similar.total==0?"未启用":similar.enough()?"改善不足，只匹配相同特征":"证据不足，只匹配相同特征";
    }
    String lines(){return status()+"\n"+(personal!=null?personal.detail():(rule==null?similar:trial).detail());}
}
