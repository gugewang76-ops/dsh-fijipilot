package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static lens.Controls.*;
import static lens.Segments.check;

/** Local modal editor. Returning a selection and confirming a measurement are two different actions. */
final class BrushDialog extends JDialog {
    final ContourBrush b;
    final JComboBox<String> channel;
    final JToggleButton draw=new JToggleButton("补画"),remove=new JToggleButton("擦除");
    final JCheckBox snap=Controls.check("贴边"),outline=Controls.check("对照初稿"),shield=Controls.check("显示邻居");
    final JSpinner radius=new JSpinner(new SpinnerNumberModel(4,0,24,1));
    final JButton dab=new JButton("中心补一笔");
    final JButton accept=new JButton("返回副本预览"),close=new JButton("取消"),undo=new JButton("撤一笔"),redo=new JButton("重做"),reset=new JButton("恢复初稿"),fit=new JButton("全景");
    final JLabel numbers=label(""),state=label(""),where=label("");
    final Pad clean,newMask;
    int hover=-1;
    double zoom=1,originX=0,originY=0;
    BufferedImage base,overlay;
    Roi selected;
    private static JLabel label(String text){
        JLabel l=new JLabel(text);l.setForeground(NAVY);l.setFont(BASE);return l;
    }
    private static JPanel line(Component... items){
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,6,1));p.setOpaque(false);
        for(Component j:items){j.setFont(BASE);p.add(j);}
        return p;
    }
    private JPanel view(String name,Pad pad){
        JPanel p=new JPanel(new BorderLayout(0,4));p.setOpaque(false);JLabel l=label(name);
        l.setFont(BASE.deriveFont(Font.BOLD));p.add(l,BorderLayout.NORTH);p.add(pad,BorderLayout.CENTER);
        return p;
    }
    static void open(ReviewUI review){
        Desk d=review.d;
        check(!review.busy&&!(review.preview instanceof PointSplit),"请先完成双点试分");
        ImagePlus image=d.work;
        PointContour draft=(PointContour)review.preview;
        Roi input=image.getRoi();
        if(input==null&&draft==null){d.say(ContourBrush.TIP);review.guide.setText(ContourBrush.TIP);image.getWindow().toFront();return;}
        String key=Desk.fingerprint(input);
        int rev=d.revision;
        ContourBrush edit=new ContourBrush(d.a,draft,input);
        BrushDialog win=new BrushDialog(d,edit);
        review.busy=true;
        try{win.setVisible(true);}
        finally{review.busy=false;win.dispose();}
        if(win.selected==null)return;
        d.ready();
        check(image==d.work&&rev==d.revision&&edit.owner==d.a&&d.a.result==edit.before&&draft==review.preview&&
            key.equals(Desk.fingerprint(image.getRoi()))&&!d.dirty()&&d.nativeLevels().equals(d.lastNative),
            "工作图、选区或参数已改变，未替换选区。请重新打开局部修边。");
        PixelGuard.check(d.a);
        PointContour out=edit.result(win.selected);
        image.setRoi((Roi)win.selected.clone());
        out.markRefined();
        review.preview=out;d.hidden=false;review.mark.setSelected(true);d.revision++;
        d.tabs.setSelectedComponent(review.page);review.update();d.draw();ReviewUI.reveal(image,win.selected);
        d.say("修边预览 · "+edit.area()+" px，原值积分 "+Desk.num(edit.sum())+"。请在副本核对后再采纳。");
    }
    BrushDialog(Desk desk,ContourBrush brush){
        super(desk,"像析 · 局部修边",true);b=brush;
        setName("brush-window");setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel main=new JPanel(new BorderLayout(6,8));
        main.setBorder(new EmptyBorder(14,14,10,14));main.setBackground(PAPER);setContentPane(main);
        boolean membrane=b.owner.cellPlan.membrane,small=b.owner.cellPlan.single;
        String ref=membrane?"膜 C"+b.owner.cellPlan.nucleus:small?"核 C"+b.owner.cellPlan.nucleus:"边界 C"+b.owner.cellPlan.body;
        String target=(b.guide!=null?"框选起笔 · ":b.pending==null?"点选起笔 · ":b.pending.drawn()?"手绘修边 · ":"修改初稿 · ")+
            (b.target==null?"补入一个对象":b.target.id==0?"补入未计数的候选":"调整已有轮廓");
        JPanel top=stack();
        JLabel title=label(target+"     ("+b.x+", "+b.y+")     测量 C"+b.owner.p.channel);
        JLabel tip=label("右图作画，右键临时擦除。滚轮同步放大，中键拖动。局部显示拉伸不参与测量。");
        title.setForeground(TEAL);
        JPanel head=line(title);title.setFont(BASE.deriveFont(Font.BOLD,16f));
        head.setAlignmentX(LEFT_ALIGNMENT);top.add(head);
        JPanel help=line(tip);help.setAlignmentX(LEFT_ALIGNMENT);top.add(help);
        String[] labels=membrane?new String[]{"测量通道","膜通道","膜＋测量"}:small?new String[]{"测量通道","核通道","核＋测量"}:new String[]{"测量通道","核通道","边界通道","核＋边界"};
        channel=new JComboBox<>(labels);channel.setSelectedIndex(labels.length-1);
        ButtonGroup modes=new ButtonGroup();modes.add(draw);modes.add(remove);draw.setSelected(true);
        snap.setSelected(false);outline.setSelected(true);shield.setSelected(true);
        snap.setText("贴边 · "+ref);
        snap.setToolTipText("笔画半径内遇到较大灰度变化时收窄。弱边或杂点处可能不足，请按需要关闭。半径 0 为单像素。");
        radius.setValue(b.startRadius);
        radius.setToolTipText("原图像素半径，0 至 24。半径 0 可逐像素修边。");
        JPanel options=line(channel,draw,remove,label("半径 px"),radius,snap,outline,shield);
        options.setAlignmentX(LEFT_ALIGNMENT);top.add(options);
        main.add(top,BorderLayout.NORTH);
        clean=new Pad(false);newMask=new Pad(true);
        JPanel pictures=new JPanel(new GridLayout(1,2,10,0));pictures.setOpaque(false);
        pictures.add(view("原信号    无轮廓",clean));pictures.add(view("黄色为当前边界    青色为初稿    紫红为邻居",newMask));
        main.add(pictures,BorderLayout.CENTER);
        JPanel south=stack();
        for(JLabel l:new JLabel[]{numbers,where,state}){
            JPanel line=new JPanel(new BorderLayout());
            line.setOpaque(false);line.setAlignmentX(LEFT_ALIGNMENT);line.setBorder(new EmptyBorder(1,6,1,6));
            line.setMaximumSize(new Dimension(Integer.MAX_VALUE,Math.max(23,l.getFontMetrics(l.getFont()).getHeight()+4)));
            line.add(l,BorderLayout.CENTER);south.add(line);
        }
        numbers.setFont(BASE.deriveFont(Font.BOLD));
        JPanel tools=line(dab,undo,redo,reset,fit,close,accept);
        dab.setVisible(b.pending==null);
        dab.setToolTipText("仅补画一笔。先核对黄色中心。框选时按短边的 40% 预填半径，最大 24 px。不会自动认定为细胞。");
        dab.addActionListener(e->{
            if(b.active())return;
            try{radius.commitEdit();}catch(java.text.ParseException invalid){warning("半径应为 0 至 24 的整数");return;}
            int r=(int)radius.getValue();
            b.begin(b.seed,true,r,snap.isSelected());boolean change=b.end();refresh();
            if(!change)warning("这一笔未增加像素，可以增大半径或直接在右图补画。");
        });tools.setAlignmentX(LEFT_ALIGNMENT);
        accept.setForeground(Color.WHITE);accept.setBackground(TEAL);accept.setOpaque(true);
        accept.setToolTipText("只生成当前黄色选区。回到计数复核，点采纳后才改变计数。");
        south.add(tools);main.add(south,BorderLayout.SOUTH);
        undo.addActionListener(e->{b.undo();refresh();});
        redo.addActionListener(e->{b.redo();refresh();});
        reset.addActionListener(e->{b.reset();refresh();});
        close.addActionListener(e->dispose());
        fit.addActionListener(e->{zoom=1;originX=originY=0;repaintBoth();});
        channel.addActionListener(e->picture());
        shield.addActionListener(e->refresh());outline.addActionListener(e->refresh());
        accept.addActionListener(e->{
            try{selected=b.selection();dispose();}
            catch(RuntimeException x){warning(Desk.message(x));}
        });
        JRootPane root=getRootPane();
        root.registerKeyboardAction(e->{if(b.active()){b.cancel();refresh();}else dispose();},
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        root.registerKeyboardAction(e->undo.doClick(),KeyStroke.getKeyStroke(KeyEvent.VK_Z,InputEvent.CTRL_DOWN_MASK),JComponent.WHEN_IN_FOCUSED_WINDOW);
        root.registerKeyboardAction(e->redo.doClick(),KeyStroke.getKeyStroke(KeyEvent.VK_Y,InputEvent.CTRL_DOWN_MASK),JComponent.WHEN_IN_FOCUSED_WINDOW);
        radius.addChangeListener(e->repaintBoth());
        Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(940,screen.width-26),Math.min(756,screen.height-38));
        setMinimumSize(new Dimension(Math.min(823,getWidth()),Math.min(548,getHeight())));
        setLocationRelativeTo(desk);picture();
    }
    private void picture(){
        int m=channel.getSelectedIndex();
        base=b.display.image(b.owner.cellPlan.single&&m==2?3:m);
        overlay=new BufferedImage(b.side,b.side,BufferedImage.TYPE_INT_RGB);
        refresh();
    }
    private void repaintBoth(){clean.repaint();newMask.repaint();}
    private void warning(String txt){state.setForeground(new Color(152,63,26));state.setText(txt);}
    private void status(){
        int area=b.area();double sum=b.sum();
        String before=b.oldArea==0?"":String.format(Locale.ROOT,"原候选 %d px / %s    ",b.oldArea,Desk.num(b.oldSum));
        numbers.setText(before+String.format(Locale.ROOT,"选区 %d px    均值 %s    积分 %s    本次面积变化 %+d px",area,area>0?Desk.meanText(sum/area,2,b.owner.p.expectedBits==32):"—",Desk.num(sum),area-b.initial.cardinality()));
        String err=b.issue();accept.setEnabled(err.isEmpty());dab.setEnabled(!b.active());
        if(!b.active()&&!b.changed()&&b.guide!=null)err="先核对框中心是目标。半径按框的短边预填，可调小或放大后点「中心补一笔」。";
        if(err.isEmpty()){
            state.setForeground(TEAL);
            state.setText((b.skipped>0?"已避开锁定像素。":"")+"请回副本核对黄色选区。点采纳后才更新计数和积分。");
        }else warning(err);
        undo.setEnabled(!b.active()&&b.canUndo());redo.setEnabled(!b.active()&&b.canRedo());
        reset.setEnabled(!b.active()&&b.changed());
        position();
    }
    private void position(){
        String s="视图 ×"+String.format(Locale.ROOT,"%.1f",zoom)+"    ";
        if(hover>=0){
            int x=b.left+hover%b.side,y=b.top+hover/b.side;
            if(x<b.width&&y<b.height){
                s+="原图 ("+x+", "+y+")    C"+b.owner.p.channel+" 原值 "+Desk.num(b.signal[hover]);
                if(hover==b.seed)s+="    目标点不可擦除";
                else if(b.locked.get(hover))s+=b.excluded.get(hover)?"    排除点":"    已锁定的邻居";
            }
        }else s+="测量使用原始像素。关闭贴边可画圆笔，半径 0 为单像素。";
        where.setText(s);
    }
    private boolean border(int i,boolean reference){
        int n=b.side;
        if(i<n||i>=b.n-n||i%n==0||i%n==n-1)return true;
        if(reference)return !b.initial.get(i-1)||!b.initial.get(i+1)||!b.initial.get(i-n)||!b.initial.get(i+n);
        return !b.inside(i-1)||!b.inside(i+1)||!b.inside(i-n)||!b.inside(i+n);
    }
    void refresh(){
        int side=b.side;
        boolean ref=outline.isSelected(),locked=shield.isSelected();
        for(int i=0;i<b.n;i++){
            int u=i%side,v=i/side,rgb=base.getRGB(u,v);
            if(u+b.left>=b.width||v+b.top>=b.height)rgb=0x10191e;
            else if(locked&&b.locked.get(i))rgb=b.excluded.get(i)?0xff5237:0x60003b+((rgb&0xfefefe)>>1);
            else if(b.inside(i)&&border(i,false))rgb=0xffdd39;
            else if(ref&&b.initial.get(i)&&border(i,true))rgb=0x43e2fc;
            else if(b.inside(i))rgb=((rgb&0xfcfcfc)>>2)*3+0x302800;
            overlay.setRGB(u,v,rgb);
        }
        status();repaintBoth();
    }
    private double clamp(double f){return Math.min(Math.max(0,f),1-1/zoom);}
    final class Pad extends JPanel {
        final boolean writable;
        Point pan;
        Pad(boolean edit){
            writable=edit;setBackground(new Color(21,33,40));setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
            MouseAdapter actions=new MouseAdapter(){
                public void mouseWheelMoved(MouseWheelEvent e){
                    if(b.active())return;
                    double size=extent();if(size<=0)return;
                    double px=(e.getX()-marginX())/size,py=(e.getY()-marginY())/size;
                    if(px<0||px>1||py<0||py>1)return;
                    double old=zoom;zoom=Math.max(1,Math.min(8,old*Math.pow(1.25,-e.getPreciseWheelRotation())));
                    originX=clamp(originX+px/old-px/zoom);originY=clamp(originY+py/old-py/zoom);
                    hover=index(e.getX(),e.getY());position();repaintBoth();
                }
                public void mousePressed(MouseEvent e){
                    if(b.active())return;
                    if(SwingUtilities.isMiddleMouseButton(e)){pan=e.getPoint();return;}
                    if(!writable||!(SwingUtilities.isRightMouseButton(e)||SwingUtilities.isLeftMouseButton(e)))return;
                    hover=index(e.getX(),e.getY());if(hover<0)return;
                    try{radius.commitEdit();}catch(java.text.ParseException invalid){warning("半径应为 0 至 24 的整数");return;}
                    b.begin(hover,draw.isSelected()&&!SwingUtilities.isRightMouseButton(e),(int)radius.getValue(),snap.isSelected());
                    refresh();
                }
                public void mouseDragged(MouseEvent e){
                    if(pan!=null){
                        double d=extent()*zoom;if(d<=0)return;
                        originX=clamp(originX-(e.getX()-pan.x)/d);originY=clamp(originY-(e.getY()-pan.y)/d);
                        pan=e.getPoint();hover=-1;position();repaintBoth();return;
                    }
                    hover=index(e.getX(),e.getY());
                    if(writable&&b.active()){b.drag(hover);refresh();}
                    else{position();repaintBoth();}
                }
                public void mouseMoved(MouseEvent e){hover=index(e.getX(),e.getY());position();repaintBoth();}
                public void mouseExited(MouseEvent e){hover=-1;position();repaintBoth();}
                public void mouseReleased(MouseEvent e){
                    pan=null;
                    if(writable&&b.active()){
                        hover=index(e.getX(),e.getY());b.drag(hover);b.end();refresh();
                    }
                }
            };
            addMouseWheelListener(actions);addMouseListener(actions);addMouseMotionListener(actions);
        }
        int extent(){return Math.min(getWidth(),getHeight());}
        int marginX(){return (getWidth()-extent())/2;}
        int marginY(){return (getHeight()-extent())/2;}
        int sizePixels(){return Math.max(1,(int)Math.round(extent()*zoom));}
        int screenX(){return marginX()-(int)Math.round(originX*sizePixels());}
        int screenY(){return marginY()-(int)Math.round(originY*sizePixels());}
        int index(int x,int y){
            if(x<marginX()||x>=marginX()+extent()||y<marginY()||y>=marginY()+extent())return -1;
            int u=(int)((x-screenX()+.5)*b.side/sizePixels()),v=(int)((y-screenY()+.5)*b.side/sizePixels());
            if(u<0||v<0||u>=b.side||v>=b.side)return -1;
            return v*b.side+u;
        }
        Point pixel(int i){
            double s=(double)sizePixels()/b.side;
            return new Point(screenX()+(int)((i%b.side+.5)*s),screenY()+(int)((i/b.side+.5)*s));
        }
        protected void paintComponent(Graphics baseGraphics){
            super.paintComponent(baseGraphics);
            if(base==null)return;
            Graphics2D g=(Graphics2D)baseGraphics.create();
            g.clipRect(marginX(),marginY(),extent(),extent());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(writable?overlay:base,screenX(),screenY(),sizePixels(),sizePixels(),null);
            if(writable){
                if(b.guide!=null){
                    double z=(double)sizePixels()/b.side;
                    g.setStroke(new BasicStroke(1f,BasicStroke.CAP_BUTT,BasicStroke.JOIN_ROUND,1,new float[]{4,5},0));g.setColor(new Color(200,220,240));
                    g.drawRect(screenX()+(int)Math.round((b.guide.x-b.left)*z),screenY()+(int)Math.round((b.guide.y-b.top)*z),
                        (int)Math.round(b.guide.width*z),(int)Math.round(b.guide.height*z));
                }
                Point p=pixel(b.seed);
                g.setStroke(new BasicStroke(3));g.setColor(Color.BLACK);g.drawOval(p.x-4,p.y-4,8,8);
                g.setStroke(new BasicStroke(1));g.setColor(Color.YELLOW);g.drawOval(p.x-4,p.y-4,8,8);
            }
            if(hover>=0){
                Point p=pixel(hover);
                int r=Math.max(2,(int)Math.round(((int)radius.getValue()+.5)*sizePixels()/b.side));
                g.setStroke(new BasicStroke(3));g.setColor(Color.BLACK);g.drawOval(p.x-r,p.y-r,2*r,2*r);
                g.setStroke(new BasicStroke(1));g.setColor(remove.isSelected()?new Color(255,151,132):Color.WHITE);
                g.drawOval(p.x-r,p.y-r,2*r,2*r);
            }
            g.dispose();
        }
    }
}
