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
    final JTextField excluded=new JTextField("",9),peakWidth=field("80");
    // Physical lane count is not the number of detected bands. Keep the
    // total for this image, and keep provisional exclusion edits on their row.
    private final JLabel laneOrigin=new JLabel("核对总道数");
    private final Map<Row,String> pendingExclusions=new WeakHashMap<>(),pendingCounts=new WeakHashMap<>();
    private String presetCount,typedCount,noRowExclusions="";
    private boolean filling;
    private Row selectedGroup(){
        int i=rows.getSelectedRow();
        return result==null||i<0||i>=result.rows.size()?null:result.rows.get(i);
    }
    private void noteCount(Row r,String kind){
        int n=r==null?0:r.bands.size();
        boolean mismatch=n>0&&!lanes.getText().trim().equals(""+n);
        laneOrigin.setText(kind+(r==null?"":" · 候选 "+n));
        laneOrigin.setForeground(mismatch?new Color(168,71,22):teal);
        laneOrigin.setToolTipText((mismatch?"总道数与候选带数不一致。":"")+"请按上样记录核对总道数，包含无带、Marker 和排除道。");
    }
    private void listenCounts(){
        javax.swing.event.DocumentListener follow=new javax.swing.event.DocumentListener(){
            private void changed(javax.swing.event.DocumentEvent event){
                if(sync||busy||filling||grid!=null||inputLanes!=null||result==null)return;
                Row r=selectedGroup();
                if(event.getDocument()==lanes.getDocument()){
                    if(r!=null&&r.gridCount>0)pendingCounts.put(r,lanes.getText());
                    else typedCount=lanes.getText();
                    noteCount(r,"手填");
                }else if(r==null)noRowExclusions=excluded.getText();
                else pendingExclusions.put(r,excluded.getText());
            }
            public void insertUpdate(javax.swing.event.DocumentEvent e){changed(e);}
            public void removeUpdate(javax.swing.event.DocumentEvent e){changed(e);}
            public void changedUpdate(javax.swing.event.DocumentEvent e){changed(e);}
        };
        lanes.getDocument().addDocumentListener(follow);excluded.getDocument().addDocumentListener(follow);
    }
    private void resetCountSource(){
        pendingCounts.clear();pendingExclusions.clear();typedCount=null;noRowExclusions="";
        presetCount=desk!=null&&desk.a!=null&&desk.a.wb()&&!desk.a.wbPlaceholder()&&desk.a.src==source&&
            desk.a.z==z&&desk.a.t==t&&desk.a.p.channel==result.settings.channel?Integer.toString(desk.a.p.lanes):null;
    }
    private void laneFields(Row r){
        boolean verified=r!=null&&r.gridCount>0;
        String typed=verified?pendingCounts.get(r):typedCount;
        String spec=r==null?noRowExclusions:pendingExclusions.getOrDefault(r,r.excluded.toString().replaceAll("[{} ]",""));
        String number=typed!=null?typed:verified?""+r.gridCount:presetCount!=null?presetCount:r!=null?""+r.bands.size():"";
        lanes.setText(number);excluded.setText(spec);
        noteCount(r,typed!=null?"手填":verified?"上样表":presetCount!=null?"主预览":r!=null?"待核":"填总数");
    }
    final DefaultTableModel groups=new DefaultTableModel(new String[]{"导出","行","Y 起点","候选带","提示"},0){
        public Class<?> getColumnClass(int c){return c==0?Boolean.class:String.class;}
        public boolean isCellEditable(int row,int col){return col==0&&!busy&&WholeBlotPanel.this.grid==null;}
    };
    final DefaultTableModel values=new DefaultTableModel(new String[]{"泳道","均值","背景","原始积分","净积分","逐列净积分","排内净积分","轮廓试算","质控"},0){
        public boolean isCellEditable(int r,int c){return false;}
    };
    final JTable rows=new JTable(groups),bands=new JTable(values){
        @Override public String getToolTipText(java.awt.event.MouseEvent e){
            int j=rowAtPoint(e.getPoint()),k=columnAtPoint(e.getPoint());
            if(j>=0&&k>=0)return getColumnName(k)+"  "+getValueAt(j,k);
            return super.getToolTipText(e);
        }
    };
    final JCheckBox reserve=new JCheckBox("显示备查行");
    final JLabel state=new JLabel("选择 Fiji 中已打开的原图");
    final JTextArea feedback=new JTextArea(3,30);
    JPanel singleBox;
    final JPanel body=new JPanel();
    final Map<Component,Boolean> beforeReview=new LinkedHashMap<>();
    BlotLaneReview progress;
    PeakDialog peakReview;
    JPanel laneControls,reviewActions;
    final BlotPixels pixels=new BlotPixels();
    final BlotWindowView spotView=new BlotWindowView();
    final JCheckBox plot=new JCheckBox("像素对照");
    final JLabel pixelText=new JLabel("点选泳道查看信号极值");
    private final BitSet atLimit=new BitSet();
    private WholeBlotQuant.Item inspected;
    private void inspectPixels(WholeBlotQuant.Item m,boolean sample){
        inspected=m;
        pixelText.setText((sample?"试算 · ":"")+BlotPixels.summary(m,result==null?8:result.plane.getBitDepth(),result!=null&&result.dark));
        pixelText.setToolTipText(pixelText.getText());
        pixelText.setForeground(m!=null&&(m.clipped>0||m.marked+m.backgroundMarked>0)?new Color(174,52,28):teal);
        if(plot.isSelected())pixels.present(result,m);else pixels.clear();
    }
    private void nextLimit(int current){
        check(work!=null&&work.getWindow()!=null,"请先显示工作图");
        check(work.getRoi()==null&&proposal==null,"先取框或清除手绘和个人预览");
        check(result.plane.getBitDepth()!=32,"浮点图没有固定位深上限，请检查采集参数");
        int k=atLimit.nextSetBit(current+1);if(k<0)k=atLimit.nextSetBit(0);
        if(k<0){feedback.setText("本排未见信号方向的位深极值。仍需自行确认曝光和线性范围。");return;}
        bands.setRowSelectionInterval(k,k);bands.scrollRectToVisible(bands.getCellRect(k,0,true));
        if(!plot.isSelected())plot.doClick(0);
        if(k==current)highlight();
        pixels.scrollRectToVisible(new Rectangle(0,0,1,pixels.getPreferredSize().height));
    }
    final Map<String,JButton> buttons=new LinkedHashMap<>();
    final Deque<List<Row>> history=new ArrayDeque<>();
    final List<String> events=new ArrayList<>();
    WholeBlot.Analysis result;
    BlotShift shiftReport;
    ImagePlus work,source;
    String sourceName;
    int z,t;
    boolean busy,sync;
    final Color teal=Blue.ACCENT;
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
        Band b=result.rows.get(proposal.row).bands.get(lane);
        if(!proposal.boxes.containsKey(b))return "此道没有青框，可点「下个青框」。";
        WholeBlotQuant.Item after=proposal.trial(result,lane,true);
        WholeBlotQuant.Item all=proposal.trial(result,lane);
        String num=b.gridLane>0?"道 "+b.gridLane:"L"+(lane+1);
        return num+" · 原净积分 "+values.getValueAt(lane,4)+" → 仅此道 "+shorten(after.net)+
            (Double.compare(after.net,all.net)!=0?" · 整排应用后 "+shorten(all.net):"")+" · "+after.notes();
    }
    private int gapRow=-1,gapAt=0;
    final JLabel structure=new JLabel("黄色框提示潜在空位 · 不参加定量");
    private String scanExperiment="",observed="";
    private final javax.swing.Timer previewWatch=new javax.swing.Timer(180,e->checkTrial());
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
            filling=true;
            try{lanes.setText(String.valueOf(lead.count));excluded.setText("");noteCount(selectedGroup(),"线索");}
            finally{filling=false;}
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
    private int nextProposal(int from){
        if(proposal==null||proposal.boxes.isEmpty())return -1;
        List<Band> bands=result.rows.get(proposal.row).bands;
        for(int step=1;step<=bands.size();step++){
            int n=(Math.max(-1,from)+step)%bands.size();
            if(proposal.boxes.containsKey(bands.get(n)))return n;
        }
        return -1;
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
            check(c.changed>0,"请先改画或逐道采纳、保留青框建议。整排应用不参与学习。已跳过 "+c.skipped+" 个无原框、重叠、未改或偏移过大的框，重复 "+c.repeat+" 个");
            if(!confirm("实验「"+name+"」· "+kind+"\n学习本排 "+c.changed+" 个决定（"+c.detail()+"），跳过 "+c.skipped+" 个，重复 "+c.repeat+" 个。\n仅学习位置和尺寸的修正，可在个人模型库回退。保存？"))return;
            check(name.equals(library.name()),"实验已切换，取消本次学习");
            library.save(kind,previous,model.save(),"本排 "+c.detail()+"，累计 "+model.refs.size());
            events.add("个人带框学习 "+name+" "+kind+" R"+(row+1)+" "+c.changed);
            proposal=null;highlight();
            feedback.setText("已学习 "+c.changed+" 个带框 · "+name+" · "+kind+" · 库中共 "+model.refs.size()+" 个。换同条件图，选中相应行并点「预览个人框」。");
            return;
        }
        check(head!=null,"当前实验还没有 "+kind+"，请先学习同通道、位深和明暗方向的改框");
        if(op.equals("suggest")){
            proposal=model.preview(result,row);experiment=name;version=head.version;
            int current=bands.getSelectedRow();
            if(!proposal.boxes.isEmpty()&&(current<0||!proposal.boxes.containsKey(result.rows.get(row).bands.get(current)))){
                int first=nextProposal(-1);bands.setRowSelectionInterval(first,first);
            }
            highlight();
            feedback.setText(name+" · R"+(row+1)+" · "+model.refs.size()+" 个示例。青框 "+proposal.boxes.size()+" 个，未改 "+proposal.unchanged+" 个，跳过 "+proposal.blocked+" 个已复核、不相似或有冲突的框。尚未改动测量。"+trial(bands.getSelectedRow()));
            if(proposal.boxes.isEmpty())proposal=null;
            return;
        }
        check(proposal!=null&&proposal.row==row&&name.equals(experiment)&&head.version.equals(version),"模型、实验或选中行已改变，请重新预览");
        check(!proposal.boxes.isEmpty(),"本排没有可应用的建议");
        if(!op.equals("apply")){
            int k=bands.getSelectedRow();Row group=result.rows.get(row);
            if(op.equals("nextBox")){
                int next=nextProposal(k);check(next>=0,"没有其他青框");
                bands.setRowSelectionInterval(next,next);bands.scrollRectToVisible(bands.getCellRect(next,0,true));return;
            }
            check(k>=0&&k<group.bands.size(),"先点选一条有青框的泳道");
            Band selected=group.bands.get(k);
            Rectangle candidate=proposal.boxes.get(selected);
            check(candidate!=null,"此道无青框，请点「下个青框」");
            if(op.equals("tuneBox")){
                work.setRoi(new Roi(candidate));work.getWindow().toFront();
                feedback.setText("拖动青框副本或重画，点「取手绘带框」。未采纳的建议不会参与学习。");return;
            }
            boolean accept=op.equals("useBox");
            check(accept||op.equals("keepBox"),"未知的带框操作");
            List<Row> backup=result.snapshot();Rectangle original=new Rectangle(selected.rect);
            double before=WholeBlotQuant.measure(result,row,k).net;
            proposal.decide(result,selected,accept);saveUndo(backup);
            int pos=group.bands.indexOf(selected);
            double after=WholeBlotQuant.measure(result,row,pos).net;
            String label=accept?"采纳此框":"保留原框";
            String decision=label+" R"+(row+1)+" L"+(k+1)+" · 净积分 "+shorten(before)+" → "+shorten(after);
            events.add(decision+" · "+original+" · 建议 "+candidate+" · "+kind+" "+version+" · 尚未学习");
            render(row,pos);
            proposal=model.preview(result,row);
            int next=nextProposal(pos);
            if(next>=0){bands.setRowSelectionInterval(next,next);bands.scrollRectToVisible(bands.getCellRect(next,0,true));}
            else proposal=null;
            highlight();
            feedback.setText(decision+(accept?"，请重新核对背景并勾选。":"，测量未变。")+
                "点「学习本排」后才写入个人库。"+(next>=0?"下个青框 · "+trial(next):"本排青框已处理。"));
            return;
        }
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
        addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){watch.stop();previewWatch.stop();closeWork();}});
        body.setBorder(BorderFactory.createEmptyBorder(8,10,8,10));
        body.setLayout(new BoxLayout(body,BoxLayout.Y_AXIS));
        images.setPreferredSize(new Dimension(270,27));
        body.add(strip("原图",images,button("refresh","刷新"),"C",channel,button("run","识别整膜")));
        body.add(strip(direction,"最低行强度 %",minimum,"背景间距 px",gap,button("load","载入规则"),button("save","保存规则")));
        body.add(strip("框宽",width,"高",height,"px · 0 表示自动",button("learn","沿用所选框尺寸"),button("auto","恢复自动宽高"),button("tail","长尾建议"),button("restore","恢复本图设置")));
        state.setForeground(teal);reserve.setToolTipText("备查行保留在表中。点选或勾选时显示，仍用于检查背景冲突。");
        reserve.addActionListener(e->highlight());
        body.add(strip(state,reserve,button("spot","单带复查")));
        buttons.get("spot").setToolTipText("根据局部对比检查漏带、宽框与双峰。不会自动加入结果。");
        spotTools.setVisible(false);spotActions.setVisible(false);
        buttons.get("spotApply").setForeground(Color.WHITE);buttons.get("spotApply").setBackground(teal);
        spotTools.setMaximumSize(new Dimension(5000,48));spotActions.setMaximumSize(new Dimension(5000,48));
        body.add(spotTools);body.add(spotActions);body.add(spotView);spotView.setVisible(false);
        body.add(strip("01   选择候选行，逐行勾选需要导出的结果。核对空道、混样及 Marker。"));
        body.add(table(rows,103,48,35,62,70,434));
        listenCounts();lanes.setToolTipText("上样总道数，含空道和 Marker。手填总数可用于本图其他未核定排，排除道按排保留。");
        body.add(strip("上样总道数",lanes,laneOrigin,button("addRow","新增等距行"),button("replaceRow","重排所选行"),button("dropRow","删除行")));
        structure.setForeground(teal);
        body.add(strip(button("slot","下个空位"),button("lead","弱峰线索"),structure));
        buttons.get("lead").setToolTipText("按已有泳道间距查找排外弱峰和可能漏掉的整排。仅预填查漏选区，不修改结果。");
        body.add(strip("排除道",excluded,button("map","上样与目标"),button("grid","整排查漏"),"取宽 %",peakWidth,button("peaks","泳道曲线")));
        peakWidth.setToolTipText("仅用于泳道曲线。相对于道间距的百分比，40–100%。每道同宽，取整后按原像素计算。");
        buttons.get("peaks").setToolTipText("在工作副本框住全部泳道，填总道数与排除道。逐道选峰并单独导出，不修改常规框。");
        laneControls=strip(button("priority","下一疑点"),button("move","下一道"),button("estimate","试算当前框"),button("accept","确认或取框"),button("skip","忽略此道"));
        buttons.get("accept").setForeground(Color.WHITE);buttons.get("accept").setBackground(teal);
        laneControls.setVisible(false);body.add(laneControls);
        buttons.get("map").setToolTipText("先选目标行，框一排并填总道数。逐道设置用途，跟随所选行或手动选择双带同框。");
        excluded.setToolTipText("选填，如 1,7 。排除道不参与复核、学习和测量。可在上样与目标中逐道指定用途。");
        buttons.get("estimate").setToolTipText("可先在工作副本改框，试算不改变本次选择。靛色为排内背景。");
        reviewActions=strip(button("near","近峰试框"),button("finish","应用复核"),button("stop","退出查漏"),"应用后请回整膜表勾选。");
        buttons.get("near").setToolTipText("显示局部峰框与两侧橙色背景。再点可返回，点确认才暂存。手动移动后改用常规背景。");
        reviewActions.setVisible(false);body.add(reviewActions);
        buttons.get("grid").setToolTipText("框住含上下背景的一排，填实际泳道数。仅有单排时可先对整幅裁剪图操作。");
        body.add(strip("02   点选泳道，在工作副本拖动或重画矩形，再取框。橙色为实际背景。"));
        bands.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        body.add(table(bands,133,70,100,100,120,120,120,120,120,275));
        for(int c=1;c<=7;c++)bands.getColumnModel().getColumn(c).setMinWidth(92);
        bands.setToolTipText("轮廓试算取本列在完整排框高度内的灰度分布，可能包含其他峰。仅供核对，不替代框内净积分。");
        bands.getTableHeader().setToolTipText(bands.getToolTipText());
        plot.setToolTipText("查看实际带框与逐行均值。局部拉伸仅用于显示，极值并不等于相机饱和。");
        plot.addActionListener(e->{
            pixels.setVisible(plot.isSelected());
            if(plot.isSelected())pixels.present(result,inspected);else pixels.clear();
            body.revalidate();body.repaint();
        });
        pixelText.setPreferredSize(new Dimension(Math.max(396,pixelText.getFontMetrics(pixelText.getFont()).stringWidth(
            "试算 · 灰度 65535 · 12435 / 9123456 px (95.12%) · 请检查曝光")+12),pixelText.getPreferredSize().height+2));
        JPanel profileBar=strip(plot,button("limit","下个极值"),pixelText);
        profileBar.setMaximumSize(new Dimension(5000,Math.max(48,profileBar.getPreferredSize().height+4)));
        body.add(profileBar);
        pixels.setVisible(false);body.add(pixels);
        buttons.get("limit").setToolTipText("在本排循环定位含信号极值的框。不改变带框或导出勾选。");
        body.add(strip(button("pick","编辑带框"),button("replace","取手绘带框"),button("add","补入条带"),button("drop","删除条带"),button("balance","背景对照"),button("bg","取手绘背景"),button("reset","自动背景")));
        buttons.get("balance").setToolTipText("比较当前背景、原自动背景、排内上下对称背景和工作副本手绘背景。选择后须另行确认才写入。");
        body.add(strip("本排",button("train","学习本排"),button("suggest","预览个人框"),button("apply","应用整排青框"),button("cancel","取消预览"),"青框为建议 · 黄框为空位"));
        buttons.get("apply").setToolTipText("仅应用本排剩余建议，不用于学习。若想记录决定，请逐道处理。");
        buttons.get("train").setToolTipText("明确确认后，保存本排逐道采纳、保留原框和手动改画的示例。");
        singleBox=strip(button("nextBox","下个青框"),button("useBox","采纳此框"),button("keepBox","保留原框"),button("tuneBox","微调青框"),"仅本图 · 可撤销");
        body.add(singleBox);singleBox.setVisible(false);
        feedback.setLineWrap(true);feedback.setWrapStyleWord(true);feedback.setEditable(false);
        feedback.setBackground(Blue.CLOUD);feedback.setMargin(new Insets(5,7,5,7));
        feedback.setText("候选不自动配对或计算蛋白比值。修改会影响相邻条带背景，需重新勾选各行。");
        body.add(new JScrollPane(feedback));
        body.add(strip(button("undo","撤销修改"),button("view","显示工作图"),button("shift","框位检查"),button("export","导出勾选行"),"CSV · ROI · 图 · 日志"));
        buttons.get("shift").setToolTipText("试移本排上下左右各 2 px，对比常规净积分。不改实际带框。再点定位变化超过 15% 或缺少比较的框。");
        setContentPane(new JScrollPane(body));Blue.tint(getContentPane());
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
        for(Component c:new Component[]{images,channel,direction,minimum,gap,width,height,rows,bands,lanes,excluded,peakWidth})c.setEnabled(!enabled);
    }
    private boolean confirm(String message){
        return JOptionPane.showConfirmDialog(this,message,"像析",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;
    }
    private void closeWork(){
        atLimit.clear();inspectPixels(null,false);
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
                return BlotWatch.prepare(WholeBlot.find(plane,rule));
            }
            protected void done(){
                lock(false);if(!isDisplayable())return;
                try{
                    WholeBlot.Analysis next=get();
                    scanExperiment=started.isEmpty()?active():started;
                    closeWork();result=next;source=im;sourceName=im.getTitle();z=slice;t=frame;
                    resetCountSource();leadIndex=0;leadBox=null;declinedSpots.clear();history.clear();events.clear();events.add("整膜识别 "+result.rows.size()+" 行，所有行待复核");
                    if(!result.spots.isEmpty())events.add("单带提示 "+result.spots.size()+" 处，仅供复核");
                    if(result.panel!=null)events.add(BlotCaption.WARNING+" · "+result.panel);
                    reserve.setSelected(false);
                    display();render(next.initialRow(),0);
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
            if(index>0&&selected>=0)rows.setRowSelectionInterval(Math.min(index-1,selected),Math.min(index-1,selected));
            else rows.clearSelection();
            int count=0;for(BlotLead hint:result.leads)if(hint.replace(result)!=-2)count++;
            buttons.get("lead").setText("弱峰线索 "+count);spotCount();
            int secondary=(int)result.rows.stream().filter(row->row.reserve).count();
            reserve.setText("显示备查行 ("+secondary+")");
            reserve.setEnabled(secondary>0&&!busy&&grid==null);
            state.setText((result.dark?"暗带":"亮带")+(result.confirmDirection?"（待确认）":"")+" · "+result.rows.size()+" 行 · C"+result.settings.channel+" Z"+z+" T"+t+" · "+result.plane.getBitDepth()+" bit");
        }finally{sync=false;}
        renderBands(lane);
    }
    void renderBands(int lane){
        shiftReport=null;buttons.get("shift").setText("框位检查");
        proposal=null;gapRow=-1;gapAt=0;
        int j=rows.getSelectedRow();sync=true;
        try{
            values.setRowCount(0);laneFields(selectedGroup());
            if(j>=0&&j<result.rows.size()){
                Row r=result.rows.get(j);
                for(int i=0;i<r.bands.size();i++){
                    WholeBlotQuant.Item m=WholeBlotQuant.measure(result,j,i);
                    values.addRow(new Object[]{(m.band.gridLane>0?"道"+m.band.gridLane:""+(i+1))+(m.band.choice==Band.Choice.ACCEPT?" ✓":m.band.choice==Band.Choice.KEEP?" 原":m.band.edited?" *":m.band.personal?" P":""),shorten(m.mean),shorten(m.bg),shorten(m.raw),shorten(m.net),shorten(m.columnNet),shorten(m.localNet),shorten(m.profileNet),m.notes()});
                }
                int index=Math.min(r.bands.size()-1,Math.max(0,lane));
                bands.setRowSelectionInterval(index,index);
            }
        }finally{sync=false;}
        highlight();
    }
    static String shorten(double x){return Double.isFinite(x)?String.format(Locale.ROOT,"%.6g",x):"—";}
    void highlight(){
        atLimit.clear();inspectPixels(null,false);
        if(singleBox!=null)singleBox.setVisible(proposal!=null&&!proposal.boxes.isEmpty()&&grid==null&&proposal.row==rows.getSelectedRow());
        if(result==null||work==null||work.getWindow()==null)return;
        if(spot>=0)return;
        if(grid!=null){paintGrid();return;}
        int j=rows.getSelectedRow(),k=bands.getSelectedRow();
        Overlay overlay=new Overlay();overlay.selectable(false);overlay.setDraggable(false);
        if(result.panel!=null){
            Roi frame=new Roi(result.panel);frame.setStrokeColor(Color.BLUE);frame.setStrokeWidth(1.8);overlay.add(frame);
        }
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
                    if(m.clipped>0)atLimit.set(l);
                    if(l==k)inspectPixels(m,false);
                    for(Rectangle r:m.strips){Roi bg=new Roi(r);bg.setStrokeColor(Color.ORANGE);overlay.add(bg);}
                    if(l==k&&!m.localStrips.isEmpty()){
                        for(Rectangle r:m.localStrips){Roi bg=new Roi(r);bg.setStrokeColor(new Color(112,71,212));overlay.add(bg);}
                        messages.add("靛色为当前框排内背景");
                    }
                    if(shiftReport!=null&&shiftReport.lanes.length==row.bands.size()){
                        BlotShift.Trial trial=shiftReport.lanes[l];
                        if(l!=k&&(trial.sensitive()||trial.valid<4)){
                            roi.setStrokeColor(trial.sensitive()?new Color(211,67,35):new Color(85,98,178));roi.setStrokeWidth(2.5);
                        }
                        if(l==k)messages.add(0,trial.label());
                    }
                    if(l==k)messages.add((shiftReport==null||messages.isEmpty()?0:1),"R"+(i+1)+" / 泳道 "+(b.gridLane>0?b.gridLane:l+1)+" · "+b.rect.width+"×"+b.rect.height+
                        " px · 原始积分 "+shorten(m.raw)+" · 背景 "+shorten(m.bg)+" · 净积分 "+shorten(m.net)+" · "+m.notes());
                }
            }
            if(i==j)messages.addAll(row.alerts);
        }
        if(!reserve.isSelected()&&result.rows.stream().anyMatch(r->r.reserve))
            messages.add("未选备查行仍在表中，仍检查背景冲突");
        if(j>=0&&j<result.rows.size()){
            WholeBlotLayout layout=new WholeBlotLayout(result,j);
            Row active=result.rows.get(j);
            structure.setText(active.gridCount>0?(active.doublet()?"双带同框 · ":"")+"保留 "+active.bands.size()+" / "+active.gridCount+" 道 · 按原泳道编号":layout.summary());
            for(WholeBlotLayout.Gap possible:layout.gaps){
                Roi gap=new Roi(possible.rect);gap.setStrokeColor(Color.YELLOW);gap.setStrokeWidth(2);overlay.add(gap);
            }
            if(proposal!=null&&proposal.row==j){
                for(Rectangle box:proposal.boxes.values()){
                    Roi hint=new Roi(box);hint.setStrokeColor(Color.CYAN);hint.setStrokeWidth(2.5);overlay.add(hint);
                }
                messages.add(0,"青色个人建议尚未应用 · "+experiment+" · "+trial(k));
            }
        }else if(!result.rows.isEmpty()&&result.initialRow()<0){
            structure.setText("仅有备查行 · 请点表格查看或手动框排");
            messages.add(0,"未找到首选排。请点行号查看备查框，也可在工作副本手动框排。");
        }else structure.setText("先选择候选行");
        if(result.marks!=null)result.marks.overlay(overlay);
        if(messages.isEmpty())messages.add("先选定候选行。洋红框为选定条带，橙色框为用于扣除的背景。");
        feedback.setText(String.join("  ",messages));feedback.setCaretPosition(0);work.setOverlay(overlay);work.updateAndDraw();
    }
    WholeBlotGrid grid;
    private String inputLanes,inputExclusions;
    // Preview state is deliberately separate from the confirmed slot ledger.
    private WholeBlotGrid.Slot closeTrial;
    private Rectangle beforeClose;
    private void clearClose(){
        closeTrial=null;beforeClose=null;
        buttons.get("near").setText("近峰试框");
    }
    private boolean closeMatches(Rectangle bounds){
        return closeTrial!=null&&grid!=null&&grid.slots[grid.index]==closeTrial&&closeTrial.nearby!=null
            &&closeTrial.nearby.box.equals(bounds);
    }
    // Hints have their own state. An untouched or skipped hint is never a
    // negative label, and a protected lane cannot be reused for a quick fix.
    final BitSet declinedSpots=new BitSet();
    final JLabel spotPosition=new JLabel(),spotAction=new JLabel();
    final JPanel spotTools=strip(spotPosition,button("spotBack","上一处"),button("spotNext","下一处"),
        button("spotReset","还原提示框"),button("spotExit","回整膜表"));
    final JPanel spotActions=strip(button("spotTrial","试算当前框"),button("spotApply","确认当前框"),
        button("spotIgnore","忽略本处"),spotAction);
    private static final Set<String> spotKeys=new HashSet<>(Arrays.asList("spotBack","spotNext","spotReset","spotExit","spotTrial","spotApply","spotIgnore"));
    int spot=-1;
    private int previousRow,previousBand;
    private boolean plotBeforeSpot;
    private BlotFix trialSpot;
    private void spotCount(){
        int n=BlotFix.open(result,declinedSpots).cardinality();
        JButton start=buttons.get("spot");
        start.setText(n>0?"单带复查 "+n:declinedSpots.isEmpty()?"单带复查 0":"重看已忽略");
        start.setEnabled(!busy&&grid==null&&spot<0&&(n>0||!declinedSpots.isEmpty()));
    }
    private void spotScreen(boolean on){
        if(on){
            previousRow=rows.getSelectedRow();previousBand=bands.getSelectedRow();
            for(Component c:body.getComponents()){
                if(c==pixels||c==plot.getParent()||c==feedback.getParent().getParent())continue;
                beforeReview.put(c,c.isVisible());c.setVisible(c==spotTools||c==spotActions||c==spotView);
            }
            buttons.get("limit").setVisible(false);
            plotBeforeSpot=plot.isSelected();plot.setSelected(true);pixels.setVisible(true);
            previewWatch.start();
            setTitle("像析  /  WB 单带复查 · "+sourceName);
            for(Map.Entry<String,JButton> b:buttons.entrySet())b.getValue().setEnabled(spotKeys.contains(b.getKey()));
        }else{
            for(Map.Entry<Component,Boolean> e:beforeReview.entrySet())e.getKey().setVisible(e.getValue());
            beforeReview.clear();buttons.get("limit").setVisible(true);
            setTitle("像析  /  WB 整膜复核");
            spot=-1;trialSpot=null;previewWatch.stop();spotView.clear();
            plot.setSelected(plotBeforeSpot);pixels.setVisible(plotBeforeSpot);
            if(!plotBeforeSpot)pixels.clear();
            gridControls(false);render(previousRow,previousBand);
        }
        body.revalidate();body.repaint();
        ((JScrollPane)getContentPane()).getViewport().setViewPosition(new Point(0,0));
    }
    private boolean unchangedSpot(){
        if(work==null||work.getWindow()==null||work.getRoi()==null)return true;
        Roi q=work.getRoi();
        return q.getType()==Roi.RECTANGLE&&q.getState()==Roi.NORMAL&&
            q.getBounds().equals(result.spots.get(spot).rect);
    }
    private void spotReady(){
        Settings p=read(),s=result.settings;
        check(images.getSelectedIndex()>=0&&available.get(images.getSelectedIndex())==source&&p.channel==s.channel&&
            p.width==s.width&&p.height==s.height&&p.gap==s.gap&&p.minimum==s.minimum&&p.polarity==s.polarity,
            "原图或规则已切换，请先恢复本图设置");
        check(work!=null&&work.getWindow()!=null&&!work.changes&&PixelGuard.same(result.plane,work),
            "工作图已改变或关闭，请回整膜表，关闭副本后重新显示");
    }
    private void showSpot(int index){
        spot=index;trialSpot=null;
        BlotWatch.Spot p=result.spots.get(spot);
        int n=BlotFix.open(result,declinedSpots).cardinality();
        spotPosition.setText("线索 "+(spot+1)+" / "+result.spots.size()+" · 剩 "+n+" 处");
        buttons.get("spotNext").setEnabled(n>1);buttons.get("spotBack").setEnabled(n>1);
        Roi rect=new Roi(p.rect);
        work.setRoi(rect);ReviewUI.reveal(work,rect);
        events.add("单带线索 "+(spot+1)+" · 预览 "+p.rect+" · 同排支持 "+p.peers+" · 未修改结果");
        previewSpot(p.rect);
    }
    static String spotChange(double old,double trial){
        if(!Double.isFinite(old)||!Double.isFinite(trial)||old<=0)return "";
        if(trial<=0)return "（试算非正，核对背景）";
        double p=(trial-old)/old*100;
        if(!Double.isFinite(p)||p>9999)return "（变化很大，请核对原框和背景）";
        return String.format(Locale.ROOT,"（%+.1f%%%s）",p,Math.abs(p)>15?"，核对峰和背景":"");
    }
    private void previewSpot(Rectangle area){
        trialSpot=null;spotView.clear();inspectPixels(null,true);
        BlotWatch.Spot hint=result.spots.get(spot);
        Overlay overlay=new Overlay();overlay.selectable(false);overlay.setDraggable(false);
        if(result.panel!=null){Roi frame=new Roi(result.panel);frame.setStrokeColor(Color.BLUE);overlay.add(frame);}
        for(Row l:result.rows)for(Band b:l.bands){
            Roi old=new Roi(b.rect);
            boolean near=b.rect.intersects(hint.rect)||b.rect.intersects(area);
            old.setStrokeColor(near?Color.MAGENTA:Color.GRAY);old.setStrokeWidth(near?2.5:1.);
            overlay.add(old);
        }
        if(result.marks!=null)result.marks.overlay(overlay);
        String note="局部明暗峰 · 附近 "+hint.peers+" 处同排线索，可能是 Marker、背景或双带。洋红为相交原框。\n";
        JButton accept=buttons.get("spotApply");
        try{
            BlotFix next=new BlotFix(result,spot,area);
            WholeBlotQuant.Item m=next.sample;
            for(Rectangle r:m.strips){Roi bg=new Roi(r);bg.setStrokeColor(Color.ORANGE);overlay.add(bg);}
            double old=next.priorNet();
            spotView.present(next,old);
            String prior=next.replaces?shorten(old)+" → ":"";
            String change=spotChange(old,m.net);
            note+=next.label()+" · 净积分试算 "+prior+shorten(m.net)+change+" · "+m.notes()+
                "。\n"+(next.replaces?"改窄只保留所框峰，双带请分别核对。":"不自动匹配样本。")+
                "可拖动或重画矩形后试算。确认才生效，各行需重新勾选。";
            if(Double.isFinite(m.upperNet)&&Double.isFinite(m.lowerNet))
                note+="\n分别只扣上、下背景的净积分 "+shorten(m.upperNet)+" / "+shorten(m.lowerNet)+"。请核对背景有无相邻峰。";
            inspectPixels(m,true);trialSpot=next;
            spotAction.setText(next.replaces?"核对同道或双带":"独立新行 · 未配对");
            accept.setText(next.replaces?"确认替换原框":"确认补入单带");accept.setEnabled(true);
        }catch(IllegalArgumentException ex){
            spotAction.setText("仅定位 · 原结果保留");
            accept.setText("确认当前框");accept.setEnabled(false);
            note+=ex.getMessage()+"。可调整后点试算，或回整膜表手动处理。";
        }
        feedback.setText(note);feedback.setCaretPosition(0);work.setOverlay(overlay);work.updateAndDraw();
    }
    private void reviewSpot(String op){
        check(result!=null&&grid==null&&proposal==null,"请先识别整膜并结束其他复核或个人预览");
        if(op.equals("spot")&&spot<0){
            check(peakReview==null||!peakReview.isDisplayable(),"请先关闭泳道曲线");
            spotReady();check(work.getRoi()==null,"工作图已有选区，请先取框或清除");
            BitSet free=BlotFix.open(result,declinedSpots);
            if(free.isEmpty()&&!declinedSpots.isEmpty()){
                declinedSpots.clear();free=BlotFix.open(result,declinedSpots);events.add("单带复查 · 重看忽略项");
            }
            check(!free.isEmpty(),"暂无单带提示，仍需核对原图和备查行");
            spotScreen(true);showSpot(free.nextSetBit(0));return;
        }
        check(spot>=0&&spotKeys.contains(op),"请先回整膜表");
        if(op.equals("spotExit")){
            boolean drawn=!unchangedSpot();
            if(!drawn&&work!=null&&work.getWindow()!=null)work.deleteRoi();
            spotScreen(false);
            if(drawn)feedback.setText("未改动表格，调整过的选区留在副本上，可继续手动取框或清除。");
            return;
        }
        spotReady();
        if(op.equals("spotTrial")){previewSpot(selection());return;}
        if(op.equals("spotApply")){
            Rectangle area=selection();
            if(trialSpot==null||!trialSpot.area.equals(area)){
                previewSpot(area);
                if(trialSpot!=null)feedback.setText("已按调整框试算，请再点确认。\n"+feedback.getText());
                return;
            }
            List<Row> original=result.snapshot();
            BlotFix fix=trialSpot;
            fix.commit();saveUndo(original);
            previousRow=fix.row;previousBand=fix.lane;
            events.add("单带 "+(spot+1)+(area.equals(result.spots.get(spot).rect)?" 采纳":" 手动调整")+
                " · "+fix.label()+" · 原框 "+fix.previous+" · 提示 "+result.spots.get(spot).rect+" · 采用 "+area+" · 各行待复核");
            work.deleteRoi();spotScreen(false);
            feedback.setText(fix.label()+" · 已按原图复算，尚未导出，可撤销。请复核相邻背景和样本号，重新勾选。\n"+feedback.getText());
            return;
        }
        if(!unchangedSpot()&&!confirm("当前框已调整，尚未采纳。放弃本次调整？"))return;
        if(op.equals("spotReset")){showSpot(spot);return;}
        if(op.equals("spotIgnore")){
            declinedSpots.set(spot);events.add("忽略单带 "+(spot+1)+" · 不更改表格，不参与学习");
        }
        BitSet free=BlotFix.open(result,declinedSpots);
        if(free.isEmpty()){work.deleteRoi();spotScreen(false);return;}
        int k;
        if(op.equals("spotBack")){k=free.previousSetBit(spot-1);if(k<0)k=free.length()-1;}
        else{k=free.nextSetBit(spot+1);if(k<0)k=free.nextSetBit(0);}
        showSpot(k);
    }
    private static final List<String> reviewButtons=Arrays.asList("move","accept","skip","finish","stop","priority","estimate","near");
    private void reviewScreen(boolean on){
        if(on&&progress==null){
            progress=new BlotLaneReview(grid,sourceName,this::jump);
            for(Component c:body.getComponents()){
                if(c==pixels||c==plot.getParent()||c==feedback.getParent().getParent())continue;
                beforeReview.put(c,c.isVisible());
                c.setVisible(c==laneControls||c==reviewActions);
            }
            buttons.get("limit").setVisible(false);
            body.add(progress,0);previewWatch.start();
            setTitle("像析  /  WB 逐道复核 · "+sourceName);
        }else if(!on&&progress!=null){
            clearClose();previewWatch.stop();setTitle("像析  /  WB 整膜复核");
            body.remove(progress);progress=null;
            for(Map.Entry<Component,Boolean> e:beforeReview.entrySet())e.getKey().setVisible(e.getValue());
            beforeReview.clear();buttons.get("limit").setVisible(true);
        }else return;
        body.revalidate();body.repaint();
        ((JScrollPane)getContentPane()).getViewport().setViewPosition(new Point(0,0));
    }
    void checkTrial(){
        if(spot>=0){
            if(trialSpot==null)return;
            Roi ink=work==null||work.getWindow()==null?null:work.getRoi();
            if(ink!=null&&ink.getType()==Roi.RECTANGLE&&ink.getState()==Roi.NORMAL&&
                    !work.changes&&trialSpot.area.equals(ink.getBounds()))return;
            spotView.clear();trialSpot=null;inspectPixels(null,true);
            spotAction.setText("待重新试算");
            buttons.get("spotApply").setText("先试算新框");
            if(work!=null&&work.getWindow()!=null)work.setOverlay((Overlay)null);
            feedback.setText("选框或副本已变动，上次试算已清除。调整好矩形，点「试算当前框」核对两版。尚未改变测量结果。");
            return;
        }
        if(grid==null||progress==null||progress.strip.trial==null)return;
        Roi r=work==null||work.getWindow()==null?null:work.getRoi();
        if(r!=null&&r.getType()==Roi.RECTANGLE&&r.getState()==Roi.NORMAL&&!work.changes&&
           r.getBounds().equals(progress.strip.trial)&&progress.strip.trialLane==grid.index)return;
        boolean wasClose=closeTrial!=null;
        clearClose();
        if(work!=null&&work.getWindow()!=null)paintGrid();
        else{progress.update();inspectPixels(null,false);}
        feedback.setText(wasClose?"近峰框已变动，原试算已清除。新框使用常规背景，请重新试算。":"选区或工作图已变化，原试算已清除。核对新框后可重新试算。");
    }
    private boolean allowMove(){
        Roi roi=work.getRoi();
        if(roi==null)return true;
        WholeBlotGrid.Slot s=grid.slots[grid.index];
        Rectangle expected=s.chosen==null?s.candidate:s.chosen;
        if(roi.getType()==Roi.RECTANGLE&&(roi.getBounds().equals(expected)||closeMatches(roi.getBounds())))return true;
        return confirm("第 "+(grid.index+1)+" 道的改画尚未确认。放弃本次改画并继续？\n要保留改画，请先取消，再点「确认或取框」。");
    }
    private void jump(int i){
        try{
            if(grid==null||i<0||i>=grid.slots.length)return;
            check(!grid.slots[i].excluded,"第 "+(i+1)+" 道已按上样表排除。要改用途请退出本轮再点「上样与目标」。");
            check(work!=null&&work.getWindow()!=null&&!work.changes&&PixelGuard.same(result.plane,work),"工作图已变化，请退出后重新显示工作图");
            if(!allowMove())return;
            grid.index=i;showLane();
        }catch(Exception e){fail(e);}
    }
    private void gridControls(boolean on){
        // While the grid is locked, its visible count and exclusions reflect the
        // proposed map. Closing the trial restores both original fields together.
        if(on && grid!=null){
            if(inputLanes==null){inputLanes=lanes.getText();inputExclusions=excluded.getText();}
            lanes.setText(String.valueOf(grid.slots.length));
            excluded.setText(grid.laneMap==null?"":grid.laneMap.numbers());
        }else if(!on&&inputLanes!=null){
            lanes.setText(inputLanes);excluded.setText(inputExclusions);
            inputLanes=inputExclusions=null;
        }
        reviewScreen(on);
        for(Map.Entry<String,JButton> b:buttons.entrySet())
            b.getValue().setEnabled(!spotKeys.contains(b.getKey())&&reviewButtons.contains(b.getKey())==on);
        if(!on)spotCount();
        for(Component c:new Component[]{images,channel,direction,minimum,gap,width,height,rows,bands,lanes,excluded,peakWidth})c.setEnabled(!on);
    }
    private void paintGrid(){
        atLimit.clear();inspectPixels(null,false);
        Overlay layer=new Overlay();layer.selectable(false);layer.setDraggable(false);
        int lane=0;
        for(WholeBlotGrid.Slot s:grid.slots){
            Roi box=new Roi(s.chosen==null?s.candidate:s.chosen);
            box.setStrokeColor(s.excluded?Color.DARK_GRAY:s.decision>0?new Color(0,170,110):s.decision<0?Color.GRAY:(s.conflict||s.noBackground)?new Color(245,82,24):(s.weak||s.faint)?new Color(0,193,210):s.detected?new Color(40,130,225):s.signal?Color.MAGENTA:Color.ORANGE);
            box.setStrokeWidth(lane==grid.index?4:2);box.setName("L"+(++lane));layer.add(box);
        }
        if(result.marks!=null)result.marks.overlay(layer);
        work.setOverlay(layer);work.updateAndDraw();
        WholeBlotGrid.Slot s=grid.slots[grid.index];
        structure.setText(grid.area.equals(grid.interior)?"蓝原有，紫疑漏，青弱峰，橘红整框存疑，黄待核，绿确认，灰跳过":BlotFrame.CAUTION);
        if(progress!=null)progress.update();
        buttons.get("finish").setEnabled(grid.todo()==0&&grid.kept()>0);
        buttons.get("accept").setEnabled(!s.unpaired);
        buttons.get("estimate").setEnabled(!s.unpaired);
        buttons.get("near").setEnabled(s.nearby!=null&&!s.unpaired&&!s.excluded);
        buttons.get("near").setText(closeTrial==s?"回常规框":"近峰试框");
        String sample=grid.laneMap==null?"":grid.laneMap.code(grid.index+1);
        feedback.setText("第 "+(grid.index+1)+" / "+grid.slots.length+" 道"+(sample.isEmpty()?"":" · "+sample)+" · "+s.confidence()+" · "+s.status()
            +(s.guided||s.unpaired?"":" · 局部对比 "+shorten(s.snr)+" · 横向支持 "+Math.round(100*s.spread)+"%")+" · 待核 "+grid.todo()+" 道\n"
            +(s.unpaired?"此道不能自动补齐两峰。点「忽略此道」保留空位，或退出后按单排核对。":grid.todo()==0?"核完后点「应用复核」。可用「下一道」回看并重新选择。":"确认当前框或在副本改框后点「确认或取框」。空道点「忽略此道」。改框后请先确认。"));
    }
    static boolean sameSpan(Row original,Rectangle next){
        if(original.gridArea==null||original.gridCount<1)return false;
        Rectangle p=original.gridArea;
        double margin=.20*Math.min(p.width,next.width)/original.gridCount;
        return Math.max(Math.abs(p.x-next.x),Math.abs(p.getMaxX()-next.getMaxX()))<=margin;
    }
    private void trialOverlay(WholeBlotQuant.Item m,boolean local){
        paintGrid();progress.trial(m);inspectPixels(m,true);
        Overlay layer=work.getOverlay();
        for(Rectangle r:local?m.strips:m.localStrips){
            Roi bg=new Roi(r);bg.setStrokeColor(local?Color.ORANGE:new Color(112,71,212));bg.setStrokeWidth(2);layer.add(bg);
        }
        work.setOverlay(layer);work.updateAndDraw();
    }
    private void showClose(){
        WholeBlotGrid.Slot s=grid.slots[grid.index];
        check(s.nearby!=null,"本道没有近峰建议。请核对普通框或手动框选。");
        WholeBlotQuant.Item m=grid.preview(s.nearby.box,true);
        String paired=shorten(m.net),ordinary="不可用";
        boolean disagree=false;
        try{
            WholeBlotQuant.Item base=grid.preview(beforeClose==null?s.candidate:beforeClose);
            ordinary=shorten(base.net);
            disagree=Double.isFinite(base.net)&&Double.isFinite(m.net)&&((base.net>0)!=(m.net>0)||
                Math.abs(base.net-m.net)>.20*Math.max(Math.abs(base.net),Math.abs(m.net)));
        }catch(IllegalArgumentException collision){ordinary="常规框冲突";}
        closeTrial=s;work.setRoi(new Roi(s.nearby.box));trialOverlay(m,true);
        feedback.setText("第 "+(grid.index+1)+" 道 · 常规框净积分 "+ordinary+" · 近峰框净积分 "+paired+
            (disagree?" · 差异较大，请核查是否选错峰或背景":"")+"\n橙色为两侧背景。确认后暂存，改框改用常规背景。请按原图判断，不按净值大小选框。");
        feedback.setCaretPosition(0);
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
        if(op.equals("grid")||op.equals("map")){
            check(grid==null&&proposal==null,"请先应用或取消预览");
            Settings p=read(),s=result.settings;
            check(images.getSelectedIndex()>=0&&available.get(images.getSelectedIndex())==source&&p.channel==s.channel&&
                p.width==s.width&&p.height==s.height&&p.gap==s.gap&&p.minimum==s.minimum&&p.polarity==s.polarity,"请恢复本图设置");
            check(work.getRoi()!=null||result.rows.size()<=1,"在工作副本框住要查漏的一排，含上下背景和全部泳道");
            Rectangle rect=work.getRoi()==null?new Rectangle(0,0,work.getWidth(),work.getHeight()):selection();
            int j=rows.getSelectedRow();
            if(j>=0&&result.rows.get(j).bands.stream().noneMatch(b->rect.contains(b.rect.getCenterX(),b.rect.getCenterY())))j=-1;
            WholeBlotGrid next=new WholeBlotGrid(result,rect,number(lanes),j);
            boolean mapped=op.equals("map");
            Row previous=rows.getSelectedRow()<0?null:result.rows.get(rows.getSelectedRow());
            BlotLanes prior=previous==null?null:previous.laneMap;
            String spec=excluded.getText().trim();
            if(j>=0&&result.rows.get(j).doublet())
                throw new IllegalArgumentException("双带合框已完成，可直接编辑带框。重新分排时请先撤销合框或重新识别");
            if(prior!=null&&(j<0||prior.n!=next.slots.length||!sameSpan(previous,rect))){
                check(mapped,"排框或道数变更，请点「上样与目标」核对新上样表");
                if(spec.equals(prior.numbers()))spec="";
                if(!confirm("本次排框或道数与原上样表不同。将重新核对本排用途，不继承上排代号。继续？"))return;
                prior=null;
            }
            LaneSpacing spacing=LaneSpacing.inspect(next);
            if(mapped||spacing!=null){
                BlotLanes initial;
                try{initial=BlotLanes.reconcile(prior,next.slots.length,spec);}
                catch(IllegalArgumentException bad){
                    if(prior==null)throw bad;
                    if(!confirm(bad.getMessage()+"。是否从原上样表开始编辑？"))return;
                    initial=prior;
                }
                BlotLaneDialog editor=new BlotLaneDialog(this,next,initial,spacing,null);editor.setVisible(true);
                if(!editor.accepted)return;
                next=editor.grid;
                check(work!=null&&work.getWindow()!=null&&!work.changes&&PixelGuard.same(result.plane,work),"工作副本已变化，请重新显示工作图");
            }else next.map(BlotLanes.reconcile(prior,next.slots.length,spec));
            grid=next;gridControls(true);
            work.getWindow().toFront();toFront();
        }else{
            check(grid!=null,"请先点整排查漏");
            if((op.equals("move")||op.equals("priority")||op.equals("finish")||op.equals("skip"))&&!allowMove())return;
            if(op.equals("move"))grid.advance();
            else if(op.equals("priority"))grid.priorityNext();
            else if(op.equals("near")){
                WholeBlotGrid.Slot slot=grid.slots[grid.index];
                if(closeMatches(selection())){
                    Rectangle prior=beforeClose==null?slot.candidate:beforeClose;
                    clearClose();work.setRoi(new Roi(prior));paintGrid();
                    feedback.setText("已返回常规框。该道暂存决定未变，点「确认或取框」才替换。");return;
                }
                if(!allowMove())return;
                beforeClose=slot.chosen!=null&&!slot.usedNearby?new Rectangle(slot.chosen):new Rectangle(slot.candidate);
                showClose();return;
            }
            else if(op.equals("estimate")){
                Rectangle selected=selection();
                if(closeMatches(selected)){showClose();return;}
                clearClose();
                WholeBlotQuant.Item m=grid.preview(selected);
                trialOverlay(m,false);
                feedback.setText("第 "+(grid.index+1)+" 道试算 · 常规净积分 "+shorten(m.net)+" · 排内净积分 "+shorten(m.localNet)+" · 轮廓试算 "+shorten(m.profileNet)+"\n"
                   +m.notes()+" · 未提交，最终读数会随其他道的决定变化。");return;
            }
            else if(op.equals("accept")||op.equals("skip")){
                Rectangle drawn=op.equals("accept")?selection():null;
                if(drawn!=null&&closeTrial!=null&&!closeMatches(drawn)){
                    clearClose();paintGrid();feedback.setText("近峰框已改变。请核对常规背景后再确认。");return;
                }
                grid.decide(drawn,drawn!=null&&closeMatches(drawn));
            }
            else if(op.equals("finish")){
                Row accepted=grid.reviewed();int j=grid.replace;
                String title=accepted.doublet()?"合并两行，按整框积分，包含两峰间像素":j<0?"新增一排":"替换整排 R"+(j+1)+"，包括该排原有手调框和手动背景";
                int outside=accepted.target!=null?accepted.target.outside:j<0?0:BlotTarget.outside(result.rows.get(j),grid.area);
                if(!confirm(title+(accepted.target!=null?"\n"+accepted.target.summary():outside==0?"":"\n"+BlotTarget.replacementWarning(outside))+
                    "\n保留 "+grid.kept()+" / "+grid.slots.length+" 道。"+(accepted.excluded.isEmpty()?"":"上样表排除 "+accepted.excluded+"。")+
                    "\n所有行需重新勾选，可撤销。继续？"))return;
                List<Row> before=result.snapshot();
                j=grid.commit();saveUndo(before);
                if(outside>0)events.add("替换整排 · 移出表格的排框外原框数 "+outside);
                if(!grid.spacingLog.isEmpty())events.add(grid.spacingLog);
                if(accepted.laneMap!=null)events.add("上样表 "+accepted.laneMap.summary());
                if(accepted.target!=null)events.add("指定目标 "+accepted.target.summary());
                events.add("整排查漏 R"+(j+1)+" "+grid.area+" 泳道数 "+grid.slots.length);
                int k=0;
                for(WholeBlotGrid.Slot s:grid.slots)events.add("道 "+(++k)+" "+s.confidence()+" "+s.candidate+(s.guided||s.unpaired?"":" 对比 "+s.snr+" 支持 "+s.spread)+" "+s.status()+(s.chosen==null?"":" "+s.chosen));
                for(int ix=0;ix<grid.slots.length;ix++){
                    WholeBlotGrid.Slot slot=grid.slots[ix];
                    if(slot.usedNearby)events.add("核定近峰 · 第 "+(ix+1)+" 道 · 原框 "+slot.candidate+" · 近峰 "+slot.chosen+
                        " · 上下背景 "+slot.nearby.above+" 和 "+slot.nearby.below+" · 峰顶 y="+slot.nearby.apex);
                }
                grid=null;gridControls(false);work.deleteRoi();render(j,0);return;
            }else throw new IllegalArgumentException("请先完成或退出查漏");
        }
        showLane();
    }
    private void showLane(){
        clearClose();
        WholeBlotGrid.Slot s=grid.slots[grid.index];
        if(s.unpaired)work.deleteRoi();else work.setRoi(new Roi(s.chosen==null?s.candidate:s.chosen));
        if(s.usedNearby){showClose();return;}
        paintGrid();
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
    private void openPeaks(){
        check(grid==null&&proposal==null,"请先结束查漏或应用、取消个人框预览");
        Settings p=read(),s=result.settings;
        check(images.getSelectedIndex()>=0&&available.get(images.getSelectedIndex())==source&&p.channel==s.channel&&
            p.width==s.width&&p.height==s.height&&p.gap==s.gap&&p.minimum==s.minimum&&p.polarity==s.polarity,"请先恢复本图设置");
        Rectangle rect=selection();
        int count=number(lanes),pct=number(peakWidth),j=rows.getSelectedRow();
        check(pct>=40&&pct<=100,"泳道曲线取样宽度应为道距的 40–100%");
        BlotLanes requested=BlotLanes.simple(count,excluded.getText().trim());
        Row prior=j<0?null:result.rows.get(j);
        if(prior!=null&&prior.laneMap!=null){
            if(prior.laneMap.n==count&&sameSpan(prior,rect)){
                check(requested.omitted().equals(prior.laneMap.omitted()),"排除道与现有上样表不同，请先核对「上样与目标」");
                requested=prior.laneMap;
            }else if(!confirm("当前框或道数与所选行上样表不符。此次仅采用填写的 "+count+" 道与排除道 "+
                (requested.numbers().isEmpty()?"（无）":requested.numbers())+"，不沿用代号。继续？"))return;
        }
        if((result.confirmDirection||result.printed)&&!confirm((result.printed?"发现印刷框线。曲线含所有原始像素，建议换用无标注原图。\n":"")+
            "请核对原图与明暗方向。本次按"+(result.dark?"暗带亮底":"亮带暗底")+"计算，确认继续？"))return;
        final BlotLanes map=requested;final ImagePlus orig=source,copy=work;
        final WholeBlot.Analysis data=result;final int slice=z,frame=t;final String title=sourceName;
        Runnable guard=()->{
            check(copy!=null&&copy.getWindow()!=null&&!copy.changes&&PixelGuard.same(data.plane,copy),"工作副本已改变或关闭，请重新显示副本后取样");
            check(orig!=null&&orig.getProcessor()!=null&&orig.getZ()==slice&&orig.getT()==frame,"原图已关闭或 Z/T 已变化");
            ImagePlus latest=Engine.plane(orig,data.settings.channel);
            check(orig.getZ()==slice&&orig.getT()==frame&&BlotColor.sameSource(data.plane,latest),"原图内容已变化，请重新识别");
        };
        lock(true);feedback.setText("正在读取原像素与泳道曲线…");
        new SwingWorker<LanePeaks,Void>(){
            protected LanePeaks doInBackground(){
                guard.run();return new LanePeaks(data,rect,map,pct);
            }
            protected void done(){
                if(!isDisplayable()){lock(false);return;}
                try{
                    LanePeaks book=get();
                    check(copy.getWindow()!=null&&copy.getRoi()!=null&&copy.getRoi().getType()==Roi.RECTANGLE&&
                        copy.getRoi().getBounds().equals(rect),"取样时排框已变，请重试");
                    PeakDialog dialog=new PeakDialog(WholeBlotPanel.this,book,title,slice,frame,guard);
                    peakReview=dialog;
                    try{dialog.setVisible(true);}finally{peakReview=null;}
                    feedback.setText(dialog.saved==null?"泳道曲线已关闭。带框和常规定量未变。":"已另存峰表。常规带框未变。\n"+dialog.saved);
                }catch(Exception ex){fail(ex);}
                finally{lock(false);}
            }
        }.execute();
    }
    private void balance(int row,int lane){
        check(work!=null&&work.getWindow()!=null&&lane>=0&&proposal==null,"请选中条带并取消个人框预览");
        check(!work.changes&&PixelGuard.same(result.plane,work),"工作图像素已变化，请重新显示工作图");
        Rectangle drawn=work.getRoi()==null?null:selection();
        BlotBalance study=new BlotBalance(result,row,lane,drawn);
        BlotBalanceDialog dialog=new BlotBalanceDialog(this,study);dialog.setVisible(true);
        BlotBalance.Trial decision=dialog.decision;
        if(decision==null)return;
        check(work!=null&&work.getWindow()!=null&&!work.changes&&PixelGuard.same(result.plane,work)&&
            source!=null&&source.getProcessor()!=null&&source.getZ()==z&&source.getT()==t,"原图、通道或工作副本已变化，未写入背景");
        ImagePlus latest=Engine.plane(source,result.settings.channel);
        check(PixelGuard.same(result.plane,latest)&&BlotColor.sameSource(result.plane,latest),"原图已变化，未写入背景");
        List<Row> before=result.snapshot();
        study.apply(decision);saveUndo(before);
        events.add("背景对照 R"+(row+1)+" L"+(lane+1)+" 选择 "+decision.method()+" "+decision.evidence()+
            (decision.side()==0?"":" 自动背景 "+study.automatic.value.strips+" 上侧净积分 "+study.automatic.value.upperNet+" 下侧净积分 "+study.automatic.value.lowerNet)+
            " 区域 "+decision.value.strips+" 原净积分 "+study.current.value.net+" 新净积分 "+decision.value.net+" · 各行待复核");
        work.deleteRoi();render(row,lane);
        feedback.setText("已核定 "+decision.method()+" · 新净积分 "+shorten(decision.value.net)+"。原始积分不变，可撤销。请重新勾选要导出的行。\n"+decision.value.notes());
    }
    private void inspectRow(int row){
        check(work!=null&&work.getWindow()!=null,"请先显示工作图");
        check(work.getRoi()==null&&proposal==null,"请先取框或取消手绘和个人建议");
        if(shiftReport!=null&&shiftReport.next(-1)>=0){
            selectProblem(bands.getSelectedRow());return;
        }
        final WholeBlot.Analysis a=result;
        final ImagePlus copy=work;
        final String previous=state.getText();
        lock(true);state.setText("正在试移本排计算净积分…");
        new SwingWorker<BlotShift,Void>(){
            protected BlotShift doInBackground(){
                check(source!=null&&source.getProcessor()!=null&&source.getZ()==z&&source.getT()==t&&
                    BlotColor.sameSource(a.plane,Engine.plane(source,a.settings.channel))&&PixelGuard.same(a.plane,copy),
                    "原图或工作副本已变。请核对通道、Z/T 帧和像素后重新扫描");
                return BlotShift.inspect(a,row);
            }
            protected void done(){
                lock(false);if(!isDisplayable())return;
                state.setText(previous);
                try{
                    BlotShift report=get();
                    check(result==a&&rows.getSelectedRow()==row&&work==copy&&copy.getWindow()!=null&&copy.getRoi()==null,
                        "工作图或选择已变，请重试框位检查");
                    shiftReport=report;
                    boolean any=report.next(-1)>=0;
                    buttons.get("shift").setText(any?"下个提示框":"重新检查");
                    for(int i=0;i<report.lanes.length;i++){
                        BlotShift.Trial trial=report.lanes[i];
                        String label=trial.valid==0?"未比较":(trial.sensitive()?"复核 ":"")+"移框 "+trial.percent()+(trial.valid==4?"":"（部分）");
                        String qc=WholeBlotQuant.measure(a,row,i).notes();
                        values.setValueAt(label+(qc.equals("OK")?"":" · "+qc),i,8);
                    }
                    events.add("框位检查 R"+(row+1)+" "+BlotShift.summary(report.sensitive,report.incomplete));
                    selectProblem(-1);
                    feedback.setText(BlotShift.summary(report.sensitive,report.incomplete)+"\n"+feedback.getText());
                    feedback.setCaretPosition(0);
                }catch(Exception ex){fail(ex);}
            }
        }.execute();
    }
    private void selectProblem(int current){
        int i=shiftReport.next(current);
        if(i>=0){
            bands.setRowSelectionInterval(i,i);
            bands.scrollRectToVisible(bands.getCellRect(i,0,true));
        }
        highlight();feedback.setCaretPosition(0);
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
                    BlotColor.sameSource(frozen.plane,Engine.plane(source,frozen.settings.channel)),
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
        String prompt=notice+report.summary()+"\n可取消并在所选行点「框位检查」。已核对样本和带框，继续导出？";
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
        int local=BlotFix.open(result,declinedSpots).cardinality();
        String notice=(result.panel!=null?BlotCaption.WARNING+"。\n":"")+
            (local>0?"仍有 "+local+" 处单带提示未处理，不参与测量。\n":"")+(result.printed?BlotAnnotation.WARNING+"。\n":"")+(n>0?"仍有 "+n+" 处整膜弱峰线索可供核对，未自动补入。\n":"");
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
            if(spot>=0||op.equals("spot")||spotKeys.contains(op)){reviewSpot(op);return;}
            if(grid!=null||op.equals("grid")||op.equals("map")||reviewButtons.contains(op)){reviewGrid(op);return;}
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
            if(op.equals("peaks")){openPeaks();return;}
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
            if(Arrays.asList("train","suggest","apply","nextBox","useBox","keepBox","tuneBox").contains(op)){personal(op,j);return;}
            if(op.equals("shift")){inspectRow(j);return;}
            if(op.equals("balance")){balance(j,k);return;}
            if(op.equals("limit")){nextLimit(k);return;}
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
                else{
                    int outside=BlotTarget.outside(row,rect);
                    String impact=(outside==0?"":BlotTarget.replacementWarning(outside)+"\n")+
                        (row.laneMap!=null||row.doublet()?"重排将移除上样表、指定目标和原排复核。要按原泳道复核请取消，改用「上样与目标」。\n":"");
                    if(!impact.isEmpty()&&!confirm(impact+"确认重排？"))return;
                    if(outside>0)events.add("重排所选行 · 移出表格的排框外原框数 "+outside);
                    result.rows.set(j,replacement);
                }
                detail=" "+rect+" × "+replacement.bands.size();k=0;
            }else{
                check(band!=null||op.equals("add"),"请先选择泳道");
                if(op.equals("drop"))row.bands.remove(k);
                else if(op.equals("reset"))band.setBackground(null,null);
                else{
                    Rectangle rect=selection();detail=" "+rect;
                    if(op.equals("bg"))band.setBackground(rect,null);
                    else{
                        int physical=row.gridLaneOf(rect);
                        if(row.gridCount>0){
                            check(physical>0,"改框中心需在已复核范围内");
                            check(!row.excluded.get(physical),"此道已排除。如需更改，请修改上样表排除道并重新查漏");
                            if(row.doublet())row.target.validate(physical,rect);
                            if(op.equals("replace"))check(band.gridLane==physical,"改框跨道会改变样本编号，请删除原带后补入新道");
                            else check(row.bands.stream().noneMatch(b->b.gridLane==physical),"该道已有条带，请改框或重新查漏");
                        }
                        if(op.equals("replace")){detail=" "+band.rect+" → "+rect;row.bands.remove(k);}
                        Band added=op.equals("replace")?band.adjust(rect):new Band(rect,true);
                        if(op.equals("replace")&&proposal!=null&&proposal.row==j&&proposal.boxes.containsKey(band)){
                            added.override=true;
                            added.choice=rect.equals(band.detected)?Band.Choice.KEEP:Band.Choice.REDRAW;
                            detail+=" · 个人框复核 "+added.choice.name();
                        }
                        added.gridLane=physical;row.bands.add(added);row.sort();k=row.bands.indexOf(added);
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
