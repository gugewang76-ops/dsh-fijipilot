package lens;

import java.awt.*;
import java.awt.event.*;
import java.util.Map;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import static lens.Blue.*;

/** Readable, deliberately small projection of the measurement table.
 * Full-precision values remain in the export and in the detailed view. */
final class BlueResults extends JDialog {
    final BlueHome h;
    final Analysis a;
    final boolean wb;
    final int revision;
    final JTable table;
    final JLabel detail=text(" ",12,false,MUTED);
    static void show(BlueHome home){
        if(home.d.a.wbPlaceholder())throw new IllegalStateException(Analysis.WB_PLACEHOLDER);
        if(home.d.a.result.rows.isEmpty()){home.message("当前没有可列出的对象，请先复核阈值和筛选条件");return;}
        new BlueResults(home).setVisible(true);
    }
    BlueResults(BlueHome home){
        super(home.d,"测量明细",true);h=home;a=home.bound;wb=a.wb();revision=h.d.revision;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel body=new JPanel(new BorderLayout(0,12));body.setBackground(WASH);body.setBorder(new EmptyBorder(16,18,16,18));
        JPanel head=pane(new BorderLayout(20,0));
        JLabel heading=text(a.sourceName,16,true,INK);heading.setToolTipText(a.sourceName);
        head.add(heading);int n=a.result.rows.size();
        head.add(text(wb?a.p.rows+" 排 · "+n+" 道":n+" 个对象",13,true,BOLD),BorderLayout.EAST);
        body.add(head,BorderLayout.NORTH);
        String unit=a.result.summary.getOrDefault("areaUnit","px²");
        String[] columns=wb?(a.p.rows==1?new String[]{"条带","尺寸 (px)","原始像素和","背景均值","净灰度","复核"}:
            new String[]{"泳道","目标净灰度","内参净灰度","比值","复核"}):
            new String[]{"编号","面积 ("+unit+")","均值","原始像素和","校正均值","校正积分"};
        String[] fields=wb?(a.p.rows==1?new String[]{"lane","size","targetRawSum","targetBackground","targetNet","status"}:
            new String[]{"lane","targetNet","referenceNet","ratio","status"}):
            new String[]{"id","area","mean","rawSum","correctedMean","ctcf"};
        AbstractTableModel model=new AbstractTableModel(){
            public int getRowCount(){return n;}
            public int getColumnCount(){return columns.length;}
            public String getColumnName(int col){return columns[col];}
            public Object getValueAt(int row,int col){
                String field=fields[col];
                if("size".equals(field)){
                    Rectangle r=a.regions.get(row).getBounds();return r.width+" × "+r.height;
                }
                Map<String,String> m=a.result.rows.get(row);String v=m.get(field);
                if(v==null||v.isEmpty())return "—";
                if("status".equals(field))return "OK".equals(v)?"无单带提示":"需复核";
                if("lane".equals(field))return (a.p.rows==1?"T":"")+v;
                if("id".equals(field))return v;
                try{
                    double x=Double.parseDouble(v);
                    return "ratio".equals(field)?BlueHome.format(x):
                        x==Math.rint(x)?Desk.num(x):BlueHome.format(x);
                }catch(NumberFormatException e){return "—";}
            }
        };
        table=new JTable(model){
            @Override public String getToolTipText(MouseEvent e){
                int k=rowAtPoint(e.getPoint()),c=columnAtPoint(e.getPoint());if(k<0||c<0)return null;
                return a.result.rows.get(k).get(fields[c]);
            }
        };
        table.setFont(font(13,false));table.setForeground(INK);table.setRowHeight(32);
        table.setRowSelectionAllowed(true);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setGridColor(LINE);table.setShowVerticalLines(false);table.setSelectionBackground(LIGHT);table.setSelectionForeground(BOLD);
        table.getTableHeader().setBackground(LIGHT);table.getTableHeader().setForeground(INK);
        table.getTableHeader().setReorderingAllowed(false);table.getTableHeader().setFont(font(12,true));
        table.getTableHeader().setPreferredSize(new Dimension(640,32));
        DefaultTableCellRenderer cell=new DefaultTableCellRenderer(){
            @Override public Component getTableCellRendererComponent(JTable table,Object value,boolean on,boolean focus,int row,int column){
                super.getTableCellRendererComponent(table,value,on,focus,row,column);
                setHorizontalAlignment(SwingConstants.CENTER);
                setBackground(on?LIGHT:row%2==0?WHITE:CLOUD);
                setForeground("需复核".equals(value)?WARN:on?BOLD:INK);
                return this;
            }
        };
        table.setDefaultRenderer(Object.class,cell);
        JScrollPane sc=new JScrollPane(table);sc.setBorder(BorderFactory.createLineBorder(LINE));sc.getViewport().setBackground(WHITE);
        body.add(sc);
        JPanel footer=pane(new BorderLayout(8,9));
        detail.setMinimumSize(new Dimension(60,32));
        footer.add(detail);JPanel buttons=group(FlowLayout.RIGHT,6);
        buttons.add(button("全部字段",false,null,()->{dispose();h.d.details();}));
        buttons.add(button(wb?"定位条带":"返回图像",true,wb?"focus":null,this::locate));
        footer.add(buttons,BorderLayout.EAST);body.add(footer,BorderLayout.SOUTH);
        table.getSelectionModel().addListSelectionListener(e->{
            int k=table.getSelectedRow();if(k<0)return;
            Map<String,String> m=a.result.rows.get(k);
            String status=m.get("status");
            String note=wb?("OK".equals(status)?"双击一行可定位条带。无提示时也请复核框和背景":status):
                "校正值需先指定背景。悬停可查看完整数值";
            detail.setText(note);detail.setToolTipText(note);
        });
        table.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(wb&&e.getClickCount()==2)locate();}});
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        setContentPane(body);setSize(Math.min(820,h.d.getWidth()-14),Math.min(550,Math.min(h.d.getHeight()-12,Math.max(248,182+n*32))));
        setLocationRelativeTo(h.d);
        int k=wb?Math.max(0,h.selected)%a.p.lanes:0;
        table.setRowSelectionInterval(k,k);table.scrollRectToVisible(table.getCellRect(k,0,true));
    }
    void locate(){
        int k=table.getSelectedRow();dispose();
        if(wb&&k>=0&&h.d.revision==revision&&a==h.d.a){
            h.veiled=false;h.select(k);h.canvas.reveal(k);h.canvas.requestFocusInWindow();
        }
    }
}
