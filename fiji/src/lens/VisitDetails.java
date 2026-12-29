package lens;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static lens.BoundaryAdvisor.Hint;
import static lens.BoundaryCrops.Patch;
import static lens.Controls.*;

/** A read-only, registered three-way view inside the review list.
 * Each new location starts with the edit hidden, including after a sort. */
final class VisitDetails extends JPanel {
    static final Color CAUTION=new Color(138,69,13);
    final JComboBox<String> channels;
    final Patch raw=new Patch(),current=new Patch(),other=new Patch();
    final Analysis image;
    final JButton reveal=new JButton("看备选"),values=new JButton("对照读数");
    final JLabel tag=note("先选一处");
    final JLabel proposal=note("备选 · 未展开");
    final JLabel facts=note("紫为核，绿为胞质");
    final JLabel explain=note("局部拉伸，仅看形态");
    final CardLayout cards=new CardLayout();
    final JPanel alternate=new JPanel(cards);
    private Hint selected;
    boolean shown;
    private BoundaryCrops crop;

    static JLabel note(String text){
        JLabel s=new JLabel(text,SwingConstants.CENTER);s.setFont(BASE);s.setForeground(NAVY);return s;
    }
    static JPanel pane(Component content,JLabel title){
        JPanel p=new JPanel(new BorderLayout(0,4));p.setOpaque(false);
        p.add(content,BorderLayout.CENTER);p.add(title,BorderLayout.SOUTH);return p;
    }
    VisitDetails(Analysis owner){
        super(new BorderLayout(10,0));image=owner;setBorder(new EmptyBorder(7,8,7,8));setBackground(PAPER);
        channels=new JComboBox<String>(ReviewCrop.views(owner));
        channels.setName("ledger-channel");channels.setFont(BASE);
        channels.setSelectedIndex(image.cellPlan==null?0:3);channels.setEnabled(image.cellPlan!=null);
        channels.setToolTipText(ReviewCrop.NOTE);
        channels.addActionListener(e->render());
        reveal.setName("ledger-alternate");reveal.setFont(BASE);reveal.setEnabled(false);
        reveal.setToolTipText("只切换这一处的显示方式。确认或修改请返回分合页。");
        reveal.addActionListener(e->{if(crop!=null&&selected!=null){shown=!shown;preview();}});
        values.setName("ledger-values");values.setFont(BASE);values.setEnabled(false);
        values.setToolTipText("先看备选，再对照测量通道中的像素数、核信号、原始积分与均值。");
        values.addActionListener(e->{
            if(!shown||selected==null)return;
            try{BoundaryReadout.show(this,image,selected);}
            catch(RuntimeException invalid){JOptionPane.showMessageDialog(this,invalid.getMessage(),"无法对照",JOptionPane.WARNING_MESSAGE);}
        });
        JLabel prompt=note("按「看备选」展开");
        prompt.setForeground(new Color(194,219,216));prompt.setBackground(new Color(29,54,60));prompt.setOpaque(true);
        alternate.add(prompt,"hide");alternate.add(other,"show");
        JPanel images=new JPanel(new GridLayout(1,3,5,0));images.setOpaque(false);
        images.add(pane(raw,note("原始信号")));images.add(pane(current,note("现有轮廓")));
        images.add(pane(alternate,proposal));add(images,BorderLayout.CENTER);
        tag.setFont(BASE.deriveFont(Font.BOLD));tag.setName("ledger-evidence");
        JPanel tools=new JPanel(new GridLayout(5,1,0,3));tools.setOpaque(false);
        JPanel operations=new JPanel(new GridLayout(1,2,3,0));operations.setOpaque(false);
        for(JButton b:new JButton[]{reveal,values}){operations.add(b);b.setMargin(new Insets(2,1,2,1));}
        tools.add(tag);tools.add(channels);tools.add(facts);tools.add(explain);tools.add(operations);
        tools.setPreferredSize(new Dimension(177,147));add(tools,BorderLayout.EAST);
    }
    void showAt(Hint q){
        if(q==selected&&crop!=null)return;
        selected=q;shown=false;render();
    }
    private void blank(){
        crop=null;raw.show(null);current.show(null);other.show(null);
        reveal.setEnabled(false);values.setEnabled(false);shown=false;cards.show(alternate,"hide");
        reveal.setText("看备选");proposal.setText("备选 · 未展开");
        tag.setForeground(NAVY);tag.setText("请选有效位置");
        facts.setText("未改动轮廓");explain.setText("可查看排序依据");
    }
    void render(){
        if(selected==null){blank();return;}
        try{
            if(!selected.stillFits(image.result)){blank();tag.setText("原轮廓已变化");return;}
            int mode=channels.getSelectedIndex();
            crop=new BoundaryCrops(image,selected,mode,480);
            raw.show(crop.signal());current.show(crop.outline(false));
            tag.setText(selected.locationOnly()?"仅提示位置 · 不推荐分合":selected.limitedEvidence?"分合依据有限":selected.guardAvailable?"仍需人工核实":"此模型未评估方向");
            tag.setForeground(selected.limitedEvidence?CAUTION:NAVY);
            facts.setText(mode==3?"紫为核，绿为胞质":"各通道独立显示");
            explain.setText(crop.clipped()?"仅见局部，请看整图":"局部拉伸，仅看形态");
            reveal.setEnabled(true);preview();
        }catch(RuntimeException invalid){
            blank();tag.setText("无法读取局部");explain.setText("请返回原图检查");
        }
    }
    private void preview(){
        values.setEnabled(shown&&BoundaryReadout.available(image));
        other.show(shown?crop.outline(true):null);
        cards.show(alternate,shown?"show":"hide");
        proposal.setText(!shown?"备选 · 未展开":selected.locationOnly()?"模拟效果 · 不可直接套用":selected.split?"备选拆分 · 未应用":"备选合并 · 未应用");
        reveal.setText(shown?"收起备选":"看备选");
    }
}
