package lens;

import ij.ImagePlus;
import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.io.*;
import java.util.*;

/**
 * Learn whether a local interface separates two objects or fragments one.
 * Features are extracted only from boundaries that actually changed between
 * the automatic and the accepted states. Never persist a stroke, ROI or ID.
 */
final class InstanceLearner {
    private static final int MAGIC = 0x46504931; // FPI1
    private static final int REVIEW=0x46504933;
    private static final int OBJECTS=0x46504934,ROUNDS=0x46504935,GROUPED=0x46504936,MEASURED=0x46504937;
    final ReviewProfile reviews=new ReviewProfile();
    final ObjectVotes objects=new ObjectVotes();
    private static final int WITH_VETO=0x46504932;
    private final List<float[]> keepSingle=new ArrayList<>(),keepSeparate=new ArrayList<>();
    private List<List<float[]>> banks(boolean veto){
        return veto?Arrays.asList(splits,merges,keepSingle,keepSeparate):Arrays.asList(splits,merges);
    }
    private static final int DIM = 12, LIMIT = 192, MAX_EDITS = 30;
    private static final boolean SPLIT = true, MERGE = false;

    private final int bits, channel;
    private final List<float[]> splits = new ArrayList<>(), merges = new ArrayList<>();

    private InstanceLearner(int bits, int channel){
        this.bits = bits;
        this.channel = channel;
    }

    private static InstanceLearner read(byte[] payload) throws IOException {
        if(payload == null || payload.length < 16)throw new IOException("缺少分合经验或文件不完整");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
        int magic=in.readInt();if(magic!=MAGIC&&magic!=WITH_VETO&&magic!=REVIEW&&magic!=OBJECTS&&magic!=ROUNDS&&magic!=GROUPED&&magic!=MEASURED)throw new IOException("分合经验格式不兼容");
        int bits = in.readUnsignedShort(), channel = in.readUnsignedShort();
        if((bits != 8 && bits != 16 && bits != 32) || channel < 1 || channel > 1024)
            throw new IOException("分合经验通道或位深异常");
        InstanceLearner model = new InstanceLearner(bits,channel);
        for(List<float[]> bank:model.banks(magic!=MAGIC)){
            int count = in.readInt();
            if(count < 0 || count > LIMIT)throw new IOException("分合样本数异常");
            for(int i=0;i<count;i++){
                float[] a=new float[DIM];
                for(int j=0;j<DIM;j++){
                    a[j]=in.readFloat();
                    if(!Float.isFinite(a[j]) || Math.abs(a[j])>1000)throw new IOException("分合特征异常");
                }
                bank.add(a);
            }
        }
        if(magic==REVIEW)model.reviews.read(in);
        if(magic==GROUPED||magic==MEASURED){
            model.reviews.read(in,true,magic==MEASURED);
            if(magic==MEASURED&&!model.reviews.rich())throw new IOException("复核顺序特征缺失");
            int hasObject=in.readUnsignedByte();
            if(hasObject>1)throw new IOException("单细胞反馈标识无效");
            if(hasObject==1)model.objects.read(in,true);
        }
        if(magic==OBJECTS||magic==ROUNDS){
            int hasBoundary=in.readUnsignedByte();
            if(hasBoundary>1)throw new IOException("单细胞复核标识错误");
            if(hasBoundary==1)model.reviews.read(in);
            model.objects.read(in,magic==ROUNDS);
        }
        if(in.available()!=0 || model.splits.isEmpty() && model.merges.isEmpty() && model.keepSingle.isEmpty() && model.keepSeparate.isEmpty() && model.objects.empty() && model.reviews.empty())
            throw new IOException("分合经验长度异常");
        return model;
    }

