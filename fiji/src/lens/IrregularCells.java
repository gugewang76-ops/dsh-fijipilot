package lens;
import ij.gui.PointRoi;
import ij.process.ImageProcessor;
import java.util.*;

/** Geodesic competition on an instance-aware dual-channel score map. */
final class IrregularCells {
    private static final class Candidate {
        final int at;
        int area,core,bright,weak,contact,id;
        double evidence;
        String note;
        int priority;
        Candidate(int xy){at=xy;}
    }
    private static boolean peak(IrregularNet net,int k){
        int x=k%net.nx,y=k/net.nx;
        float[] p=net.maps[2];
        if(net.maps[0][k]<0f||p[k]<.255f||net.maps[1][k]<.115f)return false;
        for(int b=Math.max(0,y-3);b<=Math.min(net.ny-1,y+3);b++)
            for(int a=Math.max(0,x-3);a<=Math.min(net.nx-1,x+3);a++){
                if((x-a)*(x-a)+(y-b)*(y-b)>10)continue;
                int j=b*net.nx+a;
                if(p[j]>p[k]||p[j]==p[k]&&j<k)return false;
            }
        return true;
    }
    static void grow(SeedCells.Output out,ImageProcessor nuclear,ImageProcessor body,
                     float[] signal,float high,float low,int minArea,int[] queue){
        int w=nuclear.getWidth(),h=nuclear.getHeight();
        int[] ids=out.labels;
        Arrays.fill(ids,0);
        IrregularNet net=new IrregularNet(nuclear,body);
        ArrayList<Candidate> all=new ArrayList<>(),review=new ArrayList<>();
        all.add(null);
        SeedCells.Heap heap=new SeedCells.Heap(queue);
        for(int i=0;i<net.maps[2].length;i++)if(peak(net,i)){
            int k=Math.min(h-1,i/net.nx*4+2)*w+Math.min(w-1,i%net.nx*4+2);
            if(all.size()>100000)throw new IllegalArgumentException("候选过多，请裁剪或检查背景");
            ids[k]=all.size();all.add(new Candidate(k));heap.offer(k,0);
        }
        int steps=0;
        while(heap.n>0){
            if((++steps&16383)==0)Segments.interrupted();
            int q=heap.pop(),x=q%w,y=q/w;
            Candidate m=all.get(ids[q]);
            m.area++;m.evidence+=net.value(0,x,y);
            if(out.nuclearCore.get(q))m.core++;
            if(signal[q]>=high)m.bright++;
            if(signal[q]>=low)m.weak++;
            for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                    int k=r*w+c;
                    if(heap.slot[k]<0){
                        if(ids[k]!=ids[q])m.contact++;
                        continue;
                    }
                    float z=net.value(0,c,r);
                    if(z<-.33f)continue;
                    float d=net.value(1,c,r);
                    float penalty=1+2*Math.max(0,.65f-d)+.4f*Math.max(0,1-z);
                    float cost=heap.cost[q]+penalty*(r!=y&&c!=x?1.41421356f:1f);
                    if(cost<=86 && (heap.slot[k]==0||cost<heap.cost[k])){
                        ids[k]=ids[q];heap.offer(k,cost);
                    }
                }
        }
        // Estimate scale from confident bright objects. Demand more evidence on
        // fields dominated by broad regions, while retaining small, dim slices.
        int[] areas=new int[all.size()];
        int samples=0;
        for(int i=1;i<all.size();i++){
            Candidate m=all.get(i);
            if(m.evidence>.7*m.area&&m.bright>160)areas[samples++]=m.area;
        }
        Arrays.sort(areas,0,samples);
        int scale=samples==0?1700:areas[(int)Math.round(.70*(samples-1))];
        int minBright=Math.max(150,Math.min(550,Math.round(.13f*scale+.22f*Math.max(0,scale-1800))));
        out.summary.put("seedBrightSupportPixels",""+minBright);
        int weakOnly=0,noCore=0,kept=0,missing=0;
        for(int i=1;i<all.size();i++){
            Candidate m=all.get(i);
            if(m.area<180||m.weak<.12*m.area||m.bright<minBright||m.evidence<.25*m.area||m.core<minArea){
                if(m.area>=120){missing++;m.note="胞质候选未达面积或信号要求，检查漏检";m.priority=2;}
            }else{
                m.id=++kept;
                if(m.bright<.15*m.area)weakOnly++;
                if(m.core<Math.max(24,.055*m.area)){
                    m.note="核弱或未见核，确认是否保留切面";m.priority=5;noCore++;
                }else if(m.bright<.20*m.area||m.evidence<.75*m.area){m.note="不规则弱胞质，检查边界";m.priority=4;}
                else if(m.contact>24){m.note="相邻胞质接触，检查分合";m.priority=3;}
                else if(m.area>4500){m.note="胞质较大，核对是否粘连";m.priority=3;}
            }
            if(m.note!=null)review.add(m);
        }
        for(int i=0;i<ids.length;i++)if(ids[i]>0)ids[i]=all.get(ids[i]).id;
        review.sort((a,b)->Integer.compare(b.priority,a.priority));
        for(Candidate m:review){
            PointRoi point=new PointRoi(m.at%w,m.at/w);
            point.setName(m.note);out.suspects.add(point);
            if(out.suspects.size()==100)break;
        }
        out.summary.put("seedWithoutCore",""+noCore);
        out.summary.put("seedSupported",""+kept);
        out.summary.put("seedWeakOnly",""+weakOnly);
        out.summary.put("seedUnassigned",""+missing);
        out.summary.put("seedReviewCandidates",""+review.size());
        out.warnings.add("不规则胞质模型仅限非商业研究，已按切面预测实例，请复查背景、漏检和粘连");
        if(noCore>0)out.warnings.add("已计入 "+noCore+" 个核弱或未见核的候选，请逐个复核");
        if(review.size()>100)out.warnings.add("仅标记前 100 个疑点，建议裁剪后检查");
        if(kept==0)out.warnings.add("没有通过筛选的胞质实例，建议检查通道或尝试原核引导");
    }
}
