package lens;

import ij.ImagePlus;
import ij.WindowManager;
import ij.gui.Overlay;
import ij.gui.Roi;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import static lens.WholeBlot.*;

/** Separate, non-modal editor. Starts from an original ImageJ image, even before Desk.bind. */
public final class WholeBlotPanel extends JFrame {
    final Desk desk;
    final JComboBox<String> images=new JComboBox<>();
    final JComboBox<String> direction=new JComboBox<>(new String[]{"自动方向","暗带亮底","亮带暗底"});
    final List<ImagePlus> available=new ArrayList<>();
    final JTextField channel=field("1"),minimum=field("15"),gap=field("4"),width=field("0"),height=field("0"),lanes=field("6");
    final JTextField excluded=new JTextField("",9);
    final DefaultTableModel groups=new DefaultTableModel(new String[]{"导出","行","Y 起点","候选带","提示"},0){
        public Class<?> getColumnClass(int c){return c==0?Boolean.class:String.class;}
        public boolean isCellEditable(int row,int col){return col==0&&!busy;}
    };
    final DefaultTableModel values=new DefaultTableModel(new String[]{"泳道","均值","背景","原始积分","净积分","逐列净积分","排内净积分","轮廓试算","质控"},0){
        public boolean isCellEditable(int r,int c){return false;}
    };
    final JTable rows=new JTable(groups),bands=new JTable(values);
    final JCheckBox reserve=new JCheckBox("显示备查行");
    final JLabel state=new JLabel("选择 Fiji 中已打开的原图");
    final JTextArea feedback=new JTextArea(3,30);
    final Map<String,JButton> buttons=new LinkedHashMap<>();
    final Deque<List<Row>> history=new ArrayDeque<>();
    final List<String> events=new ArrayList<>();
    WholeBlot.Analysis result;
    ImagePlus work,source;
    String sourceName;
    int z,t;
    boolean busy,sync;
    final Color teal=new Color(0,117,106);
    public static void open(Desk d) {
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(()->open(d));return;}
        if(d!=null&&d.blotWindow!=null&&d.blotWindow.isDisplayable()){
            WholeBlotPanel old=d.blotWindow;
            if(d.a!=null&&d.a.wb()&&old.source!=null&&old.source!=d.a.src)
                old.feedback.setText("整膜窗口仍在保留另一张图的工作。请先保存，再切换图像。");
            old.setVisible(true);old.setState(NORMAL);old.toFront();return;
        }
        WholeBlotPanel panel=new WholeBlotPanel(d);
        if(d!=null){
            d.blotWindow=panel;
            panel.addWindowListener(new WindowAdapter(){
                public void windowClosed(WindowEvent event){if(d.blotWindow==panel)d.blotWindow=null;}
            });
            if(d.a!=null&&d.a.wb()){
                ImagePlus src=d.a.src;
                if(!panel.available.contains(src)&&src.getProcessor()!=null){
                    panel.available.add(src);panel.images.addItem(src.getTitle());
                }
                if(panel.available.contains(src)){
                    panel.images.setSelectedIndex(panel.available.indexOf(src));
                    panel.channel.setText(""+d.a.p.channel);panel.lanes.setText(""+d.a.p.lanes);
                }else{
                    panel.images.setSelectedIndex(-1);
                    panel.state.setText("绑定的 WB 原图已关闭，请重新选择原图");
                }
            }
        }
        panel.bindLibrary(d==null?null:d.library);
        // Select the bound source and its channel before starting any worker. The
        // frontmost Fiji window can belong to another experiment.
        if(panel.images.getSelectedIndex()>=0)panel.perform("run");
    }
    private PersonalLibrary library;
    private WholeBlotLearning.Preview proposal;
    private String experiment="",version="";
    private String trial(int lane){
        if(proposal==null||lane<0||proposal.boxes.isEmpty())return "";
        WholeBlotQuant.Item after=proposal.trial(result,lane);
        return "L"+(lane+1)+" 净积分 "+values.getValueAt(lane,4)+" → "+shorten(after.net)+" · "+after.notes();
    }
    private int gapRow=-1,gapAt=0;
    final JLabel structure=new JLabel("黄色框提示潜在空位 · 不参加定量");
    private String scanExperiment="",observed="";
    private final javax.swing.Timer watch=new javax.swing.Timer(350,e->refreshExperiment());
    private String active(){return library==null?"":library.name();}
    void bindLibrary(PersonalLibrary lib){
        library=lib;
        if(lib!=null){watch.start();refreshExperiment();}
        else watch.stop();
    }
    void refreshExperiment(){
        String current=active();
        if(observed.equals(current))return;
        observed=current;
        if(result==null)return;
        if(scanExperiment.isEmpty())scanExperiment=current;
        if(proposal!=null){proposal=null;highlight();}
        if(!scanExperiment.equals(current))
            feedback.setText("实验已切换，本图仍归属「"+scanExperiment+"」。请先导出需要保留的结果，再重新识别或切回原实验。");
    }
    private void saveUndo(List<Row> backup){
        if(history.size()>=20)history.removeFirst();
        history.addLast(backup);
    }
    private int leadIndex;
    private Rectangle leadBox;
    private void reviewLead(){
        check(work!=null&&work.getWindow()!=null,"请先显示工作图");
        check(proposal==null,"请先应用或取消个人框建议");
        if(work.getRoi()!=null)check(work.getRoi().getType()==Roi.RECTANGLE&&work.getRoi().getBounds().equals(leadBox),
            "请先处理副本中手绘或改动的框，或取消当前选区");
        Settings p=read(),s=result.settings;
        check(images.getSelectedIndex()>=0&&available.get(images.getSelectedIndex())==source&&p.channel==s.channel&&
            p.width==s.width&&p.height==s.height&&p.gap==s.gap&&p.minimum==s.minimum&&p.polarity==s.polarity,"请恢复本图设置");
        for(int scanned=0;scanned<result.leads.size();scanned++){
            int i=leadIndex++%result.leads.size();BlotLead lead=result.leads.get(i);
            int row=lead.replace(result);if(row == -2)continue;
            if(row<0)rows.clearSelection();else rows.setRowSelectionInterval(row,row);
            highlight();
            leadBox=new Rectangle(lead.region);
            lanes.setText(String.valueOf(lead.count));excluded.setText("");
            Roi region=new Roi(leadBox);
            work.setRoi(region);ReviewUI.reveal(work,region);
            work.getWindow().toFront();toFront();
            events.add("查看弱峰线索 · "+lead.reason+" · "+leadBox+" · 未计入");
            feedback.setText("线索 "+(i+1)+" / "+result.leads.size()+" · "+lead.reason+"。尚未加入结果。\n"
                    +"预填 "+lead.count+" 道，疑点在 "+Arrays.toString(lead.lanes)+"。核对上样表和排框，可拖动调整，点「整排查漏」逐道确认。"
                    +(row<0?"将新增一排。":"将复核 R"+(row+1)+"。")+"取消选区可返回。");
            return;
        }
        feedback.setText("没有其他可靠的弱峰线索。仍可手绘整排、填写实际泳道数后点「整排查漏」。");
    }
    private void reviewSlot(int row){
        check(work!=null&&work.getWindow()!=null,"请先显示工作图");
        WholeBlotLayout l=new WholeBlotLayout(result,row);
        check(!l.gaps.isEmpty(),"本排没有可靠的内部空位提示，请核对两端及上样表");
        if(gapRow!=row){gapRow=row;gapAt=0;}
        WholeBlotLayout.Gap g=l.gaps.get(gapAt%l.gaps.size());
        Roi drawn=work.getRoi();
        if(drawn!=null){
            int prev=(gapAt+l.gaps.size()-1)%l.gaps.size();
            check(gapAt>0&&drawn.getBounds().equals(l.gaps.get(prev).rect),"先应用或取消工作图中的手绘框");
        }
        work.setRoi(new Roi(g.rect));gapAt++;work.getWindow().toFront();toFront();
        feedback.setText(g.reason+" · "+(g.left==0?"首带之前":"第 "+g.left+" 个带之后")+" · 另有 "+g.support+" 排在此处检出信号。请对照上样表，必要时调框再点「补入条带」。保留空位可按 Esc 取消矩形。");
    }
    private void personal(String op,int row)throws Exception{
        refreshExperiment();
        check(library!=null&&!library.name().isEmpty(),"请先在像析主面板「个人模型」选择实验，再进行学习或应用");
        check(work!=null&&work.getWindow()!=null&&work.getRoi()==null,"请显示工作图，并先应用或取消手绘框");
        check(images.getSelectedIndex()>=0&&available.get(images.getSelectedIndex())==source,"请先恢复本图设置");
        if(scanExperiment.isEmpty())scanExperiment=library.name();
        check(scanExperiment.equals(library.name()),"实验已切换，当前图的改框不可跨实验学习。请重新识别或切回「"+scanExperiment+"」");
        String name=library.name(),kind=WholeBlotLearning.kind(result);
        PersonalLibrary.Entry head=library.current(kind);
        byte[] previous=head==null?null:head.data;
        WholeBlotLearning model=new WholeBlotLearning(result,previous);
        if(op.equals("train")){
            WholeBlotLearning.Counts c=model.learn(result,row);
            check(c.changed>0,"请先在本排修改自动带框。已跳过 "+c.skipped+" 个无原框、重叠、未改或偏移过大的框，重复 "+c.repeat+" 个");
            if(!confirm("实验「"+name+"」· "+kind+"\n学习本排 "+c.changed+" 个改框，跳过 "+c.skipped+" 个，重复 "+c.repeat+" 个。\n仅学习位置和尺寸的修正，可在个人模型库回退。保存？"))return;
            check(name.equals(library.name()),"实验已切换，取消本次学习");
            library.save(kind,previous,model.save(),"本排修订 "+c.changed+" 个框，累计 "+model.refs.size());
            events.add("个人带框学习 "+name+" "+kind+" R"+(row+1)+" "+c.changed);
            proposal=null;highlight();
            feedback.setText("已学习 "+c.changed+" 个带框 · "+name+" · "+kind+" · 库中共 "+model.refs.size()+" 个。换同条件图，选中相应行并点「预览个人框」。");
            return;
        }
        check(head!=null,"当前实验还没有 "+kind+"，请先学习同通道、位深和明暗方向的改框");
        if(op.equals("suggest")){
            proposal=model.preview(result,row);experiment=name;version=head.version;
            highlight();
            feedback.setText(name+" · R"+(row+1)+" · "+model.refs.size()+" 个示例。青框为 "+proposal.boxes.size()+" 个建议，未改 "+proposal.unchanged+" 个，跳过 "+proposal.blocked+" 个手绘、已应用、不相似或有冲突的框。尚未改动测量。"+trial(bands.getSelectedRow()));
            return;
        }
        check(proposal!=null&&proposal.row==row&&name.equals(experiment)&&head.version.equals(version),"模型、实验或选中行已改变，请重新预览");
        check(!proposal.boxes.isEmpty(),"本排没有可应用的建议");
        List<Row> backup=result.snapshot();
        proposal.apply(result);saveUndo(backup);
        events.add("应用 "+experiment+" "+kind+" "+version+" R"+(row+1)+" 共 "+proposal.boxes.size()+" 个 · 待复核");
        proposal=null;render(row,0);
        feedback.setText("已应用本排个人建议，重新计算灰度及背景。请检查相邻带及背景警告，确认后重新勾选。可点「撤销修改」。");
    }
    private static JTextField field(String value){return new JTextField(value,3);}
    private static JPanel strip(Object... items){
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,5,3));
        for(Object o:items)p.add(o instanceof Component?(Component)o:new JLabel(String.valueOf(o)));
        return p;
    }
    private JButton button(String id,String label){
        JButton b=new JButton(label);b.setMargin(new Insets(5,8,5,8));b.addActionListener(e->perform(id));buttons.put(id,b);
        if(id.equals("run")||id.equals("export")){b.setBackground(teal);b.setForeground(Color.WHITE);}
        return b;
    }
    private static JScrollPane table(JTable table,int height,int... widths){
        table.setRowHeight(24);table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        for(int c=0;c<widths.length;c++)table.getColumnModel().getColumn(c).setPreferredWidth(widths[c]);
        JScrollPane scroll=new JScrollPane(table);scroll.setPreferredSize(new Dimension(640,height));return scroll;
    }
    WholeBlotPanel(Desk owner){
        super("像析  /  WB 整膜复核");
        desk=owner;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){watch.stop();closeWork();}});
        JPanel body=new JPanel();body.setBorder(BorderFactory.createEmptyBorder(8,10,8,10));
        body.setLayout(new BoxLayout(body,BoxLayout.Y_AXIS));
        images.setPreferredSize(new Dimension(270,27));
        body.add(strip("原图",images,button("refresh","刷新"),"C",channel,button("run","识别整膜")));
        body.add(strip(direction,"最低行强度 %",minimum,"背景间距 px",gap,button("load","载入规则"),button("save","保存规则")));
        body.add(strip("框宽",width,"高",height,"px · 0 表示自动",button("learn","沿用所选框尺寸"),button("auto","恢复自动宽高"),button("tail","长尾建议"),button("restore","恢复本图设置")));
        state.setForeground(teal);reserve.setToolTipText("备查行保留在表中。点选或勾选时显示，仍用于检查背景冲突。");
        reserve.addActionListener(e->highlight());
        body.add(strip(state,reserve));
        body.add(strip("01   选择候选行，逐行勾选需要导出的结果。核对空道、混样及 Marker。"));
        body.add(table(rows,103,48,35,62,70,434));
        body.add(strip("手绘一排 · 泳道数",lanes,button("addRow","新增等距行"),button("replaceRow","重排所选行"),button("dropRow","删除行")));
        structure.setForeground(teal);
        body.add(strip(button("slot","下个空位"),button("lead","弱峰线索"),structure));
        buttons.get("lead").setToolTipText("按已有泳道间距查找排外弱峰和可能漏掉的整排。仅预填查漏选区，不修改结果。");
        body.add(strip("上样表排除道",excluded,"如 1,7 · 选填",button("priority","下一疑点"),button("estimate","试算当前框")));
        excluded.setToolTipText("不参与复核、学习和测量。请用逗号分隔上样表中已确认排除的泳道号。");
        buttons.get("estimate").setToolTipText("可先在工作副本改框，试算不改变本次选择。靛色为排内背景。");
        body.add(strip(button("grid","整排查漏"),button("move","下一道"),button("accept","确认或取框"),button("skip","忽略此道"),button("finish","应用复核"),button("stop","退出查漏")));
        buttons.get("grid").setToolTipText("框住含上下背景的一排，填实际泳道数。仅有单排时可先对整幅裁剪图操作。");
        body.add(strip("02   点选泳道，在工作副本拖动或重画矩形，再取框。橙色为实际背景。"));
        body.add(table(bands,109,52,55,55,74,77,85,85,80,175));
        bands.setToolTipText("轮廓试算取本列在完整排框高度内的灰度分布，可能包含其他峰。仅供核对，不替代框内净积分。");
        bands.getTableHeader().setToolTipText(bands.getToolTipText());
        body.add(strip(button("pick","编辑带框"),button("replace","取手绘带框"),button("add","补入条带"),button("drop","删除条带"),button("bg","取手绘背景"),button("reset","自动背景")));
        body.add(strip("本排",button("train","学习改框"),button("suggest","预览个人框"),button("apply","应用个人框"),button("cancel","取消预览"),"青框为建议 · 黄框为空位"));
        feedback.setLineWrap(true);feedback.setWrapStyleWord(true);feedback.setEditable(false);
        feedback.setBackground(new Color(235,244,242));feedback.setMargin(new Insets(5,7,5,7));
        feedback.setText("候选不自动配对或计算蛋白比值。修改会影响相邻条带背景，需重新勾选各行。");
        body.add(new JScrollPane(feedback));
        body.add(strip(button("undo","撤销修改"),button("view","显示工作图"),button("export","导出勾选行"),"CSV · ROI · 标注图 · 设置与操作记录"));
        setContentPane(new JScrollPane(body));
        rows.getSelectionModel().addListSelectionListener(e->{if(!sync&&!e.getValueIsAdjusting())renderBands(0);});
        bands.getSelectionModel().addListSelectionListener(e->{if(!sync&&!e.getValueIsAdjusting())highlight();});
        groups.addTableModelListener(e->{
            if(sync||busy||result==null||e.getColumn()!=0)return;
            int j=e.getFirstRow();if(j<0||j>=result.rows.size())return;
            result.rows.get(j).include=Boolean.TRUE.equals(groups.getValueAt(j,0));
            events.add("行 "+(j+1)+" 导出勾选 "+result.rows.get(j).include);highlight();
        });
        gridControls(false);refreshImages();pack();
        Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(screen.width,Math.max(690,getWidth()+24)),Math.min(screen.height-25,getHeight()+15));
        setLocation(screen.x+screen.width-getWidth(),screen.y+10);setVisible(true);
    }
    void refreshImages(){
        ImagePlus selected=WindowManager.getCurrentImage();
        if(desk!=null&&(selected==null||selected==desk.work)&&desk.a!=null)selected=desk.a.src;
        images.removeAllItems();available.clear();
        int[] ids=WindowManager.getIDList();
        if(ids!=null)for(int id:ids){
            ImagePlus im=WindowManager.getImage(id);
            if(im==null||im==work||desk!=null&&im==desk.work||im.getTitle().startsWith("WB review • "))continue;
            available.add(im);images.addItem(im.getTitle()+"  #"+id);
        }
        if(selected!=null&&selected!=work&&selected.getProcessor()!=null&&!available.contains(selected)){
            available.add(selected);images.addItem(selected.getTitle());
        }
        if(available.contains(selected)){
            images.setSelectedIndex(available.indexOf(selected));channel.setText(""+selected.getC());
        }
        if(available.isEmpty())state.setText("请在 Fiji 打开原图后点「刷新」");
    }
    private static int number(JTextField field){
        try{return Integer.parseInt(field.getText().trim());}
        catch(Exception ex){throw new IllegalArgumentException("设置项需填写整数");}
    }
    Settings read(){
        Settings p=new Settings();
        p.channel=number(channel);p.minimum=number(minimum);p.gap=number(gap);p.width=number(width);p.height=number(height);
        p.polarity=new int[]{0,-1,1}[direction.getSelectedIndex()];p.validate();return p;
    }
    void settings(Settings p){
        direction.setSelectedIndex(p.polarity==0?0:p.polarity<0?1:2);
        channel.setText(""+p.channel);minimum.setText(""+p.minimum);gap.setText(""+p.gap);
        width.setText(""+p.width);height.setText(""+p.height);
    }
    private void lock(boolean enabled){
        busy=enabled;
        for(JButton b:buttons.values())b.setEnabled(!enabled);
        if(!enabled)gridControls(false);
        for(Component c:new Component[]{images,channel,direction,minimum,gap,width,height,rows,bands,lanes,excluded})c.setEnabled(!enabled);
    }
    private boolean confirm(String message){
        return JOptionPane.showConfirmDialog(this,message,"像析",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;
    }
    private void closeWork(){
        if(work!=null&&work.getWindow()!=null){work.changes=false;work.close();}
        work=null;
    }
    private void fail(Throwable failure){
        Throwable t=failure.getCause()==null?failure:failure.getCause();
        feedback.setText("请核对 · "+(t.getMessage()==null?t.toString():t.getMessage()));
    }
    void scan(){
        int index=images.getSelectedIndex();check(index>=0,"请先选择 Fiji 中的原图");
        ImagePlus im=available.get(index);Settings rule=read();
        check(im.getProcessor()!=null,"原图已关闭，请刷新");
        if(result!=null&&!confirm("重新识别会替换本窗口的候选行和手动调整。继续？"))return;
        int slice=im.getZ(),frame=im.getT();
        String started=active();
        lock(true);state.setText("正在读取原图和寻找候选行…");
        new SwingWorker<WholeBlot.Analysis,Void>(){
            protected WholeBlot.Analysis doInBackground(){
                ImagePlus plane=Engine.plane(im,rule.channel);
                check(im.getZ()==slice&&im.getT()==frame,"读取时 Z/T 改变，请重试");
                return WholeBlot.find(plane,rule);
            }
            protected void done(){
                lock(false);if(!isDisplayable())return;
                try{
                    WholeBlot.Analysis next=get();
                    scanExperiment=started.isEmpty()?active():started;
                    closeWork();result=next;source=im;sourceName=im.getTitle();z=slice;t=frame;
                    leadIndex=0;leadBox=null;history.clear();events.clear();events.add("整膜识别 "+result.rows.size()+" 行，所有行待复核");
                    display();render(next.firstRow(),0);
                }catch(Exception e){state.setText("识别未完成，原结果保留");fail(e);}
            }
        }.execute();
    }
    void display(){
        if(work==null||work.getWindow()==null){
            work=result.plane.duplicate();work.setTitle("WB review • "+sourceName);work.getProcessor().resetMinAndMax();work.show();
            if(work.getWindow()!=null)work.getWindow().setLocation(5,70);
        }
        work.getWindow().toFront();toFront();highlight();
    }
    void render(int selected,int lane){
        proposal=null;gapRow=-1;gapAt=0;
        sync=true;
        try{
            groups.setRowCount(0);
            int index=0;
            for(Row r:result.rows)groups.addRow(new Object[]{r.include,"R"+(++index),""+r.bounds().y,""+r.bands.size(),
                (r.reserve?"备查 · ":"")+(r.gridCount>0?"逐道复核":r.manual?"手绘行":Math.round(100*r.relative)+"%")+(r.alerts.isEmpty()?"":"  "+String.join(" / ",r.alerts))});
            if(index>0)rows.setRowSelectionInterval(Math.min(index-1,Math.max(selected,0)),Math.min(index-1,Math.max(selected,0)));
            int count=0;for(BlotLead hint:result.leads)if(hint.replace(result)!=-2)count++;
            buttons.get("lead").setText("弱峰线索 "+count);
            int secondary=(int)result.rows.stream().filter(row->row.reserve).count();
            reserve.setText("显示备查行 ("+secondary+")");
            reserve.setEnabled(secondary>0&&!busy&&grid==null);
            state.setText((result.dark?"暗带":"亮带")+(result.confirmDirection?"（待确认）":"")+" · "+result.rows.size()+" 行 · C"+result.settings.channel+" Z"+z+" T"+t+" · "+result.plane.getBitDepth()+" bit");
        }finally{sync=false;}
        renderBands(lane);
    }
    void renderBands(int lane){
        proposal=null;gapRow=-1;gapAt=0;
        int j=rows.getSelectedRow();sync=true;
        try{
            values.setRowCount(0);excluded.setText("");
            if(j>=0&&j<result.rows.size()){
                Row r=result.rows.get(j);
                if(!r.excluded.isEmpty())excluded.setText(r.excluded.toString().replaceAll("[{} ]",""));
                lanes.setText(""+(r.gridCount>0?r.gridCount:r.bands.size()));
                for(int i=0;i<r.bands.size();i++){
                    WholeBlotQuant.Item m=WholeBlotQuant.measure(result,j,i);
                    values.addRow(new Object[]{(m.band.gridLane>0?"道"+m.band.gridLane:""+(i+1))+(m.band.edited?" *":m.band.personal?" P":""),shorten(m.mean),shorten(m.bg),shorten(m.raw),shorten(m.net),shorten(m.columnNet),shorten(m.localNet),shorten(m.profileNet),m.notes()});
                }
                int index=Math.min(r.bands.size()-1,Math.max(0,lane));
                bands.setRowSelectionInterval(index,index);
            }
        }finally{sync=false;}
        highlight();
    }
    static String shorten(double x){return Double.isFinite(x)?String.format(Locale.ROOT,"%.6g",x):"—";}
    void highlight(){
        if(result==null||work==null||work.getWindow()==null)return;
        if(grid!=null){paintGrid();return;}
        int j=rows.getSelectedRow(),k=bands.getSelectedRow();
        Overlay overlay=new Overlay();overlay.selectable(false);overlay.setDraggable(false);
        List<String> messages=new ArrayList<>(result.alerts);
        for(int i=0;i<result.rows.size();i++){
            Row row=result.rows.get(i);
            if(row.reserve&&i!=j&&!row.include&&!reserve.isSelected())continue;
            for(int l=0;l<row.bands.size();l++){
                Band b=row.bands.get(l);Roi roi=new Roi(b.rect);roi.setName("R"+(i+1)+"-"+(l+1));
                roi.setStrokeColor(i==j?(k==l?Color.MAGENTA:new Color(0,162,143)):row.include?new Color(47,130,219):new Color(132,135,146));
                roi.setStrokeWidth(i==j&&k==l?3:1.5);overlay.add(roi);
                if(i==j){
                    WholeBlotQuant.Item m=WholeBlotQuant.measure(result,i,l);
                    for(Rectangle r:m.strips){Roi bg=new Roi(r);bg.setStrokeColor(Color.ORANGE);overlay.add(bg);}
                    if(l==k&&!m.localStrips.isEmpty()){
                        for(Rectangle r:m.localStrips){Roi bg=new Roi(r);bg.setStrokeColor(new Color(112,71,212));overlay.add(bg);}
                        messages.add("靛色为当前框排内背景");
                    }
                    if(l==k)messages.add("R"+(i+1)+" / 泳道 "+(b.gridLane>0?b.gridLane:l+1)+" · "+b.rect.width+"×"+b.rect.height+" px · "+m.notes());
                }
            }
            if(i==j)messages.addAll(row.alerts);
        }
        if(!reserve.isSelected()&&result.rows.stream().anyMatch(r->r.reserve))
            messages.add("未选备查行仍在表中，仍检查背景冲突");
        if(j>=0&&j<result.rows.size()){
            WholeBlotLayout layout=new WholeBlotLayout(result,j);
            Row active=result.rows.get(j);
            structure.setText(active.gridCount>0?"保留 "+active.bands.size()+" / "+active.gridCount+" 道 · 按原泳道编号":layout.summary());
            for(WholeBlotLayout.Gap possible:layout.gaps){
                Roi gap=new Roi(possible.rect);gap.setStrokeColor(Color.YELLOW);gap.setStrokeWidth(2);overlay.add(gap);
            }
            if(proposal!=null&&proposal.row==j){
                for(Rectangle box:proposal.boxes.values()){
                    Roi hint=new Roi(box);hint.setStrokeColor(Color.CYAN);hint.setStrokeWidth(2.5);overlay.add(hint);
                }
                messages.add("青色个人建议尚未应用 · "+experiment+" · "+trial(k));
            }
        }else structure.setText("先选择候选行");
        if(messages.isEmpty())messages.add("先选定候选行。洋红框为选定条带，橙色框为用于扣除的背景。");
        feedback.setText(String.join("  ",messages));work.setOverlay(overlay);work.updateAndDraw();
    }
    WholeBlotGrid grid;
    private static final List<String> reviewButtons=Arrays.asList("move","accept","skip","finish","stop","priority","estimate");
    private void gridControls(boolean on){
        for(Map.Entry<String,JButton> b:buttons.entrySet())b.getValue().setEnabled(reviewButtons.contains(b.getKey())==on);
        for(Component c:new Component[]{images,channel,direction,minimum,gap,width,height,rows,bands,lanes,excluded})c.setEnabled(!on);
    }
    private void paintGrid(){
        Overlay layer=new Overlay();layer.selectable(false);layer.setDraggable(false);
        int lane=0;
        for(WholeBlotGrid.Slot s:grid.slots){
            Roi box=new Roi(s.chosen==null?s.candidate:s.chosen);
            box.setStrokeColor(s.excluded?Color.DARK_GRAY:s.decision>0?new Color(0,170,110):s.decision<0?Color.GRAY:(s.conflict||s.noBackground)?new Color(245,82,24):(s.weak||s.faint)?new Color(0,193,210):s.detected?new Color(40,130,225):s.signal?Color.MAGENTA:Color.ORANGE);
            box.setStrokeWidth(lane==grid.index?4:2);box.setName("L"+(++lane));layer.add(box);
        }
        work.setOverlay(layer);work.updateAndDraw();
        WholeBlotGrid.Slot s=grid.slots[grid.index];
        structure.setText(grid.area.equals(grid.interior)?"蓝原有，紫疑漏，青弱峰，橘红整框存疑，黄待核，绿确认，灰跳过":BlotFrame.CAUTION);
        feedback.setText("第 "+(grid.index+1)+" / "+grid.slots.length+" 道 · "+s.confidence()+" · "+s.status()
            +" · 局部对比 "+shorten(s.snr)+" · 横向支持 "+Math.round(100*s.spread)+"% · 待核 "+grid.todo()+" 道\n"
            +(grid.todo()==0?"核完后点「应用复核」。可用「下一道」回看并重新选择。":"确认当前框或在副本改框后点「确认或取框」。空道点「忽略此道」。下一道不会保存改框。"));
    }
    private void reviewGrid(String op){
        if(op.equals("stop")){
            check(grid!=null,"请先点整排查漏");
            grid=null;gridControls(false);
            if(work!=null)work.deleteRoi();
            highlight();feedback.setText("已退出，本轮查漏未写入。");return;
        }
        check(result!=null&&work!=null&&work.getWindow()!=null,"请先识别并显示工作图");
        check(!work.changes&&PixelGuard.same(result.plane,work),"副本内容已修改，请退出查漏，再关闭并重新显示工作图");
        if(op.equals("grid")){
            check(grid==null&&proposal==null,"请先应用或取消预览");
            Settings p=read(),s=result.settings;
            check(images.getSelectedIndex()>=0&&available.get(images.getSelectedIndex())==source&&p.channel==s.channel&&
                p.width==s.width&&p.height==s.height&&p.gap==s.gap&&p.minimum==s.minimum&&p.polarity==s.polarity,"请恢复本图设置");
            check(work.getRoi()!=null||result.rows.size()<=1,"在工作副本框住要查漏的一排，含上下背景和全部泳道");
            Rectangle rect=work.getRoi()==null?new Rectangle(0,0,work.getWidth(),work.getHeight()):selection();
            int j=rows.getSelectedRow();
            if(j>=0&&result.rows.get(j).bands.stream().noneMatch(b->rect.contains(b.rect.getCenterX(),b.rect.getCenterY())))j=-1;
            WholeBlotGrid next=new WholeBlotGrid(result,rect,number(lanes),j);
            next.exclude(excluded.getText());grid=next;gridControls(true);
            work.getWindow().toFront();toFront();
        }else{
            check(grid!=null,"请先点整排查漏");
            if(op.equals("move"))grid.advance();
            else if(op.equals("priority"))grid.priorityNext();
            else if(op.equals("estimate")){
                WholeBlotQuant.Item m=grid.preview(selection());
                paintGrid();Overlay layer=work.getOverlay();
                for(Rectangle r:m.localStrips){
                    Roi bg=new Roi(r);bg.setStrokeColor(new Color(112,71,212));bg.setStrokeWidth(2);layer.add(bg);
                }
                work.setOverlay(layer);work.updateAndDraw();
                feedback.setText("第 "+(grid.index+1)+" 道试算 · 常规净积分 "+shorten(m.net)+" · 排内净积分 "+shorten(m.localNet)+" · 轮廓试算 "+shorten(m.profileNet)+"\n"
                   +m.notes()+" · 未提交，最终读数会随其他道的决定变化。");return;
            }
            else if(op.equals("accept")||op.equals("skip"))grid.decide(op.equals("accept")?selection():null);
            else if(op.equals("finish")){
                Row accepted=grid.reviewed();int j=grid.replace;
                if(!confirm((j<0?"新增一排":"替换整排 R"+(j+1)+"，包括该排原有手调框和手动背景")+"，保留 "+grid.kept()+" / "+grid.slots.length+" 道。"+(accepted.excluded.isEmpty()?"":"上样表排除 "+accepted.excluded+"。")+"所有行需重新勾选，可撤销。继续？"))return;
                saveUndo(result.snapshot());
                if(j<0){j=result.rows.size();result.rows.add(accepted);}else result.rows.set(j,accepted);
                for(Row r:result.rows)r.include=false;
                events.add("整排查漏 R"+(j+1)+" "+grid.area+" 泳道数 "+grid.slots.length);
                int k=0;
                for(WholeBlotGrid.Slot s:grid.slots)events.add("道 "+(++k)+" "+s.confidence()+" "+s.candidate+" 对比 "+s.snr+" 支持 "+s.spread+" "+s.status()+(s.chosen==null?"":" "+s.chosen));
                grid=null;gridControls(false);work.deleteRoi();render(j,0);return;
            }else throw new IllegalArgumentException("请先完成或退出查漏");
        }
        WholeBlotGrid.Slot s=grid.slots[grid.index];
        work.setRoi(new Roi(s.chosen==null?s.candidate:s.chosen));paintGrid();
    }
    private Rectangle selection(){
        check(work!=null&&work.getWindow()!=null,"请先显示工作图");
        Roi r=work.getRoi();check(r!=null&&r.getType()==Roi.RECTANGLE&&r.getState()==Roi.NORMAL,"请在整膜工作图上手绘一个矩形");
        result.validate(r.getBounds());return r.getBounds();
    }
    private Path choose(String text,String name,boolean save){
        JFileChooser box=new JFileChooser();box.setDialogTitle(text);
        if(name==null)box.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        else if(!name.isEmpty())box.setSelectedFile(new java.io.File(name));
        int status=save?box.showSaveDialog(this):box.showOpenDialog(this);
        return status==JFileChooser.APPROVE_OPTION?box.getSelectedFile().toPath():null;
    }
    private void export(){
        int count=(int)result.rows.stream().filter(r->r.include).count();
        check(count>0,"请在第一张表勾选要导出的行");
        Settings p=read(),s=result.settings;
        check(images.getSelectedIndex()>=0&&available.get(images.getSelectedIndex())==source&&p.channel==s.channel&&
            p.width==s.width&&p.height==s.height&&p.gap==s.gap&&p.minimum==s.minimum&&p.polarity==s.polarity,
            "所选原图或规则已改，请重新识别或恢复本图设置后导出");
        check(work==null||work.getRoi()==null,"请先应用或取消工作图上的手绘框");
        if(result.confirmDirection&&!confirm("方向判断存在分歧。已对照原始像素，确认按"+(result.dark?"暗带亮底":"亮带暗底")+"计算？\n如果方向不符，请取消并选择方向后重新识别。"))return;
        final ImagePlus displayed=work;
        final WholeBlot.Analysis frozen=result;
        lock(true);state.setText("正在核对泳道号、灰度与背景…");
        new SwingWorker<BlotAudit,Void>(){
            protected BlotAudit doInBackground(){
                if(displayed!=null&&displayed.getWindow()!=null)
                    check(PixelGuard.same(frozen.plane,displayed),"工作副本像素已更改。请关闭副本后点「显示工作图」恢复");
                check(source!=null&&source.getProcessor()!=null&&source.getZ()==z&&source.getT()==t&&
                    PixelGuard.same(frozen.plane,Engine.plane(source,frozen.settings.channel)),
                    "原图平面、通道或像素已改变。请恢复对应的 Z/T 帧或重新识别");
                return BlotAudit.inspect(frozen);
            }
            protected void done(){
                lock(false);if(!isDisplayable())return;
                state.setText("等待导出确认");
                try{saveChecked(get());}catch(Exception e){state.setText("导出核对未完成");fail(e);}
            }
        }.execute();
    }
    private int referenceChoice(String notice,BlotAudit report){
        String prompt=notice+report.summary()+"\n已核对原始像素、样本号和框位置，继续导出？";
        List<Integer> choices=BlotReference.choices(result);
        if(choices.isEmpty())return confirm(prompt)?0:-1;
        JComboBox<String> list=new JComboBox<>();
        list.addItem("只导出各排灰度，不计算内参比值");
        for(int i:choices){
            Row r=result.rows.get(i-1);
            list.addItem("R"+i+" 作内参 · Y="+r.gridArea.y+" · "+r.gridCount+" 道");
        }
        JLabel message=new JLabel("可选同膜内参。只按已核对的原泳道号配对。");
        Runnable update=()->{
            int k=list.getSelectedIndex();
            message.setText(k<1?"可选同膜内参。只按已核对的原泳道号配对。":
                new BlotReference(result,report,choices.get(k-1)).summary());
        };
        list.addActionListener(e->update.run());
        Object[] panel={prompt,list,message};
        if(JOptionPane.showConfirmDialog(this,panel,"像析 · 勾选行与内参",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return -1;
        int k=list.getSelectedIndex();if(k<=0)return 0;
        int row=choices.get(k-1);
        return confirm("请确认 R"+row+" 是内参，各排为同一原图、同一上样顺序，曝光在线性范围内。\n"+
            "目标排净积分除以内参排净积分。缺测、错位、非正或有带框质控提示时留空。\n继续导出比值核对表？")?row:-1;
    }
    private void saveChecked(BlotAudit report){
        int count=report.rows;
        int n=0;for(BlotLead hint:result.leads)if(hint.replace(result)!=-2)n++;
        String notice=(result.printed?BlotAnnotation.WARNING+"。\n":"")+(n>0?"仍有 "+n+" 处整膜弱峰线索可供核对，未自动补入。\n":"");
        final int reference=referenceChoice(notice,report);
        if(reference<0){state.setText("已取消导出，当前修改保留");return;}
        Path parent=choose("选择结果父目录",null,false);if(parent==null){state.setText("已取消导出");return;}
        check(work==null||work.getRoi()==null,"工作副本出现新标记。请核对后重试");
        if(result.confirmDirection)events.add("人工确认明暗方向 "+(result.dark?"暗带亮底":"亮带暗底"));
        events.add("确认导出 "+count+" 行");lock(true);state.setText("正在导出…");
        new SwingWorker<Path,Void>(){
            protected Path doInBackground()throws Exception{return WholeBlotStore.export(parent,result,sourceName,z,t,new ArrayList<>(events),reference);}
            protected void done(){
                lock(false);
                try{Path directory=get();state.setText("已导出 · "+directory.getFileName());feedback.setText(directory.toString());}
                catch(Exception ex){state.setText("导出未完成");fail(ex);}
            }
        }.execute();
    }
    void perform(String op){
        if(busy)return;
        try{
            if(grid!=null||op.equals("grid")||reviewButtons.contains(op)){reviewGrid(op);return;}
            if(op.equals("refresh")){refreshImages();return;}
            if(op.equals("run")){scan();return;}
            if(op.equals("save")){
                Path p=choose("另存规则，不保存本图坐标","wholeWB.properties",true);
                if(p!=null){WholeBlotStore.save(read(),p);feedback.setText("已保存规则 · "+p);}return;
            }
            if(op.equals("load")){
                Path p=choose("载入整膜规则","",false);
                if(p!=null){settings(WholeBlotStore.load(p));feedback.setText("规则已载入，请核对参数后点「识别整膜」");}return;
            }
            if(op.equals("auto")){width.setText("0");height.setText("0");feedback.setText("待重新识别 · 将逐行估计尺寸");return;}
            check(result!=null,"请先识别整膜");
            if(op.equals("restore")){
                settings(result.settings);
                if(available.contains(source))images.setSelectedIndex(available.indexOf(source));
                feedback.setText("已恢复本图扫描设置，保留手动修正");return;
            }
            if(op.equals("view")){display();return;}
            check(work==null||!work.changes&&work.getWidth()==result.plane.getWidth()&&work.getHeight()==result.plane.getHeight(),
                "工作图像素被修改，请关闭工作图再点「显示工作图」");
            if(op.equals("lead")){reviewLead();return;}
            if(op.equals("export")){check(proposal==null,"请先应用或取消个人建议");export();return;}
            int j=rows.getSelectedRow(),k=bands.getSelectedRow();
            if(op.equals("undo")){
                check(!history.isEmpty(),"没有可撤销的修改");result.rows.clear();result.rows.addAll(history.removeLast());
                events.add("撤销修改");if(work!=null)work.deleteRoi();render(j,k);return;
            }
            if(!op.equals("addRow"))check(j>=0,"请先选择一行");
            Row row=j>=0?result.rows.get(j):null;
            Band band=row!=null&&k>=0?row.bands.get(k):null;
            if(op.equals("cancel")){proposal=null;highlight();return;}
            if(op.equals("train")||op.equals("suggest")||op.equals("apply")){personal(op,j);return;}
            if(op.equals("slot")){proposal=null;highlight();reviewSlot(j);return;}
            if(op.equals("tail")){
                Settings p=WholeBlotTail.propose(result,j);
                width.setText(""+p.width);height.setText(""+p.height);gap.setText(""+p.gap);
                feedback.setText("仅建议用于单排、间距均匀的宽尾带。尚未应用。重新识别将对整图统一扩框和外移背景，替换手动调整。请检查邻带、背景碰撞和边界。");
                return;
            }
            if(op.equals("learn")){
                check(band!=null,"请先选择泳道");width.setText(""+band.rect.width);height.setText(""+band.rect.height);
                feedback.setText("已复制所选条带宽高。可保存规则，在其他原图重新识别位置。");return;
            }
            if(op.equals("pick")){
                check(band!=null&&work.getWindow()!=null,"请选择泳道并显示工作图");work.setRoi(new Roi(band.rect));
                work.getWindow().toFront();return;
            }
            List<Row> backup=result.snapshot();String detail="";
            if(op.equals("dropRow")||op.equals("drop")&&row.bands.size()==1){
                result.rows.remove(j);k=0;
            }else if(op.equals("replaceRow")||op.equals("addRow")){
                Rectangle rect=selection();Row replacement=result.manual(rect,number(lanes));
                if(op.equals("addRow")){j=result.rows.size();result.rows.add(replacement);}
                else result.rows.set(j,replacement);
                detail=" "+rect+" × "+replacement.bands.size();k=0;
            }else{
                check(band!=null||op.equals("add"),"请先选择泳道");
                if(op.equals("drop"))row.bands.remove(k);
                else if(op.equals("reset"))band.background=null;
                else{
                    Rectangle rect=selection();detail=" "+rect;
                    if(op.equals("bg"))band.background=rect;
                    else{
                        int physical=row.gridLaneOf(rect);
                        if(row.gridCount>0){
                            check(physical>0,"改框中心需在已复核范围内");
                            check(!row.excluded.get(physical),"此道已排除。如需更改，请修改上样表排除道并重新查漏");
                            if(op.equals("replace"))check(band.gridLane==physical,"改框跨道会改变样本编号，请删除原带后补入新道");
                            else check(row.bands.stream().noneMatch(b->b.gridLane==physical),"该道已有条带，请改框或重新查漏");
                        }
                        if(op.equals("replace")){detail=" "+band.rect+" → "+rect;row.bands.remove(k);}
                        Band added=op.equals("replace")?band.adjust(rect):new Band(rect,true);added.gridLane=physical;row.bands.add(added);row.sort();k=row.bands.indexOf(added);
                    }
                }
            }
            // Any edited box may change a neighbouring row's accepted background strips.
            for(Row r:result.rows)r.include=false;
            saveUndo(backup);
            events.add(buttons.get(op).getText()+" R"+(j+1)+" L"+(k+1)+detail+" · 各行待复核");
            if(work!=null)work.deleteRoi();render(j,k);
        }catch(Exception failure){fail(failure);}
    }
}