    static String report(byte[] data,String key)throws IOException{
        InstanceLearner model=read(data);
        ObjectVotes v=model.objects;v.shore(key.startsWith("if-prospc2-"));
        return "已计入的候选    "+v.order(true).lines()+"\n\n尚未计入的候选    "+v.order(false).lines()+
            "\n\n分合反馈    "+(model.reviews.empty()?"尚无明确反馈":model.reviews.summary().replaceFirst("^ · ",""))+
            "\n\n单细胞核对方法\n每次留出一整轮，只用其他轮学习。比较同一轮需要修正和选择保留的对象，平局计半对。"+
            "至少 5 轮、修正和保留各 5 例、4 轮可成对比较，且改善达到要求才用于新特征。还会在每轮内打乱决定 511 次，若 4 次或以上得到同样或更一致的特征差异，就暂停跨轮排序。"+
            "多轮纠错同时按提交顺序回放，预测每轮时只用更早记录，并核查前几位是否漏掉更多修正。"+
            "每个实验配置最多保留 320 条单细胞记录，优先保留不同轮次和决定。相同特征重记会更新原判断。"+
            "同一图追加反馈可能归入已有轮次。轮次不代表独立样本，排序也不代表识别准确率。"+
            "\n\n只有在新图加载这个版本后，排序才可能改变。可用「只排复核顺序」查看，不会自动修改轮廓。";
    }
    static String describe(byte[] payload) throws IOException {return describe(payload,"");}
    static String describe(byte[] payload,String key) throws IOException {
        InstanceLearner model=read(payload);
        model.objects.shore(key.startsWith("if-prospc2-"));
        return "分开 "+model.splits.size()+" 例，合并 "+model.merges.size()+" 例"+(model.keepSingle.isEmpty()&&model.keepSeparate.isEmpty()?"":"，保留 "+(model.keepSingle.size()+model.keepSeparate.size())+" 例")+model.reviews.summary()+model.objects.summary();
    }

    static byte[] feedback(byte[] previous,Analysis a)throws IOException{
        byte[] next=a.instanceEdits.isEmpty()?previous:learn(previous,a.gray,a.p,a.regions,a.instanceStart,a.instanceEdits);
        if(!a.kept.isEmpty()){
            List<BoundaryAdvisor.Hint> automatic=new ArrayList<>();
            for(BoundaryAdvisor.Hint h:a.kept)if(!h.contrast&&!h.orderOnly)automatic.add(h);
            if(!automatic.isEmpty())next=withNegatives(next,a,automatic);
        }
        InstanceLearner m=forField(next,a);
        int round=m.reviews.submission(a.instanceEdits,a.kept);
        for(InstanceChange edit:a.instanceEdits){
            BoundaryAdvisor.Hint q=edit.hint!=null?edit.hint:edit.original;
            if(q!=null)m.reviews.add(q,edit.hint!=null?1:2,round);
        }
        for(BoundaryAdvisor.Hint q:a.kept)m.reviews.add(q,0,round);
        m.objects.record(a.cellEdits);
        if(a.instanceEdits.isEmpty()&&a.kept.isEmpty()&&a.cellEdits.stream().noneMatch(op->op.origin!=null&&op.origin.features!=null))
            throw new IOException("手绘新增细胞仅用于本图，需核对一个候选或修正分合后才能学习");
        return m.pack();
    }

    byte[] pack() throws IOException {
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(buffer);
        boolean veto=!objects.empty()||!reviews.empty()||!keepSingle.isEmpty()||!keepSeparate.isEmpty();
        out.writeInt(reviews.rich()?MEASURED:!reviews.empty()?GROUPED:!objects.empty()?ROUNDS:veto?WITH_VETO:MAGIC);out.writeShort(bits);out.writeShort(channel);
        for(List<float[]> bank:banks(veto)){
            out.writeInt(bank.size());
            for(float[] a:bank)for(float v:a)out.writeFloat(v);
        }
        if(!reviews.empty()){
            reviews.write(out,true,reviews.rich());out.writeByte(objects.empty()?0:1);
        }else if(!objects.empty())out.writeByte(0);
        if(!objects.empty())objects.write(out);
        out.flush();return buffer.toByteArray();
    }

    private void check(ImagePlus gray,Params p){
        if(gray==null || p==null || bits!=gray.getBitDepth() || channel!=p.channel)
            throw new IllegalArgumentException("分合经验的通道或位深不匹配，请选择相同条件的实验");
    }

