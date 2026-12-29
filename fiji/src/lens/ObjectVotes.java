package lens;

import java.io.*;
import java.util.*;

/** Optional, bounded per-experiment preferences. They only affect review order. */
final class ObjectVotes {
    private static final int D=17,MAX=320,COUNTED=4,OMITTED=8;
    static final double NOTICE=.095;
    static final class Example {
        final int decision,state,round;
        final float prior;
        final float[] x;
        Example(int kind,float[] features,int batch,float base){
            decision=kind&3;state=kind&~3;x=features.clone();round=batch;prior=base;
        }
        boolean changed(){return decision==2||(decision==1)!=(state==COUNTED);}
    }
    final List<Example> bank=new ArrayList<>();
    boolean empty(){return bank.isEmpty();}
    boolean active(){for(Example v:bank)if(v.state!=0)return true;return false;}
    String summary(){
        if(empty())return "";
        int[] n=new int[3];int old=0;for(Example e:bank){if(e.state==0)old++;else n[e.decision]++;}
        return " · 单细胞纳入 "+n[1]+"，改画 "+n[2]+"，排除 "+n[0]+(old==0?"":"（未标原状态的 "+old+" 例不参与排序）")+" · "+policy();
    }
    static float[] features(double[] raw){
        if(raw.length!=D)throw new IllegalArgumentException("细胞特征缺失");
        float[] f=new float[D];
        for(int i=0;i<D;i++){
            double v=raw[i];
            if(i>=1&&i<=7)v=Math.log1p(v)/9;
            if(i==8)v=(v+2)/9;
            if(i==9)v/=1.5;
            if(i==10)v/=18;
            if(i==11)v/=3;
            if(i==12)v/=6;
            if(i==13)v=(v+8)/10;
            f[i]=ReviewProfile.clip(v);
        }
        return f;
    }
    // A round is a local ordinal of a single feedback submission. It contains no
    // coordinates or file identifier. Re-saving an old example retains its round.
    private CellOrder counted,omitted;
    private boolean shore;
    void shore(boolean enable){
        if(shore!=enable){shore=enable;counted=omitted=null;}
    }
    void add(CellCheck.Edit op){record(Collections.singletonList(op));}
    void record(List<CellCheck.Edit> edits){
        if(edits.isEmpty())return;
        int next=1;
        for(Example v:bank)next=Math.max(next,v.round+1);
        // Re-submitting an image with additional feedback is not an independent round.
        int priorRound=0;
        for(CellCheck.Edit op:edits)if(op.origin!=null&&op.origin.features!=null){
            int state=op.origin.id>0?COUNTED:OMITTED;
            for(Example v:bank)if(v.state==state&&v.round>0&&Arrays.equals(v.x,op.origin.features)){
                priorRound=v.round;break;
            }
            if(priorRound>0)break;
        }
        if(priorRound>0)next=priorRound;
        for(CellCheck.Edit op:edits){
            if(op.origin==null||op.origin.features==null)continue;
            int state=op.origin.id>0?COUNTED:OMITTED;
            int kind=state|op.choice;
            float prior=ReviewProfile.clip(op.origin.id>0?1-op.origin.reviewRank:op.origin.reviewRank);
            int at=-1;
            for(int i=0;i<bank.size();i++){
                Example v=bank.get(i);
                if(v.state==state&&Arrays.equals(v.x,op.origin.features)){at=i;break;}
            }
            if(at>=0){
                Example old=bank.get(at);
                bank.set(at,new Example(kind,old.x,old.round,old.prior));
            }else{
                bank.add(new Example(kind,op.origin.features,next,prior));
                if(bank.size()>MAX)balance();
            }
        }
        counted=omitted=null;
    }
    // A dense image should not evict the preceding feedback rounds by itself.
    // At capacity, reduce the most populous round and its largest decision group.
    // The deterministic tie break preserves repeated submissions when possible.
    private void balance(){
        Map<Integer,Integer> count=new TreeMap<>();
        for(Example e:bank)count.merge(e.round,1,Integer::sum);
        int chosen=-1,largest=0;
        for(Map.Entry<Integer,Integer> v:count.entrySet())if(v.getValue()>largest){
            largest=v.getValue();chosen=v.getKey();
        }
        if(largest<=2){bank.remove(0);return;}
        int[] groups=new int[12];
        for(Example e:bank)if(e.round==chosen)groups[e.state|e.decision]++;
        int at=-1,most=0,hash=0;
        for(int i=0;i<bank.size();i++){
            Example e=bank.get(i);if(e.round!=chosen)continue;
            int n=groups[e.state|e.decision],h=Arrays.hashCode(e.x);
            if(n>most||n==most&&h>hash){most=n;hash=h;at=i;}
        }
        bank.remove(at);
    }
    void write(DataOutputStream out)throws IOException{
        out.writeInt(bank.size());
        for(Example v:bank){
            out.writeByte(v.decision|v.state);
            for(float value:v.x)out.writeFloat(value);
            out.writeInt(v.round);out.writeFloat(v.prior);
        }
    }
    void read(DataInputStream in)throws IOException{read(in,true);}
    void read(DataInputStream in,boolean grouped)throws IOException{
        int n=in.readInt();if(n<=0||n>MAX)throw new IOException("单细胞经验数量不符");
        for(int i=0;i<n;i++){
            int k=in.readUnsignedByte();if((k&3)==3||k>10)throw new IOException("无效的单细胞反馈");
            float[] f=new float[D];
            for(int j=0;j<D;j++){
                f[j]=in.readFloat();
                if(!(f[j]>=0&&f[j]<=1))throw new IOException("单细胞经验损坏");
            }
            int round=grouped?in.readInt():0;
            float prior=grouped?in.readFloat():0;
            if(round<0||round>100000000||!(prior>=0&&prior<=1)||(grouped&&k>2&&round==0))
                throw new IOException("单细胞反馈批次异常");
            bank.add(new Example(k,f,round,prior));
        }
        counted=omitted=null;
    }
    /** Never infer an action from the number of confirmations alone. Hold out
     * each submission as a group. Only allow transfer for a state if, within
     * multiple withheld groups, the order puts more true user revisions ahead
     * of confirmations than the original ranking did. One-sided or contradictory
     * histories only affect exact repeat encounters, never promote new regions. */
    CellOrder order(boolean included){
        if(included){
            if(counted==null)counted=new CellOrder(this,COUNTED,shore);
            return counted;
        }
        if(omitted==null)omitted=new CellOrder(this,OMITTED,shore);
        return omitted;
    }
    boolean canTransfer(boolean included){return order(included).active();}
    String policy(){
        if(!active())return "无可用的单细胞反馈";
        boolean a=canTransfer(true),b=canTransfer(false);
        if(order(true).rule!=null||order(false).rule!=null||order(true).personal!=null||order(false).personal!=null)
            return "已计入 · "+order(true).status()+"。查漏 · "+order(false).status();
        if(!a&&!b)return "历史对照不足或没有改善，仅匹配相同特征";
        return "历史复核支持相似对象排序（"+(a&&b?"两类":a?"已计入":"可能漏检")+"）";
    }
    double adjustment(CellCheck q){
        if(q.features==null||bank.isEmpty())return 0;
        int state=q.id>0?COUNTED:OMITTED;
        if(!canTransfer(q.id>0)){
            for(Example e:bank)if(e.state==state&&Arrays.equals(q.features,e.x))return e.changed()?.11:-.05;
            return 0;
        }
        CellOrder plan=order(q.id>0);
        if(plan.personal!=null)return plan.personal.model.adjustment(q.features);
        return plan.rule==null?evaluate(q.features,state,-1):plan.rule.adjustment(q.features);
    }
    double evaluate(float[] x,int state,int exclude){
        int count=0,changes=0;
        double revised=0,total=0;
        for(Example e:bank){
            if(e.state!=state||e.round==exclude||e.round==0)continue;
            boolean change=e.changed();
            count++;if(change)changes++;
            double d=0;
            for(int k=0;k<D&&d<=.55;k++){
                double dx=x[k]-e.x[k];d+=dx*dx;
            }
            if(d>.55)continue;
            double w=Math.exp(-12*d);
            if(change)revised+=w;
            total+=w;
        }
        if(total==0)return 0;
        double baseline=(changes+1.)/(count+2.);
        double balance=Math.min(changes,count-changes)/(double)count;
        double bias=(revised-total*baseline)/(.85+total);
        double vote=(1.55*revised-.55*total)/(.85+total);
        return Math.max(-.06,Math.min(.12,(.025+.32*balance)*vote+.12*bias));
    }
}
