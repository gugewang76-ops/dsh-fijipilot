package lens;

import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import static lens.BoundaryAdvisor.Hint;

/** Registered display-only patches. The raw view has no proposal overlay. */
final class BoundaryCrops {
    static final Color GREEN=new Color(54,226,190),GOLD=new Color(255,196,72);
    static final class Patch extends JPanel {
        BufferedImage im;
        Patch(){setPreferredSize(new Dimension(185,152));setBackground(new Color(17,36,43));}
        void show(BufferedImage next){im=next;repaint();}
        protected void paintComponent(Graphics g){
            super.paintComponent(g);if(im==null)return;
            int s=Math.min(getWidth(),getHeight());g.drawImage(im,(getWidth()-s)/2,(getHeight()-s)/2,s,s,null);
        }
    }

    final Rectangle box;
    final int w,h,side,x0,y0,mode;
    private final int[] obj;
    private final ReviewCrop crop;
    private final boolean split,small;
    static Rectangle bounds(Hint focus){
        int w=focus.w,h=focus.h;
        Rectangle box=new Rectangle(focus.x,focus.y,1,1);
        for(int[] part:new int[][]{focus.first,focus.second})for(int j:part)box.add(j%w,j/w);
        box.grow(3,3);return box.intersection(new Rectangle(w,h));
    }
    BoundaryCrops(Analysis owner,Hint focus,int view,int cap){
        box=bounds(focus);w=focus.w;h=focus.h;
        split=focus.split;small=owner.cellPlan!=null&&owner.cellPlan.compact;
        mode=owner.cellPlan==null?0:view;
        side=Math.max(38,Math.min(cap,Math.max(box.width,box.height)+10));
        x0=box.x+(box.width-side)/2;y0=box.y+(box.height-side)/2;
        crop=new ReviewCrop(owner,x0,y0,side);
        obj=new int[side*side];
        int label=1;
        for(int[] part:new int[][]{focus.first,focus.second}){
            for(int i:part){int x=i%w-x0,y=i/w-y0;if(x>=0&&y>=0&&x<side&&y<side)obj[y*side+x]=label;}label++;
        }
    }
    boolean clipped(){return box.width>=side||box.height>=side;}
    BufferedImage signal(){return draw(false,false);}
    BufferedImage outline(boolean alternate){return draw(true,split==alternate);}
    private BufferedImage draw(boolean overlay,boolean separate){
        BufferedImage img=new BufferedImage(side,side,BufferedImage.TYPE_INT_RGB);
        for(int i=0;i<obj.length;i++){
            int cx=i%side,cy=i/side,x=cx+x0,y=cy+y0;
            if(x<0||y<0||x>=w||y>=h)continue;
            int shade=crop.rgb(mode==2&&obj[i]>0&&small?0:mode,x,y);
            if(obj[i]>0&&overlay){
                int id=obj[i];
                boolean edge=cx==0||cy==0||cx+1==side||cy+1==side
                    ||obj[i-1]==0||obj[i+1]==0||obj[i-side]==0||obj[i+side]==0
                    ||separate&&(obj[i-1]!=id||obj[i+1]!=id||obj[i-side]!=id||obj[i+side]!=id);
                Color c=id==2&&separate?GOLD:GREEN;
                if(edge)shade=c.getRGB();
                else if(mode!=3){int v=shade&255;shade=((v*4+c.getRed())/5<<16)|((v*4+c.getGreen())/5<<8)|(v*4+c.getBlue())/5;}
            }
            img.setRGB(cx,cy,shade);
        }
        return img;
    }
}
