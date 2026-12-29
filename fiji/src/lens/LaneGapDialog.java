package lens;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.event.KeyEvent;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static lens.BlotLanes.Role;
import static lens.Controls.*;

/** Two read-only grids over one common preview image. No mapping is changed here. */
final class LaneGapDialog extends JDialog {
    final LaneSpacing gap;
    final BufferedImage source;
    final JCheckBox verified;
    final JButton empty=new JButton("按空道插入"),sample=new JButton("按待测道插入"),back=new JButton("返回原表");
    Role choice;
    static final Color AMBER=new Color(152,65,21);

    private static JLabel text(String caption,boolean emphasis){
        JLabel l=new JLabel(caption);l.setFont(BASE.deriveFont(emphasis?Font.BOLD:Font.PLAIN,emphasis?15f:13f));
        l.setForeground(emphasis?TEAL:NAVY);return l;
    }
    private final class Lines extends JPanel {
        final int total;
        Lines(int n){total=n;setPreferredSize(new Dimension(Math.max(724,34*(gap.current+1)),126));}
        protected void paintComponent(Graphics ctx){
            super.paintComponent(ctx);
            Graphics2D g=(Graphics2D)ctx.create();
            int w=getWidth(),h=getHeight();
            g.setColor(Color.WHITE);g.fillRect(0,0,w,h);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(BASE.deriveFont(Font.BOLD));
            g.drawImage(source,0,24,w,h-27,null);
            for(int i=0;i<total;i++){
                int l=i*w/total,r=(i+1)*w/total;boolean flagged=total>gap.current&&i+1==gap.position;
                Color base=flagged?AMBER:total==gap.current?NAVY:TEAL;
                g.setColor(flagged?new Color(255,226,192):PAPER);
                g.fillRect(l,0,r-l,23);
                g.setColor(base);String number=""+(i+1);
                g.drawString(number,(l+r-g.getFontMetrics().stringWidth(number))/2,16);
                g.setColor(new Color(base.getRed(),base.getGreen(),base.getBlue(),145));g.drawLine(l,0,l,h-2);
                if(flagged){
                    g.setColor(new Color(255,166,51,44));g.fillRect(l,24,r-l,h-27);
                    g.setStroke(new BasicStroke(2.3f));g.setColor(AMBER);g.drawRect(l+1,1,r-l-2,h-3);g.setStroke(new BasicStroke(1));
                }
            }
            g.dispose();
        }
    }
    LaneGapDialog(BlotLaneDialog parent,LaneSpacing g){
        super(parent,"像析 · 上样间距核对",ModalityType.APPLICATION_MODAL);
        gap=g;source=parent.strip.image;
        setName("lane-gap-check");setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel main=new JPanel(new BorderLayout(6,12));main.setBackground(PAPER);
        main.setBorder(new EmptyBorder(15,17,14,17));setContentPane(main);
        JPanel info=new JPanel(new GridLayout(0,1,0,3));info.setOpaque(false);
        info.add(text("第 "+g.position+" 位可能有间隔，也可能只是信号弱",true));
        info.add(text("请按上样记录决定。两图来自同一排，已做局部显示拉伸。图内深色为信号，分隔线不代表实际测量框。",false));
        info.add(text("比较中间 "+(g.current-2)+" 道。中心强于两边的道数从 "+g.hitsBefore+" 变为 "+g.hitsAfter+"，备选第 "+g.position+" 位的相对信号约为中位数的 "+Math.round(100*g.relative)+"%。",false));
        JLabel adjustment=text(g.offset==0?"请先核对排框是否覆盖左右各半道的空白。":
            "检查时在框内向"+(g.offset>0?"右":"左")+"试移约 "+(10*Math.abs(g.offset))+"% 道宽才更吻合。请先核对排框。未移动原图或选区。",false);
        adjustment.setForeground(AMBER);info.add(adjustment);main.add(info,BorderLayout.NORTH);
        JPanel views=new JPanel(new GridLayout(2,1,0,10));views.setBackground(PAPER);
        for(int i=0;i<2;i++){
            JPanel p=new JPanel(new BorderLayout(0,5));p.setOpaque(false);
            p.add(text(i==0?"原上样表    "+g.current+" 道":"多划一个位置    "+(g.current+1)+" 道    橙框待核",true),BorderLayout.NORTH);
            p.add(new Lines(g.current+i),BorderLayout.CENTER);views.add(p);
        }
        JScrollPane pictures=new JScrollPane(views);pictures.setBorder(null);
        main.add(pictures,BorderLayout.CENTER);
        JPanel foot=new JPanel(new BorderLayout(3,5));foot.setOpaque(false);
        verified=Controls.check("已核对上样顺序。同意在第 "+g.position+" 位插入一栏，此后原有用途和样本代号顺延一位。");
        verified.setName("confirm-load-order");
        foot.add(verified,BorderLayout.NORTH);
        foot.add(text("空道不测量。待测道仍须逐一核对。返回上样表可继续修改，取消可回到原分道。",false),BorderLayout.CENTER);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,1));actions.setOpaque(false);
        for(JButton button:new JButton[]{back,sample,empty}){button.setFont(BASE);actions.add(button);}
        sample.setEnabled(false);empty.setEnabled(false);
        verified.addActionListener(e->{sample.setEnabled(verified.isSelected());empty.setEnabled(verified.isSelected());});
        back.addActionListener(e->dispose());
        sample.addActionListener(e->{if(verified.isSelected()){choice=Role.SAMPLE;dispose();}});
        empty.addActionListener(e->{if(verified.isSelected()){choice=Role.EMPTY;dispose();}});
        foot.add(actions,BorderLayout.SOUTH);main.add(foot,BorderLayout.SOUTH);
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();Rectangle bounds=getGraphicsConfiguration().getBounds();
        setSize(Math.min(Math.max(790,getWidth()+10),Math.min(1100,bounds.width-38)),Math.min(630,bounds.height-70));
        setLocationRelativeTo(parent);
    }
}
