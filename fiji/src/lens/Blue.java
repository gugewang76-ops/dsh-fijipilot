package lens;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicScrollBarUI;

/** Local colors only. Never change the ImageJ look and feel or its tools. */
final class Blue {
    static final Color INK=new Color(0x173352),MUTED=new Color(0x4b6682),ACCENT=new Color(0x116bc5),
        WASH=new Color(0xeaf5ff),CLOUD=new Color(0xf5faff),LINE=new Color(0xc9def3),
        LIGHT=new Color(0xddecff),SKY=new Color(0x85c3ff),BOLD=new Color(0x1056a2),WHITE=Color.WHITE,
        WARN=new Color(0x91550b),BAND=new Color(0x0975df),ACTIVE=new Color(0xe37716),BG=new Color(0x7552bf);
    static final String FONT=System.getProperty("os.name","").startsWith("Windows")?"Microsoft YaHei UI":Font.SANS_SERIF;
    static Font font(int size,boolean bold){return new Font(FONT,bold?Font.BOLD:Font.PLAIN,size);}
    static JLabel text(String v,int size,boolean bold,Color c){JLabel l=new JLabel(v);l.setForeground(c);l.setFont(font(size,bold));return l;}
    static Graphics2D graphics(Graphics source){
        Graphics2D g=(Graphics2D)source.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }
    static JPanel group(int alignment,int gap){
        JPanel p=new JPanel(new FlowLayout(alignment,gap,0));p.setOpaque(false);return p;
    }
    static JPanel pane(LayoutManager manager){
        JPanel p=new JPanel(manager);p.setOpaque(false);return p;
    }
    static final class Surface extends JPanel {
        final int radius; final Color color;
        Surface(LayoutManager layout,Color bg,int radius){
            super(layout);this.radius=radius;this.color=bg;setOpaque(false);
        }
        public void paintComponent(Graphics source){
            Graphics2D g=graphics(source);
            int w=getWidth()-1,h=getHeight()-1;
            g.setColor(color);g.fillRoundRect(0,0,w,h,radius,radius);
            g.setColor(LINE);g.drawRoundRect(0,0,w,h,radius,radius);g.dispose();
            super.paintComponent(source);
        }
    }
    static void flat(JButton b,boolean primary){
        b.setFont(font(13,true));
        b.setOpaque(false);b.setContentAreaFilled(false);b.setBorderPainted(false);b.setFocusPainted(false);
        b.setRolloverEnabled(true);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setHorizontalTextPosition(SwingConstants.RIGHT);b.setIconTextGap(6);
        b.setUI(new BasicButtonUI(){
            @Override public void paint(Graphics parent,JComponent c){
                Graphics2D g=graphics(parent);ButtonModel model=b.getModel();
                boolean on=model.isSelected(),over=model.isRollover(),down=model.isPressed(),focus=b.isFocusOwner();
                Color bg=!model.isEnabled()?CLOUD:primary?(down?BOLD:over?new Color(0x0c60b9):ACCENT):on||down?LIGHT:over?WASH:WHITE;
                Color line=!model.isEnabled()?LINE:primary?bg:on||over?SKY:LINE;
                g.setColor(bg);g.fillRoundRect(0,0,c.getWidth()-1,c.getHeight()-1,13,13);
                g.setColor(line);g.drawRoundRect(0,0,c.getWidth()-1,c.getHeight()-1,13,13);
                if(focus){
                    g.setStroke(new BasicStroke(1.5f));g.setColor(primary?WHITE:ACCENT);
                    g.drawRoundRect(3,3,c.getWidth()-7,c.getHeight()-7,9,9);
                }
                super.paint(g,c);g.dispose();
            }
            @Override protected void paintText(Graphics g,AbstractButton btn,Rectangle rect,String text){
                FontMetrics metrics=g.getFontMetrics();
                g.setColor(!btn.isEnabled()?new Color(0x8094ab):primary?WHITE:btn.isSelected()?BOLD:btn.getForeground());
                g.drawString(text,rect.x,rect.y+metrics.getAscent());
            }
        });
        b.setForeground(primary?WHITE:INK);
    }
    static JButton button(String name,boolean primary,String shape,Runnable run){
        JButton b=new JButton(name);flat(b,primary);
        b.setBorder(new EmptyBorder(7,name.isEmpty()?9:13,7,name.isEmpty()?9:13));
        if(shape!=null)b.setIcon(new Glyph(shape,17,primary?WHITE:ACCENT));
        if(run!=null)b.addActionListener(e->run.run());
        return b;
    }
    static final class Glyph implements Icon {
        final int n;final String kind;final Color c;
        Glyph(String kind,int size,Color c){this.kind=kind;this.n=size;this.c=c;}
        public int getIconWidth(){return n;}
        public int getIconHeight(){return n;}
        public void paintIcon(Component component,Graphics source,int x,int y){
            Graphics2D g=graphics(source);g.translate(x,y);g.scale(n/24.,n/24.);
            g.setStroke(new BasicStroke(1.9f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            g.setColor(component.isEnabled()?c:new Color(0x94abc1));
            switch(kind){
                case "logo":
                    g.setColor(ACCENT);g.fillRoundRect(0,0,24,24,8,8);
                    g.setColor(WHITE);g.drawOval(5,5,11,11);g.drawLine(14,14,19,19);
                    g.setColor(new Color(0x9cddff));g.fillRoundRect(8,9,5,3,3,3);break;
                case "file":
                    g.draw(new RoundRectangle2D.Double(2.5,7.3,19,12.5,3.5,3.5));g.drawPolyline(new int[]{3,3,9,12,20,20},new int[]{9,4,4,7,7,8},6);break;
                case "wb":
                    for(int j=0;j<3;j++){g.fillRoundRect(2+7*j,6+j%2,6,3,2,2);g.fillRoundRect(2+7*j,14+j%2,6,3,2,2);}break;
                case "if":
                    g.drawOval(2,3,11,11);g.fillOval(6,7,3,3);g.drawOval(12,11,10,10);g.fillOval(16,15,2,2);g.fillOval(17,3,4,4);break;
                case "image":
                    g.drawRoundRect(2,3,20,18,4,4);g.drawOval(6,7,3,3);
                    g.drawPolyline(new int[]{3,10,15,17,21},new int[]{18,12,17,14,18},5);break;
                case "link":
                    g.rotate(-Math.PI/4,12,12);g.drawRoundRect(1,8,9,8,7,7);g.drawRoundRect(14,8,9,8,7,7);g.drawLine(7,12,17,12);break;
                case "undo":
                    g.drawPolyline(new int[]{8,3,8},new int[]{4,9,14},3);g.drawLine(3,9,15,9);g.drawArc(10,9,11,10,-90,180);g.drawLine(15,19,12,19);break;
                case "scope":case "focus":
                    for(int k=0;k<4;k++){g.drawLine(3,3,8,3);g.drawLine(3,3,3,8);g.rotate(Math.PI*.5,12,12);}
                    if("scope".equals(kind))g.drawRoundRect(5,10,14,4,2,2);break;
                case "eye":
                    GeneralPath eye=new GeneralPath();eye.moveTo(2,12);eye.quadTo(12,-2,22,12);eye.quadTo(12,26,2,12);g.draw(eye);g.drawOval(9,9,6,6);break;
                case "erase":
                    g.drawRoundRect(6,6,13,15,3,3);g.drawLine(4,6,21,6);g.drawLine(10,3,15,3);g.drawLine(10,10,10,17);g.drawLine(15,10,15,17);break;
                case "save":
                    g.drawLine(12,3,12,15);g.drawPolyline(new int[]{7,12,17},new int[]{10,15,10},3);
                    g.drawPolyline(new int[]{3,3,21,21},new int[]{15,20,20,15},4);break;
                case "more":
                    for(int k=4;k<=20;k+=8)g.fillOval(k-2,10,4,4);break;
                case "scan":
                    g.drawArc(4,4,16,16,32,280);g.drawPolyline(new int[]{14,20,20},new int[]{8,8,2},3);break;
                case "zoomIn":case "zoomOut":
                    g.drawLine(5,12,19,12);if(kind.equals("zoomIn"))g.drawLine(12,5,12,19);break;
                case "table":
                    g.drawRoundRect(3,4,18,16,3,3);g.drawLine(4,10,20,10);g.drawLine(4,15,20,15);g.drawLine(10,10,10,19);break;
                case "down":g.drawPolyline(new int[]{6,12,18},new int[]{9,15,9},3);break;
            }
            g.dispose();
        }
    }

    static void slider(JSlider slider){
        slider.setOpaque(false);
        slider.setUI(new javax.swing.plaf.basic.BasicSliderUI(slider){
            @Override protected Dimension getThumbSize(){return new Dimension(19,19);}
            @Override public void paintTrack(Graphics parent){
                Graphics2D g=graphics(parent);
                int mid=trackRect.y+trackRect.height/2-3;
                g.setColor(LIGHT);g.fillRoundRect(trackRect.x,mid,trackRect.width,6,6,6);
                g.setColor(ACCENT);g.fillRoundRect(trackRect.x,mid,Math.max(1,thumbRect.x+thumbRect.width/2-trackRect.x),6,6,6);g.dispose();
            }
            @Override public void paintThumb(Graphics parent){
                Graphics2D g=graphics(parent);int x=thumbRect.x,y=thumbRect.y;
                g.setColor(ACCENT);g.fillOval(x,y,18,18);
                g.setColor(WHITE);g.fillOval(x+4,y+4,10,10);g.dispose();
            }
            @Override public void paintFocus(Graphics parent){
                Graphics2D g=graphics(parent);g.setColor(SKY);g.drawRoundRect(1,1,slider.getWidth()-3,slider.getHeight()-3,9,9);g.dispose();
            }
            @Override protected TrackListener createTrackListener(JSlider s){
                return new TrackListener(){
                    @Override public void mousePressed(java.awt.event.MouseEvent e){
                        if(!s.isEnabled()||!SwingUtilities.isLeftMouseButton(e))return;
                        if(!thumbRect.contains(e.getPoint())){
                            s.setValueIsAdjusting(true);s.setValue(valueForXPosition(e.getX()));
                        }
                        super.mousePressed(e);
                    }
                };
            }
        });
    }
    static void tint(Component c){
        if(c instanceof JLabel && c.getForeground()!=null && c.getForeground().getRGB()==Color.BLACK.getRGB())c.setForeground(INK);
        if(c instanceof JButton){
            JButton b=(JButton)c;
            boolean primary=ACCENT.equals(b.getBackground())||Color.WHITE.equals(b.getForeground());
            flat(b,primary);
        }else if(c instanceof JScrollPane){
            JScrollPane sc=(JScrollPane)c;
            sc.setBackground(WASH);sc.getViewport().setBackground(WASH);
            JScrollBar bar=sc.getVerticalScrollBar();bar.setUnitIncrement(17);
            bar.setUI(new BasicScrollBarUI(){
                protected void configureScrollBarColors(){thumbColor=new Color(0xa4c7e9);trackColor=CLOUD;}
            });
            tint(sc.getViewport().getView());return;
        }else if(c instanceof JTabbedPane){
            c.setBackground(LIGHT);c.setForeground(INK);
            for(Component item:((JTabbedPane)c).getComponents())if(item instanceof JPanel||item instanceof JScrollPane)tint(item);
            return;
        }else if(c instanceof JPanel&&((JPanel)c).isOpaque()){
            if(!LIGHT.equals(c.getBackground()))c.setBackground(WASH);
        }else if(c instanceof JTextArea||c instanceof JTextField){
            c.setBackground(WHITE);c.setForeground(INK);
        }
        if(c instanceof JPanel)for(Component child:((Container)c).getComponents())tint(child);
    }
}
