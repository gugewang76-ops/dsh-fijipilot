package lens;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.*;
import java.util.Map;
import java.util.LinkedHashMap;

class Controls extends JFrame {
    static final Color NAVY=new Color(24,46,59), TEAL=new Color(1,105,99), PAPER=new Color(244,248,248);
    static final Font BASE=new Font(Font.SANS_SERIF,Font.PLAIN,13);
    final Map<String,JButton> buttons=new LinkedHashMap<>();
    final JLabel title=new JLabel("使用已打开图，或从合成示例开始"), hint=new JLabel("尚未分析"), phase=new JLabel("已就绪"), progress=new JLabel("单图会话"), live=new JLabel("未连接");
    final JTextField channel=field("1"),structure=field("0"),low=field("0"),high=field("65535"),minimum=field("3"),
        lanes=field("6"),width=field("48"),height=field("20"),gap=field("3"),quick=field("");
    final JCheckBox units=check("μm²"),watershed=check("分水岭"),splitTouching=check("粘连核"),dense=check("密集核"),edges=check("排边缘"),dark=check("暗带"),ref=check("内参排"),fullReview=check("逐张确认");
    final JComboBox<String> mode=new JComboBox<>(new String[]{"IF 荧光","WB 条带"}),roi=new JComboBox<>(),
        threshold=new JComboBox<>(new String[]{"逐图 Otsu","固定数值","Otsu 后确认","逐图 Triangle","逐图 Li"}),
        region=new JComboBox<>(new String[]{"整图","每图手绘","本批同坐标","逐图前景后确认"});
    final JLabel lessons=new JLabel("尚无示范");
    final JTextArea dialog=area(10),question=area(3),lessonInfo=area(4);
    final JCheckBox autoBands=check("逐图估计"), linkRow=check("整排移动");
    final JSlider slider=new JSlider(0,1000,0);
    final JTextArea report=area(4),log=area(7);
    final JPanel ifPage=stack(),wbPage=stack(),cards=new JPanel(new CardLayout());
    final JTabbedPane tabs=new JTabbedPane();
    final JButton pages=new JButton("全部功能 ▾");
    final JPopupMenu shortcuts=new JPopupMenu();
    void navigation(){
        String[] hints={"IF 或 WB 参数与导出","模板与文件夹","连接 DSH 与提问","示范与记录","选择模型与改画","录制和回放","核对计数和漏检","核引导与学习","检查细胞交界","同一区域定量"};
        for(int i=0;i<tabs.getTabCount();i++){
            final int page=i;
            String info=i<hints.length?hints[i]:tabs.getTitleAt(i);
            Action go=new AbstractAction(tabs.getTitleAt(i)+"     "+info){
                public void actionPerformed(ActionEvent e){
                    if(tabs.isEnabledAt(page))tabs.setSelectedIndex(page);
                }
            };
            JMenuItem item=new JMenuItem(go);item.setFont(BASE);
            if(i<10){
                KeyStroke key=KeyStroke.getKeyStroke(KeyEvent.VK_0+(i+1)%10,InputEvent.ALT_DOWN_MASK);
                getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key,"page"+i);
                getRootPane().getActionMap().put("page"+i,go);
                item.setAccelerator(key);
            }
            if(i==4||i==6)shortcuts.addSeparator();
            tabs.setToolTipTextAt(i,info);shortcuts.add(item);
        }
        pages.setToolTipText("直接跳转分析页。助手窗口内按 Alt 和数字键可切换。");
        pages.addActionListener(e->shortcuts.show(pages,Math.min(0,pages.getWidth()-shortcuts.getPreferredSize().width),pages.getHeight()));
    }
    static JTextArea area(int rows){
        JTextArea a=new JTextArea(rows,20);a.setFont(BASE);a.setEditable(false);
        a.setWrapStyleWord(true);a.setLineWrap(true);a.setForeground(NAVY);a.setMargin(new Insets(6,8,6,8));return a;
    }
    static JTextField field(String value){JTextField f=new JTextField(value,5);f.setFont(BASE);f.setMargin(new Insets(3,5,3,5));return f;}
    static JCheckBox check(String title){JCheckBox x=new JCheckBox(title);x.setOpaque(false);x.setFont(BASE);return x;}
    static JPanel stack(){JPanel p=new JPanel();p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));p.setBackground(PAPER);return p;}
    static JPanel row(Object...items){
        JPanel p=new JPanel(new GridLayout(1,items.length,5,0));p.setOpaque(false);
        for(Object o:items){JComponent c=o instanceof String?new JLabel((String)o):(JComponent)o;c.setFont(BASE);p.add(c);}
        p.setBorder(new EmptyBorder(2,0,2,0));p.setMaximumSize(new Dimension(2000,35));p.setPreferredSize(new Dimension(340,34));return p;
    }
    static void section(JPanel host,String text){
        JLabel l=new JLabel(text);l.setForeground(TEAL);l.setFont(BASE.deriveFont(Font.BOLD,12));
        l.setBorder(new EmptyBorder(7,0,3,0));l.setAlignmentX(.5f);l.setMaximumSize(new Dimension(2000,30));host.add(l);
    }
    JButton b(String id,String text){
        JButton j=new JButton(text);buttons.put(id,j);j.setFont(BASE);j.setFocusable(false);
        j.setMargin(new Insets(2,2,2,2));j.setBackground(Color.WHITE);j.setFocusPainted(false);j.setForeground(NAVY);
        j.setBorder(BorderFactory.createCompoundBorder(new LineBorder(new Color(196,213,214)),new EmptyBorder(4,2,4,2)));
        j.addActionListener(e->action(id));return j;
    }
    JButton primary(String id,String text){JButton j=b(id,text);j.setOpaque(true);j.setBackground(TEAL);j.setForeground(Color.WHITE);return j;}
    void action(String id){}
    Controls(){
        super("像析  ·  FijiPilot    "+Preview.VERSION);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        JPanel body=stack();body.setBorder(new EmptyBorder(7,10,9,10));
        JPanel head=new JPanel(new BorderLayout());head.setBackground(NAVY);head.setBorder(new EmptyBorder(9,12,9,12));
        JLabel brand=new JLabel("像析   /   FijiPilot");brand.setFont(BASE.deriveFont(Font.BOLD,17));brand.setForeground(Color.WHITE);
        live.setForeground(new Color(134,225,208));head.add(brand);
        pages.setFont(BASE);pages.setFocusPainted(false);pages.setBackground(PAPER);pages.setForeground(NAVY);
        pages.setMargin(new Insets(2,6,2,6));
        JPanel nav=new JPanel(new BorderLayout(12,0));nav.setOpaque(false);
        nav.add(live);nav.add(pages,BorderLayout.EAST);head.add(nav,BorderLayout.EAST);
        head.setMaximumSize(new Dimension(2000,50));body.add(head);
        body.add(row(title));body.add(row(mode,primary("bind","用当前图"),b("open","打开文件"),b("demo","合成示例")));
        JPanel edit=stack(); section(edit,"通道与分析范围     ·     单个 Z / T 平面");
        edit.add(row("通道 C",channel,b("channel","切换通道"),b("details","明细表")));
        ifPage.add(row("下限",low,"上限",high));
        slider.setOpaque(false);slider.setToolTipText("预览下限，松开后用原始数据重算");ifPage.add(row(slider));
        ifPage.add(row(threshold,b("compare","比较三种阈值"),b("native","原生阈值")));
        splitTouching.setToolTipText("用于紧密相邻的亮核，启用后会使用学习型分水岭，导出实例编号图。");
        splitTouching.addActionListener(e->{if(splitTouching.isSelected())watershed.setSelected(true);else dense.setSelected(false);});
        watershed.addActionListener(e->{if(!watershed.isSelected()){splitTouching.setSelected(false);dense.setSelected(false);}});
        dense.setToolTipText("用于密集的亮核。启用分水岭、粘连核和密集核，建议先用 Li 与面积阈值逐图核对。");
        dense.addActionListener(e->{if(dense.isSelected()){watershed.setSelected(true);splitTouching.setSelected(true);}});
        ifPage.add(row("最小面积",minimum,units,edges));
        ifPage.add(row(watershed,splitTouching,dense,b("countQC","计数复核")));
        ifPage.add(row(region,b("whole","恢复整图"),primary("labHome","核引导 / 个人模型")));
        ifPage.add(row("结构 C · 0 同源",structure,b("foreground","预选前景")));
        structure.setToolTipText("同一图像中用于圈定范围的通道。0 表示目标通道，建议优先用独立结构标记。");
        ifPage.add(row(b("plus","＋ 纳入选区"),b("minus","－ 排除选区"),b("refine","编辑轮廓")));
        ifPage.add(row(b("target","取手绘区"),b("manager","取列表选区"),b("bg","取背景"),b("nobg","清除背景")));
        buttons.get("manager").setToolTipText("仅合并 ROI Manager 中明确选中的面积选区，保留原有列表");
        wbPage.add(row(primary("membrane","整膜扫描 · 校正与定量"),b("labWB","个人模型 / 选实验")));
        wbPage.add(row(b("estimate","估计泳道和尺寸"),autoBands,linkRow));
        wbPage.add(row("泳道数",lanes,ref,dark));
        wbPage.add(row("框宽 px",width,"框高 px",height));
        wbPage.add(row("背景间距",gap,b("detect","重找未锁定框")));
        wbPage.add(row(b("pick","点图选框"),roi,b("edit","编辑该框")));
        wbPage.add(row(b("left","← 1"),b("right","1 →"),b("up","↑ 1"),b("down","↓ 1")));
        wbPage.add(row(b("resize","照此框统一尺寸"),b("unlock","解锁当前框")));
        section(wbPage,"T 目标    R 内参    BG 背景    绿色为手动锁定");
        cards.add(ifPage,"IF");cards.add(wbPage,"WB");cards.setMaximumSize(new Dimension(2000,315));edit.add(cards);
        edit.add(row(b("undo","撤销编辑"),b("original","隐藏标注"),primary("capture","采纳并重算")));
        section(edit,"当前测量     ·     仅编辑工作副本");
        JScrollPane pane=new JScrollPane(report);pane.setMaximumSize(new Dimension(2000,92));edit.add(pane);
        edit.add(row(b("mask","查看掩膜"),b("export","导出本图"),b("plan","批量与模板 →")));
        JPanel queue=stack();
        section(queue,"01    复用规则");
        queue.add(row(hint));
        queue.add(row(fullReview,b("import","载入模板"),b("save","保存模板")));
        section(queue,"02    文件夹任务    /    逐文件读取，不递归");
        queue.add(row(b("trial","试跑前 5 张"),primary("batch","开始批量")));
        queue.add(row(b("pause","暂停 / 继续"),b("skip","跳过此图"),b("stop","结束任务")));
        section(queue,"批量任务会在警告、手工设置和指定复核处暂停");
        JTextArea guide=area(5);guide.setText("试跑按文件名取前 5 张。修正仅用于当前图片，已完成的结果不会被改写。\n\n固定坐标只在本批使用。保存为模板时请重新选择定位规则。");
        guide.setMaximumSize(new Dimension(2000,129));queue.add(guide);
        queue.add(row(b("back","← 回到图像"),b("study","示范学习 →")));
        JPanel ai=stack();section(ai,"向助手描述修改    /    确认后再应用");
        question.setEditable(true);question.setToolTipText("如：最小面积 10 像素，排除边缘。每次仅发送本问题和当前摘要。");
        JScrollPane qp=new JScrollPane(question);qp.setMaximumSize(new Dimension(2000,83));ai.add(qp);
        ai.add(row(b("local","本地解析"),primary("ask","请 DSH 分析"),b("cancelAI","取消建议")));
        section(ai,"本地解析不联网    ·    DSH 使用当前模型，可能计费");
        JScrollPane dialogPane=new JScrollPane(dialog);dialogPane.setMaximumSize(new Dimension(2000,219));ai.add(dialogPane);
        ai.add(row(b("connect","启用 DSH 连接"),primary("applyAI","采纳建议 →")));
        buttons.get("applyAI").setEnabled(false);
        dialog.setText("可以询问测量结果，也能修改预览。\n\nIF   比较三种阈值\nIF   最小面积 5 像素，开启分水岭\nWB   8 个泳道，框宽 40，框高 16\nWB   估计泳道\n\n复杂问题请使用 DSH。建议不会自动执行。");
        section(ai,"IF 阈值示教    ·    在工作图分别圈取至少 16 像素");
        ai.add(row(b("positive","取阳性"),b("negative","取阴性"),b("fit","学习阈值"),b("resetFit","清除样本")));
        for(String k:java.util.Arrays.asList("positive","negative","fit","resetFit"))buttons.get(k).setEnabled(false);
        JPanel training=stack();section(training,"示范学习    /    每张图保留最后确认的设置");
        training.add(row(lessons));training.add(row(b("record","开始记录"),b("learn","收录此图"),primary("review","审核规则")));
        lessonInfo.setText("先绑定图片，开始记录。调整参数并采纳，再收录本图或换图继续。结束时审核复用规则，单次修改不会自动推广。");
        JScrollPane li=new JScrollPane(lessonInfo);li.setMaximumSize(new Dimension(2000,111));training.add(li);
        section(training,"当前图操作日志    ·    菜单事件不自动重放");
        JScrollPane lp=new JScrollPane(log);lp.setMaximumSize(new Dimension(2000,190));training.add(lp);
        training.add(row(b("history","刷新日志"),b("logsave","导出记录"),b("clearTeach","清空示范")));
        tabs.addTab("分析",edit);tabs.addTab("批量",queue);tabs.addTab("助手",ai);tabs.addTab("示范",training);
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);tabs.setFont(BASE);tabs.setMaximumSize(new Dimension(2000,570));body.add(tabs);
        body.add(row(progress));body.add(row(phase));phase.setForeground(TEAL);
        body.add(row(b("fileNext","稍后处理"),primary("next","确认并下一张")));
        JPanel line=new JPanel(new BorderLayout(6,0));line.setOpaque(false);
        quick.setToolTipText("回车在本地预览建议，或点「问助手」继续。");
        line.add(quick);line.add(b("quick","问助手 →"),BorderLayout.EAST);
        line.setMaximumSize(new Dimension(2000,42));body.add(line);
        JScrollPane wrap=new JScrollPane(body);wrap.setBorder(null);wrap.getVerticalScrollBar().setUnitIncrement(18);
        setContentPane(wrap);ref.setSelected(true);dark.setSelected(true);
        setSize(490,Math.min(865,GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height-24));
        setMinimumSize(new Dimension(405,540));setLocationByPlatform(true);
    }
}
