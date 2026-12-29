package lens;
import java.math.BigInteger;

/**
 * Finite binary32 readings, accumulated independently of flood-fill order.
 * A float is an integer multiple of 2^-149. Group its 24 significant bits
 * by the top five bits of its shift. With ImageJ's int-sized arrays each
 * signed bin has <2^(24+7+31) magnitude, even before cancellation.
 * Round once to binary64 at export. The integer camera path is unchanged.
 */
final class FloatIntegral {
    private final long[] bins=new long[32];
    private int lo=32,hi=-1;
    void clear(){
        if(hi>=lo)java.util.Arrays.fill(bins,lo,hi+1,0L);
        lo=32;hi=-1;
    }
    void add(float v){
        int raw=Float.floatToRawIntBits(v),e=(raw>>>23)&255;
        if(e==255)throw new IllegalArgumentException("检测到非有限像素，已停止积分");
        int m=raw&0x7fffff;
        if(e>0){e--;m|=0x800000;}else if(m==0)return;
        int i=e>>>3;
        bins[i]+=(long)(raw<0?-m:m)<<(e&7);
        if(i<lo)lo=i;if(i>hi)hi=i;
    }
    void include(FloatIntegral other){
        if(other.lo<lo)lo=other.lo;if(other.hi>hi)hi=other.hi;
        for(int i=other.lo;i<=other.hi;i++)bins[i]+=other.bins[i];
    }
    double value(){
        if(hi<lo)return 0;
        if(hi==lo)return Math.scalb((double)bins[hi],lo*8-149);
        BigInteger sum=BigInteger.valueOf(bins[hi]);
        for(int i=hi-1;i>=lo;i--){
            sum=sum.shiftLeft(8);
            if(bins[i]!=0)sum=sum.add(BigInteger.valueOf(bins[i]));
        }
        return Math.scalb(sum.doubleValue(),lo*8-149);
    }
}
