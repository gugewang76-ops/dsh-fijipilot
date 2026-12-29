package lens;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;

/** A hollow or edge-bright plateau may yield two close maxima in one lane.
 * Compare two scales on the same row or use a repeated shallow/deep/shallow pattern.
 * Never compare vertical neighbours. Fixed-width templates are left intact. */
final class BlotPlateau {
    private static double value(double[] t,int start,int end,boolean low){
        int a=Math.max(0,start),b=Math.min(end,t.length-1);
        if(a>b)return 0;
        double m=t[a];for(int i=a+1;i<=b;i++)m=low?Math.min(m,t[i]):Math.max(m,t[i]);
        return m;
    }
    private static double[] between(Grid g,int[] x,double[] yc,int w,int h){
        int n=x.length;
        double[] sorted=yc.clone();Arrays.sort(sorted);
        int y=(int)sorted[n/2],inner=Math.max(1,h/3);
        if(y-inner<0||y+inner>=g.h)return null;
        double[] t=new double[g.w];
        for(int col=0;col<g.w;col++){
            double peak=0,above=0,below=0;int terms=0;
            for(int j=-inner;j<=inner;j++){
                peak+=g.values[(y+j)*g.w+col];
                if(y+j-h>=0&&y+j+h<g.h){
                    above+=g.values[(y+j-h)*g.w+col];
                    below+=g.values[(y+j+h)*g.w+col];terms++;
                }
            }
            if(terms<inner+1)return null;
            t[col]=Math.max(0,peak/(2*inner+1)-.5*(above+below)/terms);
        }
        double[] trace=new double[g.w];
        for(int j=1;j<g.w-1;j++)trace[j]=(t[j-1]+2*t[j]+t[j+1])*.25;
        double[] saddle=new double[n-1];
        int probe=Math.max(1,w/4);
        for(int j=0;j<n-1;j++){
            double a=value(trace,x[j]-probe,x[j]+probe,false),b=value(trace,x[j+1]-probe,x[j+1]+probe,false);
            int inset=Math.min(probe/2,(x[j+1]-x[j])/4);
            saddle[j]=value(trace,x[j]+inset,x[j+1]-inset,true)/Math.max(1e-20,Math.min(a,b));
        }
        return saddle;
    }

    /** A coarser pass can resolve a whole lane while fine peaks split its
     * textured top. Retain the coarser interpretation only on a regular row
     * if every extra fine centre is explained by a filled doublet.
     * Never invent a missing lane, merge user's boxes, or discard an
     * independently separated fine peak. */
    static boolean prefersWide(Grid g,Settings s,Row broad,Row fine){
        if(s.width!=0||s.height!=0||broad==null||fine==null)return false;
        int k=broad.bands.size(),n=fine.bands.size();
        if(k<3||n<=k||n>k*2)return false;
        double left=broad.bands.get(0).rect.getCenterX(),last=broad.bands.get(k-1).rect.getCenterX();
        double pitch=(last-left)/(k-1);
        Rectangle r=broad.bands.get(0).rect;
        if(pitch<12*g.step||r.width<.72*pitch||r.width<1.55*r.height)return false;
        double[] centers=new double[k];
        for(int i=0;i<k;i++){
            centers[i]=broad.bands.get(i).rect.getCenterX();
            if(i>0&&Math.abs(centers[i]-centers[i-1]-pitch)>.16*pitch)return false;
        }
        Rectangle f=fine.bands.get(0).rect;
        int w=f.width/g.step,h=f.height/g.step;
        if(w<6||h<4||f.width>r.width*.71)return false;
        int[] x=new int[n],at=new int[n];
        double[] yc=new double[n],fx=new double[n];
        for(int i=0;i<n;i++){
            Rectangle rect=fine.bands.get(i).rect;
            fx[i]=rect.getCenterX();x[i]=(int)(fx[i]/g.step);
            yc[i]=rect.getCenterY()/g.step-BlotTilt.shift(x[i],g.w,g.tilt);
            int a=0;
            while(a<k-1&&fx[i]>.5*(centers[a]+centers[a+1]))a++;
            if(Math.abs(centers[a]-fx[i])>.4*pitch)return false;
            at[i]=a;
        }
        double[] saddle=between(g,x,yc,w,h);
        if(saddle==null)return false;
        int duplicates=0;
        for(int j=0;j<n-1;j++){
            if(at[j]!=at[j+1]){
                if(saddle[j]>.35)return false;
                continue;
            }
            if(j>0&&at[j-1]==at[j]||j+2<n&&at[j+2]==at[j])return false;
            if(saddle[j]<.64||Math.abs(yc[j]-yc[j+1])>.28*h||
                Math.abs((fx[j]+fx[j+1])*.5-centers[at[j]])>.18*pitch||
                fx[j+1]-fx[j]>.60*pitch)return false;
            duplicates++;
        }
        return duplicates>0&&n-duplicates>=k-1;
    }

