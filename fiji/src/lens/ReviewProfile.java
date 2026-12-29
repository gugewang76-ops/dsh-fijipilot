package lens;
import ij.process.ImageProcessor;
import java.io.*;
import java.util.*;

/** The queue is a decision aid, separate from the legacy edit matcher.
 * Save feature vectors only. No image IDs, coordinates, filenames, or raw pixel patches. */
final class ReviewProfile {
    private static final int DIM=26,MAX=384;
    static final class Vote{
        final boolean split;final int choice,round;final float[] f;final float prior;
        final VisitPreference.Input input;
        Vote(boolean s,int c,float[] f,int group,float base,VisitPreference.Input in){
            split=s;choice=c;this.f=f.clone();round=group;prior=base;input=in;
        }
    }
    private final ArrayList<Vote> rows=new ArrayList<>();
    private final Boolean[] verified=new Boolean[2];
    boolean empty(){return rows.isEmpty();}
    int family(){for(Vote v:rows)if(v.input!=null)return v.input.group;return 0;}
    VisitPreference compare(int family){return new VisitPreference(rows,family);}
    boolean rich(){return family()!=0;}
    String summary(){
        if(empty())return "";
        Set<Integer> groups=new HashSet<>();
        int[] n=new int[3];for(Vote r:rows){n[r.choice]++;if(r.round>0)groups.add(r.round);}
        if(rich())return " · 采纳 "+n[1]+"，改画 "+n[2]+"，拒绝 "+n[0]+" · "+compare(family()).shortNote();
        return " · 复核采纳 "+n[1]+"，改画 "+n[2]+"，拒绝 "+n[0]+" · "+groups.size()+" 轮反馈，"+
            "拆分"+(canTransfer(true)?"可调整近似排序":"只认相同特征")+"，合并"+(canTransfer(false)?"可调整近似排序":"只认相同特征");
    }
    void read(DataInputStream in)throws IOException{read(in,false);}
    void read(DataInputStream in,boolean grouped)throws IOException{read(in,grouped,false);}
    void read(DataInputStream in,boolean grouped,boolean extra)throws IOException{
        int n=in.readInt();
        if(n<1||n>MAX)throw new IOException("复核样本数量异常");
        for(int i=0;i<n;i++){
            int code=in.readUnsignedByte();if(code>5)throw new IOException("复核决定无效");
            float[] f=new float[DIM];
            for(int j=0;j<DIM;j++){float x=in.readFloat();if(!(x>=0&&x<=1))throw new IOException("复核特征异常");f[j]=x;}
            int round=grouped?in.readInt():0;
            float prior=grouped?in.readFloat():0;
            if(round<0||round>100000000||!(prior>=0&&prior<=1))throw new IOException("分合反馈批次异常");
            VisitPreference.Input item=extra?VisitPreference.Input.read(in,f):null;
            if(item!=null&&(round==0||rich()&&item.group!=family()))throw new IOException("复核排序记录的轮次或实验类型不符");
            rows.add(new Vote(code>=3,code%3,f,round,prior,item));
        }
        Arrays.fill(verified,null);
    }
    void write(DataOutputStream out)throws IOException{write(out,false);}
    void write(DataOutputStream out,boolean grouped)throws IOException{write(out,grouped,false);}
    void write(DataOutputStream out,boolean grouped,boolean extra)throws IOException{
        out.writeInt(rows.size());
        for(Vote r:rows){
            out.writeByte(r.choice+(r.split?3:0));for(float f:r.f)out.writeFloat(f);
            if(grouped){out.writeInt(r.round);out.writeFloat(r.prior);}
            if(extra){if(r.input==null)out.writeByte(0);else r.input.write(out);}
        }
    }
    private Vote find(BoundaryAdvisor.Hint q){
        if(q!=null&&q.cue!=null)for(Vote v:rows)if(q.split==v.split&&Arrays.equals(v.f,q.cue))return v;
        return null;
    }
    int submission(List<InstanceChange> edits,List<BoundaryAdvisor.Hint> keep){
        // Merging a partial re-submission into the previous group avoids
        // counting the original decisions as new supporting evidence.
        for(InstanceChange op:edits){
            Vote v=find(op.hint!=null?op.hint:op.original);
            if(v!=null&&v.round>0)return v.round;
        }
        for(BoundaryAdvisor.Hint q:keep){
            Vote v=find(q);if(v!=null&&v.round>0)return v.round;
        }
        int next=1;
        for(Vote v:rows)next=Math.max(next,v.round+1);
        return next;
    }
    void add(BoundaryAdvisor.Hint q,int c){add(q,c,0);}
    void add(BoundaryAdvisor.Hint q,int c,int round){
        if(q.cue==null)return;
        if(c<0||c>2||q.cue.length!=DIM||round<0||round>100000000)throw new IllegalArgumentException("复核特征不符");
        for(float x:q.cue)if(!(x>=0&&x<=1))throw new IllegalArgumentException("复核特征异常");
        Arrays.fill(verified,null);
        VisitPreference.Input item=round>0?q.sample:null;
        if(item!=null){
            if(rich()&&item.group!=family())throw new IllegalArgumentException("复核排序记录不属于同一类实验");
            for(int i=0;i<DIM;i++)if(item.x[i]!=q.cue[i])throw new IllegalArgumentException("复核特征已变化");
        }
        Vote v=find(q);
        if(v!=null){
            if(c!=v.choice)rows.set(rows.indexOf(v),new Vote(q.split,c,q.cue,v.round,v.prior,v.input));
            return;
        }
        if(rows.size()==MAX)rows.remove(0);
        rows.add(new Vote(q.split,c,q.cue,round,clip(q.visual<0?q.score:q.visual),item));
    }
    static float clip(double x){return Double.isFinite(x)?(float)Math.max(0,Math.min(1,x)):0;}
    static final class Field{
        final ImageProcessor body;
        final BitSet core;
        final int w;
        final double typical,gate;
        final BitSet side;
        Field(Analysis a,int[] labels){
            body=a.cellPlan==null?a.gray.getProcessor():CellPlan.locator(a,false);
            w=body.getWidth();side=new BitSet(labels.length);
            core=a.cellOutput==null?new BitSet():a.cellOutput.nuclearCore;
            Map<String,String> values=a.cellOutput==null?Collections.<String,String>emptyMap():a.cellOutput.summary;
            if(a.cellPlan!=null&&a.cellPlan.membrane){
                typical=Math.max(8,value(values,"membraneMedianArea",100));
                double low=value(values,"detectorMembraneLow",0);
                gate=Math.max(.00001,low+.4*(value(values,"detectorMembraneHigh",low+1)-low));
            }else{
                typical=Math.max(8,value(values,"seedMedianByArea",100));
                gate=Math.max(.00001,value(values,"seedBodyGate",a.p.low));
            }
        }
        static double value(Map<String,String> m,String key,double d){
            try{double x=Double.parseDouble(m.getOrDefault(key,""));if(Double.isFinite(x))return x;}catch(NumberFormatException ignore){}
            return d;
        }
        final class Piece{
            int nuclei,strong,exposed,shellSignal;
            double sx,sy,sum,x,y;
            final int n;
            Piece(int[] ps){
                n=ps.length;
                for(int i:ps){
                    double f=body.getf(i);sum+=f;
                    if(core.get(i)){nuclei++;sx+=i%w;sy+=i/w;}
                    else {exposed++;if(f>=gate)shellSignal++;}
                    if(f>=gate)strong++;
                    x+=i%w;y+=i/w;
                }
                sum/=n;x/=n;y/=n;
                if(nuclei>0){sx/=nuclei;sy/=nuclei;}
            }
        }
        float[] describe(BoundaryAdvisor.Hint q){
            Piece a=new Piece(q.first),b=new Piece(q.second);
            int n=a.n+b.n,lo=Math.min(a.nuclei,b.nuclei),hi=Math.max(a.nuclei,b.nuclei);
            int border=0,bridged=0;
            for(int i:q.first)side.set(i);
            for(int i:q.second){
                for(int j=0;j<4;j++){
                    int k=j==0?(i%w==0?-1:i-1):j==1?(i%w==w-1?-1:i+1):j==2?i-w:i+w;
                    if(k>=0&&side.get(k)){border++;if(core.get(i)&&core.get(k))bridged++;}
                }
            }
            for(int i:q.first)side.clear(i);
            float[] f=new float[DIM];
            for(int j=0;j<12;j++)f[j]=clip(.5+q.vector[j]*.12-(j==0?.16:.24));
            f[12]=clip(Math.log1p(n/typical)/3);
            f[13]=clip(1.-2.*Math.min(a.n,b.n)/n);
            f[14]=clip(lo/typical);f[15]=clip(hi/(1.5*typical));
            f[16]=clip(lo==0?0:Math.hypot(a.sx-b.sx,a.sy-b.sy)/Math.sqrt(typical)/2.5);
            f[17]=clip(bridged/(double)Math.max(1,border));
            f[18]=clip(lo/(double)Math.max(1,hi));
            f[19]=clip((lo+hi)/(double)n);
            f[20]=clip(Math.min(a.strong/(double)a.n,b.strong/(double)b.n));
            f[21]=clip(Math.max(a.strong/(double)a.n,b.strong/(double)b.n));
            f[22]=clip(Math.min(a.sum,b.sum)/Math.max(.00001,Math.max(a.sum,b.sum)));
            f[23]=clip(Math.min(a.shellSignal/(1.+a.exposed),b.shellSignal/(1.+b.exposed)));
            f[24]=clip((a.sum+b.sum)/(4*gate));
            f[25]=clip(border/Math.sqrt(Math.min(a.n,b.n))/1.8);
            return f;
        }
    }

