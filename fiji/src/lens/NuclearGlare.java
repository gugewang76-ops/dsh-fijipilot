package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.util.*;

/** Isolate a very large clipped streak from seed threshold estimation on a copy.
 * Never alter source pixels. Never rely on intensity alone to identify damaged fields. */
final class NuclearGlare {
    final BitSet region;
    final ArrayList<Roi> marks=new ArrayList<>();
    final int w,h,ceiling;
    int base;
    private NuclearGlare(int w,int h,int ceiling){this.w=w;this.h=h;this.ceiling=ceiling;region=new BitSet(w*h);}
    static NuclearGlare find(ImageProcessor ip){
        int w=ip.getWidth(),h=ip.getHeight(),n=w*h;
        if(w<200||h<200||n<65000)return null;
        int ceiling=ip.getBitDepth()==8?255:65535;
        int high=(int)(ceiling*.96),minimum=Math.max(1800,(int)(n*.005));
        int count=0;
        for(int i=0;i<n;i++)if(ip.get(i)>=high)count++;
        if(count<minimum||count>n*.42)return null;
        BitSet saturated=new BitSet(n);
        int[] hist=new int[ceiling+1];
        for(int i=0;i<n;i++){
            int v=ip.get(i);
            if(v>=high)saturated.set(i);
            hist[v]++;
        }
        NuclearGlare g=new NuclearGlare(w,h,ceiling);
        int total=0;
        for(int i=0;i<hist.length;i++){
            total+=hist[i];if(total>=n*.15){g.base=i;break;}
        }
        if(g.base>ceiling*.15)return null;
        int[] work=new int[count];
        for(int i=saturated.nextSetBit(0);i>=0;i=saturated.nextSetBit(i+1)){
            Segments.interrupted();
            work[0]=i;saturated.clear(i);
            int size=1,clipped=0;
            int x0=w,y0=h,x1=0,y1=0;
            for(int j=0;j<size;j++){
                int t=work[j],x=t%w,y=t/w;
                if(ip.get(t)==ceiling)clipped++;
                x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
                for(int r=Math.max(y-1,0);r<=Math.min(y+1,h-1);r++)
                    for(int c=Math.max(x-1,0);c<=Math.min(x+1,w-1);c++){
                        int u=r*w+c;
                        if(saturated.get(u)){work[size++]=u;saturated.clear(u);}
                    }
            }
            if(size<minimum||clipped<size*.5||Math.max(x1-x0,y1-y0)<.14*Math.min(w,h))continue;
            // A bounded halo prevents the bright bloom from being counted as a separate nucleus.
            int halo=Math.min(16,Math.max(4,(int)Math.ceil(.014*Math.min(w,h))));
            for(int j=0;j<size;j++){
                int t=work[j],x=t%w,y=t/w;
                int start=Math.max(0,x-halo),end=Math.min(w,x+halo+1);
                for(int r=Math.max(0,y-halo);r<=Math.min(h-1,y+halo);r++)g.region.set(r*w+start,r*w+end);
            }
            int u=Math.max(0,x0-halo),v=Math.max(0,y0-halo);
            Roi mark=new Roi(u,v,Math.min(w,x1+halo+1)-u,Math.min(h,y1+halo+1)-v);
            mark.setName("核通道大片过曝 · 请核对遮挡范围");
            g.marks.add(mark);
        }
        return g.region.isEmpty()?null:g;
    }
    ImagePlus copy(ImagePlus input){
        ImageProcessor p=input.getProcessor().duplicate();
        for(int k=region.nextSetBit(0);k>=0;k=region.nextSetBit(k+1))p.set(k,base);
        return new ImagePlus("seeds",p);
    }
    void flag(SeedCells.Output out,boolean used){
        out.summary.put("seedClippedZone",Integer.toString(region.cardinality()));
        out.summary.put("seedClippedGuard",Boolean.toString(used));
        out.suspects.addAll(0,marks);
        out.warnings.add(0,"核通道大片过曝。"+(used?"已在核定位副本中屏蔽高亮区，定量仍用原图。":"核定位不可靠。")+"请逐一检查遮挡区，必要时重拍");
    }
}
