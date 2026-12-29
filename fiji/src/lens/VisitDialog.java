package lens;

import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.util.List;
import static lens.BoundaryAdvisor.Hint;
import static lens.Controls.*;

/** Local review ledger. No source pixel, metric, classifier, or vote is changed here. */
final class VisitDialog extends JDialog {
    final JTable table;
    final JButton visit=new JButton("查看所选位置");
    final JCheckBox onlyMoved=new JCheckBox("次序有变化");
    final JCheckBox onlyLimited=new JCheckBox("分合依据有限");
    final JCheckBox onlyOpen=new JCheckBox("待复核");
    final VisitDetails details;
    final JLabel visible=new JLabel();
    final JLabel state=new JLabel();
    final JTextArea history=area(5);
    final List<Hint> entries;
    final String[] statuses;
    final String[] names={"原序","现序","原组","现组","位置 (x, y)","本图状态","分合依据","顺序依据"};
    final int[] sizes={55,55,54,54,116,104,86,171};
    Hint picked;
    VisitDialog(Desk d,List<Hint> list,String[] states,Hint focused){
        super(d,"像析 · 复核顺序与个人反馈",true);
        setName("visit-order");entries=list;statuses=states;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        VisitPreference profile=list.get(0).place==null?null:list.get(0).place.history;
        if(profile==null){
            names[1]="序号";names[3]="分组";names[7]="参考信息";
            setTitle("像析 · 复核清单与局部对照");
        }
        details=new VisitDetails(d.a);
        int n=0,eligible=0;
        for(Hint q:list){if(q.limitedEvidence)n++;if(q.guardAvailable)eligible++;}
        JPanel main=new JPanel(new BorderLayout(6,10));main.setBorder(new EmptyBorder(16,17,12,17));main.setBackground(PAPER);
        setContentPane(main);
        JPanel top=new JPanel(new BorderLayout(6,6));top.setOpaque(false);
        JLabel title=new JLabel(profile==null?"整细胞 · 逐处核对边界":VisitOrder.summary(list));
        title.setFont(BASE.deriveFont(Font.BOLD,16f));title.setForeground(TEAL);
        top.add(title,BorderLayout.NORTH);
        JLabel note=new JLabel(profile==null?"本方法不做个人次序对照。请结合原图逐处核实分合方向。":
            eligible==0?"原序包括相同特征的历史决定。现序只改变先后。本方法不提供分合依据提示。":
            "原序包括相同特征的历史决定。现序只改变先后。未提示依据有限也需核对。");
        note.setFont(BASE);note.setForeground(NAVY);top.add(note,BorderLayout.CENTER);
        JPanel head=new JPanel(new BorderLayout());head.setOpaque(false);
        visible.setFont(BASE.deriveFont(Font.BOLD));visible.setForeground(NAVY);head.add(visible,BorderLayout.WEST);
        JPanel filters=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));filters.setOpaque(false);
        onlyMoved.setName("only-moved");onlyLimited.setName("only-limited");onlyOpen.setName("only-open");
        onlyLimited.setText("分合依据有限 ("+n+")");
        onlyLimited.setEnabled(n>0);onlyLimited.setVisible(eligible>0);
        onlyLimited.setToolTipText("此处分合依据有限，请独立核对原图。仅提示位置时不能直接套用备选。");
        onlyMoved.setEnabled(VisitOrder.changes(list)>0);onlyMoved.setVisible(profile!=null);
        for(JCheckBox option:new JCheckBox[]{onlyOpen,onlyMoved,onlyLimited}){
            option.setBackground(PAPER);option.setFont(BASE);filters.add(option);
        }
        head.add(filters,BorderLayout.EAST);top.add(head,BorderLayout.SOUTH);
        main.add(top,BorderLayout.NORTH);
        table=new JTable(new AbstractTableModel(){
            public int getRowCount(){return entries.size();}
            public int getColumnCount(){return names.length;}
            public String getColumnName(int j){return names[j];}
            public Class<?> getColumnClass(int j){return j<=1?Integer.class:String.class;}
            public boolean isCellEditable(int i,int j){return false;}
            public Object getValueAt(int i,int j){
                Hint q=entries.get(i);VisitOrder.Place p=q.place;
                switch(j){
                    case 0:return p==null?i+1:p.before;
                    case 1:return p==null?i+1:p.now;
                    case 2:return (p==null?q.deferred:p.wasLater)?"备查":"优先";
                    case 3:return q.deferred?"备查":"优先";
                    case 4:return "("+q.x+", "+q.y+")";
                    case 5:return statuses[i];
                    case 6:return q.limitedEvidence?"有限":q.guardAvailable?"待核实":"未评估";
                    default:return p!=null?p.reason(q):q.personal?"有相近的手工记录":"请核对局部形态";
                }
            }
        });
        table.setName("review-ranks");table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(26);table.setFont(BASE);table.getTableHeader().setFont(BASE.deriveFont(Font.BOLD));
        table.getTableHeader().setReorderingAllowed(false);table.setFillsViewportHeight(true);
        table.setSelectionBackground(TEAL);table.setSelectionForeground(Color.WHITE);
        table.setGridColor(new Color(222,230,232));table.setBackground(Color.WHITE);table.setForeground(NAVY);
        for(int j=0;j<sizes.length;j++){
            TableColumn col=table.getColumnModel().getColumn(j);
            col.setMinWidth(sizes[j]-5);col.setPreferredWidth(sizes[j]);
            col.setCellRenderer(new DefaultTableCellRenderer(){
                public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int r,int c){
                    super.getTableCellRendererComponent(t,value,selected,focus,r,c);
                    c=t.convertColumnIndexToModel(c);setHorizontalAlignment(c<7?CENTER:LEFT);
                    Hint q=entries.get(t.convertRowIndexToModel(r));
                    if(!selected){
                        setBackground(r%2==0?Color.WHITE:new Color(245,249,249));
                        setForeground(c==6&&q.limitedEvidence?VisitDetails.CAUTION:q.place!=null&&q.place.moved()&&c==1?TEAL:NAVY);
                    }
                    setFont(BASE.deriveFont(c==1&&q.place!=null&&q.place.moved()||c==6&&q.limitedEvidence?Font.BOLD:Font.PLAIN));
                    setToolTipText(where(q)+q.evidenceNote()+" · 未提示也需核对");
                    return this;
                }
            });
        }
        if(profile==null){
            table.getColumnModel().removeColumn(table.getColumnModel().getColumn(2));
            table.getColumnModel().removeColumn(table.getColumnModel().getColumn(0));
        }
        TableRowSorter<TableModel> sorter=new TableRowSorter<TableModel>(table.getModel());
        table.setRowSorter(sorter);sorter.toggleSortOrder(1);
        table.getSelectionModel().addListSelectionListener(e->refresh());
        ActionListener filter=e->{
            sorter.setRowFilter(!onlyMoved.isSelected()&&!onlyLimited.isSelected()&&!onlyOpen.isSelected()?null:
                new RowFilter<TableModel,Integer>(){
                    public boolean include(Entry<? extends TableModel,? extends Integer> x){
                        int i=x.getIdentifier();Hint q=entries.get(i);
                        return (!onlyMoved.isSelected()||q.place!=null&&q.place.moved())&&(!onlyLimited.isSelected()||q.limitedEvidence)
                            &&(!onlyOpen.isSelected()||"待复核".equals(statuses[i]));
                    }
                });
            if(table.getSelectedRow()<0&&table.getRowCount()>0)table.setRowSelectionInterval(0,0);
            refresh();
        };
        for(JCheckBox option:new JCheckBox[]{onlyMoved,onlyLimited,onlyOpen})option.addActionListener(filter);
        JPanel center=new JPanel(new BorderLayout(0,7));center.setOpaque(false);
        center.add(new JScrollPane(table),BorderLayout.CENTER);state.setFont(BASE);state.setForeground(TEAL);
        center.add(state,BorderLayout.SOUTH);main.add(center,BorderLayout.CENTER);
        JPanel bottom=new JPanel(new BorderLayout(0,10));bottom.setOpaque(false);
        history.setText(profile==null?"":profile.explanation());history.setCaretPosition(0);history.setName("history-check");
        JTabbedPane panes=new JTabbedPane();panes.setName("ledger-views");panes.setFont(BASE);
        panes.addTab("局部对照",details);if(profile!=null)panes.addTab("本实验的排序依据",new JScrollPane(history));
        panes.setPreferredSize(new Dimension(640,207));bottom.add(panes,BorderLayout.CENTER);
        JButton back=new JButton("返回，不跳转");back.addActionListener(e->dispose());
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));buttons.setOpaque(false);
        back.setFont(BASE);visit.setFont(BASE);visit.setName("selected-boundary");
        buttons.add(back);buttons.add(visit);
        JPanel footer=new JPanel(new BorderLayout());footer.setOpaque(false);
        JLabel readOnly=new JLabel("这里只浏览。点列名可排序，双击待复核的位置回到原图。");
        readOnly.setFont(BASE);readOnly.setForeground(NAVY);footer.add(readOnly,BorderLayout.CENTER);
        footer.add(buttons,BorderLayout.EAST);bottom.add(footer,BorderLayout.SOUTH);main.add(bottom,BorderLayout.SOUTH);
        visit.addActionListener(e->go());
        table.addMouseListener(new MouseAdapter(){
            public void mouseClicked(MouseEvent e){
                if(e.getClickCount()==2&&table.rowAtPoint(e.getPoint())>=0&&SwingUtilities.isLeftMouseButton(e))go();
            }
        });
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(945,screen.width-30),Math.min(728,screen.height-52));
        setMinimumSize(new Dimension(Math.min(690,getWidth()),Math.min(533,getHeight())));
        Runnable resize=()->{
            table.setAutoResizeMode(getWidth()<764?JTable.AUTO_RESIZE_OFF:JTable.AUTO_RESIZE_LAST_COLUMN);
            int h=Math.max(196,Math.min(Math.min(308,(getWidth()-250)/3+63),getHeight()-405));
            panes.setPreferredSize(new Dimension(640,h));panes.revalidate();
        };
        resize.run();addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){resize.run();}});
        setLocationRelativeTo(d);
        int preferred=entries.indexOf(focused);int row=Math.max(0,preferred);
        table.setRowSelectionInterval(row,row);refresh();
        addWindowListener(new WindowAdapter(){
            public void windowOpened(WindowEvent e){table.scrollRectToVisible(table.getCellRect(row,1,true));}
        });
    }
    String where(Hint q){return q.place!=null?q.place.log(q.deferred):"第 "+(entries.indexOf(q)+1)+" 处"+(q.deferred?" 备查":" 优先");}
    int choice(){int i=table.getSelectedRow();return i<0||i>=table.getRowCount()?-1:table.convertRowIndexToModel(i);}
    void refresh(){
        int i=choice();boolean can=i>=0&&"待复核".equals(statuses[i]);visit.setEnabled(can);
        visible.setText("显示 "+table.getRowCount()+" / "+entries.size()+" 处");
        if(i<0){state.setText(table.getRowCount()==0?"没有同时符合这些条件的位置。取消部分勾选即可。":"选择一处查看。");details.showAt(null);return;}
        Hint q=entries.get(i);
        details.showAt("轮廓已变化".equals(statuses[i])?null:q);
        state.setText(where(q)+"    ·    "+(can?(q.deferred?"跳转将展开备查，仍需你确认。":"跳转后先显示原图。"):
             "已跳过".equals(statuses[i])?"请先在分合页点「重看跳过项」。":"该位置已处理或轮廓已改变。"));
    }
    void go(){
        int i=choice();
        if(i>=0&&"待复核".equals(statuses[i])){picked=entries.get(i);dispose();}
    }
}