package lens;

/** Estimate membrane spacing without labels. Keep measurement coordinates native.
 * Short-scale texture alone is insufficient: require a rapid drop in correlation
 * at 8 pixels followed by little additional drop at 16 pixels. */
final class MembraneScale {
    private MembraneScale(){}
    private static double corr(float[] x,int w,int h,int d,double variance){
        double hsum=0,vsum=0;
        for(int y=0,k=0;y<h;y++){
            if((y&63)==0)Segments.interrupted();
            for(int u=0;u<w;u++,k++){
                if(u>=d)hsum+=x[k]*x[k-d];
                if(y>=d)vsum+=x[k]*x[k-d*w];
            }
        }
        return .5*(hsum/(h*(w-d))+vsum/(w*(h-d)))/variance;
    }
    static boolean dense(float[] z,int w,int h){
        if(w<64||h<64||!MembraneCells.plausible(z,w,h))return false;
        float[] band=CompactNuclei.blur(z,w,h,.65,3,false,false);
        float[] trend=CompactNuclei.blur(z,w,h,13,39,false,false);
        double v=0;
        for(int i=0;i<z.length;i++){band[i]-=trend[i];v+=band[i]*band[i];}
        v/=z.length;
        if(v<1.e-6)return false;
        double c2=corr(band,w,h,2,v),c8=corr(band,w,h,8,v),c16=corr(band,w,h,16,v);
        return c2>.57&&c2<.95&&c8<.18&&c8-c16<.125;
    }
    static boolean noisy(float[] z,int w,int h){
        return MembraneCells.roughness(z,w,h)>.19;
    }
    static float[] detail(float[] z,int w,int h){
        if(noisy(z,w,h)){
            // Small, grainy fields need slight smoothing before doubling, as
            // sharpening isolated bright pixels would hide the membrane.
            float[] a=CompactNuclei.blur(z,w,h,.65,2,false,false);
            int[] hist=new int[8192];int n=a.length;
            for(float v:a)hist[Math.max(0,Math.min(8191,Math.round(v*4096)+1024))]++;
            float lo=(MosaicMap.quantile(hist,(int)((15L*n-1)/100))-1024)/4096f;
            float hi=(MosaicMap.quantile(hist,(int)((998L*n-1)/1000))-1024)/4096f;
            if(hi>lo+.02f)for(int i=0;i<n;i++)a[i]=Math.max(-.20f,Math.min(1.65f,(a[i]-lo)/(hi-lo)));
            return a;
        }
        float[] result=new float[z.length];
        for(int y=0;y<h;y++){
            if((y&63)==0)Segments.interrupted();
            for(int x=0;x<w;x++){
                int i=y*w+x,n=0;double sum=0;
                for(int v=Math.max(0,y-2);v<=Math.min(h-1,y+2);v++)
                    for(int u=Math.max(0,x-2);u<=Math.min(w-1,x+2);u++){sum+=z[v*w+u];n++;}
                result[i]=(float)Math.min(1.65,Math.max(-.2,z[i]+.66*(z[i]-sum/n)));
            }
        }
        return result;
    }
    // Samples of bilinear upscaling with pixel centres preserved. No full
    // upscaled plane, and no artificial dark rim at the image boundaries.
    static float sample(float[] z,int w,int h,int u,int v){
        int x=u>>1,y=v>>1;
        int dx=Math.max(0,Math.min(w-1,x+((u&1)==0?-1:1)));
        int dy=Math.max(0,Math.min(h-1,y+((v&1)==0?-1:1)));
        return (9*z[y*w+x]+3*z[y*w+dx]+3*z[dy*w+x]+z[dy*w+dx])*.0625f;
    }
}
