package lens;
import java.util.Arrays;

/** Compare horizontal ridges at multiple scales inside the scan. Bright
 * page edges and dark markers can have more extreme gray values than bands.
 * Use the signed, locally detrended grid for localization only. */
final class BlotDirection {
    final boolean dark,uncertain,reversed;
    private BlotDirection(boolean result,boolean doubt,boolean switched){
        dark=result;uncertain=doubt;reversed=switched;
    }
    static BlotDirection detect(float[] values,int w,int h,double low,double high){
        boolean original=low>=high;
        double scale=Math.max(0,low)+Math.max(0,high);
        boolean doubt=scale==0||Math.abs(low-high)<.23*scale;
        if(w<64||h<28||scale==0||values.length>2400000)
            return new BlotDirection(original,doubt,false);
        int m=w+1;
        double[] sat=new double[m*(h+1)];
        for(int y=0;y<h;y++){
            if((y&127)==0)Segments.interrupted();
            double row=0;
            for(int x=0;x<w;x++){
                row+=values[y*w+x];sat[(y+1)*m+x+1]=sat[y*m+x+1]+row;
            }
        }
        double wide=relief(sat,w,h,45),narrow=relief(sat,w,h,90);
        double strength=.45*wide+.55*narrow;
        boolean concordant=wide*narrow>0;
        boolean reversed=concordant&&Math.abs(strength)>=.22&&(strength>0)!=original
            &&Math.abs(strength)>.66*Math.abs(low-high)/scale;
        return new BlotDirection(original!=reversed,doubt||reversed||!concordant||Math.abs(strength)<.13,reversed);
    }
    private static double window(double[] sum,int stride,int x,int y,int u,int v){
        int first=(y-v)*stride+x-u,last=(y+v+1)*stride+x-u,width=2*u+1;
        return (sum[last+width]-sum[last])-(sum[first+width]-sum[first]);
    }
    private static double relief(double[] sum,int w,int h,int divisor){
        int delta=Math.min(h/4,Math.max(2,w/divisor)),v=Math.max(1,w/(3*divisor)),u=(v*2+1)*2;
        int edge=Math.max(u,w/10),pad=delta+v;
        int sx=Math.max(1,w/340),sy=Math.max(1,h/340);
        if(2*edge>=w||2*pad>=h)return 0;
        double[] bright=new double[((w-2*edge+sx-1)/sx)*((h-2*pad+sy-1)/sy)],dark=new double[bright.length];
        int n=0;
        for(int y=pad;y<h-pad;y+=sy)for(int x=edge;x<w-edge;x+=sx){
            double mid=window(sum,w+1,x,y,u,v);
            double up=window(sum,w+1,x,y-delta,u,v),down=window(sum,w+1,x,y+delta,u,v);
            dark[n]=Math.max(0,Math.min(up,down)-mid);
            bright[n++]=Math.max(0,mid-Math.max(up,down));
        }
        if(n<64)return 0;
        Arrays.sort(dark);Arrays.sort(bright);
        int q=n-1-(int)(n*.005);
        double mass=dark[q]+bright[q];
        return mass==0?0:(dark[q]-bright[q])/mass;
    }
}