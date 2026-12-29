package lens;

import java.awt.*;
import java.awt.event.*;
import java.util.function.IntConsumer;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;

/** A staging ledger, physically separate from all measured/exported values. */
final class BlotLaneReview extends JPanel {
    final WholeBlotGrid grid;
    final JLabel progress=new JLabel(),note=new JLabel();
    final BlotStrip strip;
    final JTable table;
    final AbstractTableModel model=new AbstractTableModel(){
        public int getRowCount(){return grid.slots.length;}
        public int getColumnCount(){return 5;}
        public String getColumnName(int c){return new String[]{"道号","用途","样本代号","本轮状态","定位依据与质控"}[c];}
        public Object getValueAt(int i,int c){
            WholeBlotGrid.Slot s=grid.slots[i];
            if(c==0)return i+1;
            if(c==1)return grid.laneMap==null?BlotLanes.Role.SAMPLE:grid.laneMap.role(i+1);
            if(c==2)return grid.laneMap==null?"":grid.laneMap.code(i+1);
            if(c==3)return s.status();
            if(strip!=null&&strip.collisions[i]>=0)return "与 R"+(strip.collisions[i]+1)+" 重叠，需改框或重新选行";
            return s.confidence();
        }
    };
    boolean selecting;
    BlotLaneReview(WholeBlotGrid g,String source,IntConsumer focus){
        super(new BorderLayout(4,5));grid=g;
        table=new JTable(model){
            public String getToolTipText(MouseEvent e){
                int i=rowAtPoint(e.getPoint()),c=columnAtPoint(e.getPoint());
                return i<0||c<0?null:String.valueOf(getValueAt(i,c));
            }
        };
        table.setName("lane-progress");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setRowHeight(Math.max(24,table.getFontMetrics(table.getFont()).getHeight()+8));
        int[] widths={42,108,97,72,319};
        for(int i=0;i<widths.length;i++)table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        table.setToolTipText("点选本排任一未排除泳道可直接跳转和修改。");
        strip=new BlotStrip(g,table);strip.hint=g.target;strip.live=true;
        strip.setPreferredSize(new Dimension(Math.max(615,g.slots.length*31),124));
        String name=(g.target==null?"排内寻峰":g.target.mode.title+" · "+g.target.sourceRows())+
            "   /   "+(g.owner.dark?"暗带":"亮带")+" · C"+g.owner.settings.channel;
        JLabel heading=new JLabel(name);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        heading.setToolTipText(source);
        progress.setForeground(BlotStrip.TEAL);
        JPanel header=new JPanel(new BorderLayout());
        header.add(heading,BorderLayout.WEST);header.add(progress,BorderLayout.EAST);
        JScrollPane image=new JScrollPane(strip,JScrollPane.VERTICAL_SCROLLBAR_NEVER,JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        image.setPreferredSize(new Dimension(620,146));
        JPanel top=new JPanel(new BorderLayout(0,5));
        top.add(header,BorderLayout.NORTH);top.add(image,BorderLayout.CENTER);
        top.add(new JLabel("点图或表格选道  ·  绿框已确认，紫框试算，上下橙条是近峰背景  ·  深色为信号"),BorderLayout.SOUTH);
        add(top,BorderLayout.NORTH);
        JScrollPane scroll=new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(633,Math.max(115,Math.min(216,26+g.slots.length*table.getRowHeight()))));
        add(scroll,BorderLayout.CENTER);
        note.setForeground(BlotStrip.TEAL);add(note,BorderLayout.SOUTH);
        table.getSelectionModel().addListSelectionListener(e->{
            if(selecting||e.getValueIsAdjusting())return;
            int row=table.getSelectedRow();
            if(row<0||row==grid.index)return;
            try{focus.accept(row);}finally{select();}
        });
    }
    private void select(){
        selecting=true;
        try{
            int i=grid.index;
            table.setRowSelectionInterval(i,i);
            table.scrollRectToVisible(table.getCellRect(i,0,true));
        }finally{selecting=false;}
    }
    void update(){
        int kept=grid.kept(),todo=grid.todo(),excluded=0;
        for(WholeBlotGrid.Slot s:grid.slots)if(s.excluded)excluded++;
        progress.setText("待核 "+todo+"   保留 "+kept+"   忽略 "+(grid.slots.length-kept-todo-excluded)+"   排除 "+excluded);
        note.setText("第 "+(grid.index+1)+" 道  ·  本轮尚未应用，核完后可一次撤销整排。");
        strip.trialLane=-1;strip.trial=null;strip.trialBackground=null;
        for(int i=0;i<grid.slots.length;i++){
            WholeBlotGrid.Slot s=grid.slots[i];
            strip.collisions[i]=s.excluded||s.unpaired||s.decision!=0?-1:grid.blockingRow(s.candidate,grid.target);
        }
        model.fireTableRowsUpdated(0,grid.slots.length-1);select();strip.repaint();
    }
    void trial(WholeBlotQuant.Item item){
        strip.trialLane=grid.index;strip.trial=new Rectangle(item.band.rect);
        strip.trialBackground=item.band.lowerBackground==null?null:grid.slots[grid.index].nearby;strip.repaint();
        note.setText("第 "+(grid.index+1)+" 道试算  ·  原始积分 "+WholeBlotPanel.shorten(item.raw)+
            "   背景 "+WholeBlotPanel.shorten(item.bg)+"   净积分 "+WholeBlotPanel.shorten(item.net)+"   未提交");
    }
}
