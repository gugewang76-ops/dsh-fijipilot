package lens;
import ij.ImagePlus;
import ij.process.ByteProcessor;
import ij.process.ShortProcessor;
import java.util.*;

public final class WeakGuardTest {
    static int assertions;
    static void verify(boolean b,String reason){assertions++;if(!b)throw new AssertionError(reason);}
    static MethodChoice.Pick input(float[] raw,BitSet conflicts){
        return new MethodChoice.Pick(raw,conflicts,"整细胞","test");
    }
    public static void main(String[] args){
        verify(WeakGuardWeights.VALUES.length==2*WeakGuard.D+WeakGuard.D*WeakGuard.H+2*WeakGuard.H+1,"weights");
        for(float v:WeakGuardWeights.VALUES)if(!Float.isFinite(v))throw new AssertionError("invalid value");
        int w=140,h=118,n=w*h;
        byte[] plane=new byte[n];short[] scaled=new short[n];float[] p=new float[n];
        Random rng=new Random(320817);
        for(int i=0;i<n;i++){
            double d=Math.hypot(i%w-70,i/w-59);
            int u=(d<27?130:d<29?44:15)+rng.nextInt(9);
            plane[i]=(byte)u;scaled[i]=(short)(u*256);
            p[i]=d<27?.98f:d<32?.32f:.04f;
        }
        ImagePlus small=new ImagePlus("thin",new ByteProcessor(w,h,plane));
        byte[] original=plane.clone();float[] initial=p.clone();BitSet bit=new BitSet();bit.set(0);
        MethodChoice.Pick a=input(p,bit),b=WeakSignal.extend(small,a);
        MethodChoice.Pick c=WeakGuard.extend(small,a),d=WeakGuard.extend(small,a);
        MethodChoice.Pick u=WeakGuard.extend(new ImagePlus("wide",new ShortProcessor(w,h,scaled,null)),a);
        verify(Arrays.equals(plane,original)&&Arrays.equals(initial,p)&&bit.cardinality()==1,"source protection");
        verify(c.disputed.get(0)&&c.disputed!=bit,"review carried");
        verify(Arrays.equals(c.base,d.base)&&c.disputed.equals(d.disputed),"determinism");
        verify(Arrays.equals(c.base,u.base),"scale invariant with proportionally scaled signals and noise");
        int edits=0;
        for(int i=0;i<n;i++){
            if(!Float.isFinite(c.base[i])||c.base[i]<0||c.base[i]>1)throw new AssertionError("range");
            if((b.base[i]>=.5)!=(c.base[i]>=.5)){
                if(!c.disputed.get(i))throw new AssertionError("unmarked");
                edits++;
            }
        }
        verify(edits>0,"learned check has no effect");
        verify(c.base[59*w+70]>.9&&c.base[w+5]<.1,"interior and distant background unchanged");
        float[] flat=new float[n];
        verify(Arrays.equals(WeakGuard.extend(small,input(flat,null)).base,flat),"no false seeds");
        Arrays.fill(flat,1);
        verify(Arrays.equals(WeakGuard.extend(small,input(flat,null)).base,flat),"flat predictions");
        float[] empty=new float[25];
        verify(WeakGuard.extend(new ImagePlus("micro",new ByteProcessor(5,5)),input(empty,null)).base.length==25,"tiny images");
        System.out.println("WeakGuardTest PASS "+assertions+" invariants, changed boundary pixels "+edits);
    }
}
