package lens;

import java.util.*;

/** Detect a consistent electrophoresis slope on the reduced localization image.
 * Translation is integral and used only in the search projection. */
final class BlotTilt {
    static boolean clearFrame(float[] image,int w,int h,double top){
        if(w<70||h<40||top<=0)return false;
        // A printed frame is not a band. Only near-continuous, outermost black/white lines qualify.
        boolean removed=false;
        for(int y=0;y<h;y++)if(y<.065*h||y>=h*.935){
            int count=0;
            for(int x=0;x<w;x++)if(image[y*w+x]>=top*.78)count++;
            if(count>w*.90){Arrays.fill(image,y*w,y*w+w,0);removed=true;}
        }
        return removed;
    }
    private static double score(double[][] trace,int h,int margin,int rise){
        int bins=trace.length;
        double[] row=new double[h+margin*2+2];
        for(int x=0;x<bins;x++){
            int start=margin+1-shift(x,bins,rise);
            for(int y=0;y<h;y++)row[y+start]+=trace[x][y];
        }
        double sum=0;
        for(int k=1;k+1<row.length;k++){
            double a=(row[k-1]+2*row[k]+row[k+1])*.25;
            sum+=a*a;
        }
        return sum;
    }
    static int shift(int x,int w,int rise){return (int)Math.round(rise*((x+.5)/w-.5));}
    static int fit(float[] pixels,int w,int h){
        if(w<100||h<35)return 0;
        int bins=Math.min(64,w/4);
        double[][] trace=new double[bins][h];
        for(int j=0;j<pixels.length;j++)trace[(j%w)*bins/w][j/w]+=pixels[j];
        int limit=Math.min(120,Math.min((int)(w*.12),(int)(h*.32)));
        double initial=score(trace,h,limit,0),best=initial;
        int rise=0;
        if(initial<=0)return 0;
        for(int k=-limit;k<=limit;k++){
            double value=score(trace,h,limit,k);
            if(value>best){best=value;rise=k;}
        }
        if(Math.abs(rise)<3||best<1.055*initial)return 0;
        return rise;
    }
    static void align(float[] pixels,int w,int h,int rise){
        if(rise==0)return;
        float[] col=new float[h];
        for(int x=0;x<w;x++){
            int delta=shift(x,w,rise);
            for(int y=0;y<h;y++)col[y]=pixels[y*w+x];
            for(int y=0;y<h;y++){
                int j=y+delta;pixels[y*w+x]=j<0||j>=h?0:col[j];
            }
        }
    }
}