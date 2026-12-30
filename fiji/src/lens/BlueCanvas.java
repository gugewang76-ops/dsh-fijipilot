package lens;

import ij.gui.Roi;
import ij.gui.ShapeRoi;
import ij.process.ImageProcessor;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.*;
import javax.swing.*;
import static lens.Blue.*;

/** Pixel-centred viewport with a single invertible image/screen transform.
 * A resized screen preview is never used as a measurement input. */
final class BlueCanvas extends JComponent implements BandPointer.Plane {
    final BlueHome home;
    final BandPointer pointer;
    BufferedImage base,mask;
    Analysis shown;
    double z=1,x,y;
    boolean closeUp,autoFit=true;
    Point hand;
    double anchorX,anchorY;
    BlueCanvas(BlueHome h){
        home=h;pointer=new BandPointer(h,this);setFocusable(true);setOpaque(false);
        setName("pilot.viewport");setDirections();
        pointer.attach();
        MouseAdapter pan=new MouseAdapter(){
            public void mousePressed(MouseEvent e){
                if((SwingUtilities.isMiddleMouseButton(e)||SwingUtilities.isRightMouseButton(e)||
                       e.isAltDown())&&home.gesture==null){
                    hand=e.getPoint();anchorX=x;anchorY=y;setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                }
            }
            public void mouseReleased(MouseEvent e){hand=null;setCursor(Cursor.getDefaultCursor());}
            public void mouseDragged(MouseEvent e){
                if(hand!=null&&home.gesture==null){
                    autoFit=false;x=anchorX+e.getX()-hand.x;y=anchorY+e.getY()-hand.y;
                    constrain();repaint();
                }
            }
            public void mouseWheelMoved(MouseWheelEvent e){
                if(home.gesture==null){zoom(Math.pow(1.18,-e.getPreciseWheelRotation()),e.getX(),e.getY());e.consume();}
            }
        };
        addMouseWheelListener(pan);addMouseListener(pan);addMouseMotionListener(pan);
        addComponentListener(new ComponentAdapter(){
            public void componentResized(ComponentEvent e){if(autoFit)fit(closeUp);else{constrain();repaint();}}
        });
        addKeyListener(new KeyAdapter(){public void keyPressed(KeyEvent e){if(home.key(e))e.consume();}});
    }
    void setDirections(){
        if(getAccessibleContext()!=null)getAccessibleContext().setAccessibleName("图像调框区");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ctrl Z"),"pilot.undo");
        getActionMap().put("pilot.undo",new AbstractAction(){public void actionPerformed(ActionEvent e){home.undo();}});
    }
    public double scale(){return z;}
    public double x0(){return x;}
    public double y0(){return y;}
    public Component surface(){return this;}
    public boolean live(){return home.simple&&home.d.a==shown&&isShowing();}
    static final IndexColorModel CYAN=new IndexColorModel(8,2,new byte[]{0,19},new byte[]{0,(byte)200},
        new byte[]{0,(byte)255},new byte[]{0,(byte)137});
    void load(Analysis a){
        boolean replaced=shown!=a;
        if(replaced){
            shown=a;mask=null;
            ImageProcessor ip=a.gray.getProcessor();
            base=ip.getBufferedImage();
            if(a.wb()&&a.src.getBitDepth()==24&&a.src.getProcessor()!=null&&a.src.getWidth()==a.gray.getWidth()&&a.src.getHeight()==a.gray.getHeight()){
                int w=ip.getWidth(),h=ip.getHeight();
                base=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                base.setRGB(0,0,w,h,(int[])a.src.getProcessor().getPixels(),0,w);
            }
            fit(a.wb()&&BandEdits.count(a)>0);
        }
        if(!a.wb())tintMask(Double.NaN);
        repaint();
    }
    void clear(){shown=null;base=null;mask=null;hand=null;}
    void tintMask(double low){
        if(shown==null||shown.wb()||shown.result.mask==null){mask=null;repaint();return;}
        ImageProcessor ip=shown.gray.getProcessor();int w=ip.getWidth(),h=ip.getHeight();
        if(mask==null)mask=new BufferedImage(w,h,BufferedImage.TYPE_BYTE_INDEXED,CYAN);
        byte[] bits=((DataBufferByte)mask.getRaster().getDataBuffer()).getData();
        if(Double.isNaN(low)){
            byte[] data=(byte[])shown.result.mask.getProcessor().getPixels();
            for(int i=0;i<bits.length;i++)bits[i]=(byte)(data[i]==0?0:1);
        }else{
            double high=shown.p.high;
            Roi roi=shown.regions.isEmpty()?null:shown.regions.get(0);
            for(int i=0;i<bits.length;i++){
                double v=ip.getf(i);
                bits[i]=(byte)(v>=low&&v<=high&&(roi==null||roi.contains(i%w,i/w))?1:0);
            }
        }
        repaint();
    }
    void fit(boolean toBand){
        closeUp=toBand;autoFit=true;
        if(base==null||getWidth()<20||getHeight()<20)return;
        int n=BandEdits.count(shown);
        Rectangle r=new Rectangle(0,0,base.getWidth(),base.getHeight());
        if(toBand&&n>0){
            r=shown.regions.get(0).getBounds();
            for(int i=1;i<(home.bg?2*n:n);i++)r=r.union(shown.regions.get(i).getBounds());
            for(Rectangle gap:shown.gaps)r=r.union(gap);
            int dx=Math.max(4,(int)Math.round(r.width*.055)),dy=Math.max(3,shown.p.boxH/2);
            r.grow(dx,dy);
        }else closeUp=false;
        double zw=(getWidth()-(closeUp?24:18))/(double)Math.max(1,r.width);
        double zh=(getHeight()-(closeUp?72:18))/(double)Math.max(1,r.height);
        z=Math.max(.001,Math.min(32,Math.min(zw,zh)));
        x=getWidth()*.5-r.getCenterX()*z;y=getHeight()*.5-r.getCenterY()*z;
        constrain();home.zoomText();repaint();
    }
    void zoom(double factor){zoom(factor,getWidth()*.5,getHeight()*.5);}
    void zoom(double factor,double sx,double sy){
        if(base==null||home.gesture!=null)return;
        autoFit=false;
        double min=Math.min(getWidth()/(double)base.getWidth(),getHeight()/(double)base.getHeight())*.45;
        double next=Math.min(48,Math.max(Math.max(.001,min),z*factor)),change=next/z;
        x=sx-(sx-x)*change;y=sy-(sy-y)*change;z=next;
        constrain();home.zoomText();repaint();
    }
    void constrain(){
        if(base==null)return;
        double w=base.getWidth()*z,h=base.getHeight()*z;
        double padx=Math.min(48,Math.min(w,getWidth())*.4),pady=Math.min(48,Math.min(h,getHeight())*.4);
        x=Math.max(padx-w,Math.min(getWidth()-padx,x));
        y=Math.max(pady-h,Math.min(getHeight()-pady,y));
    }
    void reveal(int k){
        if(k<0||base==null||k>=shown.regions.size())return;
        Rectangle b=shown.regions.get(k).getBounds();
        if(x+b.x*z<5||x+b.getMaxX()*z>getWidth()-5||y+b.y*z<20||y+b.getMaxY()*z>getHeight()-5){
            autoFit=false;x=getWidth()*.5-z*b.getCenterX();y=getHeight()*.5-z*b.getCenterY();
            constrain();repaint();
        }
    }
    @Override protected void paintComponent(Graphics source){
        Graphics2D g=graphics(source);
        g.setColor(CLOUD);g.fillRect(0,0,getWidth(),getHeight());
        if(base!=null){
            AffineTransform at=new AffineTransform(z,0,0,z,x,y);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,z>=3?
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR:RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(base,at,null);
            if(!home.veiled&&shown==home.d.a){
                if(!shown.wb()){
                    if(mask!=null){
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                        g.drawImage(mask,at,null);
                    }
                    for(int k=0;k<Math.min(2,shown.regions.size());k++){
                        Roi r=shown.regions.get(k);
                        if(r==null)continue;
                        Color color=k==1?new Color(0xebacf7):new Color(0xffbf47);
                        Rectangle b=r.getBounds();g.setColor(color);g.setStroke(new BasicStroke(1.5f));
                        if(r.getType()==Roi.RECTANGLE)g.draw(at.createTransformedShape(b));
                        else{
                            ShapeRoi contour=new ShapeRoi((Roi)r.clone());
                            AffineTransform moved=new AffineTransform(at);moved.translate(contour.getXBase(),contour.getYBase());
                            g.draw(moved.createTransformedShape(contour.getShape()));
                        }
                    }
                }
                pointer.paint(g);
            }
        }
        g.dispose();
    }
}
