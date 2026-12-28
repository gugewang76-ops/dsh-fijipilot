package lens;

import ij.gui.PointRoi;
import java.util.*;

/** Seeded, connected geodesic assignment. Never count a peak alone as a cell. */
final class CellRegions {
    static final class Candidate {
        final int id,x,y;
        final float peak;
        int area,strong,weak,core,touch,edge,interior;
        double logit,depth,alignment,energy,high,inside;
        int out;
        Candidate(int n,int a,int b,float p){id=n;x=a;y=b;peak=p;}
        double[] features(){
            double n=Math.max(1,area);
            return new double[]{peak,area,strong,weak,core,touch,edge,interior,logit/n,depth/n,alignment/n,
                                energy/n,high,inside/n,strong/n,core/n,interior/n};
        }
    }
    final int w,h,nx,ny;
    final float[][] maps;
    final boolean tissue;
    final ArrayList<Candidate> candidates=new ArrayList<>();
    private final int[] label;
    CellRegions(int width,int height,float[][] maps,boolean tissue,int[] labels){
        w=width;h=height;nx=(w+1)/2;ny=(h+1)/2;
        this.maps=maps;this.tissue=tissue;
        label=labels;
        Arrays.fill(label,0);
        candidates.add(null);
    }
    float at(int channel,int x,int y){return CellMap.value(maps[channel],nx,ny,x,y);}
    private float[] smooth(){
        float[] a=maps[2],x=new float[a.length],b=new float[a.length];
        for(int i=0;i<a.length;i++){
            int l=i%nx,r=nx-1-l;
            x[i]=.0625f*(6*a[i]+4*(a[i-Math.min(1,l)]+a[i+Math.min(1,r)])+a[i-Math.min(2,l)]+a[i+Math.min(2,r)]);
        }
        for(int i=0;i<a.length;i++){
            int u=i/nx,v=ny-1-u;
            b[i]=.0625f*(6*x[i]+4*(x[i-Math.min(1,u)*nx]+x[i+Math.min(1,v)*nx])+x[i-Math.min(2,u)*nx]+x[i+Math.min(2,v)*nx]);
        }
        return b;
    }
    private boolean peak(float[] f,int i,int radius){
        int x=i%nx,y=i/nx;
        for(int r=Math.max(0,y-radius);r<=Math.min(ny-1,y+radius);r++){
            for(int c=Math.max(0,x-radius);c<=Math.min(nx-1,x+radius);c++){
                if((x-c)*(x-c)+(y-r)*(y-r)>radius*radius)continue;
                int j=r*nx+c;
                if(f[j]>f[i]||f[j]==f[i]&&j<i)return false;
            }
        }
        return true;
    }
    void grow(int[] queue,BitSet cores,float[] signal,float threshold,float low,float base,
              float gate,float minPeak,int radius){
        float[] smoothed=smooth();
        SeedCells.Heap heap=new SeedCells.Heap(queue);
        for(int j=0;j<smoothed.length;j++){
            if((j&65535)==0)Segments.interrupted();
            if(smoothed[j]<minPeak||maps[0][j]<gate||maps[1][j]<.035f||!peak(smoothed,j,radius))continue;
            if(candidates.size()>100000)throw new IllegalArgumentException("候选过多，请裁剪后重新分析");
            int x=Math.min(w-1,(j%nx)*2+1),y=Math.min(h-1,(j/nx)*2+1),idx=w*y+x;
            Candidate cell=new Candidate(candidates.size(),x,y,smoothed[j]);
            candidates.add(cell);label[idx]=cell.id;heap.offer(idx,0);
        }
        int seen=0;
        float norm=Math.max(.1f,threshold-base);
        while(heap.n>0){
            if((++seen&16383)==0)Segments.interrupted();
            int k=heap.pop(),x=k%w,y=k/w;
            Candidate m=candidates.get(label[k]);
            m.area++;
            float z=at(0,x,y),dep=at(1,x,y),vx=x-m.x+24*at(3,x,y),vy=y-m.y+24*at(4,x,y);
            m.logit+=z;m.depth+=dep;
            m.alignment+=Math.min(48,Math.sqrt(vx*vx+vy*vy));
            if(cores.get(k))m.core++;
            if(x==0||y==0||x==w-1||y==h-1)m.edge++;
            if(signal[k]>=threshold)m.strong++;
            if(signal[k]>=low)m.weak++;
            float normSignal=Math.max(0,(signal[k]-base)/norm);
            m.energy+=Math.min(4,normSignal);
            m.high=Math.max(m.high,normSignal);
            if(dep>.35f)m.interior++;
            m.inside+=at(5,x,y);
            for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                    int next=r*w+c;
                    if(heap.slot[next]<0){if(label[next]!=m.id)m.touch++;continue;}
                    float f=at(0,c,r);
                    if(f<gate)continue;
                    float d=at(1,c,r),edge=at(5,c,r);
                    float dx=c-m.x+24*at(3,c,r),dy=r-m.y+24*at(4,c,r);
                    float mismatch=Math.min(4f,(dx*dx+dy*dy)/200);
                    float penalty=1+.65f*mismatch+Math.max(0,.55f-d)*2+
                                  .5f*Math.max(0,1-f)+.9f*Math.max(0,edge+1.2f);
                    float cost=heap.cost[k]+(c!=x&&r!=y?1.41421356f:1)*penalty;
                    if(cost<=156&&(heap.slot[next]==0||cost<heap.cost[next])){
                        label[next]=m.id;heap.offer(next,cost);
                    }
                }
        }
    }
    // Match the density of the development fields without making a crop switch the
    // threshold abruptly at 60 seeds. Shrink toward the default for small samples.
    static double acceptance(boolean tissue,int count,int width,int height,int stable,int median){
        if(tissue){
            double large=Math.max(0,Math.min(1,(median-1500.)/700.));
            return .4+Math.min(1,stable/8.)*(.35+.21*large-.4);
        }
        double density=count*361920./(width*(double)height);
        return .3-.09*Math.min(1,count/25.)*Math.max(0,Math.min(1,(density-49.)/20.));
    }
    void finish(SeedCells.Output out,int minArea,int typical){
        finish(out,minArea,typical,null);
    }
    void finish(SeedCells.Output out,int minArea,int typical,CellSupport quality){
        if(quality!=null&&tissue)throw new IllegalArgumentException("组织模型不适用培养细胞复核规则");
        EvidenceForest support=quality==null?null:new EvidenceForest("culture-support.bin",CellSupport.DIM);
        if(quality!=null)out.summary.put("seedReviewPolicy","culture-joint-1");
        EvidenceForest model=new EvidenceForest(tissue?"tissue-review.bin":"culture-review.bin",17);
        int kept=0,absent=0,weak=0,question=0,omitted=0;
        double[] ranks=new double[candidates.size()];
        int[] sizes=new int[candidates.size()];int stable=0;
        for(int i=1;i<candidates.size();i++){
            if((i&511)==0)Segments.interrupted();
            Candidate c=candidates.get(i);
            ranks[i]=model.score(c.features());
            if(ranks[i]>=.40)sizes[stable++]=c.area;
        }
        Arrays.sort(sizes,0,stable);
        int typicalArea=stable==0?0:sizes[stable/2];
        double gate=acceptance(tissue,candidates.size()-1,w,h,stable,typicalArea);
        out.summary.put("seedRankGate",String.format(Locale.ROOT,"%.4f",gate));
        int[][] skipped=new int[candidates.size()][];
        int[] cursors=new int[candidates.size()];
        for(int i=1;i<candidates.size();i++){
            Candidate m=candidates.get(i);
            double[] raw=m.features();
            double rank=ranks[i];
            boolean fragment=m.area<Math.max(60,typical*.12)||m.strong<Math.max(4,typical*.04);
            boolean sparseCore=m.core<Math.max(16,Math.min(typical*.09,.048*m.area));
            boolean tooWeak=m.strong<.22*m.area;
            boolean supported=rank>=gate&&!fragment&&m.core>=minArea;
            double order=rank;
            boolean limited=rank<(tissue?.81:.70);
            if(supported&&quality!=null){
                order=.33*rank+.67*support.score(quality.vector(m));
                limited=order<.84||rank<.55;
            }
            boolean review=limited||sparseCore||tooWeak||m.edge>0;
            String reason;
            if(supported){
                m.out=++kept;
                if(tooWeak)weak++;
                if(sparseCore)absent++;
                if(review)question++;
                reason=sparseCore?"核弱或不完整":tooWeak?"胞质偏弱":m.edge>0?"贴边细胞":"轮廓证据有限";
            }else{
                if(m.core<minArea||rank<.15||m.area<60||m.strong<3)continue;
                reason="可能漏检";
                skipped[i]=new int[m.area];
                omitted++;review=true;
            }
            out.checks.add(new CellCheck(m.x,m.y,raw,rank,m.out,skipped[i],review,reason,order));
        }
        for(int i=0;i<label.length;i++){
            int id=label[i];
            if(id==0)continue;
            if(skipped[id]!=null)skipped[id][cursors[id]++]=i;
            label[i]=candidates.get(id).out;
        }
        out.summary.put("seedAlgorithm",tissue?"FP-Tissue-2":"FP-Culture-1");
        out.summary.put("seedWithoutCore",""+absent);
        out.summary.put("seedSupported",""+kept);
        out.summary.put("seedWeakOnly",""+weak);
        out.summary.put("seedUnassigned",""+omitted);
        out.summary.put("seedCaution",""+question);
        out.summary.put("seedReviewCandidates",""+(omitted+question));
        out.summary.put("seedHigherSupport",""+(kept-question));
        if(tissue)out.warnings.add("稀疏组织模型仅限非商业研究，核弱的切面请核对后使用");
        if(kept==0)out.warnings.add("未发现足够证据的细胞，请核对通道、分辨率及阴性对照");
        out.warnings.add("初始自动候选 "+kept+" 个，其中 "+question+" 个需复核，另有 "+omitted+" 处未计入。未标记区域也可能漏检");
    }
}
