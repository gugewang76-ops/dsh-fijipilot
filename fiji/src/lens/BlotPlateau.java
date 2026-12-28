package lens;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;

/** A hollow or edge-bright plateau may yield two close maxima in one lane.
 * Use only a repeated shallow/deep/shallow pattern within a single row.
 * Never compare vertical neighbours. Fixed-width templates are left intact. */
final class BlotPlateau {
    private static double value(double[] t,int start,int end,boolean low){
        int a=Math.max(0,start),b=Math.min(end,t.length-1);
        if(a>b)return 0;
        double m=t[a];for(int i=a+1;i<=b;i++)m=low?Math.min(m,t[i]):Math.max(m,t[i]);
        return m;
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
        double[] sorted=yc.clone();Arrays.sort(sorted);
        int y=(int)sorted[n/2],inner=Math.max(1,h/3);
        if(y-inner<0||y+inner>=g.h)return;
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
            if(terms<inner+1)return;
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
