package lens;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import javax.swing.*;
import ij.process.ImageProcessor;

/** Locally scaled visual aid, in physical lane order. Never returned as a measurement image. */
final class BlotStrip extends JPanel {
    WholeBlotGrid grid;
    final int[] collisions;
    final BufferedImage image;
    final JTable table;
    BlotTarget hint;
    boolean live;
    int trialLane=-1;
    Rectangle trial;
    BlotNearby trialBackground;
    static final Color TEAL=new Color(0,102,94),MUTE=new Color(89,98,108);
    BlotStrip(WholeBlotGrid grid,JTable table){
        this.grid=grid;this.table=table;
        collisions=new int[grid.slots.length];Arrays.fill(collisions,-1);
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(Math.max(680,grid.slots.length*31),131));
        setToolTipText("点选泳道定位表格。局部灰度拉伸仅供对照，亮带和暗带均以深色突出。原始像素保持不变。");
        image=display(grid);
        addMouseListener(new MouseAdapter(){
            public void mousePressed(MouseEvent e){
                int i=Math.max(0,Math.min(grid.slots.length-1,e.getX()*grid.slots.length/Math.max(1,getWidth())));
                table.getSelectionModel().setSelectionInterval(i,i);
                table.scrollRectToVisible(table.getCellRect(i,0,true));
            }
        });
        table.getSelectionModel().addListSelectionListener(e->{
            if(e.getValueIsAdjusting())return;
            int i=table.getSelectedRow();
            if(i>=0)scrollRectToVisible(new Rectangle(i*getWidth()/grid.slots.length,0,getWidth()/grid.slots.length+1,16));
            repaint();
        });
    }
    private static BufferedImage display(WholeBlotGrid g){
        Rectangle a=g.area;
        int w=Math.min(a.width,3072),h=Math.min(a.height,200);
        ImageProcessor ip=g.owner.plane.getProcessor();
        int dir=g.owner.dark?-1:1;
        double[] p=new double[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)
            p[y*w+x]=dir*ip.getf(a.x+(int)((x+.5)*a.width/w),a.y+(int)((y+.5)*a.height/h));
        double[] sorted=p.clone();Arrays.sort(sorted);
        double lo=sorted[p.length/50],hi=sorted[p.length-1-p.length/200];
        if(hi<=lo){lo=sorted[0];hi=sorted[p.length-1];}
        BufferedImage im=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        for(int i=0;i<p.length;i++){
            double z=hi<=lo?0:Math.sqrt(Math.max(0,Math.min(1,(p[i]-lo)/(hi-lo))));
            int v=(int)Math.round(250-239*z);
            im.setRGB(i%w,i/w,(v<<16)|(v<<8)|v);
        }
        return im;
    }
    protected void paintComponent(Graphics base){
        super.paintComponent(base);Graphics2D g=(Graphics2D)base.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int width=getWidth(),y=21,h=Math.max(4,getHeight()-43),n=grid.slots.length;
            g.drawImage(image,0,y,width,h,null);
            FontMetrics fm=g.getFontMetrics();
            Rectangle area=grid.area;
            for(int i=0;i<n;i++){
                int l=i*width/n,r=(i+1)*width/n;
                BlotLanes.Role role=(BlotLanes.Role)table.getModel().getValueAt(i,1);
                boolean active=role==BlotLanes.Role.SAMPLE,selected=table.isRowSelected(i);
                Color type=active?TEAL:MUTE;
                WholeBlotGrid.Slot state=grid.slots[i];
                boolean test=live&&i==trialLane&&trial!=null;
                if(!active||live&&state.decision<0&&!selected){
                    g.setColor(new Color(207,212,216,185));g.fillRect(l,y,r-l,h);
                    g.setColor(MUTE);g.drawLine(l+2,y+h-1,r-2,y+1);
                }else{
                    boolean known=hint!=null&&hint.available(i+1);
                    Rectangle b=test?trial:live&&state.chosen!=null?state.chosen:known?hint.box(i+1):state.candidate;
                    int x0=(int)Math.round((b.x-area.x)*(double)width/area.width);
                    int y0=y+(int)Math.round((b.y-area.y)*(double)h/area.height);
                    int bw=(int)Math.round(b.width*(double)width/area.width);
                    int bh=(int)Math.round(b.height*(double)h/area.height);
                    BlotNearby paired=test?trialBackground:live&&state.usedNearby?state.nearby:null;
                    if(paired!=null){
                        for(Rectangle strip:new Rectangle[]{paired.above,paired.below}){
                            int top=y+(int)Math.round((strip.y-area.y)*(double)h/area.height);
                            int size=Math.max(1,(int)Math.round(strip.height*(double)h/area.height));
                            g.setColor(new Color(247,150,18,85));g.fillRect(x0,top,bw,size);
                            g.setColor(new Color(186,86,0));g.drawRect(x0,top,Math.max(1,bw-1),Math.max(1,size-1));
                        }
                    }
                    g.setColor(test?new Color(170,60,191):collisions[i]>=0?new Color(199,50,38):live&&state.decision>0?new Color(2,154,63):
                        known?new Color(0,158,170):new Color(222,121,15));
                    g.setStroke(new BasicStroke(1.65f));
                    if(hint==null||!hint.pair()||known)g.drawRect(x0+1,y0,Math.max(2,bw-2),Math.max(2,bh));
                    else{
                        String mark="?";g.setColor(new Color(183,67,39));
                        g.drawString(mark,(l+r-fm.stringWidth(mark))/2,y+h/2);
                    }
                }
                g.setStroke(new BasicStroke(1));
                g.setColor(new Color(0,20,38,55));g.drawLine(l,y,l,y+h);
                if(selected){
                    g.setColor(new Color(39,72,155));
                    g.fillRect(l,0,r-l,y);g.drawRect(l,y,r-l-1,h);g.setColor(Color.WHITE);
                }else g.setColor(type);
                String num=String.valueOf(i+1);
                g.drawString(num,(l+r-fm.stringWidth(num))/2,15);
                String caption=fm.stringWidth(role.title)+6<=r-l?role.title:role.mark;
                if(live&&active){
                    String value=test?"试算":state.decision<0?"忽略":state.decision>0?state.status():"待核";
                    caption=fm.stringWidth(value)+4<=r-l?value:value.substring(value.length()-1);
                }
                g.setColor(type);g.drawString(caption,(l+r-fm.stringWidth(caption))/2,y+h+16);
            }
        }finally{g.dispose();}
    }
}
