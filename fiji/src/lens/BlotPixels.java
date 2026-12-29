package lens;
import ij.process.ImageProcessor;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.Locale;

/** A local, read-only view of one quantified band, independent of the display LUT.
 * The trace is an average across the width at each stored Y coordinate. */
final class BlotPixels extends JPanel {
    private static final Color INK=new Color(18,54,67),TEAL=new Color(0,112,105),EDGE=new Color(228,61,43);
    private static final int MARGIN=14,TOP=31,BOTTOM=29;
    private static final int MAX=1200000;
    private final Rectangle plot=new Rectangle();
    private BufferedImage raster;
    private Rectangle roi;
    private ImageProcessor plane;
    private double[] means;
    private double bg,min,max;
    private boolean dark,integer,marked;
    private int limit;
    private String message;
    BlotPixels(){
        setOpaque(true);setBackground(new Color(247,250,249));
        setPreferredSize(new Dimension(625,158));setMinimumSize(new Dimension(400,152));setMaximumSize(new Dimension(4000,190));
        setToolTipText("移到图上查看原始坐标和灰度。只显示已取框或最近一次试算的范围。");
        getAccessibleContext().setAccessibleName("泳道像素与逐行均值");
    }
    static String summary(WholeBlotQuant.Item m,int depth,boolean dark){
        if(m==null)return "点选泳道，或在查漏中点「试算当前框」";
        if(depth==32)return "32 位浮点 · 不判定位深极值 · "+fmt(m.minimum)+" – "+fmt(m.maximum);
        int k=dark?0:depth==8?255:65535;
        String ratio=String.format(Locale.ROOT,"%.2f",m.clipped*100./m.n);
        if(m.clipped>0&&"0.00".equals(ratio))ratio="<0.01";
        return "灰度 "+k+"  ·  "+m.clipped+" / "+m.n+" px  ("+ratio+"%)"+(m.marked+m.backgroundMarked>0?"  ·  含彩色标记？":m.clipped>0?"  ·  请检查曝光":"  ·  线性未验证");
    }
    static String fmt(double x){return WholeBlotPanel.shorten(x);}
    boolean ready(){return raster!=null;}
    double mean(int r){return means[r];}
    void clear(){raster=null;roi=null;plane=null;means=null;message="请在表中选择一个泳道，或先试算手绘框。";plot.setBounds(0,0,0,0);repaint();}
    void present(WholeBlot.Analysis a,WholeBlotQuant.Item m){
        clear();if(m==null||a==null)return;
        Rectangle r=new Rectangle(m.band.rect);
        if(m.n>MAX||r.width>8192||r.height>8192){
            message="框较大，局部预览已省略。极值像素仍按完整带框统计。";return;
        }
        plane=a.plane.getProcessor();roi=r;dark=a.dark;integer=plane.getBitDepth()!=32;
        limit=dark?0:plane.getBitDepth()==8?255:65535;
        bg=m.bg;min=m.minimum;max=m.maximum;
        means=new double[r.height];raster=new BufferedImage(r.width,r.height,BufferedImage.TYPE_INT_RGB);
        for(int j=0;j<r.height;j++){
            double sum=0,c=0;
            for(int i=0;i<r.width;i++){
                double v=plane.getf(r.x+i,r.y+j),next=sum+v;
                c+=Math.abs(sum)>=Math.abs(v)?(sum-next)+v:(v-next)+sum;sum=next;
                int shade=max>min?(int)Math.round((v-min)*255/(max-min)):128;
                raster.setRGB(i,j,integer&&v==limit?EDGE.getRGB():shade*0x010101);
            }
            means[j]=(sum+c)/r.width;
        }
        marked=m.marked>0&&a.marks!=null;
        if(marked)a.marks.tint(raster,r);
        repaint();
    }
    @Override public String getToolTipText(MouseEvent e){
        if(!ready()||!plot.contains(e.getPoint()))return null;
        int u=(int)((e.getX()-plot.x+.5)*roi.width/plot.width),v=(int)((e.getY()-plot.y+.5)*roi.height/plot.height);
        u=Math.min(u,roi.width-1);v=Math.min(v,roi.height-1);
        float value=plane.getf(roi.x+u,roi.y+v);
        return "原图 ("+(roi.x+u)+", "+(roi.y+v)+")  灰度 "+(integer?Integer.toString((int)value):Float.toString(value))
            +(integer&&value==limit?"  ·  信号方向极值":"")+"  ·  此行均值 "+fmt(means[v]);
    }
    @Override protected void paintComponent(Graphics raw){
        super.paintComponent(raw);Graphics2D g=(Graphics2D)raw.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(getFont().deriveFont(Font.PLAIN,12f));g.setColor(INK);
            if(!ready()){g.drawString(message==null?"请选择泳道":message,MARGIN,40);return;}
            int w=getWidth(),h=getHeight(),left=w*52/100,H=Math.max(1,h-TOP-BOTTOM);
            if(w<360||h<95){plot.setBounds(0,0,0,0);g.drawString("请拉宽窗口",MARGIN,40);return;}
            int rw=left-MARGIN*2;
            double scale=Math.min(rw/(double)roi.width,H/(double)roi.height);
            int pw=Math.max(1,(int)Math.round(roi.width*scale)),ph=Math.max(1,(int)Math.round(roi.height*scale));
            plot.setBounds(MARGIN+(rw-pw)/2,TOP+(H-ph)/2,pw,ph);
            g.drawString((dark?"暗带":"亮带")+" · 框内拉伸  "+fmt(min)+" – "+fmt(max),MARGIN,19);
            g.setColor(new Color(215,226,228));g.fillRect(MARGIN,TOP,rw,H);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(raster,plot.x,plot.y,pw,ph,null);
            g.setColor(integer?EDGE:INK);
            g.drawString(marked?"蓝色疑似标记 · 红色信号极值":integer?"红色为信号极值"+(scale<1?" · 缩略可能省略像素":" · 悬停查看灰度"):"浮点原值 · 悬停查看灰度",MARGIN,h-9);
            int x0=left+6,x1=w-MARGIN;
            g.setColor(INK);g.drawString("逐行灰度均值 · 横轴从低到高",x0,19);
            double lo=Double.isFinite(bg)?Math.min(bg,min):min,hi=Double.isFinite(bg)?Math.max(bg,max):max;
            double span=hi-lo;
            g.setColor(new Color(224,233,233));g.fillRect(x0,TOP,x1-x0,H);
            if(Double.isFinite(bg)){
                int x=pos(bg,lo,span,x0,x1);
                g.setColor(new Color(196,111,10));g.setStroke(new BasicStroke(1.7f));
                g.drawLine(x,TOP,x,TOP+H-1);
            }
            g.setColor(TEAL);g.setStroke(new BasicStroke(1.8f));
            int prev=0,py=0;
            for(int i=0;i<means.length;i++){
                int x=pos(means[i],lo,span,x0,x1),y=TOP+(int)((i+.5)*H/means.length);
                if(i>0)g.drawLine(prev,py,x,y);
                else g.fillOval(x-2,y-2,4,4);
                prev=x;py=y;
            }
            g.setColor(INK);g.drawString(Double.isFinite(bg)?"橙线为扣除背景 "+fmt(bg):"无可用扣除背景",x0,h-9);
        }finally{g.dispose();}
    }
    private static int pos(double v,double low,double span,int x0,int x1){
        return span>0?x0+(int)Math.round((v-low)*(x1-x0)/span):(x0+x1)/2;
    }
}
