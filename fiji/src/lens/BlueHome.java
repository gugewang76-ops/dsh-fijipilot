package lens;

import ij.WindowManager;
import ij.gui.Roi;
import java.awt.*;
import java.awt.event.*;
import java.util.Locale;
import java.util.Map;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static lens.Blue.*;

/** The default task view is a small client of the same Desk as the recorder,
 * review gate and DSH. All edits pass through the same undoable analysis. */
final class BlueHome extends JPanel {
    final Desk d;
    final BlueCanvas canvas;
    final NativeBands nativeEdit;
    final BlueLanding landing;
    final BandStrip strip;
    final Container original;
    final JPanel advanced=pane(new BorderLayout());
    final CardLayout pages=new CardLayout(),modes=new CardLayout();
    final Surface page=new Surface(pages,WHITE,22);
    final JPanel editor=pane(new BorderLayout(0,6)),tools=pane(modes);
    final JPanel rowWB=pane(new BorderLayout(0,4)),rowIF=pane(new BorderLayout(10,6));
    final JLabel brand=text("FijiPilot",19,true,INK),file=text("",13,true,INK);
    final JLabel status=text("",12,false,MUTED),summary=text("",14,true,INK),zoom=text("",12,true,MUTED);
    final JLabel amount=text("",13,false,MUTED),cutoff=text("",13,true,BOLD);
    final JButton wb,fluor,connect,more,swap,scopeButton,undo,eye,fit,nativeButton,options,erase,details,save,warn,auto,entire,channel;
    final JSlider slider=new JSlider(0,1000,0);
    final Timer thresholdTimer=new Timer(45,e->previewThreshold());
    boolean simple,ready,wbMode=true,veiled,scope,bg,painting,ifBg;
    int selected=-1;
    double lo,hi;
    Rectangle oldBounds,smallBounds;
    BandPointer gesture;
    Analysis bound;
    BlueHome(Desk owner){
        super(new BorderLayout(0,12));d=owner;original=d.getContentPane();
        canvas=new BlueCanvas(this);nativeEdit=new NativeBands(this);strip=new BandStrip(this);
        landing=new BlueLanding(this);
        setBackground(WASH);setBorder(new EmptyBorder(13,18,10,18));
        JPanel head=pane(new BorderLayout(16,0));
        brand.setIcon(new Glyph("logo",34,ACCENT));brand.setIconTextGap(9);
        brand.setToolTipText("像析 · FijiPilot "+Preview.VERSION+"   科研辅助预览");
        wb=button("WB 条带",false,"wb",()->chooseMode(true));
        fluor=button("IF 荧光",false,"if",()->chooseMode(false));
        connect=button("连接 DSH",false,"link",()->perform("connect"));
        more=button("更多工具",false,"more",()->guard(()->advanced(0)));
        more.setToolTipText("模板、批量、计数复核、个人模型与全部设置");
        JPanel left=group(FlowLayout.LEFT,6);left.add(brand);
        left.add(Box.createHorizontalStrut(8));left.add(wb);left.add(fluor);
        JPanel right=group(FlowLayout.RIGHT,5);right.add(connect);right.add(more);
        head.add(left,BorderLayout.WEST);head.add(right,BorderLayout.EAST);add(head,BorderLayout.NORTH);
        page.add(landing,"empty");
        editor.setBorder(new EmptyBorder(11,13,11,13));page.add(editor,"edit");
        add(page);
        JPanel bottom=pane(new BorderLayout(5,0));
        status.setBorder(new EmptyBorder(0,5,0,4));status.setMinimumSize(new Dimension(52,22));
        bottom.add(status);JLabel note=text("科研辅助  ·  请核对结果",12,false,MUTED);bottom.add(note,BorderLayout.EAST);
        add(bottom,BorderLayout.SOUTH);

        file.setMinimumSize(new Dimension(1,28));
        swap=button("换图",false,"file",this::showImages);
        scopeButton=button("框一排",false,"scope",this::toggleScope);
        scopeButton.setToolTipText("在图上框住一排条带和上下少量背景，在该范围重新识别");
        undo=button("撤销",false,"undo",this::undo);undo.setToolTipText("撤销最近一次调整  Ctrl+Z");
        eye=button("",false,"eye",()->{veiled=!veiled;scope=false;updateTools();redraw();});
        nativeButton=button("Fiji 原图",false,"image",()->guard(()->nativeEdit.begin()));
        nativeButton.setToolTipText("临时接管原图窗口的鼠标拖框。按 Esc 退出并恢复 Fiji 工具");
        options=button("",false,"more",this::showOptions);options.setToolTipText("重新识别、显示背景框、统一尺寸等");
        fit=button("全图",false,"focus",()->canvas.fit(!canvas.closeUp));
        JButton plus=button("",false,"zoomIn",()->canvas.zoom(1.25)),minus=button("",false,"zoomOut",()->canvas.zoom(.8));
        plus.setToolTipText("放大");minus.setToolTipText("缩小");zoom.setHorizontalAlignment(SwingConstants.CENTER);
        zoom.setPreferredSize(new Dimension(49,30));
        JPanel bar=pane(new BorderLayout(10,0));
        JPanel actions=group(FlowLayout.RIGHT,4);
        for(JButton b:new JButton[]{scopeButton,nativeButton,undo,eye,fit,minus,plus,options,swap}){
            b.setBorder(new EmptyBorder(6,b.getText().isEmpty()?7:10,6,b.getText().isEmpty()?7:10));
            if(b==plus)actions.add(zoom);
            if(b!=swap)actions.add(b);
        }
        bar.add(swap,BorderLayout.WEST);bar.add(file);bar.add(actions,BorderLayout.EAST);editor.add(bar,BorderLayout.NORTH);
        JPanel viewport=pane(new BorderLayout());viewport.setBorder(BorderFactory.createLineBorder(LINE));
        viewport.add(canvas);editor.add(viewport);

        erase=button("删除",false,"erase",this::remove);
        erase.setToolTipText("删除选中的条带，可撤销");
        details=button("明细",false,"table",()->perform("details"));
        save=button("核对并导出",true,"save",()->perform("export"));
        warn=button("",false,null,this::warnings);warn.setForeground(WARN);
        warn.setBorder(new EmptyBorder(7,11,7,11));
        JPanel readings=group(FlowLayout.LEFT,6);readings.add(summary);readings.add(amount);
        JPanel primary=group(FlowLayout.RIGHT,5);primary.add(erase);primary.add(warn);primary.add(details);primary.add(save);
        JPanel result=pane(new BorderLayout(5,0));result.add(readings);result.add(primary,BorderLayout.EAST);
        JPanel lower=pane(new BorderLayout(0,8));lower.add(tools);lower.add(result,BorderLayout.SOUTH);editor.add(lower,BorderLayout.SOUTH);
        JLabel corrected=text("净灰度",12,true,MUTED);corrected.setBorder(new EmptyBorder(0,6,0,8));
        corrected.setToolTipText("扣除本底的积分信号，非归一化比值。单击柱形选中条带");
        rowWB.add(corrected,BorderLayout.WEST);rowWB.add(strip);tools.add(rowWB,"wb");
        channel=button("C1",false,null,this::showChannels);
        auto=button("自动阈值",false,null,()->perform("otsu"));
        entire=button("恢复整图",false,null,()->perform("whole"));
        JPanel threshold=group(FlowLayout.LEFT,6);threshold.add(channel);threshold.add(text("阈值",13,true,INK));
        cutoff.setPreferredSize(new Dimension(76,30));threshold.add(cutoff);
        slider.setBackground(WHITE);slider.setForeground(ACCENT);Blue.slider(slider);
        slider.setToolTipText("滑动预览阈值范围，松手后重新计算颗粒数和面积");
        slider.addChangeListener(e->thresholdChanged());thresholdTimer.setRepeats(false);
        JPanel reset=group(FlowLayout.RIGHT,5);reset.add(auto);reset.add(entire);
        rowIF.add(threshold,BorderLayout.WEST);rowIF.add(slider);rowIF.add(reset,BorderLayout.EAST);
        tools.add(rowIF,"if");
        oldBounds=new Rectangle(d.getBounds());
        Blue.tint(original);advanced.setBackground(WASH);advanced.setOpaque(true);
        JPanel back=group(FlowLayout.LEFT,6);back.setBorder(new EmptyBorder(6,5,1,5));
        back.add(button("返回简洁页",false,"focus",()->guard(()->simple(false))));
        back.add(text("更多工具",13,true,MUTED));advanced.add(back,BorderLayout.NORTH);
        addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){compact();}});
        ready=true;
        simple(true);
    }

    void guard(Runnable r){
        try{r.run();}catch(RuntimeException e){d.fail(e);}
    }
    void message(String text){
        if(text==null||!ready)return;
        status.setForeground(text.startsWith("提示")?WARN:MUTED);
        status.setText(text);status.setToolTipText(text);
    }
    void hint(){
        if(scope){message("拖框圈住一排条带并留少许上下背景，松手重新识别。Esc 取消");return;}
        if(veiled){message("已隐藏标注。点眼睛图标恢复编辑");return;}
        if(bound==null){message("本地分析  ·  图片和选区留在 Fiji");return;}
        if(bound.wbPlaceholder()){message(Analysis.WB_PLACEHOLDER);return;}
        if(nativeEdit.active()){message("正在编辑 Fiji 原图，按 Esc 退出。已完成的拖框会保留");return;}
        if(bound.wb()&&!bound.dividers.isEmpty())message("橙色虚线是建议分界。右击宽框可按线拆开或保留一条"+(bound.gaps.isEmpty()?"":"。带 ? 的空框尚未计量"));
        else if(bound.wb()&&!bound.gaps.isEmpty())message("虚线 ? 为可能的空道或漏带，点击核对。未计入灰度，T 编号按已框条带排序");
        else if(bound.wb())message("框内移动，边角缩放"+(bound.p.rows==1?"，空白处补带，右击拆分或合并":"")+"。滚轮缩放，右键拖动平移");
        else message(bound.cellPlan!=null?"请到更多工具复核整细胞和分合建议":ifBg?"拖动选取背景区域，紫色框标出背景":"拖框限定测量范围，蓝色为阳性区域。滚轮缩放，右键拖动平移");
    }
    void compact(){
        if(!ready)return;
        boolean tight=d.getWidth()<885;
        undo.setText(tight?"":"撤销");nativeButton.setText(tight?"原图":"Fiji 原图");
        erase.setText(tight?"":"删除");connect.setText(d.bridge.running()?(tight?"断开":"断开 DSH"):(tight?"DSH":"连接 DSH"));
        undo.setBorder(new EmptyBorder(6,tight?7:10,6,tight?7:10));
        if(tight)brand.setText("像析");else brand.setText("FijiPilot");
        info();
    }
    boolean pending(){return gesture!=null||slider.getValueIsAdjusting();}
    boolean busy(){return d.batch.active||d.vision.busy||d.boundary.busy||d.personal.busy||d.flow.busy||d.inspector.busy;}
    void editable(){
        if(busy())throw new IllegalStateException("请先完成当前分析任务");
        if(d.inspector.pending()||d.vision.draft!=null||d.pairs.dirty)
            throw new IllegalStateException("请先在更多工具中核定或取消当前修改");
        d.ready();d.noEdits();PixelGuard.check(d.a);
        if(!d.hidden&&!d.nativeLevels().equals(d.lastNative))
            throw new IllegalStateException("请先在更多工具采纳阈值");
    }
    void size(Rectangle b,Dimension minimum){
        d.setMinimumSize(minimum);
        if((d.getExtendedState()&Frame.MAXIMIZED_BOTH)==0)d.setBounds(b);
        d.validate();d.repaint();
    }
    void simple(boolean first){
        if(simple)return;
        if(!first){
            if(busy()||d.inspector.pending()||d.vision.draft!=null||d.pairs.dirty||d.picking)
                throw new IllegalStateException("请先完成分析或处理当前草稿");
            if(d.a!=null){
                d.ready();d.noEdits();
                if(!d.hidden&&!d.nativeLevels().equals(d.lastNative))throw new IllegalStateException("请先采纳当前阈值");
                if(d.editing>=0){d.editing=-1;d.work.deleteRoi();d.selectedBefore="";}
            }else wbMode=d.mode.getSelectedIndex()==1;
            oldBounds=d.getBounds();
        }
        d.tabs.setSelectedIndex(0);
        simple=true;d.setContentPane(this);
        if(original.getParent()!=advanced)advanced.add(original,BorderLayout.CENTER);
        if(smallBounds==null){
            Rectangle s=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            int w=Math.min(1040,s.width-38),h=Math.min(696,s.height-26);
            smallBounds=new Rectangle(s.x+(s.width-w)/2,s.y+(s.height-h)/2,w,h);
        }
        size(smallBounds,new Dimension(714,500));hideWork();
        if(d.a!=null){d.hidden=false;d.draw();sync();}
        else{pages.show(page,"empty");landing.update(wbMode);updateTools();hint();}
        compact();
    }
    void hideWork(){
        if(simple&&d.work!=null&&d.work.getWindow()!=null){
            d.work.getWindow().setVisible(false);
            if(d.a!=null&&d.a.src.getWindow()!=null&&d.a.src.getWindow().isVisible())
                WindowManager.setCurrentWindow(d.a.src.getWindow());
            if(d.isVisible())d.toFront();
        }
    }
    void advanced(int index){
        if(pending())throw new IllegalArgumentException("请先完成当前拖动");
        if(simple){
            nativeEdit.stop();scope=false;veiled=false;ifBg=false;simple=false;
            smallBounds=d.getBounds();d.setContentPane(advanced);size(oldBounds,new Dimension(405,540));
            if(d.a==null)d.mode.setSelectedIndex(wbMode?1:0);
            if(d.work!=null&&d.work.getWindow()!=null){
                d.work.getWindow().setVisible(true);WindowManager.setCurrentWindow(d.work.getWindow());
                d.work.getWindow().toFront();
            }
            d.toFront();
        }
        if(index>=0&&d.tabs.getSelectedIndex()!=index)d.tabs.setSelectedIndex(index);
    }
    void release(){
        if(gesture!=null)gesture.cancel();
        nativeEdit.stop();thresholdTimer.stop();canvas.clear();bound=null;
        selected=-1;scope=veiled=bg=ifBg=false;
    }
    void sync(){
        if(!simple||d.a==null)return;
        if(gesture!=null)gesture.cancel();
        Analysis a=d.a;
        if(bound!=a){
            bound=a;scope=veiled=ifBg=bg=false;selected=BandEdits.count(a)>0?0:-1;
        }
        wbMode=a.wb();
        pages.show(page,"edit");modes.show(tools,wbMode?"wb":"if");
        file.setText(a.sourceName);file.setToolTipText(a.sourceName+"   "+a.gray.getWidth()+" × "+a.gray.getHeight()+
            " px   C"+a.p.channel+"  Z"+a.z+"  T"+a.t);
        int n=BandEdits.count(a);if(n==0)selected=-1;else if(selected>=(bg?2:1)*n||selected<0)selected=0;
        if(!wbMode){
            painting=true;
            try{
                lo=a.gray.getBitDepth()==32?a.gray.getProcessor().getMin():0;
                hi=a.gray.getBitDepth()==8?255:a.gray.getBitDepth()==32?a.gray.getProcessor().getMax():65535;
                // Many cameras store a short occupied range in a 16-bit container.
                // Keep full precision for the final measurement.
                if(a.gray.getBitDepth()==16||a.gray.getBitDepth()==32){
                    ij.process.ImageStatistics stats=a.gray.getRawStatistics();
                    double peak=Math.max(stats.max,a.p.low),floor=Math.min(stats.min,a.p.low);
                    if(peak>floor){lo=Math.max(lo,floor);hi=Math.min(hi,peak);}
                }
                hi=Math.min(a.p.high,Math.max(hi,a.p.low));lo=Math.min(lo,a.p.low);
                double span=hi-lo;
                slider.setMaximum(a.gray.getBitDepth()==32?4096:Math.max(1,(int)Math.round(span)));
                slider.setValue((int)Math.round(slider.getMaximum()*(a.p.low-lo)/Math.max(1e-20,span)));
                slider.setEnabled(span>0&&a.cellPlan==null);cutoff.setText(format(a.p.low));
                channel.setText(channelLabel(a.p.channel));channel.setVisible(channels()>1);
                auto.setEnabled(a.cellPlan==null);entire.setEnabled(a.cellPlan==null&&!a.regions.isEmpty());
            }finally{painting=false;}
        }
        canvas.load(a);updateTools();info();hint();redraw();revalidate();
    }
    void zoomText(){
        zoom.setText(String.format(Locale.ROOT,canvas.z<.1?"%.1f%%":"%.0f%%",100*canvas.z));
        fit.setText(wbMode&&BandEdits.count(d.a)>0&&!canvas.closeUp?"聚焦":"全图");
        fit.setToolTipText("全图与条带区域切换");
    }
    void updateTools(){
        if(!ready)return;
        wb.setSelected(wbMode);fluor.setSelected(!wbMode);
        connect.setSelected(d.bridge.running());connect.setToolTipText(d.bridge.running()?"仅本机连接已开启，点击断开":"启用本机 DSH 连接");
        if(bound==null){compact();return;}
        boolean blot=bound.wb();int n=BandEdits.count(bound);
        scopeButton.setVisible(blot);scopeButton.setSelected(scope);
        nativeButton.setVisible(blot);nativeButton.setSelected(nativeEdit.active());
        if(nativeEdit.active())nativeButton.setToolTipText("结束 Fiji 原图编辑，恢复原有鼠标工具");
        else nativeButton.setToolTipText("临时启用原图窗口拖框，按 Esc 退出");
        eye.setSelected(veiled);eye.setToolTipText(veiled?"显示标注":"隐藏标注");
        undo.setEnabled(!bound.history.isEmpty());erase.setVisible(blot&&bound.p.rows==1);
        erase.setEnabled(!veiled&&selected>=0&&selected<n);
        details.setEnabled(!bound.wbPlaceholder());save.setEnabled(!bound.wbPlaceholder());
        warn.setVisible(!bound.result.warnings.isEmpty());warn.setText("复核 "+bound.result.warnings.size());
        warn.setToolTipText(bound.result.warnings.isEmpty()?null:bound.result.warnings.get(0));
        options.setToolTipText(blot?"识别、背景与尺寸":"背景、计数与阈值");
        zoomText();compact();hint();
    }

    static String format(double n){return n==Math.rint(n)&&Math.abs(n)<1e7?Desk.num(n):String.format(Locale.ROOT,"%.5g",n);}
    static String number(Map<String,String> row,String key){
        try{return BandStrip.compact(Double.parseDouble(row.get(key)));}catch(Exception ex){return "—";}
    }
    void info(){
        Analysis a=bound;if(a==null||a.result==null)return;
        boolean wide=d.getWidth()>=930;
        int n=BandEdits.count(a);
        if(a.wb()){
            if(n==0||selected<0||selected>=2*n){summary.setText("未找到可靠条带");amount.setText("");return;}
            Roi r=a.regions.get(selected);Rectangle b=r.getBounds();
            int k=selected%n;Map<String,String> row=a.result.rows.get(k%a.p.lanes);
            String prefix=k>=a.p.lanes?"reference":"target";
            String metric=selected>=n?"背景均值 "+number(row,prefix+"Background"):"净灰度 "+number(row,prefix+"Net");
            summary.setText(r.getName()+"    "+metric);
            amount.setText("  ·  "+b.width+" × "+b.height+" px"+(wide?"    "+a.p.rows+" 排 · "+a.p.lanes+" 道":""));
            summary.setToolTipText("原始积分 "+row.get(prefix+"RawSum")+"   背景均值 "+row.get(prefix+"Background")+
                "   净灰度 "+row.get(prefix+"Net")+"   "+row.get("status"));
            amount.setToolTipText("左上角 ("+b.x+", "+b.y+")   尺寸 "+b.width+" × "+b.height+" px");
        }else{
            Map<String,String> m=a.result.summary;
            String count=CellAudit.undecided(m)?"待核对":m.get("count");
            summary.setText((a.cellPlan==null?"颗粒 ":"细胞 ")+count+"    阳性面积 "+number(m,"positivePercent")+"%");
            amount.setText(wide?"区域均值 "+number(m,"mean"):"");
            summary.setToolTipText("区域均值 "+m.get("mean")+"   阈值覆盖 "+m.get("thresholdPercent")+"%");
        }
    }
    void redraw(){canvas.repaint();strip.repaint();if(nativeEdit.active())nativeEdit.canvas.repaint();}
    void select(int index){
        if(index<0||index>=(bg?2:1)*BandEdits.count(bound))return;
        selected=index;d.roi.setSelectedIndex(index);updateTools();redraw();
    }
    void changed(int index,String what){
        d.recordChange(what);d.editing=-1;d.selectedBefore="";d.work.deleteRoi();d.hidden=false;
        selected=index;veiled=false;d.refresh();if(selected>=0)d.roi.setSelectedIndex(selected);
    }
    void commit(int k,Rectangle r,boolean stripMode){
        guard(()->{
            editable();BandEdits.valid(d.a,r);
            if(stripMode){scope=false;updateTools();rescan(r,0);return;}
            if(!d.a.wb()){
                int prev=d.revision;d.work.setRoi(new Roi(r));
                d.action(ifBg?"bg":"target");
                if(prev==d.revision){d.work.deleteRoi();return;}
                ifBg=false;hint();return;
            }
            int next=k;
            if(k<0)next=BandEdits.append(d.a,r);else BandEdits.change(d.a,k,r);
            changed(next,k<0?"手工补带":"拖动条带框");
        });
    }
    void rescan(Rectangle area,int polarity){
        editable();
        HorizontalBands.Plan plan=HorizontalBands.find(d.a.gray,area,polarity);
        if(plan==null)throw new IllegalArgumentException("未识别到可靠横带，保留原框。请扩大选区，留出上下背景");
        if(d.a.protectedRegions()&&!d.yes("重新识别会替换当前手工调整。保留撤销记录，继续吗？"))return;
        BandEdits.replace(d.a,plan,area);bg=false;scope=false;changed(0,"横带定位");canvas.fit(true);
    }
    void toggleScope(){
        if(pending())return;
        scope=!scope;veiled=false;updateTools();redraw();canvas.requestFocusInWindow();
    }
    void remove(){
        guard(()->{if(!pending()&&!veiled){editable();int k=BandEdits.remove(d.a,selected);changed(k,"删除条带");}});
    }
    void undo(){
        if(pending())return;
        if(d.a!=null&&!d.a.history.isEmpty())perform("undo");
    }
    boolean key(KeyEvent e){
        int code=e.getKeyCode();
        if(code==KeyEvent.VK_ESCAPE){
            if(gesture!=null)gesture.cancel();else{scope=ifBg=false;nativeEdit.stop();updateTools();redraw();}
            return true;
        }
        if(pending())return code==KeyEvent.VK_Z||code==KeyEvent.VK_DELETE||code==KeyEvent.VK_BACK_SPACE;
        if(code==KeyEvent.VK_Z&&(e.isControlDown()||e.isMetaDown())){undo();return true;}
        if(bound==null||!bound.wb()||veiled||selected<0||e.isControlDown()||e.isAltDown())return false;
        if(code==KeyEvent.VK_DELETE||code==KeyEvent.VK_BACK_SPACE){remove();return true;}
        int dx=code==KeyEvent.VK_LEFT?-1:code==KeyEvent.VK_RIGHT?1:0;
        int dy=code==KeyEvent.VK_UP?-1:code==KeyEvent.VK_DOWN?1:0;
        if(dx==0&&dy==0)return false;
        int step=e.isShiftDown()?5:1;
        Rectangle r=bound.regions.get(selected).getBounds();r.translate(dx*step,dy*step);
        commit(selected,r,false);return true;
    }
    void perform(String id){
        if(pending()){message("请先完成拖动");return;}
        guard(()->{
            if(bound!=null&&!"connect".equals(id)&&!"details".equals(id)){
                if(!"undo".equals(id)&&!"export".equals(id))editable();
                if("export".equals(id))nativeEdit.stop();
            }
            if("details".equals(id)){d.ready();BlueResults.show(this);return;}
            d.action(id);
            if(id.equals("connect"))compact();
            if(id.equals("undo")){veiled=false;updateTools();redraw();}
        });
    }
    void start(String id){
        if(pending())return;
        int prev=d.mode.getSelectedIndex();
        d.sync=true;d.mode.setSelectedIndex(wbMode?1:0);d.sync=false;d.showMode(wbMode);
        int revision=d.revision;d.action(id);
        if(revision==d.revision){
            d.sync=true;d.mode.setSelectedIndex(prev);d.sync=false;d.showMode(prev==1);
            if(bound!=null)wbMode=bound.wb();compact();wb.setSelected(wbMode);fluor.setSelected(!wbMode);
        }
    }
    void chooseMode(boolean next){
        if(pending()||wbMode==next)return;
        wbMode=next;
        if(bound!=null){
            // Switch the mode of the bound source, never an unrelated image
            // that happens to be frontmost.
            if(bound.src.getWindow()!=null&&bound.src.getWindow().isDisplayable())WindowManager.setCurrentWindow(bound.src.getWindow());
            else{wbMode=bound.wb();message("原图窗口已关闭，请先换图");return;}
            start("bind");
        }else{landing.update(next);updateTools();hint();}
    }
    int channels(){return bound.src.getBitDepth()==24?3:bound.src.getNChannels();}
    String channelLabel(int c){return bound.src.getBitDepth()==24?new String[]{"","R","G","B"}[c]:"C"+c;}
    double thresholdValue(){
        double v=lo+(hi-lo)*slider.getValue()/slider.getMaximum();
        return bound.gray.getBitDepth()==32?v:Math.round(v);
    }
    void previewThreshold(){
        if(bound!=null&&!bound.wb()&&slider.getValueIsAdjusting())canvas.tintMask(thresholdValue());
    }
    void thresholdChanged(){
        if(painting||bound==null||bound.wb()||!simple)return;
        double v=thresholdValue();
        cutoff.setText(format(v));veiled=false;
        if(slider.getValueIsAdjusting()){
            if(!thresholdTimer.isRunning())thresholdTimer.start();
            message("蓝色预览阈值范围，松手后按面积和分水岭设置重新计数");return;
        }
        thresholdTimer.stop();
        try{
            editable();d.low.setText(Desk.num(v));d.threshold.setSelectedIndex(1);d.capture("capture");
            canvas.tintMask(Double.NaN);updateTools();
        }catch(RuntimeException error){
            if(d.a==bound){d.refresh();}d.fail(error);
        }
    }

    JPopupMenu menu(){
        JPopupMenu m=new JPopupMenu();m.setBackground(WHITE);m.setBorder(BorderFactory.createLineBorder(LINE));return m;
    }
    JMenuItem option(JPopupMenu m,String name,Runnable r){
        JMenuItem i=new JMenuItem(name);i.setFont(font(13,false));i.setForeground(INK);i.setBackground(WHITE);
        i.setBorder(new EmptyBorder(8,12,8,16));
        i.addActionListener(e->{if(!pending())guard(r);});m.add(i);return i;
    }
    void verifyMenu(int revision){
        if(!simple||d.revision!=revision||bound!=d.a)throw new IllegalStateException("预览已更新，请重新选择");
        editable();
    }
    void gapAt(MouseEvent e,double x,double y){
        for(Rectangle hint:bound.gaps)if(hint.contains(x,y)){
            int revision=d.revision;
            JPopupMenu m=menu();
            option(m,"有条带，加入测量",()->{
                verifyMenu(revision);int k=BandEdits.append(bound,hint);changed(k,"确认补带");
            });
            option(m,"不测此处",()->{
                verifyMenu(revision);BandEdits.dismiss(bound,hint);changed(selected,"忽略本图候选");
            });
            m.show(e.getComponent(),e.getX(),e.getY());return;
        }
    }
    void context(MouseEvent e,int k,int seam){
        final int revision=d.revision,n=BandEdits.count(bound);
        if(bound.p.rows!=1||k<0||k>=n)return;
        Rectangle r=bound.regions.get(k).getBounds();JPopupMenu m=menu();
        final int[] cuts=bound.dividers.get(k);
        if(cuts!=null){
            option(m,"按虚线拆成 "+(cuts.length+1)+" 条",()->{
                verifyMenu(revision);BandEdits.split(bound,k,cuts);changed(k,"按建议拆开条带");
            });
            option(m,"保留为一条",()->{
                verifyMenu(revision);BandEdits.keep(bound,k);changed(k,"保留宽框");
            });m.addSeparator();
        }
        option(m,"在此拆开 T"+(k+1),()->{
            verifyMenu(revision);BandEdits.split(bound,k,seam);changed(k,"拆开条带");
        }).setEnabled(seam-r.x>=2&&r.x+r.width-seam>=2&&n<128);
        if(k>0)option(m,"与左侧 T"+k+" 合并",()->{
            verifyMenu(revision);BandEdits.merge(bound,k-1);changed(k-1,"合并条带");
        });
        if(k+1<n)option(m,"与右侧 T"+(k+2)+" 合并",()->{
            verifyMenu(revision);BandEdits.merge(bound,k);changed(k,"合并条带");
        });
        m.addSeparator();
        option(m,"删除 T"+(k+1),()->{
            verifyMenu(revision);int after=BandEdits.remove(bound,k);changed(after,"删除条带");
        });
        m.show(e.getComponent(),e.getX(),e.getY());
    }
    void showImages(){
        JPopupMenu m=menu();
        option(m,"用 Fiji 当前图",()->start("bind"));
        option(m,"打开图片…",()->start("open"));
        option(m,"试用示例图",()->start("demo"));m.show(swap,0,swap.getHeight()+3);
    }
    void showChannels(){
        JPopupMenu m=menu();
        for(int i=1;i<=Math.min(channels(),64);i++){
            final int c=i;option(m,channelLabel(c),()->{
                if(c==bound.p.channel)return;
                d.channel.setText(""+c);d.action("channel");d.channel.setText(""+d.a.p.channel);
            }).setEnabled(c!=bound.p.channel);
        }
        m.show(channel,0,channel.getHeight()+3);
    }
    void showOptions(){
        if(bound==null)return;
        JPopupMenu m=menu();
        if(bound.wb()){
            int n=BandEdits.count(bound);
            option(m,"重新识别全图",()->rescan(null,0));
            option(m,"按"+(bound.p.dark?"亮带":"暗带")+"重新识别",()->rescan(null,bound.p.dark?1:-1));
            option(m,bg?"隐藏背景框":"显示并调整背景框",this::toggleBackground).setEnabled(n>0);
            if(bg&&selected>=n&&bound.locked.contains(selected))option(m,"恢复自动背景",()->{
                editable();BandEdits.unlockBackground(bound,selected);changed(selected,"恢复自动背景");
            });
            option(m,"按所选框统一尺寸",()->{
                editable();BandEdits.uniform(bound,selected);changed(selected,"统一框尺寸");
            }).setEnabled(selected>=0&&selected<n);
            m.addSeparator();
            option(m,"整膜与多排分析…",()->{nativeEdit.stop();d.action("membrane");});
        }else{
            if(bound.cellPlan==null){
                option(m,ifBg?"改为选测量区域":"绘制背景区域",()->{ifBg=!ifBg;veiled=false;updateTools();redraw();});
                if(bound.p.background)option(m,"移除背景区域",()->perform("nobg"));
                option(m,"比较三种自动阈值",()->{advanced(0);d.action("compare");});
            }
            option(m,"计数复核与拆分…",()->advanced(d.tabs.indexOfComponent(d.inspector.page)));
        }
        option(m,"模板与批量…",()->advanced(1));
        m.show(options,options.getWidth()-m.getPreferredSize().width,options.getHeight()+3);
    }
    void toggleBackground(){
        int n=BandEdits.count(bound);
        if(n==0||pending())return;
        bg=!bg;veiled=scope=false;
        if(!bg&&selected>=n)selected-=n;
        updateTools();redraw();if(canvas.closeUp&&canvas.autoFit)canvas.fit(true);
    }
    void warnings(){
        if(bound==null)return;
        JTextArea text=new JTextArea();
        text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);
        text.setMargin(new Insets(12,12,12,12));text.setFont(font(14,false));text.setForeground(INK);
        int count=0;for(String item:bound.result.warnings)text.append(++count+"    "+item+"\n\n");
        text.setCaretPosition(0);
        JScrollPane s=new JScrollPane(text);s.setPreferredSize(new Dimension(Math.min(d.getWidth()-120,516),Math.min(320,count*54+51)));
        if(BandEdits.count(bound)>0&&!bg){
            int revision=d.revision;
            int response=JOptionPane.showOptionDialog(d,s,"请按原图复核",JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE,null,new String[]{"显示背景框","返回图像"},"返回图像");
            if(response==0&&revision==d.revision&&!bg)toggleBackground();
        }else JOptionPane.showMessageDialog(d,s,"请按原图复核",JOptionPane.PLAIN_MESSAGE);
    }
}