    // Unordered descriptors of a touching pair. Scales are fixed tolerances,
    // not statistics estimated from the evaluated fields.
    static float[] features(DenseMerge.Pair pair){
        double[] f=pair.features;
        double low=Math.min(f[12],f[13]),high=Math.max(f[12],f[13]);
        double[] a={
            f[0]/.55, f[2]/.34, f[3]/1.3, f[4]/.28, (f[5]+f[6])/.62,
            f[7]/.22, f[8]/.52, f[9]/.12, (f[10]+f[11])/.54,
            (f[14]+.05)/(.05+.5*(low+high))/.38,
            (high-low)/(.05+high)/.34, f[17]/.24
        };
        float[] x=new float[DIM];
        for(int i=0;i<DIM;i++){
            if(!Double.isFinite(a[i]) || Math.abs(a[i])>1000)return null;
            x[i]=(float)a[i];
        }
        return x;
    }
    private static double distance(float[] x,float[] y){
        double sum=0;
        for(int i=0;i<DIM;i++){double d=x[i]-y[i];sum+=d*d;}
        return Math.sqrt(sum/DIM);
    }
    private static double nearest(float[] x,List<float[]> bank){
        double best=Double.POSITIVE_INFINITY;
        for(float[] example:bank)best=Math.min(best,distance(x,example));
        return best;
    }
    static InstanceLearner forField(byte[] bytes,Analysis a)throws IOException {
        InstanceLearner m=bytes==null?new InstanceLearner(a.gray.getBitDepth(),a.p.channel):read(bytes);
        m.check(a.gray,a.p);
        m.objects.shore(a.cellOutput!=null&&ShoreCells.NAME.equals(a.cellOutput.summary.get("seedAlgorithm")));
        return m;
    }
    static byte[] withNegatives(byte[] bytes,Analysis a,List<BoundaryAdvisor.Hint> rejected)throws IOException{
        InstanceLearner m=forField(bytes,a);
        for(BoundaryAdvisor.Hint h:rejected){
            if(h.contrast)throw new IllegalArgumentException("核分歧反馈仅用于复核队列");
            List<float[]> veto=h.split?m.keepSingle:m.keepSeparate;
            if(nearest(h.vector,veto)<1e-5)continue;
            veto.add(h.vector.clone());
            if(veto.size()>LIMIT)veto.remove(0);
        }
        if(rejected.isEmpty()&&bytes==null)throw new IllegalArgumentException("没有待学习的反馈");
        return m.pack();
    }
    // For advisory ranking only. De-emphasize absolute area, clip single-coordinate
    // outliers and compare dimensionless shapes without changing automatic cutoffs.
    private static double nearby(float[] x,List<float[]> bank){
        double best=Double.POSITIVE_INFINITY;
        for(float[] y:bank){
            double sum=0;
            for(int j=0;j<x.length;j++){
                double z=Math.min(2.0,Math.abs(x[j]-y[j])*(j==0?.24:j==2||j==9?1:.82));
                sum+=z*z;
            }
            best=Math.min(best,Math.sqrt(sum/x.length));
        }
        return best;
    }
    double[] compare(float[] x,boolean split){
        return new double[]{nearby(x,split?splits:merges),nearby(x,split?merges:splits),nearby(x,split?keepSingle:keepSeparate)};
    }
    private double score(DenseMerge.Pair pair,boolean split){
        float[] x=features(pair);
        if(x==null)return -1;
        double same=nearest(x,split?splits:merges);
        if(same>(split?.16:.35))return -1;
        if(nearby(x,split?keepSingle:keepSeparate)<=nearby(x,split?splits:merges)+.06)return -1;
        double opposite=nearest(x,split?merges:splits);
        if(same+.09>=opposite)return -1; // contradictory examples -> abstain
        return 1-same;
    }

