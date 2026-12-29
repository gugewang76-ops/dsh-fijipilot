package lens;

import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.util.List;
import java.util.ArrayList;
import static lens.Controls.*;
import static lens.Segments.check;

/** Navigator only. A selection never adopts an object or sets its checked flag. */
final class EdgeDialog extends JDialog {
    final List<FieldEdges.Entry> rows;
    final List<FieldEdges.Entry> visible=new ArrayList<>();
    final JComboBox<String> kind=new JComboBox<>(new String[]{"全部待核对象","仅未计入","仅已计入","未计入 · 建议先查","已计入 · 建议先查","两类 · 建议先查"});
    final JComboBox<String> location=new JComboBox<>(new String[]{"不限位置","仅触边","仅图内"});
    final JButton visit=new JButton("回工作图查看");
    final JLabel shown=new JLabel();
    final String[] names={"疑点序号","计入状态","编号","触边","像素数","X","Y","核对要点"};
    final AbstractTableModel model=new AbstractTableModel(){
        public String getColumnName(int j){return names[j];}
        public int getColumnCount(){return names.length;}
        public int getRowCount(){return visible.size();}
        public Class<?> getColumnClass(int i){return i==1||i==3||i==7?String.class:Integer.class;}
        public Object getValueAt(int i,int j){
            FieldEdges.Entry e=visible.get(i);
            switch(j){
                case 0:return e.index+1;
                case 1:return e.id>0?e.inspect?"已计入 · 先查":"已计入":e.first?"未计入 · 先查":"未计入";
                case 2:return e.id>0?e.id:null;
                case 3:return e.mask<0?"未判定":e.mask==0?"图内":FieldEdges.names(e.mask,true);
                case 4:return e.pixels<0?null:e.pixels;
                case 5:return e.cell.x;
                case 6:return e.cell.y;
                default:return e.cell.reason;
            }
        }
        public boolean isCellEditable(int i,int j){return false;}
    };
    final JTable table=new JTable(model);
    final JTextArea note=area(2);
    FieldEdges.Entry picked;
    EdgeDialog(Desk d,Result r){
        super(d,"像析 · 触边与查漏",true);
        setName("edge-queue");setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        FieldEdges edges=new FieldEdges(r);
        rows=edges.pending(r);
        int first=0,inspect=0,miss=0,at=0;
        for(FieldEdges.Entry e:rows){
            if(e.first)first++;
            if(e.inspect)inspect++;
            if(e.id==0){miss++;if(e.mask>0)at++;}
        }
        JPanel base=new JPanel(new BorderLayout(5,10));
        base.setBorder(new EmptyBorder(16,18,14,18));setContentPane(base);
        JPanel top=new JPanel(new GridLayout(0,1,0,5));
        top.add(row("已计入   "+r.rows.size()+" 个      触边   "+edges.edge+" 个      图内   "+(r.rows.size()-edges.edge)+" 个"+(inspect>0?"      先查   "+inspect+" 处":"")));
        top.add(row("未计入候选   "+miss+" 处      其中触边   "+at+" 处"+(first>0?"      先查   "+first+" 处":"")));
        top.add(row("触边按当前测量轮廓或建议轮廓判断，含外扩。触边可能截断，未自动排除。"));
        if(!MosaicNuclei.NAME.equals(r.summary.get("seedAlgorithm")))while(kind.getItemCount()>3)kind.removeItemAt(3);
        if(first+inspect>0)kind.setSelectedIndex(5);
        else if(miss>0)kind.setSelectedIndex(1);
        top.add(row(kind,location,shown));base.add(top,BorderLayout.NORTH);
        kind.setName("edge-kind");location.setName("edge-place");
        table.setName("edge-list");table.setFont(BASE);table.getTableHeader().setFont(BASE);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(27);table.setAutoCreateRowSorter(true);table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int j=0;
        for(int x:new int[]{86,120,58,90,72,62,62,360})table.getColumnModel().getColumn(j++).setPreferredWidth(x);
        base.add(new JScrollPane(table),BorderLayout.CENTER);
        JPanel bottom=new JPanel(new BorderLayout(2,7));
        bottom.add(note,BorderLayout.CENTER);
        JButton cancel=new JButton("返回");
        bottom.add(row(cancel,visit),BorderLayout.SOUTH);base.add(bottom,BorderLayout.SOUTH);
        visit.setName("edge-view");
        visit.addActionListener(ev->{picked=current();if(picked!=null)dispose();});
        cancel.addActionListener(ev->dispose());
        kind.addActionListener(ev->filter());location.addActionListener(ev->filter());
        table.getSelectionModel().addListSelectionListener(ev->{if(!ev.getValueIsAdjusting())describe();});
        table.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
            if(e.getClickCount()==2&&SwingUtilities.isLeftMouseButton(e)&&table.rowAtPoint(e.getPoint())>=0)visit.doClick();
        }});
        getRootPane().registerKeyboardAction(ev->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(visit);
        Dimension screen=Toolkit.getDefaultToolkit().getScreenSize();
        setSize(Math.min(981,screen.width-35),Math.min(674,screen.height-55));
        setLocationRelativeTo(d);filter();
    }
    FieldEdges.Entry current(){
        int i=table.getSelectedRow();
        return i<0||i>=table.getRowCount()?null:visible.get(table.convertRowIndexToModel(i));
    }
    void describe(){
        FieldEdges.Entry e=current();visit.setEnabled(e!=null);
        note.setText(e==null?"此筛选下没有待核对象。列表只含单个对象疑点，未提示的位置仍请逐块查漏。":
                    e.cell.reason+"\n"+(e.id==0?"候选尚未计入。查看不改变计数，请核对原图后再决定。":"查看不代表核定。请在工作图检查轮廓与相邻区域。"));
    }
    void filter(){
        table.clearSelection();visible.clear();
        int k=kind.getSelectedIndex(),l=location.getSelectedIndex();
        for(FieldEdges.Entry e:rows){
            if(k==1&&e.id!=0||k==2&&e.id==0||k==3&&!e.first||k==4&&!e.inspect||k==5&&!e.first&&!e.inspect)continue;
            if(l==1&&e.mask<=0||l==2&&e.mask!=0)continue;
            visible.add(e);
        }
        model.fireTableDataChanged();
        if(!visible.isEmpty())table.setRowSelectionInterval(0,0);
        shown.setText("显示 "+visible.size()+" / "+rows.size()+" 处");describe();
    }
    static void open(ReviewUI ui){
        Desk d=ui.d;Analysis a=d.a;Result r=a.result;int rev=d.revision;
        check(CellAudit.active(r)&&ui.preview==null&&!ui.busy,"请先完成当前操作并计算核或细胞实例");
        check(d.work.getRoi()==null,"请先完成或清除工作图上的标记");
        EdgeDialog dialog=new EdgeDialog(d,r);dialog.setVisible(true);
        FieldEdges.Entry target=dialog.picked;
        if(target==null)return;
        d.ready();
        check(d.a==a&&a.result==r&&d.revision==rev&&!d.dirty()&&d.nativeLevels().equals(d.lastNative)
            &&d.work.getRoi()==null&&ReviewPins.cell(r.suspects,target.index)==target.cell,
            "图像、选择或疑点已变化，请重新打开触边与查漏");
        ui.focus=target.index;ui.mark.setSelected(true);d.hidden=false;ui.update();d.draw();
        ReviewUI.reveal(d.work,r.suspects.get(ui.focus));d.say(ReviewNotes.label(r.suspects,ui.focus));
    }
}
