package lens;
import ij.ImagePlus;
import ij.gui.Overlay;
import ij.gui.OvalRoi;
import java.awt.Color;
import java.awt.Rectangle;
import java.util.*;

/** Detect sparse near-pure colours on otherwise grey RGB composites BEFORE
 * taking the chosen channel. They may be display annotations or clipping
 * indicators. Do not assign a biological meaning, remove, or inpaint them. */
final class BlotColor {
    private static final String KEY="FijiPilot-WB-Color-Snapshot";
    private static final int CAP=8192;
    final int w,h;
    private final int[] positions,rgb;
    private final Rectangle[] preview;
    private BlotColor(int width,int height,int[] at,int[] values){
        w=width;h=height;positions=at;rgb=values;
        ArrayList<Rectangle> areas=new ArrayList<>();
        for(int p:at){
            int x=p%w,y=p/w;
            Rectangle existing=null;
            for(Rectangle a:areas)if(a.intersects(x-4,y-4,9,9)){existing=a;break;}
            if(existing!=null)existing.add(new Rectangle(x,y,1,1));
            else if(areas.size()<64)areas.add(new Rectangle(x,y,1,1));
        }
        preview=areas.toArray(new Rectangle[0]);
    }
    static BlotColor find(int[] pixels,int w,int h){
        int allowed=Math.min(CAP,Math.max(2,pixels.length/500)),other=0,n=0;
        int[] at=null,color=null;
        for(int i=0;i<pixels.length;i++){
            int v=pixels[i],r=(v>>>16)&255,g=(v>>>8)&255,b=v&255;
            if(r==g&&g==b)continue;
            int high=Math.max(r,Math.max(g,b)),low=Math.min(r,Math.min(g,b));
            if(high-low>8&&++other>allowed)return null;
            if(high<248||low>7)continue;
            if(at==null){at=new int[allowed];color=new int[allowed];}
            at[n]=i;color[n++]=v&0xffffff;
        }
        return n==0?null:new BlotColor(w,h,Arrays.copyOf(at,n),Arrays.copyOf(color,n));
    }
    static void attach(ImagePlus plane,int[] pixels){
        BlotColor note=find(pixels,plane.getWidth(),plane.getHeight());
        if(note!=null)plane.setProperty(KEY,note);
    }
    static BlotColor read(ImagePlus plane){
        if(plane==null)return null;
        Object v=plane.getProperty(KEY);if(!(v instanceof BlotColor))return null;
        BlotColor a=(BlotColor)v;
        return a.w==plane.getWidth()&&a.h==plane.getHeight()?a:null;
    }
    static boolean sameMarks(ImagePlus a,ImagePlus b){
        BlotColor x=read(a),y=read(b);
        return x==y||x!=null&&y!=null&&x.w==y.w&&x.h==y.h&&Arrays.equals(x.positions,y.positions)&&Arrays.equals(x.rgb,y.rgb);
    }
    static boolean sameSource(ImagePlus a,ImagePlus b){return PixelGuard.same(a,b)&&sameMarks(a,b);}
    int size(){return positions.length;}
    String warning(){
        return "近灰度 RGB 图含 "+size()+" 个高色差像素，可能为标记或曝光提示。蓝圈仅定位，未改像素。请核对无标注原图";
    }
    int count(Rectangle box){
        if(box==null||box.width<=0||box.height<=0)return 0;
        int k=Arrays.binarySearch(positions,Math.max(0,box.y)*w);
        if(k<0)k=-k-1;
        int n=0;long limit=((long)box.y+box.height)*w;
        for(;k<size()&&positions[k]<limit;k++){
            int p=positions[k];if(box.contains(p%w,p/w))n++;
        }
        return n;
    }
    int count(Iterable<Rectangle> boxes){
        int n=0;for(Rectangle r:boxes)n+=count(r);return n;
    }
    String note(int band,int background){
        return "疑似彩色标记落入"+(band>0?"带框 "+band+" px":"")+(band>0&&background>0?" / ":"")
            +(background>0?"背景 "+background+" px":"")+"，比值留空";
    }
    void overlay(Overlay out){
        for(Rectangle p:preview){
            Rectangle r=new Rectangle(p);r.grow(6,6);
            r=r.intersection(new Rectangle(0,0,w,h));
            OvalRoi ring=new OvalRoi(r.x,r.y,r.width,r.height);
            ring.setStrokeColor(new Color(32,105,235));ring.setStrokeWidth(2);ring.setName("RGB ?");out.add(ring);
        }
    }
    void tint(java.awt.image.BufferedImage img,Rectangle area){
        for(int p:positions)if(area.contains(p%w,p/w))img.setRGB(p%w-area.x,p/w-area.y,0x285bea);
    }
    void paint(java.awt.Graphics2D out){
        Color old=out.getColor();out.setColor(new Color(32,105,235));
        for(Rectangle r:preview)out.drawOval(r.x-5,r.y-5,r.width+10,r.height+10);
        out.setColor(old);
    }
}
