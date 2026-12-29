package lens;

import java.util.*;
/** DAPI model evidence on both proposed parts, the dividing line and
 * the profile joining two centre peaks. Input is always a single detector,
 * deliberately varied to expose sensitivity to the seed setting. */
final class MosaicProfile {
    static final MosaicRegions.Settings[] VARIANTS={
        new MosaicRegions.Settings(.45f,.82f,.27f,8,0),
        new MosaicRegions.Settings(.45f,.82f,.40f,8,0),
        new MosaicRegions.Settings(.45f,.82f,.66f,6,0),
        new MosaicRegions.Settings(.45f,.26f,.49f,8,0)
    };
    final int w,h;
    final float[][] z;
    final byte[] flags;
    static final int MORE=47,DIM=NuclearPairs.DIM+MORE+1;
    MosaicProfile(int w,int h,float[][] heads){this.w=w;this.h=h;z=heads;flags=new byte[w*h];}
    private double mix(int k){return .82*z[2][k]+.18*z[3][k];}
    final class Part {
        double[] values=new double[11];
        int peak=-1;
        Part(int[] pixels,int mark){
            for(int k:pixels){
                flags[k]=(byte)mark;
                for(int i=0;i<4;i++){
                    values[i]+=z[i][k];values[i+4]=Math.max(values[i+4],z[i][k]);
                }
                double v=mix(k);
                if(peak<0||v>values[8]||v==values[8]&&k<peak){peak=k;values[8]=v;}
                if(k%w==0||k%w==w-1||k<w||k>=w*(h-1))values[9]=1;
                if(v>.55)values[10]++;
            }
            for(int i=0;i<4;i++)values[i]/=pixels.length;
            values[10]/=pixels.length;
        }
    }
    boolean contact(int k){
        int x=k%w,y=k/w;
        for(int v=Math.max(0,y-1);v<=Math.min(h-1,y+1);v++)
            for(int u=Math.max(0,x-1);u<=Math.min(w-1,x+1);u++)
                if(flags[v*w+u]+flags[k]==3)return true;
        return false;
    }
    double[] features(NuclearPairs.Case v,int variant){
        double[] x=Arrays.copyOf(v.stats,DIM);
        int pos=NuclearPairs.DIM;
        int[] one=v.hint.first,two=v.hint.second;
        Part a=new Part(one,1),b=new Part(two,2);
        for(int i=0;i<a.values.length;i++){
            x[pos++]=Math.min(a.values[i],b.values[i]);x[pos++]=Math.max(a.values[i],b.values[i]);
        }
        // Nearest contacts on the measured object, unexpanded. Some merge pairs
        // are separated by a gap and have no physical contact.
        double[] boundary=new double[8];int n=0;
        for(int[] pixels:new int[][]{one,two})for(int p:pixels){
            if(!contact(p))continue;
            n++;
            for(int c=0;c<4;c++){boundary[c]+=z[c][p];boundary[c+4]=Math.max(boundary[c+4],z[c][p]);}
        }
        for(int i=0;i<8;i++)x[pos++]=i<4?boundary[i]/Math.max(n,1):boundary[i];
        x[pos++]=n;x[pos++]=n/Math.sqrt(one.length+two.length);
        double[] line={1,1,1,1,0,0,0,0};
        int x0=a.peak%w,y0=a.peak/w,dx=b.peak%w-x0,dy=b.peak/w-y0;
        int steps=Math.max(2,Math.max(Math.abs(dx),Math.abs(dy)));
        double saddle=1;int outside=0;
        for(int i=1;i<steps;i++){
            int j=(int)Math.round(y0+dy*(double)i/steps)*w+(int)Math.round(x0+dx*(double)i/steps);
            if(flags[j]==0)outside++;
            saddle=Math.min(saddle,mix(j));
            for(int c=0;c<4;c++){
                line[c]=Math.min(line[c],z[c][j]);
                if(c==1)line[5]=Math.max(line[5],z[1][j]);
                else line[c+4]+=z[c][j]/(double)(steps-1);
            }
        }
        for(double l:line)x[pos++]=l;
        x[pos++]=outside/(double)(steps-1);
        x[pos++]=saddle;
        x[pos++]=Math.min(a.values[8],b.values[8])-saddle;
        x[pos++]=Math.min(a.values[7],b.values[7])-line[3];
        double distance=Math.hypot(dx,dy);
        x[pos++]=distance;x[pos++]=distance/Math.sqrt(one.length+two.length);
        x[pos++]=Math.min(one.length,two.length);
        x[pos++]=variant;
        if(pos!=x.length)throw new AssertionError("mosaic pair feature size");
        for(int k:one)flags[k]=0;for(int k:two)flags[k]=0;
        for(int i=0;i<pos;i++)x[i]=(double)(float)x[i];
        return x;
    }
}
