package lens;

import java.awt.Polygon;
import java.util.*;
import static lens.Segments.check;

/** Read-only evidence at a hypothesized junction. Each side provides an
 * independent, positive-only click. Never ask the model to exclude the
 * neighbour when deciding whether a junction itself is plausible. */
final class PromptContact {
    final int w;
    final ScalePrompt net;
    final int[] depth;
    PromptContact(ScalePrompt net){
        this.net=net;w=net.w;depth=new int[net.w*net.h];
    }
    int center(int[] shape){
        if(shape.length==0)return -1;
        double sx=0,sy=0;
        for(int k:shape){
            sx+=k%w;sy+=k/w;
            depth[k]=k%w==0||k%w==w-1||k<w||k>=depth.length-w?3:30000;
        }
        sx/=shape.length;sy/=shape.length;
        int previous=-1;
        for(int k:shape){
            check(k>previous,"实例像素顺序已改变");previous=k;
            if(depth[k]<=3)continue;
            depth[k]=Math.min(3+Math.min(depth[k-1],depth[k-w]),4+Math.min(depth[k-w-1],depth[k-w+1]));
        }
        double high=-1.e25;int center=-1;
        for(int p=shape.length-1;p>=0;p--){
            int k=shape[p];
            if(depth[k]>3)depth[k]=Math.min(depth[k],Math.min(3+Math.min(depth[k+1],depth[k+w]),4+Math.min(depth[k+w-1],depth[k+w+1])));
            double e=depth[k]-.48*Math.hypot(k%w-sx,k/w-sy);
            if(e>high){center=k;high=e;}
        }
        for(int k:shape)depth[k]=0;
        return center;
    }
    private ScalePrompt.Patch single(int k){
        Polygon p=new Polygon();p.addPoint(k%w,k/w);
        return net.new Patch(p);
    }
    double[] features(BoundaryAdvisor.Hint h){
        int a=center(h.first),b=center(h.second);
        double gap=Math.hypot(a%w-b%w,a/w-b/w);
        if(gap<(net.paired?8:5)||gap>(net.paired?144:48))return null;
        ScalePrompt.Patch x=single(a),y=single(b);
        double[] one=side(h.first,x,y),two=side(h.second,y,x);
        double cross1=x.value(0,b%w,b/w),cross2=y.value(0,a%w,a/w);
        double i1=x.value(0,a%w,a/w),i2=y.value(0,b%w,b/w);
        double fg1=x.value(1,a%w,a/w),fg2=y.value(1,b%w,b/w);
        int area=h.first.length+h.second.length;
        double[] v=new double[14+2*one.length];
        double[] first={gap/Math.sqrt(area),Math.log1p(gap),Math.min(x.valid,y.valid),Math.max(x.valid,y.valid),
            Math.min(cross1,cross2),Math.max(cross1,cross2),Math.min(i1,i2),Math.max(i1,i2),
            Math.min(fg1,fg2),Math.max(fg1,fg2),Math.min(i1-cross2,i2-cross1),Math.max(i1-cross2,i2-cross1),
            Math.min(one[0]-one[1],two[0]-two[1]),Math.max(one[0]-one[1],two[0]-two[1])};
        System.arraycopy(first,0,v,0,first.length);
        for(int j=0;j<one.length;j++){
            v[14+2*j]=Math.min(one[j],two[j]);v[15+2*j]=Math.max(one[j],two[j]);
        }
        return v;
    }
    private double[] side(int[] part,ScalePrompt.Patch mine,ScalePrompt.Patch other){
        double[] s=new double[7];
        for(int k:part){
            float a=mine.value(0,k%w,k/w),b=other.value(0,k%w,k/w);
            s[0]+=a;s[1]+=b;
            s[2]+=Math.min(a,b);s[3]+=Math.max(a,b);
            s[4]+=a>.5?1:0;s[5]+=b>.5?1:0;
            s[6]+=a>b?1:0;
        }
        for(int j=0;j<s.length;j++)s[j]/=part.length;
        return s;
    }
}
