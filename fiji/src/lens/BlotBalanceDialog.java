package lens;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.*;
import lens.BlotBalance.Trial;
import lens.BlotBalance.Kind;
import lens.WholeBlotQuant.Item;
import static lens.WholeBlotPanel.shorten;

/** Compare first. Returning a decision requires an explicit confirmation. */
final class BlotBalanceDialog extends JDialog {
    final BlotBalance study;
    final BlotBackgroundView image;
    final ArrayList<Trial> options=new ArrayList<>();
    final JTable table;
    final JTextArea status=new JTextArea(3,50);
    final JButton use=new JButton("采用所选背景");
    final JSpinner gap;
    Trial decision;
    boolean syncing;
    static String change(Trial baseline,Trial other){
        if(other.value==null||!Double.isFinite(other.value.net)||!Double.isFinite(baseline.value.net)||baseline.value.net==0)return "—";
        double p=(other.value.net-baseline.value.net)/Math.abs(baseline.value.net);
        if(!Double.isFinite(p))return "—";
        return String.format(Locale.ROOT,"%+.1f%%",100*p);
    }
    static boolean sensitive(Trial baseline,Trial other){
        double v=baseline.value.net;
        return other.value!=null&&Double.isFinite(v)&&Double.isFinite(other.value.net)&&Math.abs(other.value.net-v)>.15*Math.abs(v);
    }
    final AbstractTableModel model=new AbstractTableModel(){
        public int getRowCount(){return options.size();}
        public int getColumnCount(){return 6;}
        public String getColumnName(int c){return new String[]{"对照","背景灰度","净积分","相对当前","逐列净积分","取样范围或限制"}[c];}
        public Object getValueAt(int i,int c){
            Trial t=options.get(i);Item v=t.value;
            if(c==0)return t.method();
            if(c==5)return t.evidence();
            if(v==null)return "—";
            if(c==1)return shorten(v.bg);
            if(c==2)return shorten(v.net);
            if(c==3)return i==0?"—":change(study.current,t);
            return shorten(v.columnNet);
        }
    };
    BlotBalanceDialog(Window parent,BlotBalance study){
        super(parent,"像析  /  背景对照",ModalityType.APPLICATION_MODAL);
        this.study=study;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        image=new BlotBackgroundView(study);
        int initial=Math.max(1,study.owner.settings.gap);
        gap=new JSpinner(new SpinnerNumberModel(initial,1,50000,1));gap.setName("pair-gap");
        gap.setEditor(new JSpinner.NumberEditor(gap,"0"));
        ((JSpinner.DefaultEditor)gap.getEditor()).getTextField().setColumns(5);
        options.add(study.current);options.add(study.automatic);options.add(study.pair(initial));
        if(study.manual!=null)options.add(study.manual);
        if(study.upper!=null){options.add(study.upper);options.add(study.lower);}
        int lane=study.original.gridLane;
        String id="R"+(study.row+1)+(lane>0?" · 原道号 "+lane:" · 第 "+(study.index+1)+" 框");
        JLabel title=new JLabel(id+"    原始积分 "+shorten(study.current.value.raw)+"    面积 "+study.current.value.n+" px");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        JPanel box=new JPanel();box.setBorder(BorderFactory.createEmptyBorder(10,14,10,14));box.setLayout(new BoxLayout(box,BoxLayout.Y_AXIS));
        box.add(BlotLaneDialog.line(title));
        image.setAlignmentX(LEFT_ALIGNMENT);box.add(image);
        box.add(BlotLaneDialog.line("蓝框为条带，橙框为原背景，青框为选中背景，灰框为其他带。两侧同一缩放，深色为信号。"));
        String available=study.group.gridArea==null?"未登记排框":"框内可用高度  上 "+study.up+" px   下 "+study.down+" px";
        box.add(BlotLaneDialog.line("排内双侧间距",gap,"px   "+available+"   ·   不改变整图设置"));
        table=new JTable(model){
            public String getToolTipText(java.awt.event.MouseEvent e){
                int i=rowAtPoint(e.getPoint());int c=columnAtPoint(e.getPoint());
                return i<0||c<0?null:String.valueOf(getValueAt(i,c));
            }
        };
        table.setToolTipText("选择一行比较背景。");table.setName("bg-comparison");
        table.setRowHeight(Math.max(27,table.getFontMetrics(table.getFont()).getHeight()+7));
        table.getTableHeader().setReorderingAllowed(false);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        int[] size={74,91,113,81,112,248};
        for(int i=0;i<size.length;i++)table.getColumnModel().getColumn(i).setPreferredWidth(size[i]);
        JScrollPane scroll=new JScrollPane(table);scroll.setAlignmentX(LEFT_ALIGNMENT);
        scroll.setPreferredSize(new Dimension(737,table.getRowHeight()*options.size()+32));box.add(scroll);
        status.setEditable(false);status.setLineWrap(true);status.setWrapStyleWord(true);
        status.setMargin(new Insets(6,8,6,8));status.setBackground(new Color(240,247,247));
        JScrollPane details=new JScrollPane(status);details.setAlignmentX(LEFT_ALIGNMENT);
        details.setPreferredSize(new Dimension(737,82));box.add(details);
        use.setName("use-background");use.addActionListener(e->decide());
        JButton back=new JButton("返回，不修改");back.addActionListener(e->dispose());
        box.add(BlotLaneDialog.line(use,back,"改后需重新勾选。核定单侧、排内双侧均不计算内参比值。"));
        JScrollPane outer=new JScrollPane(box);outer.setBorder(null);setContentPane(outer);
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&!syncing)showTrial();});
        gap.addChangeListener(e->{
            syncing=true;
            try{
                options.set(2,study.pair((Integer)gap.getValue()));
                model.fireTableRowsUpdated(2,2);table.setRowSelectionInterval(2,2);
            }finally{syncing=false;}
            showTrial();
        });
        int focus=study.manual==null?2:3;
        table.setRowSelectionInterval(focus,focus);pack();
        Rectangle bounds=getGraphicsConfiguration().getBounds();
        setSize(Math.min(getWidth()+16,bounds.width-24),Math.min(getHeight()+14,bounds.height-72));setLocationRelativeTo(parent);
    }
    private boolean unchanged(Trial trial){
        return trial.kind==Kind.CURRENT||Objects.equals(study.current.above,trial.above)&&Objects.equals(study.current.below,trial.below)||
            trial.kind==Kind.PAIR&&study.original.background==null&&trial.value!=null&&study.current.value.strips.equals(trial.value.strips);
    }
    void showTrial(){
        int i=table.getSelectedRow();use.setEnabled(false);if(i<0)return;
        Trial t=options.get(i);image.showChoice(t);
        boolean shift=sensitive(study.current,t);
        boolean same=unchanged(t);
        use.setEnabled(t.available()&&!same);
        String reason;
        if(!t.available())reason=t.evidence()+"。可返回工作副本手绘背景，再点「背景对照」。";
        else if(same)reason="与当前背景相同，未作修改。";
        else if(shift)reason="净积分变化超过 15%（"+change(study.current,t)+"），请核对拖尾、杂带和两侧亮度。";
        else if(!Double.isFinite(study.current.value.net))reason="原净积分缺失。选区能计算，不代表适合作为背景。";
        else reason="结合原始图核对本框。不要按净积分高低选背景。";
        Item both=t.side()!=0?study.automatic.value:t.value;
        String detail="";
        if(both!=null&&Double.isFinite(both.upperNet)&&Double.isFinite(both.lowerNet)){
            boolean split=(both.upperNet>0)!=(both.lowerNet>0);
            detail="单侧净积分  上 "+shorten(both.upperNet)+"  下 "+shorten(both.lowerNet)+
                (split?"  仅一侧为正，检查邻带和拖尾。":t.side()!=0?"  请核对排除另一侧的依据。":"  ");
            shift|=split;
        }
        String flags=t.value==null?"":t.value.notes();
        if(t.side()!=0&&!same)flags=flags.replace("已单独核定"+(t.side()<0?"上":"下")+"侧背景，暂不计算内参比值","仅试算，采用后本框不计算内参比值");
        if(t.kind==Kind.PAIR&&!same)flags=flags.replace("已单独核定两侧背景，暂不计算内参比值","仅试算，采用后本框不计算内参比值");
        status.setText((t.kind==Kind.CURRENT?"当前结果 · ":"预览未写入 · ")+reason+"\n"+detail+(t.kind==Kind.PAIR?"两侧按各自像素中位数等权平均。":"")+flags);
        status.setCaretPosition(0);status.setForeground(!t.available()||shift?new Color(152,56,22):BlotStrip.TEAL);
    }
    private void decide(){
        int selected=table.getSelectedRow();if(selected<0)return;
        int before=(Integer)gap.getValue();
        try{gap.commitEdit();}
        catch(java.text.ParseException ex){status.setText("请用整数填写间距，范围为 1–50000 px");return;}
        if(before!=(Integer)gap.getValue()||selected!=table.getSelectedRow())return;
        Trial t=options.get(selected);
        if(!t.available()||unchanged(t))return;
        String text="只替换当前条带背景 · "+t.method()+"\n原净积分 "+shorten(study.current.value.net)+"   新净积分 "+shorten(t.value.net)+
            "\n"+t.evidence()+(sensitive(study.current,t)?" · 净积分变化超过 15%":"")+
            (t.kind==Kind.PAIR?"\n已复核两侧均无目标条带、拖尾及明显杂带？":t.side()!=0?
                "\n已确认所用一侧无干扰，且有独立理由排除另一侧？本框不计算内参比值。":"\n已检查所用区域？")+" 修改可撤销。";
        if(JOptionPane.showConfirmDialog(this,text,"核定本框背景",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION){
            decision=t;dispose();
        }
    }
}
