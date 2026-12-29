package lens;

import ij.gui.Roi;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import ij.plugin.filter.ThresholdToSelection;
import java.awt.Rectangle;
import java.awt.Polygon;
import java.util.BitSet;
import java.util.concurrent.CancellationException;

/** Pixel masks in the original plane. 8-connected objects, 4-connected background. */
final class Segments {
    final int w,h,n;
    Segments(int width,int height){
        w=width;h=height;n=Math.multiplyExact(w,h);
        if(w<1||h<1)throw new IllegalArgumentException("空图像");
    }
    // A long batch may reach the next preflight before the VM has reclaimed
    // temporary arrays of the previous field. Request one collection only on
    // an otherwise failing check and retain the original allocation limit.
    static boolean room(long required){
        Runtime rt=Runtime.getRuntime();
        if(required<0||required>rt.maxMemory())return false;
        if(rt.maxMemory()-rt.totalMemory()+rt.freeMemory()>=required)return true;
        interrupted();
        rt.gc();
        interrupted();
        return rt.maxMemory()-rt.totalMemory()+rt.freeMemory()>=required;
    }
    static void check(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    static void interrupted(){if(Thread.currentThread().isInterrupted())throw new CancellationException();}
    BitSet pixels(Roi r){
        check(r!=null&&r.isArea(),"请画一个矩形、多边形或自由手绘的面积选区");
        Rectangle b=r.getBounds();
        check(!b.isEmpty()&&new Rectangle(w,h).contains(b),"选区超出了图像范围");
        Engine.RegionMask region=new Engine.RegionMask(r,b);
        BitSet mask=new BitSet(n);
        for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++)
            if(region.contains(x,y))mask.set(y*w+x);
        check(!mask.isEmpty(),"选区没有有效像素");return mask;
    }
    Roi contour(BitSet mask){
        check(mask!=null&&!mask.isEmpty(),"当前没有候选区域，请降低分数下限或补画目标");
        byte[] raw=new byte[n];
        for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1))raw[i]=(byte)255;
        ByteProcessor bp=new ByteProcessor(w,h,raw,null);
        bp.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
        Roi r=new ThresholdToSelection().convert(bp);
        interrupted();check(r!=null&&r.isArea(),"无法生成轮廓");r.setImage(null);return r;
    }
    BitSet passing(float[] scores,int cutoff){
        check(scores.length==n&&cutoff>=1&&cutoff<=99,"分数范围为 1–99");
        BitSet b=new BitSet(n);float gate=cutoff/100f;
        for(int i=0;i<n;i++)if(scores[i]>=gate)b.set(i);
        return b;
    }
    BitSet seeds(Roi r){
        if(r==null)return null;
        if(r.getType()!=Roi.POINT)return pixels(r);
        BitSet m=new BitSet(n);Polygon pts=r.getPolygon();
        for(int i=0;i<pts.npoints;i++){
            int x=pts.xpoints[i],y=pts.ypoints[i];if(x>=0&&y>=0&&x<w&&y<h)m.set(y*w+x);
        }
        check(!m.isEmpty(),"请在目标内点选");return m;
    }
    BitSet components(BitSet input,int min,BitSet seeds,boolean largest,boolean holes){
        BitSet todo=(BitSet)input.clone(),out=new BitSet(n);
        if(holes){todo.flip(0,n);out.or(input);}
        int[] q=new int[Math.min(4096,n)];int best=0;
        for(int start=todo.nextSetBit(0);start>=0;start=todo.nextSetBit(start+1)){
            int size=1;q[0]=start;todo.clear(start);boolean hit=seeds==null,edge=false;
            for(int head=0;head<size;head++){
                if((head&65535)==0)interrupted();
                int i=q[head],x=i%w,y=i/w;
                if(!hit&&seeds.get(i))hit=true;
                if(x==0||y==0||x==w-1||y==h-1)edge=true;
                for(int yy=Math.max(y-1,0);yy<=Math.min(y+1,h-1);yy++)
                    for(int xx=Math.max(x-1,0);xx<=Math.min(x+1,w-1);xx++){
                        if(holes&&yy!=y&&xx!=x)continue;
                        int k=yy*w+xx;
                        if(todo.get(k)){
                            todo.clear(k);
                            if(size==q.length)q=java.util.Arrays.copyOf(q,Math.min(n,q.length*2));
                            q[size++]=k;
                        }
                    }
            }
            if(!hit||size<min||holes&&edge||largest&&size<=best)continue;
            if(largest){out.clear();best=size;}
            for(int j=0;j<size;j++)out.set(q[j]);
        }
        return out;
    }
    BitSet grow(BitSet in,boolean positive){
        BitSet out=new BitSet(n);
        for(int y=0;y<h;y++){
            if((y&255)==0)interrupted();
            for(int x=0;x<w;x++){
                int i=y*w+x;
                boolean value=positive?(in.get(i)||x>0&&in.get(i-1)||x+1<w&&in.get(i+1)||y>0&&in.get(i-w)||y+1<h&&in.get(i+w)):
                    (x>0&&y>0&&x+1<w&&y+1<h&&in.get(i)&&in.get(i-1)&&in.get(i+1)&&in.get(i-w)&&in.get(i+w));
                if(value)out.set(i);
            }
        }
        return out;
    }
    BitSet morph(BitSet b,String op){
        switch(op){
            case "fill":return components(b,1,null,false,true);
            case "largest":return components(b,1,null,true,false);
            case "expand":return grow(b,true);
            case "shrink":return grow(b,false);
            case "open":return grow(grow(b,false),true);
            case "close":return grow(grow(b,true),false);
            default:throw new IllegalArgumentException("不支持的轮廓操作");
        }
    }
    BitSet segment(float[] score,VisionRecipe rule,BitSet scope,BitSet seeds){
        BitSet mask=passing(score,rule.cutoff);
        if(scope!=null)mask.and(scope);
        if(rule.min>1||seeds!=null)mask=components(mask,rule.min,seeds,false,false);
        if(rule.fill)mask=morph(mask,"fill");
        if(scope!=null)mask.and(scope);
        return mask;
    }
}