    static void review(Grid g,Settings s,Row row,int width){
        int n=row.bands.size();
        if(n<5||s.width!=0)return;
        Rectangle first=row.bands.get(0).rect;
        int w=first.width/g.step,h=first.height/g.step;
        if(w<6||h<4)return;
        double[] yc=new double[n];int[] x=new int[n];
        for(int j=0;j<n;j++){
            Rectangle r=row.bands.get(j).rect;
            x[j]=(int)(r.getCenterX()/g.step);yc[j]=r.getCenterY()/g.step-BlotTilt.shift(x[j],g.w,g.tilt);
        }
        double[] saddle=between(g,x,yc,w,h);
        if(saddle==null)return;
        List<Integer> group=new ArrayList<>();
        for(int j=0;j<n-1;j++){
            double dx=x[j+1]-x[j];
            if(saddle[j]<.54||dx<.89*w||dx>1.65*w||Math.abs(yc[j]-yc[j+1])>h*.32)continue;
            if((j==0||saddle[j-1]<.33)&&(j==n-2||saddle[j+1]<.33))group.add(j);
        }
        if(group.size()<Math.max(2,.22*n))return;
        int[] distances=new int[group.size()];
        for(int i=0;i<group.size();i++){int j=group.get(i);distances[i]=x[j+1]-x[j];}
        Arrays.sort(distances);int dx=distances[distances.length/2];
        if(distances[0]<.68*dx||distances[distances.length-1]>1.38*dx)return;
        List<double[]> centers=new ArrayList<>();
        for(int i=0;i<n;i++){
            Rectangle a=row.bands.get(i).rect;
            double cx=a.getCenterX(),cy=a.getCenterY();
            if(group.contains(i)){
                Rectangle b=row.bands.get(++i).rect;
                cx=(cx+b.getCenterX())*.5;cy=(cy+b.getCenterY())*.5;
            }
            centers.add(new double[]{cx,cy});
        }
        // The collapsed pattern must explain the neighbouring pitch. A row
        // with no stable pitch remains a review item with the original boxes.
        int support=0;double minGap=width,typical=(dx+w)*g.step;
        for(int j=1;j<centers.size();j++){
            double d=centers.get(j)[0]-centers.get(j-1)[0];minGap=Math.min(minGap,d);
            if(d>.87*typical&&d<1.55*typical)support++;
        }
        if(support<Math.max(2,.42*(centers.size()-1)))return;
        int bw=(int)Math.min(typical,Math.floor(minGap));
        if(bw<first.width)return;
        row.bands.clear();
        for(double[] p:centers){
            int left=Math.max(0,Math.min(width-bw,(int)Math.round(p[0]-bw*.5)));
            int top=(int)Math.round(p[1]-first.height*.5);
            row.bands.add(new Band(new Rectangle(left,top,bw,first.height),false));
        }
        row.alerts.add("同行反复出现浅谷双峰，按宽带预览。请核对泳道数，必要时逐道查漏");
    }
}