    // Restrict influence to at most one neighbour per submission. Samples
    // saved without group information can still match exactly, never transfer.
    private double[] votes(boolean split,float[] x,int omit){
        double[] weights=new double[3],ds=new double[7];int[] ys=new int[7],rounds=new int[7];
        Arrays.fill(ds,.061);
        for(Vote v:rows){
            if(v.split!=split||v.round<=0||v.round==omit)continue;
            double d=0;
            for(int j=0;j<DIM;j++){
                double z=v.f[j]-x[j];d+=z*z*(j<12?.55:1.35);
            }
            d/=DIM;
            int k=0;while(k<6&&rounds[k]!=v.round)k++;
            if(d>=ds[k])continue;
            while(k>0&&ds[k-1]>d){ds[k]=ds[k-1];ys[k]=ys[k-1];rounds[k]=rounds[k-1];k--;}
            ds[k]=d;ys[k]=v.choice;rounds[k]=v.round;
        }
        for(int i=0;i<ds.length&&rounds[i]>0;i++)weights[ys[i]]+=Math.exp(-ds[i]*62);
        return weights;
    }
    static double adjust(double[] v){
        double pos=v[1]+v[2];
        return Math.max(-.20,Math.min(.20,(pos-v[0])*.29/(pos+v[0]+1.8)));
    }
    boolean canTransfer(boolean split){
        int i=split?1:0;if(verified[i]!=null)return verified[i];
        List<FeedbackRounds.Item> pairs=new ArrayList<>();
        for(Vote v:rows)if(v.round>0&&v.split==split)
            pairs.add(new FeedbackRounds.Item(v.round,v.choice!=0,v.prior,adjust(votes(split,v.f,v.round))));
        if(!FeedbackRounds.improves(pairs))return verified[i]=false;
        RoundSignal signal=new RoundSignal(DIM);
        for(Vote v:rows)if(v.split==split)signal.add(v.round,v.choice!=0,v.f);
        return verified[i]=signal.passes();
    }
    // A redraw indicates a useful place to visit, not a vote for the proposed contour.
    void assess(BoundaryAdvisor.Hint q,double[] dist,boolean cells){assess(q,dist,cells,false);}
    void assess(BoundaryAdvisor.Hint q,double[] dist,boolean cells,boolean measured){
        Vote exact=find(q);
        boolean transfer=!measured&&canTransfer(q.split);
        double[] v=new double[3];
        if(exact!=null)v[exact.choice]=10;
        else if(transfer)v=votes(q.split,q.cue,0);
        double pos=v[1]+v[2],neg=v[0];
        float[] x=q.cue;
        boolean twin=x[14]>.15&&x[16]>.37&&x[17]<.2;
        boolean bridge=x[17]>.16||x[14]<.08;
        double support=q.split?(twin?.15:bridge?-.13:0):(bridge?.09:twin?-.21:0);
        q.selection=q.score+(cells?support:0);
        q.feedback=adjust(v);
        q.order=q.selection+q.feedback;
        double gate=q.split?.71:x[25]>.8&&x[16]<.38?.60:.69;
        if(q.split&&x[17]>.33&&!twin)gate+=.07;
        if(q.extra&&pos+neg<1.)gate=Math.max(gate,.76);
        q.lightHistory=!transfer;
        q.repeat=exact!=null&&exact.choice!=0;
        q.veto=exact!=null?exact.choice==0:empty()&&dist[2]<1.e-5;
        q.deferred=q.veto||!q.repeat&&(cells&&q.order<gate||neg>pos+.9);
        String evidence=exact!=null?(q.veto?"同特征曾被拒绝":exact.choice==2?"同特征曾改画":"同特征曾采纳"):
            neg>pos+.45?"相似建议曾被拒绝":v[2]>v[1]&&v[2]>.35?"相似位置常需改画":pos>neg+.4?"与你的采纳相近":
            cells&&twin?"两侧有独立核信号":cells&&bridge?"核信号跨界或一侧偏弱":"检查边界";
        q.prompt=(q.deferred?"备查":"优先")+(transfer&&exact==null&&q.feedback!=0?" · 跨轮复核排序":"")+" · "+evidence;
    }
    void clearForControl(){rows.clear();Arrays.fill(verified,null);}
    static boolean worthKeeping(BoundaryAdvisor.Hint q){
        return q.repeat||q.selection>=(q.split?.56:.60);
    }
}
