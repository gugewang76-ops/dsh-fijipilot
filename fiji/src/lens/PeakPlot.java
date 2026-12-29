package lens;

import ij.process.ImageProcessor;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.function.*;
import lens.LanePeaks.Trace;
import lens.LanePeaks.Peak;
import static lens.WholeBlotPanel.shorten;

/** Pixel preview and profile share a horizontal axis in ORIGINAL Y pixels.
 * Preview is reduced for display only. Measurements use every row. */
final class PeakPlot extends JPanel {
    static final Color INK=new Color(30,56,74),TEAL=new Color(0,111,100),ORANGE=new Color(190,77,11),
        PALE=new Color(225,237,251),GREEN=new Color(197,235,221),SLATE=new Color(68,88,111);
    static final int LEFT=82,RIGHT=30;
    final LanePeaks book;
    final BiConsumer<Integer,Integer> choose;
    BufferedImage patch;
    Trace t;
    Peak preview;
    int a,b,drag=-1,hover=-1;
    double min,max;
    boolean showHints=true;
    static BufferedImage raster(ImageProcessor src,Rectangle r,boolean transpose){
        int w=Math.min(r.width,transpose?92:1450),h=Math.min(r.height,transpose?8000:230);
        BufferedImage out=new BufferedImage(transpose?h:w,transpose?w:h,BufferedImage.TYPE_INT_RGB);
        double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        float[] values=new float[w*h];
        for(int j=0;j<h;j++){
            int y=r.y+(int)((j+.5)*r.height/h);
            for(int i=0;i<w;i++){
                float v=src.getf(r.x+(int)((i+.5)*r.width/w),y);
                values[j*w+i]=v;
                if(!Float.isFinite(v))continue;
                min=Math.min(min,v);max=Math.max(max,v);
            }
        }
        for(int j=0;j<h;j++)for(int i=0;i<w;i++){
            double v=values[j*w+i];int shade=min<max?(int)Math.round(255*(v-min)/(max-min)):128;
            int rgb=Double.isFinite(v)?shade*0x010101:0xFF6633;
            out.setRGB(transpose?j:i,transpose?i:j,rgb);
        }
        return out;
    }
    static final class MapView extends JPanel {
        final LanePeaks book;
        final BufferedImage image;
        int lane;
        Peak preview;
        MapView(LanePeaks data,IntConsumer select){
            book=data;image=raster(book.source.plane.getProcessor(),book.region,false);
            setPreferredSize(new Dimension(730,102));setBackground(new Color(249,251,253));
            getAccessibleContext().setAccessibleName("原图方向的泳道分布，点击切换泳道");
            setToolTipText("点选泳道。白线为道界，青框为本次取样范围，橙框为预览。显示按框内灰度拉伸。");
            addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){
                if(!SwingUtilities.isLeftMouseButton(e))return;
                int i=(int)((e.getX()+.5)*book.lanes.length/getWidth());
                if(i>=0&&i<book.lanes.length)select.accept(i);
            }});
        }
        protected void paintComponent(Graphics raw){
            super.paintComponent(raw);Graphics2D g=(Graphics2D)raw.create();
            try{
                int w=getWidth(),h=getHeight()-21;
                g.drawImage(image,0,0,w,h,null);
                g.setFont(getFont().deriveFont(Font.BOLD,12f));
                for(int i=0;i<book.lanes.length;i++){
                    Trace q=book.lanes[i];int l=(int)Math.round(i*(double)w/book.lanes.length);
                    int r=(int)Math.round((i+1.)*w/book.lanes.length);
                    boolean skip=q.state==LanePeaks.State.EXCLUDED||q.state==LanePeaks.State.SKIPPED;
                    if(skip){g.setColor(new Color(0,0,0,123));g.fillRect(l,0,r-l,h);}
                    g.setColor(new Color(255,255,255,170));g.drawLine(l,0,l,h);
                    g.setColor(lane==i?TEAL:skip?Color.GRAY:SLATE);
                    if(lane==i||r-l>25||i%Math.max(1,35/Math.max(r-l,1))==0&&Math.abs(i-lane)*(r-l)>22){
                        String label=skip?"×"+q.lane:""+q.lane;
                        g.drawString(label,Math.max(0,(l+r-g.getFontMetrics().stringWidth(label))/2),h+15);
                    }
                    if(q.state==LanePeaks.State.CONFIRMED){g.setColor(TEAL);g.fillRect(l+1,h-3,r-l-2,3);}
                }
                Trace q=book.lanes[lane];
                int x=(int)Math.round((q.span.x-book.region.x)*(double)w/book.region.width);
                int width=Math.max(1,(int)Math.round(q.span.width*(double)w/book.region.width));
                g.setStroke(new BasicStroke(2.5f));g.setColor(new Color(0,196,164));g.drawRect(x,1,width,h-2);
                for(Peak p:q.items){g.setColor(new Color(0,199,165));drawBox(g,p,x,width,h,q.n);}
                if(preview!=null){
                    PeakInterpolation v=preview.guide;
                    if(v!=null){
                        double scale=w/(double)book.region.width;
                        int ax=(int)Math.round((v.ax+.5*q.span.width-book.region.x)*scale);
                        int bx=(int)Math.round((v.bx+.5*q.span.width-book.region.x)*scale);
                        g.setColor(v.current()?new Color(8,90,158):new Color(169,41,48));
                        g.setStroke(new BasicStroke(1.6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND,1,new float[]{5,3},0));
                        g.drawLine(ax,v.loA*h/q.n,bx,v.loB*h/q.n);
                        g.drawLine(ax,v.hiA*h/q.n,bx,v.hiB*h/q.n);
                        g.setStroke(new BasicStroke(2f));
                        for(int[] pt:new int[][]{{ax,v.loA},{ax,v.hiA},{bx,v.loB},{bx,v.hiB}})
                            g.fillOval(pt[0]-3,pt[1]*h/q.n-3,6,6);
                    }
                    g.setColor(new Color(247,126,26));drawBox(g,preview,x,width,h,q.n);
                }
            }finally{g.dispose();}
        }
        private void drawBox(Graphics2D g,Peak p,int x,int w,int h,int n){
            g.drawRect(x,p.first*h/n,w,Math.max(2,p.size()*h/n));
        }
    }
    PeakPlot(LanePeaks data,BiConsumer<Integer,Integer> selection){
        book=data;choose=selection;setOpaque(true);setBackground(Color.WHITE);
        setPreferredSize(new Dimension(730,247));getAccessibleContext().setAccessibleName("逐行像素均值和带区基线");
        setToolTipText("点选峰或拖动区间");
        MouseAdapter events=new MouseAdapter(){
            public void mousePressed(MouseEvent e){
                if(t==null||!SwingUtilities.isLeftMouseButton(e)||!inside(e))return;
                drag=at(e.getX());hover=drag;repaint();
            }
            public void mouseExited(MouseEvent e){if(drag<0){hover=-1;repaint();}}
            public void mouseMoved(MouseEvent e){hover=inside(e)?at(e.getX()):-1;repaint();}
            public void mouseDragged(MouseEvent e){if(drag>=0){hover=at(e.getX());repaint();}}
            public void mouseReleased(MouseEvent e){
                if(drag<0)return;
                int l=drag,r=at(e.getX());drag=-1;hover=-1;repaint();
                choose.accept(Math.min(l,r),Math.max(l,r));
            }
        };
        addMouseListener(events);addMouseMotionListener(events);
    }
    void bind(Trace q){
        t=q;preview=null;drag=hover=-1;
        patch=raster(book.source.plane.getProcessor(),t.span,true);full();
    }
    void full(){showRange(0,t.n-1);}
    void focus(Peak p){
        int space=Math.max(5,p.size()/2);
        showRange(Math.max(0,p.first-space),Math.min(t.n-1,p.last+space));
    }
    private void showRange(int from,int to){
        a=from;b=to;
        min=max=t.mean[a];
        for(int j=a+1;j<=b;j++){min=Math.min(min,t.mean[j]);max=Math.max(max,t.mean[j]);}
        if(max==min){double range=Math.max(1,Math.abs(min)*.01);min-=range;max+=range;}
        repaint();
    }
    int widthPx(){return Math.max(1,getWidth()-LEFT-RIGHT);}
    int x(int y){return LEFT+(int)Math.round((y-a+.5)*widthPx()/(b-a+1.));}
    int at(int x){return Math.max(a,Math.min(b,a+(int)Math.floor((x-LEFT)*(b-a+1.)/widthPx())));}
    boolean inside(MouseEvent e){return t!=null&&e.getX()>=LEFT&&e.getX()<getWidth()-RIGHT;}
    int y(double value){
        double norm=Math.max(0,Math.min(1,(value-min)/(max-min)));
        return 70+(int)Math.round((getHeight()-104)*(t.sign>0?1-norm:norm));
    }
    public String getToolTipText(MouseEvent e){
        if(!inside(e))return null;
        int k=at(e.getX());String extra="";
        if(preview!=null&&preview.contains(k))extra="  ·  基线 "+shorten(preview.base(k))+"  ·  有符号差 "+shorten(t.sign*(t.mean[k]-preview.base(k)));
        return "Y "+(t.span.y+k)+"  ·  均值 "+shorten(t.mean[k])+"  ·  像素和 "+shorten(t.raw[k])+extra;
    }
    private void shade(Graphics2D g,int u,int v,Color c){
        int s=LEFT+(int)Math.round((u-a)*(double)widthPx()/(b-a+1));
        int e=LEFT+(int)Math.round((v-a+1.)*widthPx()/(b-a+1));
        g.setColor(c);g.fillRect(s,64,Math.max(1,e-s),getHeight()-91);
    }
    private void base(Graphics2D g,Peak p,Color c){
        g.setColor(c);g.setStroke(new BasicStroke(2f));
        int lo=Math.max(a,p.first),hi=Math.min(b,p.last);
        if(lo>hi)return;
        g.drawLine(x(lo),y(p.base(lo)),x(hi),y(p.base(hi)));
        for(int row:new int[]{p.first,p.last})if(row>=a&&row<=b){
            int xp=x(row);g.fillOval(xp-3,y(p.base(row))-3,7,7);g.drawLine(xp,10,xp,59);
        }
    }
    protected void paintComponent(Graphics raw){
        super.paintComponent(raw);if(t==null)return;Graphics2D g=(Graphics2D)raw.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setFont(getFont().deriveFont(Font.PLAIN,12f));
            g.setColor(INK);g.drawString("取样窗",8,23);g.drawString("纵向展开",8,43);
            g.drawImage(patch,LEFT,8,getWidth()-RIGHT,55,a,0,b+1,patch.getHeight(),null);
            g.setColor(SLATE);
            for(int i=0;i<=2;i++){
                double v=min+i*.5*(max-min);
                g.drawString(shorten(v),4,y(v)+4);
            }
            int ticks=Math.min(6,Math.max(1,widthPx()/83));
            for(int i=0;i<=ticks;i++){
                int k=a+(int)Math.round(i*(b-a)/(double)ticks);String value=""+(k+t.span.y);
                g.drawString(value,x(k)-g.getFontMetrics().stringWidth(value)/2,getHeight()-8);
            }
            g.drawString("原图 Y",8,getHeight()-8);
            g.clipRect(LEFT,0,widthPx(),getHeight()-24);
            if(showHints)for(Peak p:t.hints)shade(g,p.first,p.last,PALE);
            for(Peak p:t.items)shade(g,p.first,p.last,GREEN);
            if(preview!=null)shade(g,preview.first,preview.last,new Color(254,220,165,190));
            g.setColor(new Color(180,196,204,165));
            for(int i=0;i<=2;i++){int yp=y(min+i*.5*(max-min));g.drawLine(LEFT,yp,getWidth()-RIGHT,yp);}
            g.setColor(INK);g.setStroke(new BasicStroke(1.6f));
            java.awt.geom.Path2D curve=new java.awt.geom.Path2D.Double();curve.moveTo(x(a),y(t.mean[a]));
            for(int j=a+1;j<=b;j++)curve.lineTo(x(j),y(t.mean[j]));
            g.draw(curve);
            for(Peak p:t.items)base(g,p,TEAL);
            if(showHints){
                g.setColor(new Color(40,102,179));
                for(Peak p:t.hints)if(p.apex>=a&&p.apex<=b)g.fillOval(x(p.apex)-3,y(t.mean[p.apex])-3,7,7);
            }
            if(preview!=null)base(g,preview,ORANGE);
            if(hover>=0){
                if(drag>=0)shade(g,Math.min(drag,hover),Math.max(drag,hover),new Color(253,159,62,99));
                g.setColor(SLATE);g.setStroke(new BasicStroke(1));g.drawLine(x(hover),4,x(hover),getHeight()-28);
            }
        }finally{g.dispose();}
    }
}
