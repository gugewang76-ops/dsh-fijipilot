package lens;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static lens.Blue.*;

/** The initial screen gives two entry points for a real image. */
final class BlueLanding extends JPanel {
    final JLabel title=text("",23,true,INK),subtitle=text("",14,false,MUTED);
    final BlueHome home;
    final JButton use,open,sample;
    boolean wb;
    final JComponent art=new JComponent(){
        @Override public Dimension getPreferredSize(){return new Dimension(246,112);}
        @Override protected void paintComponent(Graphics source){
            Graphics2D g=graphics(source);
            g.setColor(new Color(0xeaf5ff));g.fillOval(13,10,220,92);
            g.translate(23,12);g.setColor(new Color(0xcce4fb));g.fillRoundRect(0,6,200,80,24,24);
            g.setColor(WHITE);g.fillRoundRect(0,0,200,80,24,24);
            g.setColor(new Color(0xb3d6f6));g.drawRoundRect(0,0,200,80,24,24);
            if(wb){
                int[] shade={205,142,61,158,223};
                for(int j=0;j<5;j++){
                    int x=18+34*j,y=33+(j-2)*(j-2);
                    g.setColor(new Color(0xe6f4ff));g.fillRoundRect(x-2,y-14,31,36,10,10);
                    g.setColor(new Color(0x1556a4|shade[j]<<24,true));g.fillRoundRect(x,y,26,9,8,8);
                    if(j==2){
                        g.setColor(BAND);g.setStroke(new BasicStroke(1.8f));g.drawRect(x-3,y-5,32,19);
                        for(int a=0;a<2;a++)for(int b=0;b<2;b++){
                            g.setColor(WHITE);g.fillRect(x-5+32*a,y-7+19*b,4,4);
                            g.setColor(BAND);g.drawRect(x-5+32*a,y-7+19*b,4,4);
                        }
                    }
                }
            }else{
                for(int[] dot:new int[][]{{36,27,13},{68,53,12},{107,29,17},{138,58,8},{161,26,11},{22,57,5},{77,16,6}}){
                    int x=dot[0],y=dot[1],r=dot[2];
                    g.setColor(new Color(0xd9f5ff));g.fillOval(x-r-4,y-r-4,2*r+8,2*r+8);
                    g.setColor(new Color(0x58c8fc));g.fillOval(x-r,y-r,2*r,2*r);
                    g.setColor(ACCENT);g.fillOval(x-r/2,y-r/2,r,r);
                }
                g.setColor(ACCENT);g.setStroke(new BasicStroke(1.6f,BasicStroke.CAP_BUTT,BasicStroke.JOIN_ROUND,1,new float[]{5,3},0));g.drawRect(49,7,86,62);
            }
            g.dispose();
        }
    };
    BlueLanding(BlueHome h){
        super(new GridBagLayout());home=h;setOpaque(false);
        use=button("用 Fiji 当前图",true,"image",()->home.start("bind"));
        open=button("打开图片",false,"file",()->home.start("open"));
        sample=button("试用示例图",false,null,()->home.start("demo"));
        for(JButton b:new JButton[]{use,open}){
            b.setFont(font(14,true));b.setBorder(new EmptyBorder(10,21,10,21));
        }
        sample.setForeground(BOLD);sample.setBorder(new EmptyBorder(5,12,5,12));
        JPanel actions=group(FlowLayout.CENTER,10);actions.add(use);actions.add(open);
        GridBagConstraints c=new GridBagConstraints();c.gridx=0;c.gridy=0;c.anchor=GridBagConstraints.CENTER;
        add(art,c);c.gridy++;c.insets=new Insets(10,0,0,0);add(title,c);
        c.gridy++;c.insets=new Insets(9,0,0,0);add(subtitle,c);
        c.gridy++;c.insets=new Insets(26,0,0,0);add(actions,c);
        c.gridy++;c.insets=new Insets(13,0,0,0);add(sample,c);
        update(true);
    }
    void update(boolean blot){
        wb=blot;art.repaint();
        title.setText(blot?"选一张 WB 图":"选一张荧光图");
        subtitle.setText(blot?"自动识别横向条带，直接拖框调整":"框出测量区域，滑动阈值预览阳性信号");
    }
}
