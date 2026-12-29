package lens;

import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.*;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import lens.LanePeaks.Trace;
import lens.LanePeaks.Peak;
import lens.LanePeaks.State;
import static lens.WholeBlot.check;
import static lens.WholeBlotPanel.shorten;
import static lens.PeakPlot.*;

/** A measurement ledger for a single frame. Only explicit decisions can
 * change a lane. The parent grid, personal learner and ROI manager are untouched. */
final class PeakDialog extends JDialog {
    final LanePeaks book;
    final Map<String,JButton> buttons=new LinkedHashMap<>();
    final String title;
    final int z,frame;
    final Runnable guard;
    final Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    final boolean compact=screen.width<1015||screen.height<733;
    final int lineWidth=compact?561:682;
    final JLabel heading=line(lineWidth),output=line(lineWidth),review=line(lineWidth),count=line(compact?156:206),hint=line(lineWidth);
    final JLabel yLabel=new JLabel("新峰 Y"),stability=line(lineWidth);
    final BitSet flagged=new BitSet();
    int examined=-1;
    final BitSet stalePeaks=new BitSet();
    final JComboBox<String> candidates=new JComboBox<>(),picked=new JComboBox<>();
    final JComboBox<String> slopes=new JComboBox<>();
    PeakInterpolation.Options options;
    PeakInterpolation guide;
    int linked=-1;
    final JCheckBox shade=new JCheckBox("候选底色",true);
    final JSpinner start=new JSpinner(),end=new JSpinner(),shift=new JSpinner();
    final PeakPlot plot;
    final PeakPlot.MapView map;
    final JTable table;
    boolean busy,sync,modified,proposed;
    int index=-1,editing=-1,savedRevision;
    Peak draft;
    Trace trace;
    Path saved;
    final AbstractTableModel model=new AbstractTableModel(){
        final String[] heads={"道","代号","状态"};
        public int getRowCount(){return book.lanes.length;}
        public int getColumnCount(){return heads.length;}
        public String getColumnName(int j){return heads[j];}
        public Object getValueAt(int i,int j){
            Trace q=book.lanes[i];
            return j==0?i+1:j==1?book.map.code(i+1):(concern(i)?"! ":"")+q.title();
        }
    };
    private JLabel line(int width){
        JLabel l=new JLabel(" ");l.setPreferredSize(new Dimension(width,compact?20:24));
        l.setForeground(INK);return l;
    }
    private static void say(JLabel l,String message,Color ink){
        l.setText(message);l.setToolTipText(message);l.setForeground(ink);
    }
    private JPanel strip(Object... fields){
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,compact?3:5,compact?1:2));
        for(Object f:fields)p.add(f instanceof Component?(Component)f:new JLabel(String.valueOf(f)));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        Dimension d=p.getPreferredSize();
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE,d.height));return p;
    }
    private JButton btn(String key,String text){
        JButton b=new JButton(text);b.setMargin(compact?new Insets(3,4,3,4):new Insets(5,8,5,8));buttons.put(key,b);
        b.addActionListener(e->perform(key));
        if(key.equals("confirm")||key.equals("export")){b.setForeground(Color.WHITE);b.setBackground(TEAL);}
        return b;
    }
    PeakDialog(WholeBlotPanel owner,LanePeaks data,String source,int z,int frame,Runnable guard){
        super(owner,"像析  /  多峰定量  ·  "+source,ModalityType.DOCUMENT_MODAL);
        this.guard=guard;book=data;title=source;this.z=z;this.frame=frame;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){closeReview();}});
        plot=new PeakPlot(book,this::drag);
        map=new PeakPlot.MapView(book,this::navigate);
        if(compact){plot.setPreferredSize(new Dimension(567,184));map.setPreferredSize(new Dimension(567,70));}
        JPanel body=new JPanel(new BorderLayout(compact?6:12,5));
        body.setBorder(compact?BorderFactory.createEmptyBorder(4,5,4,5):BorderFactory.createEmptyBorder(8,9,8,9));
        JPanel left=new JPanel(new BorderLayout(0,6));
        table=new JTable(model){
            public String getToolTipText(MouseEvent e){
                int i=rowAtPoint(e.getPoint());if(i<0)return null;
                Trace q=book.lanes[i];
                return "第 "+q.lane+" 道 "+book.map.code(q.lane)+" · "+q.title()+(q.items.isEmpty()?"":"  ·  净积分 "+shorten(q.total(true)));
            }
        };
        table.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){
            public Component getTableCellRendererComponent(JTable tab,Object v,boolean selected,boolean focus,int i,int j){
                Component l=super.getTableCellRendererComponent(tab,v,selected,focus,i,j);
                State s=book.lanes[i].state;
                if(!selected)l.setForeground(s==State.CONFIRMED?TEAL:s==State.PENDING?INK:Color.GRAY);
                return l;
            }
        });
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);table.setRowHeight(29);
        table.setSelectionBackground(new Color(217,238,234));table.setSelectionForeground(TEAL);
        table.getTableHeader().setReorderingAllowed(false);
        for(int j=0;j<3;j++)table.getColumnModel().getColumn(j).setPreferredWidth(new int[]{35,66,107}[j]);
        table.getSelectionModel().addListSelectionListener(e->{
            if(!sync&&!e.getValueIsAdjusting()&&table.getSelectedRow()>=0)navigate(table.getSelectedRow());
        });
        boolean coded=false;
        for(Trace q:book.lanes)if(!book.map.code(q.lane).isEmpty())coded=true;
        if(!coded)table.removeColumn(table.getColumnModel().getColumn(1));
        JScrollPane scroll=new JScrollPane(table);scroll.setPreferredSize(new Dimension(compact?156:213,compact?297:362));
        count.setFont(count.getFont().deriveFont(Font.BOLD,13f));left.add(count,BorderLayout.NORTH);
        left.add(scroll);
        JPanel nav=new JPanel();nav.setLayout(new BoxLayout(nav,BoxLayout.Y_AXIS));
        slopes.setPreferredSize(new Dimension(compact?146:196,compact?25:28));
        slopes.getAccessibleContext().setAccessibleName("从已核定的左右两道推算峰区");
        nav.add(strip(slopes));
        nav.add(strip(btn("issue","复核疑点 0")));
        buttons.get("issue").setToolTipText("逐峰查看非正、位深极值、端点敏感或其他疑点。只定位，不改结果。");
        nav.add(strip(btn("next","下个待核"),btn("undo","撤销本道")));
        nav.add(strip(btn("export","导出峰表"),btn("close","返回整膜")));
        left.add(nav,BorderLayout.SOUTH);
        body.add(left,BorderLayout.WEST);
        JPanel right=new JPanel(new BorderLayout(0,4));
        JPanel top=new JPanel(new BorderLayout(0,4));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD,13f));top.add(heading,BorderLayout.NORTH);
        top.add(map);
        top.add(strip("横移 px",shift,shade,btn("focus","放大峰区"),btn("full","全道"),compact?"蓝候选  ·  绿已选  ·  橙预览":"蓝色候选  ·  绿色已选  ·  橙色预览"),BorderLayout.SOUTH);
        right.add(top,BorderLayout.NORTH);right.add(plot);
        JPanel actions=new JPanel();actions.setLayout(new BoxLayout(actions,BoxLayout.Y_AXIS));
        candidates.setPreferredSize(new Dimension(214,28));picked.setPreferredSize(new Dimension(214,28));
        if(compact){candidates.setPreferredSize(new Dimension(157,25));picked.setPreferredSize(new Dimension(157,25));}
        for(JSpinner v:new JSpinner[]{start,end,shift})v.setPreferredSize(new Dimension(compact?68:79,compact?25:27));
        yLabel.setToolTipText("原图纵坐标，从零开始。修改选中峰或单独加入一个不重叠的峰。");
        actions.add(strip("建议",candidates,"已选",picked,btn("delete","移除"),btn("reset","清预览")));
        actions.add(strip(yLabel,start,"到",end,"含两端",btn("add","加入峰区"),btn("copy","沿用前道边界")));
        actions.add(strip(output));actions.add(strip(review));actions.add(strip(stability));
        actions.add(strip(btn("confirm","核定并下一道"),btn("skip","跳过留空"),btn("reopen","重新打开"),
            "只导出核定结果，允许保留负值"));
        actions.add(strip(hint));
        right.add(actions,BorderLayout.SOUTH);
        buttons.get("copy").setToolTipText("沿用左侧最近已核定道的全部上下边界。仅生成草稿，须核对当前位置。");
        buttons.get("skip").setToolTipText("跳过当前道，保留空值。未见信号不能直接解释为零。");
        buttons.get("reset").setToolTipText("退出替换或清除预览，不删除已加入的峰。");
        buttons.get("undo").setToolTipText("撤销本道最近一次加入、修改、移动、确认或跳过，最多 40 步。");
        shift.setToolTipText("正数向右。取样窗只在本道内移动，已加入峰区时须先移除。");
        body.add(right);JScrollPane view=new JScrollPane(body);
        view.getVerticalScrollBar().setUnitIncrement(22);view.getHorizontalScrollBar().setUnitIncrement(22);
        setContentPane(view);
        candidates.addActionListener(e->{if(!sync&&candidates.getSelectedIndex()>0)pick(true,candidates.getSelectedIndex()-1);});
        picked.addActionListener(e->{if(!sync&&picked.getSelectedIndex()>0)pick(false,picked.getSelectedIndex()-1);});
        slopes.addActionListener(e->{
            if(sync||busy)return;
            int k=slopes.getSelectedIndex()-1;
            if(k>=0)estimate(k);else if(linked>=0&&!modified)reset();
        });
        shade.addActionListener(e->{plot.showHints=shade.isSelected();plot.repaint();});
        for(JSpinner v:new JSpinner[]{start,end})v.addChangeListener(e->{if(!sync&&!busy)edit();});
        shift.addChangeListener(e->{if(!sync&&!busy)perform("shift");});
        showLane(book.next(-1));
        pack();
        setSize(Math.min(screen.width-4,getWidth()+28),Math.min(screen.height-30,getHeight()+22));
        setLocationRelativeTo(owner);setLocation(Math.max(screen.x,Math.min(getX(),screen.x+screen.width-getWidth())),Math.max(screen.y,Math.min(getY(),screen.y+screen.height-getHeight())));
    }
    private void status(String text,boolean bad){say(hint,text,bad?ORANGE:TEAL);}
    private void error(Throwable ex){
        Throwable why=ex.getCause()==null?ex:ex.getCause();
        status(why.getMessage()==null?why.toString():why.getMessage(),true);
    }
    private void spinner(JSpinner field,int v,int lo,int hi){
        field.setModel(new SpinnerNumberModel(v,lo,hi,1));field.setEditor(new JSpinner.NumberEditor(field,"0"));
        JFormattedTextField entry=((JSpinner.NumberEditor)field.getEditor()).getTextField();
        entry.setFocusLostBehavior(JFormattedTextField.COMMIT);
        javax.swing.text.NumberFormatter formatter=new javax.swing.text.NumberFormatter(new java.text.DecimalFormat("0",java.text.DecimalFormatSymbols.getInstance(Locale.ROOT))){
            public Object stringToValue(String token)throws java.text.ParseException{
                String value=token.trim();
                if(!value.matches("-?[0-9]{1,9}"))throw new java.text.ParseException("请填写整数",0);
                int x=Integer.parseInt(value);
                if(x<lo||x>hi)throw new java.text.ParseException("可填写范围 "+lo+" 到 "+hi,0);
                return x;
            }
        };
        formatter.setValueClass(Integer.class);formatter.setAllowsInvalid(true);
        formatter.setMinimum(lo);formatter.setMaximum(hi);
        entry.setFormatterFactory(new javax.swing.text.DefaultFormatterFactory(formatter));
    }
    private String label(Peak p,int n){
        return n+"  ·  "+(p.first+trace.span.y)+"–"+(p.last+trace.span.y)+"  ·  净 "+shorten(p.net);
    }
    private void showLane(int i){
        sync=true;
        try{
            index=i;trace=book.lanes[i];map.lane=i;
            table.setRowSelectionInterval(i,i);table.scrollRectToVisible(table.getCellRect(i,0,true));
            plot.bind(trace);
            spinner(shift,trace.offset,trace.minOffset,trace.maxOffset);
            int base=trace.span.y,top=base+trace.n-1;
            spinner(start,base,base,top);spinner(end,top,base,top);
            options=new PeakInterpolation.Options(book,trace);
            slopes.removeAllItems();
            slopes.addItem(!options.list.isEmpty()?"两端推算 · "+options.list.size():
                    trace.state!=State.PENDING?"两端推算":options.tip.startsWith("左右")?"两端峰数不同":"先核定两端");
            for(PeakInterpolation plan:options.list)
                slopes.addItem("P"+plan.number+"  ·  Y "+(base+plan.start)+"–"+(base+plan.end));
            slopes.setToolTipText(options.tip);
            candidates.removeAllItems();picked.removeAllItems();
            candidates.addItem(trace.hints.isEmpty()?"尚未找到，可拖选":"选择候选预览 · "+trace.hints.size());
            picked.addItem(trace.items.isEmpty()?"尚未选峰":"查看或替换 · "+trace.items.size());
            int n=0;for(Peak p:trace.hints)candidates.addItem(label(p,++n));
            n=0;for(Peak p:trace.items)picked.addItem(label(p,++n));
        }finally{sync=false;}
        reset();
        status(trace.state!=State.PENDING?"本道已处理。要修改请先点「重新打开」。":
            !options.list.isEmpty()?"左侧可按两端推算。请核对相同序号对应同一条带。":
            trace.hints.isEmpty()?"未找到明显候选，可直接拖选或沿用前道边界。":"单击峰预览，拖动可另选区间。点「加入峰区」后再核定。",false);
    }
    private void reset(){
        sync=true;
        try{
            editing=-1;draft=null;proposed=modified=false;
            guide=null;linked=-1;slopes.setSelectedIndex(0);
            candidates.setSelectedIndex(0);picked.setSelectedIndex(0);
            start.setValue(trace.span.y);end.setValue(trace.span.y+trace.n-1);
            for(JSpinner s:new JSpinner[]{start,end,shift})((JSpinner.NumberEditor)s.getEditor()).getTextField().setValue(s.getValue());
        }finally{sync=false;}
        update();
    }
    private boolean discard(){
        return !modified&&!pendingInput()||JOptionPane.showConfirmDialog(this,"当前预览尚未加入或替换。放弃这次改画？",
            "保留峰区",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;
    }
    private void navigate(int i){
        if(sync||busy||i<0||i>=book.lanes.length||i==index)return;
        if(book.map.omit(i+1)||!discard()){
            sync=true;try{table.setRowSelectionInterval(index,index);}finally{sync=false;}
            if(book.map.omit(i+1))status("第 "+(i+1)+" 道已排除。请返回整膜复核后修改排除道。",true);
            return;
        }
        showLane(i);
    }
    private void estimate(int k){
        if(trace.state!=State.PENDING||k<0||k>=options.list.size()||!discard()){
            sync=true;try{slopes.setSelectedIndex(linked+1);}finally{sync=false;}return;
        }
        try{
            PeakInterpolation plan=options.list.get(k);
            check(plan.current(),"左右参照已经改变，请重新查看");
            Peak q=new Peak(trace,plan.start,plan.end,false,0,plan);
            sync=true;
            try{
                editing=-1;linked=k;guide=plan;draft=q;proposed=true;modified=false;
                candidates.setSelectedIndex(0);picked.setSelectedIndex(0);
                start.setValue(trace.span.y+q.first);end.setValue(trace.span.y+q.last);
                if(q.first<plot.a||q.last>plot.b||q.size()*9<plot.b-plot.a)plot.focus(q);
            }finally{sync=false;}
            update();
            status("预览 "+plan.source()+"  ·  只推算位置。请核对同一条带，改界或加入后再核定。",false);
        }catch(Exception e){reset();error(e);}
    }
    private void pick(boolean candidate,int k){
        if(busy||k<0)return;
        if(!discard()){
            sync=true;try{picked.setSelectedIndex(editing+1);candidates.setSelectedIndex(0);}finally{sync=false;}
            return;
        }
        sync=true;
        try{
            draft=(candidate?trace.hints:trace.items).get(k);
            linked=-1;slopes.setSelectedIndex(0);
            guide=draft.guide!=null&&draft.guide.current()?draft.guide:null;
            editing=candidate?-1:k;proposed=candidate;modified=false;
            picked.setSelectedIndex(editing+1);candidates.setSelectedIndex(candidate?k+1:0);
            start.setValue(trace.span.y+draft.first);end.setValue(trace.span.y+draft.last);
            if(draft.first<plot.a||draft.last>plot.b)plot.focus(draft);
        }finally{sync=false;}
        update();
        status(trace.state!=State.PENDING?"只读。本次选择不影响已核定的结果。":candidate?"尚未加入。可修改两端，确认后点「加入峰区」。":
            "正在查看第 "+(k+1)+" 峰。拖选或改 Y 后点「替换峰区」，另加峰请先清预览。",false);
    }
    private void drag(int first,int last){
        if(busy)return;
        if(first==last){
            for(int k=0;k<trace.items.size();k++)if(trace.items.get(k).contains(first)){pick(false,k);return;}
            if(plot.showHints&&trace.state==State.PENDING)for(int k=0;k<trace.hints.size();k++)if(trace.hints.get(k).contains(first)){pick(true,k);return;}
            status("该处没有已选或可见候选。按住鼠标横向拖出区间。",false);return;
        }
        if(trace.state!=State.PENDING){status("已核定或跳过。修改前请先重新打开。",true);return;}
        sync=true;try{start.setValue(trace.span.y+first);end.setValue(trace.span.y+last);}finally{sync=false;}
        edit();
    }
    private void edit(){
        if(trace==null||trace.state!=State.PENDING)return;
        proposed=false;modified=true;draft=null;
        sync=true;try{candidates.setSelectedIndex(0);}finally{sync=false;}
        try{
            draft=new Peak(trace,(Integer)start.getValue()-trace.span.y,(Integer)end.getValue()-trace.span.y,false,0,guide);
            if(draft.first<plot.a||draft.last>plot.b)plot.focus(draft);
            status(editing<0?"新峰尚未加入。核对两端应尽量位于局部背景。":"当前将替换第 "+(editing+1)+" 峰。原先选区仍用绿色标出。",false);
        }catch(Exception e){error(e);}
        update();
    }
    private Trace previous(){
        for(int i=index-1;i>=0;i--)if(book.lanes[i].state==State.CONFIRMED)return book.lanes[i];
        return null;
    }
    private boolean concern(int i){
        int j=flagged.nextSetBit(i*LanePeaks.MAX);return j>=0&&j<(i+1)*LanePeaks.MAX;
    }
    private void inspect(){
        if(flagged.isEmpty()||!discard())return;
        int k=flagged.nextSetBit(examined+1);if(k<0)k=flagged.nextSetBit(0);
        showLane(k/LanePeaks.MAX);pick(false,k%LanePeaks.MAX);
        examined=k;plot.focus(draft);
        status("疑点 "+flagged.get(0,k+1).cardinality()+" / "+flagged.cardinality()+
            (trace.state==State.PENDING?"  ·  请核对所在道、基线和边界。":"  ·  核对后可重新打开此道调整。"),true);
    }
    private void update(){
        int off=index*LanePeaks.MAX;flagged.clear(off,off+LanePeaks.MAX);
        PeakStability show=null;
        for(int i=0;i<trace.items.size();i++){
            PeakStability s=new PeakStability(trace,trace.items.get(i),i);
            if(s.review())flagged.set(off+i);
            if(trace.items.size()==1)show=s;
        }
        for(Trace t:book.lanes){
            for(int j=0;j<t.items.size();j++){
                Peak p=t.items.get(j);
                int bit=(t.lane-1)*LanePeaks.MAX+j;
                boolean stale=p.guide!=null&&!p.guide.current();
                if(t!=trace&&stalePeaks.get(bit)!=stale)flagged.set(bit,stale||new PeakStability(t,p,j).review());
                stalePeaks.set(bit,stale);
            }
        }
        if(draft!=null)show=new PeakStability(trace,draft,editing);
        if(show!=null)say(stability,show.label(),show.sensitive()?ORANGE:SLATE);
        else say(stability,trace.items.isEmpty()?"选峰后可查看两端分别试移 2 行的净积分变化，不改测量。":
            "点选一个峰查看端点试移结果。本道 "+flagged.get(off,off+LanePeaks.MAX).cardinality()+" 个峰有复核提示。",concern(index)?ORANGE:SLATE);
        buttons.get("issue").setEnabled(!flagged.isEmpty()&&!modified);
        buttons.get("issue").setText("复核疑点 "+flagged.cardinality());
        map.preview=plot.preview=draft;plot.repaint();map.repaint();
        model.fireTableRowsUpdated(0,book.lanes.length-1);
        int left=book.pending();
        say(count,"待核 "+left+(compact?"  ":"    ")+"已核 "+book.accepted()+(compact?"  / ":"    总道 ")+book.lanes.length,TEAL);
        yLabel.setText(editing<0?(proposed?"候选 Y":"新峰 Y"):"P"+(editing+1)+" Y");
        say(heading,"第 "+trace.lane+" 道  ·  "+trace.title()+"  ·  "+(book.source.dark?"暗带↑":"亮带↑")+
            "  ·  X "+trace.span.x+"–"+(trace.span.x+trace.span.width-1)+"   宽 "+trace.span.width+" px ("+
            book.percent+"%)  ·  C"+book.source.settings.channel+" Z"+z+" T"+frame+"  ·  预览局部拉伸",INK);
        boolean open=trace.state==State.PENDING,empty=trace.items.isEmpty(),done=!open,conflict=false;
        Trace prev=previous();
        String qc="";
        if(draft!=null){
            for(int i=0;i<trace.items.size();i++)if(i!=editing&&trace.items.get(i).overlaps(draft))conflict=true;
            say(output,"预览   峰顶 Y "+(trace.span.y+draft.apex)+"    原始和 "+shorten(draft.raw)+
                "    曲线面积 "+shorten(draft.area)+"    净积分 "+shorten(draft.net),ORANGE);
            qc=conflict?"与已选峰重叠，需改界":draft.warning();
        }else{
            say(output,"逐行均值 "+shorten(trace.lo)+" – "+shorten(trace.hi)+"   ·   基线连接两端局部中位数   ·   保留基线以下的负贡献",SLATE);
            for(Peak p:trace.items)if(!p.warning().isEmpty()){qc="P"+(trace.items.indexOf(p)+1)+" "+p.warning();break;}
        }
        say(review,(empty?"尚无定量":(done?"已核定":"草稿")+" "+trace.items.size()+" 峰   面积 "+shorten(trace.total(false))+"   净积分 "+shorten(trace.total(true)))+
            "   ·   "+(!qc.isEmpty()?qc:book.source.printed?"拼图含印刷框线，建议换原图":book.source.plane.getBitDepth()==32?"浮点图未判位深极值":"请核对取样位置与曝光"),qc.isEmpty()?TEAL:ORANGE);
        slopes.setEnabled(open&&!options.list.isEmpty()&&!modified);
        buttons.get("copy").setText(prev==null?"沿用前道边界":"沿用第 "+prev.lane+" 道边界");
        buttons.get("add").setText(editing<0?"加入峰区":"替换峰区");
        buttons.get("add").setEnabled(open&&draft!=null&&!conflict&&(editing<0||modified));
        buttons.get("focus").setEnabled(draft!=null);
        buttons.get("reset").setEnabled(draft!=null||modified);
        buttons.get("copy").setEnabled(open&&empty&&prev!=null&&!modified&&linked<0);
        buttons.get("delete").setEnabled(open&&editing>=0&&!modified);
        buttons.get("next").setEnabled(left>(open?1:0));
        buttons.get("undo").setEnabled(!trace.changes.isEmpty()&&!modified);
        buttons.get("confirm").setEnabled(open&&!empty&&!modified&&!proposed);
        buttons.get("skip").setEnabled(open&&empty&&!modified&&linked<0);
        buttons.get("reopen").setEnabled(done);
        buttons.get("export").setEnabled(left==0&&book.accepted()>0);
        start.setEnabled(open);end.setEnabled(open);
        shift.setEnabled(open&&empty&&!modified&&trace.minOffset<trace.maxOffset);
        candidates.setEnabled(open&&!trace.hints.isEmpty());picked.setEnabled(!empty);
    }
    private void commitNumbers()throws java.text.ParseException{
        if(!start.isEnabled())return;
        start.commitEdit();end.commitEdit();
        if(shift.isEnabled())shift.commitEdit();
    }
    private boolean pendingInput(){
        for(JSpinner s:new JSpinner[]{start,end,shift}){
            if(!s.isEnabled())continue;
            String text=((JSpinner.NumberEditor)s.getEditor()).getTextField().getText();
            if(!Integer.toString((Integer)s.getValue()).equals(text.trim()))return true;
        }
        return false;
    }
    private void closeReview(){
        if(busy)return;
        if((modified||pendingInput()||savedRevision!=book.revision)&&JOptionPane.showConfirmDialog(this,
            "仍有未导出的操作。关闭将丢弃未保存的峰区，常规带框不受影响。确定返回？",
            "多峰定量",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        dispose();
    }
    private void advance(){
        int i=book.next(index);
        if(i>=0)showLane(i);
        else{
            showLane(index);
            status(book.accepted()==0?"全部跳过。至少核定一道才可导出。":"全部已处理。可选道回看，核对完成后点「导出峰表」。",book.accepted()==0);
        }
    }
    void perform(String key){
        if(busy)return;
        try{
            if(Arrays.asList("confirm","skip","add","copy","delete","undo").contains(key)){
                commitNumbers();
                check(!modified||key.equals("add"),"当前有未写入的修改，请先加入、替换或清预览");
            }
            switch(key){
                case "focus":if(draft!=null)plot.focus(draft);return;
                case "full":plot.full();return;
                case "reset":reset();status("预览已清除，已选峰不变。",false);return;
                case "shift":
                    trace.shift((Integer)shift.getValue());showLane(index);
                    status("仅移动本道取样窗，已重新读取候选。",false);return;
                case "copy":
                    Trace ref=previous();trace.copyIntervals(ref);showLane(index);pick(false,0);
                    status("已按第 "+ref.lane+" 道边界重算，显示第 1 峰。请核对并按需改界。",false);return;
                case "delete":trace.remove(editing);showLane(index);status("已移除选中峰。可撤销。",false);return;
                case "add":
                    check(draft!=null,"请先选择或拖出完整区间");
                    int k=trace.edit(editing,draft.first,draft.last,proposed&&guide==null,guide);
                    showLane(index);
                    status("已记录第 "+(k+1)+" 峰，可继续添加不重叠区间。全部选好后点「核定并下一道」。",false);return;
                case "undo":trace.undo();showLane(index);status("已撤销本道上一步。其他泳道不变。",false);return;
                case "issue":inspect();return;
                case "next":navigate(book.next(index));return;
                case "reopen":trace.reopen();showLane(index);return;
                case "skip":check(!modified,"请先处理改画");trace.skip();advance();return;
                case "confirm":
                    check(!modified&&!proposed,"当前预览尚未写入，请先加入、替换或清预览");
                    trace.confirm();advance();return;
                case "export":
                    int changed=PeakInterpolation.stale(book);
                    if(changed>0&&JOptionPane.showConfirmDialog(this,changed+" 个推算峰的参照已更改，原边界和读数保留。已核对这些位置，仍要导出？",
                            "复核推算参照",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.YES_OPTION){
                        status("请点「复核疑点」定位参照有变的峰区。",true);return;
                    }
                    JFileChooser box=new JFileChooser();box.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                    box.setDialogTitle("另存多峰结果 · 选择父目录");
                    if(box.showSaveDialog(this)==JFileChooser.APPROVE_OPTION)save(box.getSelectedFile().toPath());
                    return;
                case "close":closeReview();return;
                default:throw new IllegalArgumentException("请重新选择操作");
            }
        }catch(Exception e){
            if(key.equals("shift")){
                sync=true;try{shift.setValue(trace.offset);}finally{sync=false;}
            }
            error(e);
        }
    }
    void save(Path parent){
        if(busy)return;
        check(book.pending()==0&&book.accepted()>0,"请先核定或跳过所有待核道");
        busy=true;setEnabled(false);setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        status("正在检查原图和全部读数…",false);
        new SwingWorker<Path,Void>(){
            protected Path doInBackground()throws Exception{return PeakStore.write(parent,book,title,z,frame,guard);}
            protected void done(){
                busy=false;setEnabled(true);setCursor(Cursor.getDefaultCursor());
                try{
                    saved=get();savedRevision=book.revision;
                    status("已导出 "+book.accepted()+" 道 · "+saved,false);
                }catch(Exception ex){error(ex);}
            }
        }.execute();
    }
}
