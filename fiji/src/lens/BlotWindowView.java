package lens;

import ij.process.ImageProcessor;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import javax.swing.*;
import static lens.WholeBlotPanel.shorten;

/** Show the current and trial rectangle on a single, identically windowed
 * raster. The thumbnail is never used for measurement, export or feedback. */
final class BlotWindowView extends JPanel {
    private static final Color INK=new Color(18,54,67),TEAL=new Color(0,103,95),
        OLD=new Color(223,56,139),TRIAL=new Color(0,163,137),BG=new Color(231,121,7);
    private final Rectangle left=new Rectangle(),right=new Rectangle();
    private Rectangle field,previous;
    Rectangle area;
    private BufferedImage image;
    private ImageProcessor plane;
    private Rectangle[] strips;
    private String before,after,legend;
    BlotWindowView(){
        setOpaque(true);setBackground(new Color(246,250,249));
        setMinimumSize(new Dimension(380,174));setPreferredSize(new Dimension(614,220));
        setMaximumSize(new Dimension(5000,268));setToolTipText("");
        getAccessibleContext().setAccessibleName("整膜局部 · 原始框和最近试算对照");
    }
    void clear(){
        field=previous=area=null;plane=null;image=null;strips=null;
        left.setBounds(0,0,0,0);right.setBounds(left);
        getAccessibleContext().setAccessibleDescription(null);
        repaint();
    }
    boolean ready(){return area!=null&&image!=null;}
    private static int sample(int v,int n,int span){return Math.min(span-1,(int)((v+.5)*span/n));}
    void present(BlotFix trial,double prior){
        clear();
        plane=trial.source.plane.getProcessor();
        area=new Rectangle(trial.area);
        previous=trial.previous==null?null:new Rectangle(trial.previous);
        Rectangle base=previous==null?new Rectangle(area):area.union(previous);
        base.grow(Math.max(7,base.width/2),Math.max(7,base.height));
        field=base.intersection(new Rectangle(0,0,plane.getWidth(),plane.getHeight()));
        int w=Math.min(500,field.width),h=Math.min(340,field.height);
        image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        double[] data=new double[w*h];
        int at=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)
            data[at++]=plane.getf(field.x+sample(x,w,field.width),field.y+sample(y,h,field.height));
        // A robust common stretch keeps a bright paper border or a hot pixel
        // from washing out a faint blot. Hover always reads the original plane.
        double[] sorted=data.clone();Arrays.sort(sorted);
        double lo=sorted[at/100],hi=sorted[at-1-at/100];
        if(!(lo<hi)){lo=sorted[0];hi=sorted[at-1];}
        for(int i=0;i<at;i++){
            int v=hi>lo?(int)Math.round(255.*Math.max(0.,Math.min(1.,(data[i]-lo)/(hi-lo)))):128;
            image.setRGB(i%w,i/w,v*0x010101);
        }
        strips=trial.sample.strips.toArray(new Rectangle[0]);
        before=previous==null?"原图局部 · 未配对":"原框 "+sizeText(previous)+" · 净积分 "+shorten(prior);
        after="试算 "+sizeText(area)+" · 净积分 "+shorten(trial.sample.net);
        boolean beyond=false;
        for(Rectangle r:strips)if(!field.contains(r))beyond=true;
        legend="同一灰度范围 "+shorten(lo)+" – "+shorten(hi)+" · 仅显示拉伸"+
            (beyond?" · 背景请看工作副本":strips.length>0?" · 橙线为背景":"");
        getAccessibleContext().setAccessibleDescription(before+" / "+after+" / "+legend);
        repaint();
    }
    private static String sizeText(Rectangle r){return r.width+"×"+r.height+" px";}
    @Override public String getToolTipText(java.awt.event.MouseEvent event){
        if(!ready())return null;
        for(Rectangle at:new Rectangle[]{left,right})if(at.contains(event.getPoint())){
            int x=field.x+sample(event.getX()-at.x,at.width,field.width);
            int y=field.y+sample(event.getY()-at.y,at.height,field.height);
            return "原图 ("+x+", "+y+") · 灰度 "+Float.toString(plane.getf(x,y));
        }
        return legend;
    }
    private void box(Graphics2D g,Rectangle area,Rectangle r,Color color,boolean dashed){
        if(r==null||!r.intersects(field))return;
        int x=area.x+(int)Math.round((r.x-field.x)*area.getWidth()/field.width);
        int y=area.y+(int)Math.round((r.y-field.y)*area.getHeight()/field.height);
        int w=Math.max(1,(int)Math.round(r.width*area.getWidth()/field.width)-1);
        int h=Math.max(1,(int)Math.round(r.height*area.getHeight()/field.height)-1);
        Shape clip=g.getClip();g.clip(area);
        g.setStroke(dashed?new BasicStroke(1.5f,0,0,1,new float[]{4,3},0):new BasicStroke(2));
        g.setColor(color);g.drawRect(x,y,w,h);g.setClip(clip);
    }
    private void center(Graphics2D g,String message,int mid,int y,int width){
        int length=g.getFontMetrics().stringWidth(message);
        if(length<=width)g.drawString(message,mid-length/2,y);
        else{
            int end=message.length();
            while(end>0&&g.getFontMetrics().stringWidth(message.substring(0,end)+"…")>width)end--;
            g.drawString(message.substring(0,end)+"…",mid-width/2,y);
        }
    }
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);
        Graphics2D g=(Graphics2D)graphics.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(INK);
            int w=getWidth(),h=getHeight();
            if(!ready()){center(g,"请核对工作副本上的矩形，点「试算当前框」查看对照",w/2,h/2,w-18);return;}
            int span=w/2-22;
            if(span<12||h<65)return;
            int top=29,bottom=h-29;
            double scale=Math.min(span/(double)field.width,(bottom-top)/(double)field.height);
            int sw=Math.max(1,(int)Math.round(field.width*scale)),sh=Math.max(1,(int)Math.round(field.height*scale));
            left.setBounds(w/4-sw/2,top+(bottom-top-sh)/2,sw,sh);
            right.setBounds(left);right.translate(w/2,0);
            g.setColor(INK);center(g,legend,w/2,h-9,w-16);
            g.setFont(getFont().deriveFont(Font.BOLD));
            center(g,before,w/4,19,span);
            g.setColor(TEAL);center(g,after,w/4+w/2,19,span);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for(Rectangle r:new Rectangle[]{left,right})g.drawImage(image,r.x,r.y,r.width,r.height,null);
            box(g,left,previous,OLD,false);
            for(Rectangle r:strips)box(g,right,r,BG,true);
            box(g,right,area,TRIAL,false);
        }finally{g.dispose();}
    }
}
