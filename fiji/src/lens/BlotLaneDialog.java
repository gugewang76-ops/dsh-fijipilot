package lens;

import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import static lens.WholeBlot.check;
import static lens.BlotTarget.Mode;
import static lens.BlotLanes.Role;

/** Per-row decision. A modal preview of the selection, not a background rule. */
final class BlotLaneDialog extends JDialog {
    WholeBlotGrid grid;
    final JComboBox<String> reference=new JComboBox<>();
    final List<Integer> candidates;
    final Role[] roles;
    final String[] codes;
    final JTable table;
    final JLabel headline=new JLabel(), message=new JLabel(), totals=new JLabel();
    final JComboBox<Mode> modes=new JComboBox<>();
    final JComboBox<Role> multi=new JComboBox<>(Role.values());
    final JButton start=new JButton("开始逐道复核");
    final BlotStrip strip;
    boolean accepted;
    final LaneSpacing suggestion,applied;
    final JButton diagnose=new JButton("核对道距");
    private boolean updating;
    final AbstractTableModel model=new AbstractTableModel(){
        public int getRowCount(){return roles.length;}
        public int getColumnCount(){return 4;}
        public String getColumnName(int c){return new String[]{"原道号","用途","样本代号 · 选填","本次处理"}[c];}
        public Class<?> getColumnClass(int c){return c==0?Integer.class:c==1?Role.class:String.class;}
        public boolean isCellEditable(int i,int c){return c==1||c==2&&(roles[i]==Role.SAMPLE||!codes[i].isEmpty());}
        public Object getValueAt(int i,int c){
            if(c==0)return i+1;
            if(c==1)return roles[i];
            if(c==2)return codes[i];
            if(roles[i]!=Role.SAMPLE)return codes[i].isEmpty()?"排除，不测量":"请清空本行代号";
            if(strip!=null&&strip.collisions[i]>=0)return "与 R"+(strip.collisions[i]+1)+" 重叠，请换行或改框";
            if(strip!=null&&strip.hint!=null){
                if(!strip.hint.available(i+1))return strip.hint.pair()?"配对不唯一，需跳过":"本道改用排内寻峰";
                return strip.hint.pair()?"同一道两峰合框":"跟随所选行";
            }
            return grid.slots[i].signal?"排内峰，待核":"整道待核";
        }
        public void setValueAt(Object value,int i,int c){
            if(c==1&&value instanceof Role)roles[i]=(Role)value;
            else if(c==2)codes[i]=String.valueOf(value).trim();
            else return;
            fireTableRowsUpdated(i,i);
            if(!updating)preview();
        }
    };
    static JPanel line(Object... cells){
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,6,3));
        for(Object c:cells)p.add(c instanceof String?new JLabel((String)c):(Component)c);
        p.setAlignmentX(LEFT_ALIGNMENT);return p;
    }
    private JButton button(String text,Runnable action){
        JButton b=new JButton(text);b.addActionListener(e->action.run());return b;
    }
    BlotLaneDialog(Window parent,WholeBlotGrid grid,BlotLanes initial){
        this(parent,grid,initial,LaneSpacing.inspect(grid),null);
    }
    BlotLaneDialog(Window parent,WholeBlotGrid grid,BlotLanes initial,LaneSpacing notice,LaneSpacing inserted){
        super(parent,"像析  /  上样与目标",ModalityType.APPLICATION_MODAL);
        this.grid=grid;int n=grid.slots.length;
        suggestion=notice;applied=inserted;
        roles=new Role[n];codes=new String[n];
        for(int i=0;i<n;i++){roles[i]=initial.role(i+1);codes[i]=initial.code(i+1);}
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        table=new JTable(model);
        table.setName("load-table");
        table.setRowHeight(Math.max(25,table.getFontMetrics(table.getFont()).getHeight()+8));
        table.getTableHeader().setReorderingAllowed(false);table.setAutoCreateRowSorter(false);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.putClientProperty("terminateEditOnFocusLost",Boolean.TRUE);
        table.setDefaultEditor(Role.class,new DefaultCellEditor(new JComboBox<Role>(Role.values())));
        int[] sizes={65,158,180,252};
        for(int i=0;i<sizes.length;i++)table.getColumnModel().getColumn(i).setPreferredWidth(sizes[i]);
        strip=new BlotStrip(grid,table);
        candidates=BlotTarget.rows(grid.owner,grid.area);
        reference.addItem("新增一排");
        for(int i:candidates){
            WholeBlot.Row r=grid.owner.rows.get(i);
            reference.addItem("R"+(i+1)+(r.doublet()?" 双带":r.gridCount>0?" 已复核":r.reserve?" 备查":" 候选")+
                " · Y≈"+Math.round(r.bounds().getCenterY())+" · "+r.bands.size()+" 框");
        }
        reference.setSelectedIndex(candidates.indexOf(grid.replace)+1);reference.setName("source-row");
        reference.setEnabled(!candidates.isEmpty());
        reference.setToolTipText("选择要替换的候选行。红框与其他行重叠，需重新选行或在逐道复核时改框。");
        reference.addActionListener(e->selectRow());
        setModes(Mode.SEARCH);
        modes.setName("placement");
        modes.addActionListener(e->preview());
        headline.setText(n+" 道    框内 "+candidates.size()+" 行候选    "+(grid.owner.dark?"暗带":"亮带"));
        headline.setFont(headline.getFont().deriveFont(Font.BOLD));
        totals.setForeground(BlotStrip.TEAL);
        JPanel top=new JPanel();top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        top.add(line("替换行",reference,headline));
        diagnose.setName("spacing-check");
        if(suggestion!=null){
            JLabel hint=new JLabel(suggestion.alert());hint.setForeground(LaneGapDialog.AMBER);
            diagnose.addActionListener(e->compareSpacing());
            top.add(line(diagnose,hint));
        }else if(inserted!=null){
            JLabel info=new JLabel("已插入第 "+inserted.position+" 位。请复核用途和代号。取消可返回原表。");
            info.setForeground(BlotStrip.TEAL);top.add(line(info));
        }
        top.add(line("目标",modes,button("读上样模板",()->file(false)),button("存上样模板",()->file(true)),"只复用道号和用途"));
        JScrollPane picture=new JScrollPane(strip,JScrollPane.VERTICAL_SCROLLBAR_NEVER,JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        picture.setPreferredSize(new Dimension(696,155));picture.setAlignmentX(LEFT_ALIGNMENT);
        top.add(picture);
        top.add(line("点图选道  ·  青色跟随，橙色寻峰，红色重叠，灰色排除  ·  局部拉伸显示，深色为信号"));
        top.add(line("多选后",multi,button("设用途",this::applyMany),button("清空所选代号",this::clearCodes),totals));
        JPanel bottom=new JPanel();bottom.setLayout(new BoxLayout(bottom,BoxLayout.Y_AXIS));
        bottom.add(line("代号只用样本编号，勿填个人信息。代号会导出，内参配对时须两排一致。"));
        message.setPreferredSize(new Dimension(700,21));bottom.add(line(message));
        start.setName("begin-review");start.addActionListener(e->begin());
        bottom.add(line(start,button("取消",this::dispose),"开始后仍需核对各道，点「应用复核」才改结果。"));
        JPanel content=new JPanel(new BorderLayout(0,3));
        content.setBorder(BorderFactory.createEmptyBorder(9,13,9,13));
        content.add(top,BorderLayout.NORTH);
        JScrollPane scroll=new JScrollPane(table);scroll.setPreferredSize(new Dimension(710,Math.min(265,Math.max(130,n*table.getRowHeight()+30))));
        content.add(scroll,BorderLayout.CENTER);content.add(bottom,BorderLayout.SOUTH);
        JScrollPane outer=new JScrollPane(content);
        outer.setBorder(null);outer.getVerticalScrollBar().setUnitIncrement(18);
        setContentPane(outer);
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        table.setRowSelectionInterval(0,0);preview();pack();
        Rectangle bounds=getGraphicsConfiguration().getBounds();
        setSize(Math.min(getWidth()+20,bounds.width-20),Math.min(getHeight()+12,bounds.height-75));
        setLocationRelativeTo(parent);
    }
    private void compareSpacing(){
        try{
            stopEditing();
            BlotLanes original=sheet();
            LaneGapDialog view=new LaneGapDialog(this,suggestion);
            view.setVisible(true);
            if(view.choice==null)return;
            BlotLanes revised=suggestion.insert(original,view.choice);
            WholeBlotGrid resized=new WholeBlotGrid(grid.owner,grid.area,revised.n,grid.replace);
            BlotLaneDialog editor=new BlotLaneDialog(this,resized,revised,null,suggestion);
            editor.setModes((Mode)modes.getSelectedItem());editor.preview();
            editor.table.setRowSelectionInterval(suggestion.position-1,suggestion.position-1);
            editor.table.scrollRectToVisible(editor.table.getCellRect(suggestion.position-1,0,true));
            editor.setVisible(true);
            if(editor.accepted){grid=editor.grid;accepted=true;dispose();}
        }catch(IllegalArgumentException e){note(e.getMessage(),true);}
    }
    private void setModes(Mode mode){
        updating=true;
        try{
            modes.removeAllItems();modes.addItem(Mode.SEARCH);
            if(candidates.contains(grid.replace)){
                modes.addItem(Mode.FOLLOW);
                if(candidates.size()==2)modes.addItem(Mode.DOUBLET);
            }
            modes.setSelectedItem(mode);
        }finally{updating=false;}
    }
    private void selectRow(){
        if(updating)return;
        int at=reference.getSelectedIndex();
        int next=at<=0?-1:candidates.get(at-1);
        if(next==grid.replace)return;
        try{
            stopEditing();
            WholeBlot.Row src=next<0?null:grid.owner.rows.get(next);
            check(src==null||!src.doublet(),"已合框的行请直接编辑，或先撤销合框");
            boolean oldMap=grid.replace>=0&&grid.owner.rows.get(grid.replace).laneMap!=null;
            boolean newMap=src!=null&&src.laneMap!=null;
            check(!newMap,"所选行已有上样表。请返回整膜表选中该行，再点「上样与目标」");
            check(!oldMap,"原行带有已核定上样表。请返回整膜表重新选行，防止带入样本代号");
            WholeBlotGrid fresh=new WholeBlotGrid(grid.owner,grid.area,roles.length,next);
            grid=fresh;strip.grid=fresh;
            setModes(next>=0?Mode.FOLLOW:Mode.SEARCH);preview();
        }catch(IllegalArgumentException error){
            updating=true;
            try{reference.setSelectedIndex(candidates.indexOf(grid.replace)+1);}finally{updating=false;}
            note(error.getMessage(),true);
        }
    }
    private void stopEditing(){
        check(!table.isEditing()||table.getCellEditor().stopCellEditing(),"请完成当前单元格");
    }
    private void updateTable(){
        model.fireTableRowsUpdated(0,roles.length-1);preview();
    }
    void applyMany(){
        stopEditing();
        for(int i:table.getSelectedRows())roles[i]=(Role)multi.getSelectedItem();
        updateTable();
    }
    void clearCodes(){
        stopEditing();
        for(int i:table.getSelectedRows())codes[i]="";
        updateTable();
    }
    private void note(String text,boolean bad){
        message.setForeground(bad?new Color(158,58,24):BlotStrip.TEAL);
        message.setText(text);message.setToolTipText(text);
    }
    BlotLanes sheet(){return new BlotLanes(roles,codes);}
    void preview(){
        if(updating)return;
        updating=true;strip.hint=null;start.setEnabled(false);
        java.util.Arrays.fill(strip.collisions,-1);
        int count=0;for(Role r:roles)if(r==Role.SAMPLE)count++;
        totals.setText("待测 "+count+"  ·  排除 "+(roles.length-count));
        try{
            BlotLanes sheet=sheet();
            grid.map(sheet);
            Mode mode=(Mode)modes.getSelectedItem();
            if(mode!=Mode.SEARCH)strip.hint=new BlotTarget(grid,mode);
            String description=mode==Mode.SEARCH?"逐道寻找局部峰。若目标比相邻行弱，可选「跟随所选行」。":
                strip.hint.summary()+(mode==Mode.DOUBLET?" · 两峰之间也计入总框，合并后可撤销。":" · 无独立候选的道仍需手动核对。");
            int blocked=0,first=-1;
            for(int i=0;i<roles.length;i++)if(roles[i]==Role.SAMPLE){
                Rectangle b=strip.hint==null?null:strip.hint.box(i+1);
                if(b==null&&mode==Mode.DOUBLET)continue;
                int other=grid.blockingRow(b==null?grid.slots[i].candidate:b,strip.hint);
                if(other>=0){blocked++;strip.collisions[i]=other;if(first<0)first=other;}
            }
            if(blocked>0)note("有 "+blocked+" 道与其他行重叠，首处涉及 R"+(first+1)+"。请检查替换行和取框方式，或逐道改框。",true);
            else if(mode==Mode.SEARCH&&grid.replace>=0&&BlotTarget.outside(grid.owner.rows.get(grid.replace),grid.area)>0)
                note(BlotTarget.replacementWarning(BlotTarget.outside(grid.owner.rows.get(grid.replace),grid.area))+" 需要保留时请先调整排框。",true);
            else if(mode==Mode.SEARCH&&candidates.size()>1)note("框内有多行，排内寻峰可能偏向强信号。可选「跟随所选行」或缩小范围。",true);
            else note(description,false);
            start.setEnabled(true);
        }catch(IllegalArgumentException problem){note(problem.getMessage(),true);}
        finally{updating=false;strip.repaint();table.repaint();}
    }
    void begin(){
        try{
            stopEditing();grid.map(sheet());grid.aim((Mode)modes.getSelectedItem());
            LaneSpacing focus=applied==null?suggestion:applied;
            if(focus!=null)grid.spacingLog=focus.action(grid.slots.length,grid.laneMap);
            accepted=true;dispose();
        }catch(IllegalArgumentException problem){note(problem.getMessage(),true);}
    }
    void importSheet(BlotLanes sheet){
        check(sheet.n==roles.length,"模板道数不匹配");
        for(int i=0;i<roles.length;i++){roles[i]=sheet.role(i+1);codes[i]="";}
        updateTable();
    }
    private void file(boolean save){
        try{
            stopEditing();
            JFileChooser f=new JFileChooser();
            f.setDialogTitle(save?"保存用途，不含样本代号和框位":"读取同道数的用途模板");
            if(save)f.setSelectedFile(new java.io.File("WB-"+roles.length+"-lanes.tsv"));
            if((save?f.showSaveDialog(this):f.showOpenDialog(this))!=JFileChooser.APPROVE_OPTION)return;
            Path path=f.getSelectedFile().toPath();
            if(save){
                sheet().write(path);note("已保存上样模板。模板只包含道号和用途。",false);
            }else{
                BlotLanes data=BlotLanes.read(path,roles.length);
                if(JOptionPane.showConfirmDialog(this,data.summary()+"\n替换表中用途并清空代号，按当前图片重新核对？","读取上样模板",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)importSheet(data);
            }
        }catch(FileAlreadyExistsException ex){note("文件已存在，请换一个模板名称。",true);}
        catch(Exception ex){note("上样模板未处理 · "+ex.getMessage(),true);}
    }
}
