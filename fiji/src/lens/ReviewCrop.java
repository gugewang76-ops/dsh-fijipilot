package lens;

import ij.process.ImageProcessor;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.*;

/** A small display-only view. Each displayed plane has independent local contrast.
 * No pixels from this view are ever measured or saved to the model. */
final class ReviewCrop {
    static final String[] VIEWS={"测量通道","核通道","胞质通道","双色叠加"};
    static final String NOTE="局部独立拉伸，仅供看轮廓。紫为核，绿为胞质。不同图和通道不可比亮度。";
    private static final String[] MEMBRANE_VIEWS={"测量通道","膜通道","测量＋细胞轮廓","膜与测量叠加"};
    private static final String[] COMPACT_VIEWS={"测量通道","核通道","测量＋当前轮廓","核与测量叠加"};
    static String[] views(Analysis a){
        return a!=null&&a.cellPlan!=null&&a.cellPlan.single?(a.cellPlan.membrane?MEMBRANE_VIEWS:COMPACT_VIEWS):VIEWS;
    }
    final String[] captions;
    final String note;
    final int x0,y0,side,width,height;
    private final Plane signal,body,nuclei;
    private final ImageProcessor labels;
    private boolean border(int x,int y){
        float id=labels.getf(x,y);
        return id>0&&(x==0||x+1>=width||y==0||y+1>=height||
            labels.getf(x-1,y)!=id||labels.getf(x+1,y)!=id||labels.getf(x,y-1)!=id||labels.getf(x,y+1)!=id);
    }
    private final class Plane{
        final ImageProcessor p;
        final double lo,gain;
        Plane(ImageProcessor p){
            this.p=p;
            double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
            for(int y=Math.max(0,y0);y<Math.min(height,y0+side);y++){
                for(int x=Math.max(0,x0);x<Math.min(width,x0+side);x++){
                    float v=p.getf(x,y);
                    if(Float.isFinite(v)){low=Math.min(low,v);high=Math.max(high,v);}
                }
            }
            lo=low;gain=high>low?1/(high-low):0;
        }
        int at(int x,int y){
            return (int)(234*Math.sqrt(Math.min(1,Math.max(0,(p.getf(x,y)-lo)*gain))));
        }
    }
    ReviewCrop(Analysis a,int x,int y,int size){
        width=a.gray.getWidth();height=a.gray.getHeight();x0=x;y0=y;side=size;
        signal=new Plane(a.gray.getProcessor());
        captions=views(a);
        boolean compact=captions==COMPACT_VIEWS||captions==MEMBRANE_VIEWS;
        note=captions==MEMBRANE_VIEWS?"局部独立拉伸，仅供核对。黄线为当前轮廓，"+(a.cellPlan.nucleus==a.p.channel?"膜与测量为同一通道。":"紫为膜，绿为测量。"):compact?"局部独立拉伸，仅供核对。黄线为当前轮廓，"+(a.cellPlan.nucleus==a.p.channel?"核与测量为同一通道。":"紫为核，绿为测量。")+"不代表细胞膜。":NOTE;
        labels=compact&&a.result!=null&&a.result.instances!=null?a.result.instances.getProcessor():null;
        if(a.cellPlan==null){body=nuclei=signal;return;}
        nuclei=a.cellPlan.nucleus==a.p.channel?signal:new Plane(CellPlan.reference(a,true));
        body=compact||a.cellPlan.body==a.p.channel?signal:new Plane(CellPlan.reference(a,false));
    }
    int rgb(int mode,int x,int y){
        if(x<0||y<0||x>=width||y>=height)return 0;
        if(mode==2&&labels!=null&&border(x,y))return 0xffd43c;
        if(mode!=3)return (mode==1?nuclei:mode==2?body:signal).at(x,y)*65793;
        int v=nuclei.at(x,y),b=body.at(x,y);
        return (v<<16)|(b<<8)|Math.min(255,v+(b>>3));
    }
    BufferedImage image(int mode){
        BufferedImage im=new BufferedImage(side,side,BufferedImage.TYPE_INT_RGB);
        for(int j=0;j<side;j++)for(int i=0;i<side;i++)im.setRGB(i,j,rgb(mode,x0+i,y0+j));
        return im;
    }
    /** Zoomed crop for count review. Click for all three channels in registration. */
    static final class Thumbnail extends JPanel {
        private ReviewCrop crop;
        private BufferedImage pixels;
        private PointDraft preview;
        private ij.ImagePlus work;
        Thumbnail(){
            setPreferredSize(new Dimension(108,100));setMinimumSize(new Dimension(72,72));
            setBackground(new Color(17,36,43));setVisible(false);
            setToolTipText("单击看大图和各通道。"+NOTE);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter(){
                public void mouseClicked(java.awt.event.MouseEvent e){if(crop!=null)enlarge();}
            });
        }
        void set(Analysis a,int index){
            crop=null;pixels=null;preview=null;work=null;
            if(a!=null&&a.cellPlan!=null&&index>=0&&index<a.result.suspects.size()){
                Rectangle b=a.result.suspects.get(index).getBounds();
                int centerX=b.x+b.width/2,centerY=b.y+b.height/2;
                int side=Math.max(a.cellPlan.single?48:96,Math.max(b.width,b.height)+18);
                CellCheck c=CellCheck.lookup(a,index);
                if(c!=null&&c.missed!=null){
                    int w=a.gray.getWidth(),farthest=0;
                    for(int point:c.missed)farthest=Math.max(farthest,
                        Math.max(Math.abs(point%w-centerX),Math.abs(point/w-centerY)));
                    side=Math.max(side,2*farthest+28);
                }
                side=Math.min(480,side);
                crop=new ReviewCrop(a,centerX-side/2,centerY-side/2,side);
                setToolTipText("单击看大图和各通道。"+crop.note);
                pixels=crop.image(3);
            }
            setVisible(crop!=null);revalidate();repaint();
        }
        void point(PointDraft draft,ij.ImagePlus image){
            preview=draft;work=image;
            Rectangle b=draft.roi.getBounds();
            if(draft instanceof PointSplit)b=b.union(((PointSplit)draft).other.getBounds());
            int radial=Math.max(Math.max(draft.x-b.x,b.x+b.width-draft.x),Math.max(draft.y-b.y,b.y+b.height-draft.y));
            int size=Math.min(480,Math.max(112,2*radial+32));
            crop=new ReviewCrop(draft.owner,draft.x-size/2,draft.y-size/2,size);
            setToolTipText("单击看大图和各通道。"+crop.note);
            showEdit();setVisible(true);revalidate();
        }
        private boolean inside(boolean prior,ij.gui.Roi current,int x,int y){
            return prior?preview.original(x,y):current!=null&&current.isArea()&&current.contains(x,y);
        }
        private boolean beside(){
            return preview instanceof PointContour&&((PointContour)preview).addingBeside();
        }
        private BufferedImage annotated(boolean before,boolean after){
            BufferedImage picture=crop.image(3);
            ij.gui.Roi current=preview instanceof PointSplit?((PointSplit)preview).other:work.getRoi();
            if(beside()){
                BoxContour.Fringe edge=((PointContour)preview).fringe;
                Analysis a=preview.owner;
                for(int v=0;v<crop.side;v++)for(int u=0;u<crop.side;u++){
                    int x=u+crop.x0,y=v+crop.y0;
                    if(edge.neighbour(a,x,y)&&(!edge.neighbour(a,x-1,y)||!edge.neighbour(a,x+1,y)||
                        !edge.neighbour(a,x,y-1)||!edge.neighbour(a,x,y+1)))picture.setRGB(u,v,0xff65be);
                }
            }
            for(int pass=0;pass<2;pass++){
                boolean old=pass==0;
                if(old&&!before||!old&&!after)continue;
                for(int v=0;v<crop.side;v++)for(int u=0;u<crop.side;u++){
                    int x=u+crop.x0,y=v+crop.y0;
                    if(inside(old,current,x,y)&&(!inside(old,current,x-1,y)||!inside(old,current,x+1,y)
                        ||!inside(old,current,x,y-1)||!inside(old,current,x,y+1)))
                        picture.setRGB(u,v,old?0x38ddeb:0xffdc42);
                }
            }
            return picture;
        }
        void showEdit(){
            if(preview==null||crop==null||work==null)return;
            pixels=annotated(true,true);repaint();
        }
        private void enlarge(){
            int w=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width;
            int size=Math.max(120,Math.min(320,(w-130)/4));
            JPanel block=new JPanel(new GridLayout(1,4,4,2));
            for(int k=0;k<4;k++){
                BufferedImage image=preview==null?crop.image(k):k==0?crop.image(3):k==1?annotated(true,false):
                    k==2?annotated(false,true):crop.image(0);
                String caption=preview==null?crop.captions[k]:preview instanceof PointSplit?new String[]{"双色原图","区域一 · 青","区域二 · 黄","测量通道"}[k]:new String[]{"双色原图","原轮廓 · 青","当前选区 · 黄","测量通道"}[k];
                if(beside()&&k==1)caption=((PointContour)preview).target==null?"邻居 · 紫红":"邻居 · 紫红，备选 · 青";
                JLabel cell=new JLabel(caption,new ImageIcon(image.getScaledInstance(size,size,Image.SCALE_FAST)),SwingConstants.CENTER);
                cell.setVerticalTextPosition(SwingConstants.BOTTOM);cell.setHorizontalTextPosition(SwingConstants.CENTER);
                block.add(cell);
            }
            String measurement=preview instanceof PointContour?((PointContour)preview).readout(work.getRoi()):null;
            if(measurement!=null){
                JTextArea info=new JTextArea(measurement);info.setEditable(false);info.setLineWrap(true);
                info.setBackground(block.getBackground());info.setRows(2);
                Object[] rows={block,info,crop.note,beside()?"紫红轮廓保持原样。确认补入后计数增加 1 个。请先核对两个目标是否独立。":"交并比只比较两个轮廓。当前选区为预览，采纳前不会写入计数或测量。"};
                JOptionPane.showMessageDialog(this,rows,"初始轮廓与当前选区",JOptionPane.PLAIN_MESSAGE);
                return;
            }
            JOptionPane.showMessageDialog(this,new Object[]{block,crop.note,preview==null?"疑点位于各图正中，读数仍使用原始测量平面。":preview instanceof PointSplit?"试分未修改计数。手画替代线请在副本核对。":"点选目标在中心。仅显示局部，请在工作副本上核对完整选区，再采纳。"},"配准通道对照",JOptionPane.PLAIN_MESSAGE);
        }
        protected void paintComponent(Graphics g){
            super.paintComponent(g);
            if(pixels==null)return;
            int w=getWidth(),h=getHeight(),d=Math.min(w,h);
            g.drawImage(pixels,(w-d)/2,(h-d)/2,d,d,null);
            if(preview==null){g.setColor(Color.YELLOW);g.drawOval(w/2-8,h/2-8,16,16);}
        }
    }
}
