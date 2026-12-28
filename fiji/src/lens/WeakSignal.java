package lens;
import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.util.*;

/** Only broaden a contiguous shoulder of an existing prediction. Keep native intensities unchanged. */
final class WeakSignal {
    private WeakSignal(){}
    static MethodChoice.Pick extend(ImagePlus im,MethodChoice.Pick before){
        ImageProcessor ip=im.getProcessor();
        final int w=ip.getWidth(),h=ip.getHeight(),n=w*h,step=32;
        float[] base=before.base,score=base.clone(),tmp=new float[96*96];
        BitSet changed=before.disputed==null?new BitSet():(BitSet)before.disputed.clone();
        BitSet weak=new BitSet(n),reached=new BitSet(n);
        int count=0;
        for(int i=0;i<n;i++)if(base[i]>=.50){reached.set(i);count++;}
        for(int ty=0;ty<h;ty+=step)for(int tx=0;tx<w;tx+=step){
            Segments.interrupted();
            int k=0;
            for(int y=Math.max(0,ty-step);y<Math.min(h,ty+2*step);y+=2)
                for(int x=Math.max(0,tx-step);x<Math.min(w,tx+2*step);x+=2){
                    int j=y*w+x;if(base[j]<.1f)tmp[k++]=ip.getf(j);
                }
            if(k<64)continue;
            Arrays.sort(tmp,0,k);
            double bg=tmp[k/2],sd=Math.max(im.getBitDepth()==32?1e-10:.55,(tmp[3*k/4]-tmp[k/4])*.7413);
            for(int y=ty;y<Math.min(h,ty+step);y++)for(int x=tx;x<Math.min(w,tx+step);x++){
                int i=y*w+x;if(base[i]<.14||base[i]>=.50||ip.getf(i)<bg+1.3*sd)continue;
                double sum=0;int m=0;
                for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++){
                    sum+=Math.min(bg+6*sd,ip.getf(yy*w+xx));m++;
                }
                if(sum/m>=bg+2.8*sd)weak.set(i);
            }
        }
        int total=0;
        for(int r=0;r<3;r++){
            BitSet ring=new BitSet(n);
            for(int i=weak.nextSetBit(0);i>=0;i=weak.nextSetBit(i+1)){
                int x=i%w,y=i/w,hit=0;
                for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++)
                    if(reached.get(yy*w+xx))hit++;
                if(hit>=2)ring.set(i);
            }
            if(ring.isEmpty()||total+ring.cardinality()>.25*count)break;
            for(int i=ring.nextSetBit(0);i>=0;i=ring.nextSetBit(i+1))score[i]=.501f+.11f*base[i];
            total+=ring.cardinality();weak.andNot(ring);reached.or(ring);changed.or(ring);
        }
        return new MethodChoice.Pick(score,changed,before.actual+" · 弱边",
                "局部背景与噪声估计 · 50% 下限新增 "+total+" px，优先复核弱边和背景。");
    }
}