package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;

/** Rigid, printed frames on a figure are strong peaks. Require two perfectly
 * flat parallel runs and matching sides on the original pixel grid. Only
 * suppress frame strokes in an internal search projection. Do not reconstruct
 * hidden content or change the plane for measurements. */
final class BlotAnnotation {
    private static final class Bar {
        final int x,r,y;
        final float ink;
        int end;
        Bar(int x,int r,int y,float ink){this.x=x;this.r=r;this.y=y;this.ink=ink;end=y;}
        boolean aligned(int l,int b,float level){return ink==level&&Math.abs(l-x)<=2&&Math.abs(b-r)<=2;}
    }
    static final String WARNING="图中有印刷框线，定位时已避开。灰度仍含图上标记，请改用无标注原图";
    private static int vertical(ImageProcessor ip,Bar top,Bar bottom,boolean left){
        int max=Math.min(18,(top.r-top.x)/8);
        int width=0;
        for(int x=0;x<max;x++){
            int column=left?top.x+x:top.r-x;
            int equal=0;
            for(int y=top.end;y<=bottom.y;y++)if(ip.getf(column,y)==top.ink)equal++;
            if(equal>=.95*(bottom.y-top.end+1))width=x+1;
            else if(x>2)break;
        }
        return width>0&&width<max?width:0;
    }
    static List<Rectangle> detect(ImageProcessor ip,boolean dark){
        List<Rectangle> result=new ArrayList<>();
        int w=ip.getWidth(),h=ip.getHeight();
        if(w<80||h<28||(long)w*h>64000000L)return result;
        int min=Math.max(52,w/6);
        List<Bar> bars=new ArrayList<>();
        for(int y=0;y<h;y++){
            if((y&63)==0)Segments.interrupted();
            int x=0;
            while(x<=w-min){
                int l=x++;float level=ip.getf(l,y);
                while(x<w&&ip.getf(x,y)==level)x++;
                if(x-l<min||x-l==w)continue;
                boolean seen=false;
                for(int k=bars.size()-1;k>=0&&k>=bars.size()-12;k--){
                    Bar b=bars.get(k);
                    if(b.end==y-1&&b.aligned(l,x-1,level)){b.end=y;seen=true;break;}
                }
                if(!seen)bars.add(new Bar(l,x-1,y,level));
                if(bars.size()>500)return result;
            }
        }
        for(int i=0;i<bars.size();i++){
            Bar u=bars.get(i);
            if(u.end-u.y>=20)continue;
            for(int j=i+1;j<bars.size();j++){
                Bar b=bars.get(j);
                if(b.y-u.end>Math.min(h*.86,u.r-u.x))break;
                if(!u.aligned(b.x,b.r,b.ink)||b.end-b.y>=20||b.y-u.end<12)continue;
                int l=vertical(ip,u,b,true),r=vertical(ip,u,b,false);
                if(l==0||r==0)continue;
                int n=0,high=0;
                for(int y=u.end+1;y<b.y;y+=1+(b.y-u.end)/32)
                    for(int x=u.x+l;x<=u.r-r;x+=1+(u.r-u.x)/64){
                        n++;if((ip.getf(x,y)-u.ink)*(dark?1:-1)>0)high++;
                    }
                if(n==0||high<n*.68)continue;
                result.add(new Rectangle(u.x,u.y,u.r-u.x+1,u.end-u.y+1));
                result.add(new Rectangle(b.x,b.y,b.r-b.x+1,b.end-b.y+1));
                result.add(new Rectangle(u.x,u.y,l,b.end-u.y+1));
                result.add(new Rectangle(u.r-r+1,u.y,r,b.end-u.y+1));
                if(result.size()>=128)return result;
                break;
            }
        }
        return result;
    }
    static void omit(List<Rectangle> strokes,float[] signal,int w,int h,int step){
        for(Rectangle r:strokes){
            int x0=Math.max(0,r.x/step-1),x1=Math.min(w,(r.x+r.width-1)/step+2);
            int y0=Math.max(0,r.y/step-1),y1=Math.min(h,(r.y+r.height-1)/step+2);
            for(int y=y0;y<y1;y++)Arrays.fill(signal,y*w+x0,y*w+x1,0);
        }
    }
}