    private static int root(int[] links,int k){
        while(links[k]>=0){int j=links[k];if(links[j]>=0)links[k]=links[j];k=j;}
        return k;
    }
    static void closeExcluded(int[] old,int n,int[] now,int m,BitSet left,BitSet right){
        if(left.isEmpty()&&right.isEmpty())return;
        int[] links=new int[n+m+1];Arrays.fill(links,-1);
        for(int p=0;p<old.length;p++){
            if((p&65535)==0)interrupted();
            if(old[p]==0||now[p]==0)continue;
            int i=root(links,old[p]),j=root(links,n+now[p]);
            if(i==j)continue;
            if(links[i]>links[j]){int t=i;i=j;j=t;}
            links[i]+=links[j];links[j]=i;
        }
        BitSet seen=new BitSet();
        for(int i=left.nextSetBit(1);i>=0;i=left.nextSetBit(i+1))seen.set(root(links,i));
        for(int j=right.nextSetBit(1);j>=0;j=right.nextSetBit(j+1))seen.set(root(links,n+j));
        for(int i=1;i<=n;i++)if(seen.get(root(links,i)))left.set(i);
        for(int j=1;j<=m;j++)if(seen.get(root(links,n+j)))right.set(j);
    }
    // Map a label from one partition to its unique parent in another.
    // Ambiguous interfaces after compound edits are not training examples.
    private int changed(DenseSplit objects,int count,int[] ids,int[] other,boolean split,BitSet exclude){
        int[] parent=new int[count+1];
        for(int i=0;i<ids.length;i++){
            int id=ids[i];
            if(id==0)continue;
            if(parent[id]==0)parent[id]=other[i];
            else if(parent[id]!=other[i])parent[id]=-1;
        }
        int changes=0;
        List<float[]> bank=split?splits:merges;
        for(DenseMerge.Pair pair:objects.pairs()){
            if(exclude.get(pair.a)||exclude.get(pair.b)||parent[pair.a]<=0 || parent[pair.a]!=parent[pair.b])continue;
            float[] x=features(pair);
            if(x==null)continue;
            changes++;
            (split?keepSingle:keepSeparate).removeIf(y->distance(x,y)<1e-5);
            if(nearest(x,bank)<1e-5)continue;
            bank.add(x);
            if(bank.size()>LIMIT)bank.remove(0);
        }
        return changes;
    }

    static double floor(ImagePlus gray,Params p,int[] ids){
        ImageProcessor ip=gray.getProcessor();
        double low=p.low;
        // A cut through a flat binary image exactly at the lower threshold
        // still has usable geometry. Only use a fallback on flat foreground.
        boolean brighter=false;
        for(int i=0;i<ids.length;i++)if(ids[i]!=0 && ip.getf(i)>low){brighter=true;break;}
        return brighter ? low : low-1;
    }

    static DenseSplit objects(ImagePlus gray,Params p,int[] ids,Result r){
        ImageProcessor ip=gray.getProcessor();
        double low=floor(gray,p,ids);
        double scale=Double.parseDouble(r.summary.get("roiArea"))/Double.parseDouble(r.summary.get("roiPixels"));
        int minimum=(int)Math.ceil((p.minArea-4*Math.ulp(p.minArea))/scale);
        return new DenseSplit(ip,ids,low,r.rows.size(),minimum);
    }

    static byte[] learn(byte[] previous,ImagePlus gray,Params p,List<Roi> regions,
                        Result initial,List<InstanceChange> edits) throws IOException {
        if(edits==null || edits.isEmpty())throw new IllegalArgumentException("请先手动分开或合并实例，已撤销的操作不参与学习");
        InstanceLearner model=previous==null?new InstanceLearner(gray.getBitDepth(),p.channel):read(previous);
        model.check(gray,p);
        Result accepted=initial;
        for(InstanceChange edit:edits){
            interrupted();
            accepted=edit.apply(gray,p,regions,accepted);
        }
        int[] old=DenseEdit.copy(gray,p,initial),now=DenseEdit.copy(gray,p,accepted);
        // Location-only suggestions are used to learn review order
        // only. Exclude the whole affected component on BOTH partitions,
        // including combinations of a redraw and later manual edits. Other
        // independent manual corrections remain eligible on this image.
        BitSet left=new BitSet(),right=new BitSet();
        for(InstanceChange op:edits){
            BoundaryAdvisor.Hint location=op.hint!=null?op.hint:op.original;
            if(location==null||!location.orderOnly)continue;
            for(int[] side:new int[][]{location.first,location.second})for(int j:side){
                left.set(old[j]);right.set(now[j]);
            }
        }
        closeExcluded(old,initial.rows.size(),now,accepted.rows.size(),left,right);
        int n=model.changed(objects(gray,p,old,initial),initial.rows.size(),old,now,MERGE,left);
        n+=model.changed(objects(gray,p,now,accepted),accepted.rows.size(),now,old,SPLIT,right);
        if(n==0&&left.isEmpty())throw new IllegalArgumentException("没有可学习的净变化。请选接触边至少 3 像素、每侧至少 12 像素、总面积不超过 25000 像素且分界明确的实例");
        // The review votes are attached by feedback() after geometry.
        // Never serialize an empty intermediate model for a review-only edit.
        return n==0?previous:model.pack();
    }

