package lens;

import ij.process.ImageProcessor;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import javax.swing.*;
import lens.WholeBlot.Band;
import lens.WholeBlot.Row;
import lens.WholeBlotQuant.Item;

/** Both panels show exactly the same field, scaling and orientation. */
final class BlotBackgroundView extends JPanel {
    final BlotBalance study;
    private final Rectangle area;
    private BufferedImage image;
    private BlotBalance.Trial choice;
    static final Color MEASURE=new Color(0,91,199),REF=new Color(209,91,4),ALT=new Color(0,139,113);
    BlotBackgroundView(BlotBalance study){
        this.study=study;
        Rectangle focus=new Rectangle(study.original.rect);
        int x=Math.max(12,focus.width/3),y=Math.max(14,focus.height+Math.min(40,study.owner.settings.gap));
        focus.grow(x,y);
        if(study.manual!=null)focus.add(study.manual.above);
        for(Rectangle b:study.current.value.strips)focus.add(b);
        for(Rectangle b:study.automatic.value.strips)focus.add(b);
        if(study.group.gridArea!=null){
            Rectangle band=study.original.rect,range=study.group.gridArea;
            int from=Math.max(range.y,band.y-Math.min(study.up,2*band.height+40));
            int to=Math.min(range.y+range.height,band.y+band.height+Math.min(study.down,2*band.height+40));
            if(to>from)focus.add(new Rectangle(band.x,from,band.width,to-from));
        }
        focus.grow(4,4);
        ImageProcessor ip=study.owner.plane.getProcessor();
        area=focus.intersection(new Rectangle(ip.getWidth(),ip.getHeight()));
        image=raster(ip,area,study.owner.dark);
        setBackground(Color.WHITE);setPreferredSize(new Dimension(721,205));
    }
    private static BufferedImage raster(ImageProcessor ip,Rectangle p,boolean dark){
        int w=Math.min(p.width,800),h=Math.min(p.height,460);
        double[] pixels=new double[w*h];int dir=dark?-1:1;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)
            pixels[y*w+x]=dir*ip.getf(p.x+(int)((x+.5)*p.width/w),p.y+(int)((y+.5)*p.height/h));
        double[] sorted=pixels.clone();Arrays.sort(sorted);
        double low=sorted[0],high=sorted[sorted.length-1-sorted.length/1000];
        BufferedImage rendered=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        for(int i=0;i<pixels.length;i++){
            int v=high<=low?230:247-(int)(235*Math.sqrt(Math.max(0,Math.min(1,(pixels[i]-low)/(high-low)))));
            rendered.setRGB(i%w,i/w,v*0x010101);
        }
        return rendered;
    }
    boolean fits(BlotBalance.Trial t){
        if(t.value==null)return true;
        for(Rectangle b:t.value.strips)if(!area.contains(b))return false;
        return true;
    }
    void showChoice(BlotBalance.Trial choice){
        this.choice=choice;
        if(!fits(choice)){
            for(Rectangle b:choice.value.strips)area.add(b);
            image=raster(study.owner.plane.getProcessor(),area,study.owner.dark);
        }
        repaint();
    }
    private void box(Graphics2D g,Rectangle b,Color c,int x,int y,double scale){
        int l=x+(int)Math.round((b.x-area.x)*scale),t=y+(int)Math.round((b.y-area.y)*scale);
        int r=x+(int)Math.round((b.getMaxX()-area.x)*scale),u=y+(int)Math.round((b.getMaxY()-area.y)*scale);
        g.setColor(c);g.drawRect(l,t,Math.max(1,r-l),Math.max(1,u-t));
    }
    private void panel(Graphics2D g,int offset,int w,BlotBalance.Trial t,boolean old){
        int h=getHeight()-31;
        g.setColor(new Color(34,49,60));
        String label=old?"当前背景":t.method();
        FontMetrics metrics=g.getFontMetrics();
        g.drawString(label,offset+(w-metrics.stringWidth(label))/2,17);
        double scale=Math.min((w-8.)/area.width,(h-4.)/area.height);
        int dw=Math.max(1,(int)Math.round(area.width*scale)),dh=Math.max(1,(int)Math.round(area.height*scale));
        int x=offset+(w-dw)/2,y=25+(h-dh)/2;
        g.drawImage(image,x,y,dw,dh,null);
        Shape clip=g.getClip();g.clipRect(x,y,dw,dh);
        g.setStroke(new BasicStroke(1.1f));
        for(Row row:study.owner.rows)for(Band b:row.bands)
            if(b!=study.original&&area.intersects(b.rect))box(g,b.rect,new Color(82,82,87),x,y,scale);
        g.setStroke(new BasicStroke(2));
        box(g,study.original.rect,MEASURE,x,y,scale);
        Item v=t.value;
        if(v!=null)for(Rectangle b:v.strips)box(g,b,old?REF:ALT,x,y,scale);
        if(!old&&!t.available()&&t.above!=null)box(g,t.above,new Color(195,46,35),x,y,scale);
        g.setClip(clip);
    }
    protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);if(choice==null)return;
        Graphics2D g=(Graphics2D)graphics.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w=getWidth()/2;
            panel(g,0,w,study.current,true);panel(g,w,w,choice,false);
            g.setColor(new Color(223,227,231));g.drawLine(w,6,w,getHeight()-6);
        }finally{g.dispose();}
    }
}
