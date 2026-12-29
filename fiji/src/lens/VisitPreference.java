package lens;

import java.io.*;
import java.util.*;
import static lens.BoundaryAdvisor.Hint;
import static lens.ReviewProfile.Vote;

/** A local comparison of review order, never a decision to apply a contour.
 * One row of history contains the existing 26 cues plus five bounded scores.
 * Keep only a within-round preference between revisions and explicit keeps.
 * Each informative submission carries unit mass, irrespective of its length. */
final class VisitPreference {
    static final int N=31;
    static final int CULTURE=1,TISSUE=2,PROSPC=3,MEMBRANE=4;
    static final double RIDGE=1.5,SCALE=.16,LIMIT=.15;
    static final class Input {
        final int group;
        final float prior;
        final float[] x;
        Input(int group,float prior,float[] features){
            if(group<CULTURE||group>MEMBRANE||!(prior>=-.5&&prior<=1.5)||features.length!=N)
                throw new IllegalArgumentException("排序输入异常");
            this.group=group;this.prior=prior;x=features.clone();
            for(float v:x)if(!(v>=0&&v<=1))throw new IllegalArgumentException("排序特征异常");
            if(x[26]!=ReviewProfile.clip(prior))throw new IllegalArgumentException("初始顺序不符");
        }
        static Input from(Hint q,int domain,double score,double direction){
            float[] f=Arrays.copyOf(q.cue,N);
            f[26]=ReviewProfile.clip(score);f[27]=ReviewProfile.clip(q.visual);
            f[28]=ReviewProfile.clip(direction);f[29]=ReviewProfile.clip(q.evidence[27]);f[30]=ReviewProfile.clip(q.evidence[28]);
            return new Input(domain,(float)score,f);
        }
        static Input read(DataInputStream in,float[] cue)throws IOException{
            int domain=in.readUnsignedByte();if(domain==0)return null;
            float prior=in.readFloat();float[] x=Arrays.copyOf(cue,N);
            for(int j=26;j<N;j++)x[j]=in.readFloat();
            try{return new Input(domain,prior,x);}
            catch(IllegalArgumentException ex){throw new IOException("复核排序记录异常",ex);}
        }
        void write(DataOutputStream out)throws IOException{
            out.writeByte(group);out.writeFloat(prior);
            for(int j=26;j<N;j++)out.writeFloat(x[j]);
        }
    }
    static final class History {
        final List<Input> useful=new ArrayList<>(),keep=new ArrayList<>();
        final double[] center=new double[N],target=new double[N];
        final double[][] normal=new double[N][N];
        boolean mixed(){return !useful.isEmpty()&&!keep.isEmpty();}
        void finish(){
            double n=useful.size()+keep.size();
            for(List<Input> list:Arrays.asList(useful,keep))for(Input s:list)
                for(int j=0;j<N;j++)center[j]+=s.x[j]/n;
            // The two lists are capped by the same 384-row bank. Use moments
            // to avoid constructing a quadratic collection of feature vectors.
            double[] u=new double[N],k=new double[N];
            moments(useful,u);moments(keep,k);
            for(int j=0;j<N;j++){
                target[j]=u[j]-k[j];
                for(int l=0;l<=j;l++)normal[j][l]-=u[j]*k[l]+k[j]*u[l];
            }
        }
        private void moments(List<Input> list,double[] mean){
            for(Input in:list){
                double n=list.size();
                for(int j=0;j<N;j++){
                    double v=in.x[j]/n;
                    mean[j]+=v;
                    for(int l=0;l<=j;l++)normal[j][l]+=v*in.x[l];
                }
            }
        }
    }
    static final class Fit {
        final double[] weight,center;
        Fit(History sum,History except,int n){
            center=new double[N];
            double[][] lower=new double[N][N];weight=new double[N];
            for(int j=0;j<N;j++){
                center[j]=(sum.center[j]-(except==null?0:except.center[j]))/n;
                double y=sum.target[j]-(except==null?0:except.target[j]);
                for(int i=0;i<=j;i++){
                    double v=sum.normal[j][i]-(except==null?0:except.normal[j][i]);
                    if(j==i)v+=RIDGE;
                    for(int k=0;k<i;k++)v-=lower[j][k]*lower[i][k];
                    if(i==j){
                        if(!(v>0&&Double.isFinite(v)))throw new IllegalStateException("复核排序数值异常");
                        lower[j][j]=Math.sqrt(v);
                    }else{
                        lower[j][i]=v/lower[i][i];y-=lower[j][i]*weight[i];
                    }
                }
                weight[j]=y/lower[j][j];
            }
            for(int j=N-1;j>=0;j--){
                for(int l=j+1;l<N;l++)weight[j]-=weight[l]*lower[l][j];
                weight[j]/=lower[j][j];
            }
        }
        double adjustment(Input input){
            double d=0;
            for(int j=0;j<N;j++)d+=(input.x[j]-center[j])*weight[j];
            return Math.max(-LIMIT,Math.min(LIMIT,SCALE*d));
        }
    }
    final int group;
    int accepted,redrawn,rejected,legacy,rounds,mixed,wins,losses,up,down,pairs;
    private Fit fit;
    private boolean unstable;
    VisitPreference(List<Vote> votes,int group){
        this.group=group;
        Map<Integer,History> sessions=new TreeMap<>();
        for(Vote v:votes){
            if(v.input==null||v.round<=0){legacy++;continue;}
            if(v.input.group!=group)continue;
            if(v.choice==0)rejected++;else if(v.choice==1)accepted++;else redrawn++;
            History h=sessions.computeIfAbsent(v.round,k->new History());
            (v.choice==0?h.keep:h.useful).add(v.input);
        }
        rounds=sessions.size();
        List<History> all=new ArrayList<>();
        for(History h:sessions.values())if(h.mixed())all.add(h);
        mixed=all.size();
        if(mixed<5)return;
        History sum=new History();
        for(History h:all){
            h.finish();
            for(int j=0;j<N;j++){
                sum.center[j]+=h.center[j];sum.target[j]+=h.target[j];
                for(int k=0;k<=j;k++)sum.normal[j][k]+=h.normal[j][k];
            }
        }
        // Never use the held-out round in either the fit or the centering.
        for(History h:all){
            Fit held=new Fit(sum,h,mixed-1);
            int changed=0;
            for(Input a:h.useful)for(Input b:h.keep){
                double orig=(double)a.prior-b.prior;
                double test=orig+held.adjustment(a)-held.adjustment(b);
                int diff=sign(test)-sign(orig);
                pairs++;
                if(diff>0)wins++;if(diff<0)losses++;
                changed+=diff;
            }
            if(changed>0)up++;
            if(changed<0)down++;
        }
        if(wins>=2*losses+2&&up>=2&&up>down){
            RoundSignal signal=new RoundSignal(N);
            for(Vote v:votes)if(v.input!=null&&v.input.group==group)signal.add(v.round,v.choice!=0,v.input.x);
            unstable=!signal.passes();
            if(!unstable)fit=new Fit(sum,null,mixed);
        }
    }
    private static int sign(double d){return d>1e-8?1:d< -1e-8?-1:0;}
    boolean active(){return fit!=null;}
    int examples(){return accepted+redrawn+rejected;}
    double adjustment(Input in){return active()&&in!=null&&in.group==group?fit.adjustment(in):0;}
    String state(){return active()?"历史对照通过":mixed<5?"同轮对照不足":unstable?"特征差异未通过打乱对照":"历史排序未稳定改善";}
    String shortNote(){
        return state()+" · 可比较 "+mixed+" 轮"+(mixed<5?"":" · 改善 "+up+" 轮 / 退步 "+down+" 轮");
    }
    String explanation(){
        String text="采纳 "+accepted+"   改画 "+redrawn+"   保留原状 "+rejected+"   共 "+rounds+" 轮。\n"+
          "只比较同轮中“采纳或改画”和“保留原状”的先后。跳过不记，改画只表示这里值得查看。\n";
        if(mixed<5)text+="可比较的反馈只有 "+mixed+" 轮，至少需要 5 轮才检查能否调整。请如实反馈，无需凑数。";
        else text+="逐轮留出 "+mixed+" 轮，比较 "+pairs+" 对。改善 "+wins+" 对，退步 "+losses+
             " 对。整轮改善 "+up+" 次，退步 "+down+" 次。\n"+
             "改善对数需至少为退步对数的两倍再加 2，且至少 2 轮改善，改善轮数超过退步轮数。还需验证多轮特征差异比同轮打乱决定后更一致。";
        if(legacy>0)text+="\n另有 "+legacy+" 条历史决定缺少相同的排序记录，不用于这项检验。";
        return text+"\n轮次按保存的反馈分组，可能来自同一张图。比较的是查看顺序，不能证明分合方向正确。";
    }
}