    private static void interrupted(){
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
    }
    private static final class Proposed {
        final int a,b,x,y;
        final DenseSplit.Cut cut;
        final double score;
        Proposed(DenseMerge.Pair pair,DenseSplit.Cut cut,double score){
            this.a=pair.a;this.b=cut==null?pair.b:0;this.cut=cut;
            x=pair.x;y=pair.y;this.score=score;
        }
    }

    private List<Proposed> find(DenseSplit objects,int count,ImagePlus gray,Params p,int[] ids){
        List<Proposed> out=new ArrayList<>();
        if(!merges.isEmpty())for(DenseMerge.Pair pair:objects.pairs()){
            double s=score(pair,MERGE);
            if(s>0)out.add(new Proposed(pair,null,s));
        }
        if(splits.isEmpty())return out;
        int[] divided=ids.clone();
        DenseSplit.Cut[] cuts=new DenseSplit.Cut[count+1];
        int w=gray.getWidth();
        // Build hypothetical boundaries in one scratch label image. Each
        // candidate is scored in precisely the same space as manual edits.
        for(int id=1;id<=count;id++){
            if((id&63)==0)interrupted();
            DenseSplit.Cut cut=objects.candidate(id);
            if(cut==null || !objects.connected(cut))continue;
            cuts[id]=cut;
        }
        for(int i=0;i<ids.length;i++){
            DenseSplit.Cut cut=cuts[ids[i]];
            if(cut!=null && cut.right(i%w,i/w))divided[i]=ids[i]+count;
        }
        double low=floor(gray,p,ids);
        DenseSplit d=new DenseSplit(gray.getProcessor(),divided,low,count*2,1);
        for(DenseMerge.Pair pair:d.pairs()){
            if(pair.a>count || pair.b!=pair.a+count)continue;
            double s=score(pair,SPLIT);
            if(s>0)out.add(new Proposed(pair,cuts[pair.a],s));
        }
        return out;
    }

    static Result apply(byte[] payload,ImagePlus gray,Params p,List<Roi> regions,Result initial) throws IOException {
        InstanceLearner model=read(payload);
        model.check(gray,p);
        int[] ids=DenseEdit.copy(gray,p,initial);
        int count=initial.rows.size();
        DenseSplit objects=objects(gray,p,ids,initial);
        List<Proposed> proposals=model.find(objects,count,gray,p,ids);
        proposals.sort((a,b)->Double.compare(b.score,a.score));
        BitSet touched=new BitSet();
        int nSplit=0,nMerge=0,w=gray.getWidth();
        List<Roi> marks=new ArrayList<>();
        int[] target=new int[count+1];
        DenseSplit.Cut[] cuts=new DenseSplit.Cut[count+1];
        for(Proposed op:proposals){
            if(marks.size()>=MAX_EDITS)break;
            if(touched.get(op.a) || touched.get(op.b))continue;
            if(op.cut==null){
                target[op.b]=op.a;
                touched.set(op.b);nMerge++;
            }else{
                if(count+nSplit>=100000)continue;
                nSplit++;
                target[op.a]=count+nSplit;cuts[op.a]=op.cut;
            }
            touched.set(op.a);
            Roi point=new PointRoi(op.x,op.y);
            point.setName(op.cut==null?"个人经验已合并，请确认同属一个对象":"个人经验已分开，请确认分界");
            marks.add(point);
        }
        for(int i=0;i<ids.length;i++){
            int id=ids[i];
            if(target[id]!=0 && (cuts[id]==null || cuts[id].right(i%w,i/w)))ids[i]=target[id];
        }
        Result result=Engine.recount(gray,p,regions,initial,ids);
        if(result.rows.size()!=count+nSplit-nMerge)throw new IllegalStateException("分合经验产生不连续实例，已放弃预览");
        result.summary.put("learnedSplits",Integer.toString(nSplit));
        result.summary.put("learnedMerges",Integer.toString(nMerge));
        result.suspects.addAll(marks);
        ReviewPins.retain(initial,result,touched);
        result.summary.remove("countReviewZones");
        ReviewPins.recount(result,true);
        result.warnings.removeIf(message->message.startsWith("计数疑点 "));
        if(!marks.isEmpty())result.warnings.add("个人分合经验调整 "+marks.size()+" 处，请先逐处确认");
        if(!result.suspects.isEmpty())result.summary.put("countReviewZones",Integer.toString(result.suspects.size()));
        return result;
    }
}
