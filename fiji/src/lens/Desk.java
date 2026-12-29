package lens;

import ij.*;
import ij.gui.*;
import ij.process.*;
import ij.plugin.frame.RoiManager;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.event.*;

public final class Desk extends Controls implements CommandListener,RoiListener {
    private static Desk current;
    final PersonalLibrary library=new PersonalLibrary();
    final Bridge bridge=new Bridge(this);
    final Batch batch=new Batch(this);
    final Advice advice=new Advice(this);
    final Teacher teacher=new Teacher();
    final VisionPanel vision=new VisionPanel(this);
    final FlowPanel flow=new FlowPanel(this);
    boolean picking=false;
    Roi positiveSample,negativeSample;
    Analysis a;
    ImagePlus work;
    boolean sync,recording,hidden;
    final ReviewUI inspector=new ReviewUI(this);
    WholeBlotPanel blotWindow;
    final ExperimentPanel personal=new ExperimentPanel(this);
    final BoundaryPanel boundary=new BoundaryPanel(this);
    final PairPanel pairs=new PairPanel(this);
    // Start each newly opened assistant in a separate revision range. A stale DSH
    // draft must not match the first revision after Fiji restarts.
    int revision=new java.security.SecureRandom().nextInt(1<<30),editing=-1,demoSeed=21;
    String selectedBefore="",lastNative="",lastLog="";
    final javax.swing.Timer tick=new javax.swing.Timer(450,e->observe());
    static String message(Throwable e){return e.getMessage()!=null?e.getMessage():e.getClass().getSimpleName();}
    public static void open(){
        if(current==null||!current.isDisplayable())current=new Desk();
        current.setVisible(true);current.setState(NORMAL);current.toFront();
    }
    Desk(){
        IJ.register(Desk.class);
        navigation();
        Executer.addCommandListener(this);Roi.addRoiListener(this);
        tick.start();
        addWindowListener(new WindowAdapter(){
            public void windowClosing(WindowEvent e){
                if(inspector.pending()&&!yes("点选轮廓还未采纳。放弃预览并关闭？"))return;
                if(batch.active&&!yes("关闭后将停止当前任务。已导出的结果会保留，是否关闭？"))return;
                shutdown();
            }
        });
        mode.addActionListener(e->{if(!sync){
            showMode(mode.getSelectedIndex()==1);
            if(a!=null&&a.wb()!=(mode.getSelectedIndex()==1))say("已选择新模式，点「用当前图」重新绑定");
        }});
        quick.addActionListener(e->action("quick"));
        tick.addActionListener(e->advice.pulse());
        tabs.addChangeListener(e->{
            if(tabs.getSelectedIndex()==3)lessonStatus();
            tabs.setMaximumSize(new java.awt.Dimension(2000,tabs.getSelectedComponent()==inspector.page?662:570));
            if(a!=null&&!sync&&!batch.busy&&work!=null&&nativeLevels().equals(lastNative))draw();
        });
        slider.addChangeListener(e->{
            if(a==null||a.wb()||sync||hidden||batch.busy||flow.busy||vision.busy||personal.busy||boundary.busy)return;
            double bottom=a.gray.getBitDepth()==32?a.gray.getProcessor().getMin():0;
            double top=a.gray.getBitDepth()==32?a.gray.getProcessor().getMax():a.gray.getBitDepth()==8?255:65535;
            double v=bottom+(top-bottom)*slider.getValue()/1000.0;
            if(a.gray.getBitDepth()!=32)v=Math.round(v);
            low.setText(num(v));threshold.setSelectedIndex(1);
            if(slider.getValueIsAdjusting()&&work!=null&&v<=a.p.high){
                work.getProcessor().setThreshold(v,a.p.high,ImageProcessor.RED_LUT);work.updateAndDraw();
            }else if(!slider.getValueIsAdjusting())action("capture");
        });
        threshold.addActionListener(e->{
            if(!sync&&a!=null&&!a.wb()&&!batch.busy&&!flow.busy&&!vision.busy&&!personal.busy&&!boundary.busy&&
               (threshold.getSelectedIndex()==0||threshold.getSelectedIndex()>=3))action("algorithm");
        });
        buttons.get("original").setToolTipText("切换原始灰度和平面标注");
        quick.setText("");quick.setBorder(BorderFactory.createTitledBorder("输入指令，回车本地解析"));
        report.setText("① 在 Fiji 打开图，点「用当前图」\n② 在工作副本绘制选区，确认后再导出\n③ 从「助手」启用 DSH，或本地解析指令");
        setLocation(Math.max(0,GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width-getWidth()-30),8);
        buttons.get("next").setEnabled(false);buttons.get("fileNext").setEnabled(false);
        phase.setText("先选 IF 或 WB，再绑定图像");showMode(false);
    }
    void shutdown(){
        tick.stop();batch.stop();bridge.stop();Executer.removeCommandListener(this);Roi.removeRoiListener(this);closeWork();dispose();
    }
    void showMode(boolean wb){((CardLayout)cards.getLayout()).show(cards,wb?"WB":"IF");}
    private static final String LINK_WAIT="请在本机 DSH 像析中刷新连接";
    void acknowledged(){
        if(LINK_WAIT.equals(phase.getText()))say("已收到本机 DSH 请求 · 可在 Fiji 继续操作");
    }
    void say(String s){phase.setText(s);phase.setToolTipText(s);}
    void fail(Throwable t){say("提示 · "+message(t));if(tabs.getSelectedIndex()==2)advice.append("提示 · "+message(t));else if(tabs.getSelectedComponent()==personal.page)personal.help.setText(message(t));else if(boundary.visible())boundary.status.setText(message(t));else if(tabs.getSelectedComponent()==inspector.page)inspector.guide.setText(message(t));else report.setText(message(t));}
    boolean yes(String question){return JOptionPane.showConfirmDialog(this,question,"FijiPilot",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;}
    static String meanText(double value,int decimals,boolean floating){
        return String.format(java.util.Locale.ROOT,floating?"%.7g":"%."+decimals+"f",value);
    }
    static String num(double n){return Math.abs(n)<9e18&&n==(long)n?Long.toString((long)n):Double.toString(n);}
    static int integer(JTextField text){return Integer.parseInt(text.getText().trim());}
    static double real(JTextField text){return Double.parseDouble(text.getText().trim());}
    static String fingerprint(Roi r){
        if(r==null)return "";
        return r.getType()+":"+r.getBounds()+":"+Arrays.hashCode(ij.io.RoiEncoder.saveAsByteArray(r));
    }
    void closeWork(){
        if(work!=null&&work.getWindow()!=null){work.changes=false;work.close();}work=null;
    }
    void bind(ImagePlus im,Params p){
        if(im==null||im==work)throw new IllegalArgumentException("请选中 Fiji 原图或使用合成示例");
        if(p.mode.equals("IF")&&im.getBitDepth()!=24&&im.getC()==p.channel&&
            im.getProcessor().isThreshold()&&p.expectedBits==0&&p.threshold.equals("otsu")){
            p.low=im.getProcessor().getMinThreshold();p.high=im.getProcessor().getMaxThreshold();p.threshold="fixed";
        }
        Analysis next=new Analysis(im,p,null);
        if(!next.wb()&&im.getRoi()!=null&&im.getRoi().isArea()){
            next.capture(0,im.getRoi());if(p.automatic()||p.threshold.equals("review"))next.autoThreshold();next.compute();
        }
        view(next);
    }
    Params fresh(boolean wb){
        Params p=new Params();p.mode=wb?"WB":"IF";p.review=wb?"all":"errors";return p;
    }
    void demo(boolean wb){
        ImagePlus im=wb?Samples.make(true,7):Samples.paired(7);im.show();bind(im,fresh(wb));
    }
    void view(Analysis state){
        if(recording&&a!=null&&a!=state&&!batch.active)collect();
        closeWork();a=state;inspector.reset();boundary.reset();clearSamples();vision.onView();flow.onView();picking=false;hidden=false;editing=-1;lastNative="";selectedBefore="";
        work=a.gray.duplicate();work.setTitle("FijiPilot • "+a.src.getTitle()+" • C"+a.p.channel);
        work.getProcessor().resetMinAndMax();work.show();
        if(work.getWindow()!=null){
            Rectangle space=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            // Fit only the disposable working copy. Keep the original window and its LUT untouched.
            for(int n=0;n<8&&(work.getWindow().getWidth()+getWidth()+28>space.width||
                    work.getWindow().getHeight()+85>space.height);n++){
                ImageCanvas canvas=work.getCanvas();double before=canvas.getMagnification();
                canvas.zoomOut(canvas.getWidth()/2,canvas.getHeight()/2);
                if(canvas.getMagnification()>=before)break;
            }
            int x=space.x+Math.max(0,(space.width-getWidth()-work.getWindow().getWidth())/2);
            work.getWindow().setLocation(x,space.y+Math.max(65,(space.height-work.getWindow().getHeight())/2));
        }
        work.getCanvas().addMouseListener(new MouseAdapter(){
            public void mouseReleased(MouseEvent e){
                if(!picking||batch.busy||work==null||e.getComponent()!=work.getCanvas())return;
                int x=work.getCanvas().offScreenX(e.getX()),y=work.getCanvas().offScreenY(e.getY());
                ImagePlus source=work;picking=false;
                SwingUtilities.invokeLater(()->{if(work==source&&!batch.busy)pickAt(x,y);});
            }
        });
        if(recording)a.events.add("继续记录本图");tabs.setSelectedIndex(0);refresh();
        if(a.advisory!=null)boundary.restore(a);
    }
    String nativeLevels(){
        if(work==null)return "";ImageProcessor ip=work.getProcessor();
        if(ip==null||!ip.isThreshold())return "";
        return ip.getMinThreshold()+".."+ip.getMaxThreshold();
    }
    void draw(){
        sync=true;
        try{
            if(work!=null&&work.getWindow()!=null){
                if(!a.wb()){
                    if(hidden||a.cellPlan!=null||boundary.visible()||vision.visible()||tabs.getSelectedComponent()==inspector.page&&!inspector.red.isSelected())work.getProcessor().resetThreshold();
                    else work.getProcessor().setThreshold(a.p.low,a.p.high,ImageProcessor.RED_LUT);
                }
                Overlay marks=hidden?null:vision.visible()?new Overlay():a.overlay();
                if(!hidden&&vision.visible())vision.paint(marks);
                else if(!hidden){
                    if(tabs.getSelectedComponent()==vision.page&&vision.cues.isSelected()&&a.vision!=null&&a.reviewInfo!=null)
                        ReviewNotes.paint(marks,a.reviewInfo.zones,vision.focus,work.getWidth(),work.getHeight());
                    inspector.paint(marks);boundary.paint(marks);
                    sampleOutline(marks,positiveSample,new Color(40,230,105),"Positive");
                    sampleOutline(marks,negativeSample,new Color(245,177,35),"Negative");
                }
                work.setOverlay(marks);work.updateAndDraw();lastNative=nativeLevels();
            }
            buttons.get("mask").setEnabled(!a.wb());
            buttons.get("original").setText(hidden?"恢复标注":"隐藏标注");
        }finally{sync=false;}
    }
    void refresh(){
        revision++;sync=true;
        try{
            Params p=a.p;mode.setSelectedIndex(a.wb()?1:0);showMode(a.wb());channel.setText(""+p.channel);structure.setText(""+p.structureChannel);
            title.setText(p.mode+"   /   "+a.src.getTitle()+"   ·   C"+p.channel+"  Z"+a.z+"  T"+a.t);title.setToolTipText(title.getText());
            low.setText(num(p.low));high.setText(num(p.high));minimum.setText(num(p.minArea));
            units.setSelected(p.physical);edges.setSelected(p.excludeEdge);watershed.setSelected(p.watershed);splitTouching.setSelected(p.splitTouching);dense.setSelected(p.dense);inspector.update();boundary.update();pairs.update();
            boolean ordinary=a.cellPlan==null;
            for(java.awt.Component control:new java.awt.Component[]{slider,threshold,low,high,minimum,units,edges,structure,watershed,splitTouching,dense,region,inspector.red})
                control.setEnabled(ordinary);
            for(String key:new String[]{"foreground","compare","native","whole","target","manager","bg","nobg","plus","minus","refine","capture"})
                buttons.get(key).setEnabled(ordinary);
            hint.setText(ordinary?"阈值与选区设置":"核引导 · 通过工作流复用");
            double bottom=p.expectedBits==32?a.gray.getProcessor().getMin():0;
            double top=p.expectedBits==32?a.gray.getProcessor().getMax():p.expectedBits==8?255:65535;
            slider.setValue((int)Math.round(1000*(p.low-bottom)/Math.max(1e-10,top-bottom)));
            lanes.setText(""+p.lanes);width.setText(""+p.boxW);height.setText(""+p.boxH);gap.setText(""+p.gap);
            autoBands.setSelected(p.autoBands);ref.setSelected(p.rows==2);dark.setSelected(p.dark);fullReview.setSelected("all".equals(p.review));
            threshold.setSelectedIndex(Arrays.asList("otsu","fixed","review","triangle","li").indexOf(p.threshold));
            region.setSelectedIndex(Arrays.asList("full","manual","fixed","auto").indexOf(p.region));
            int idx=roi.getSelectedIndex();roi.removeAllItems();for(Roi r:a.regions)roi.addItem(r.getName());
            if(idx>=0&&idx<roi.getItemCount())roi.setSelectedIndex(idx);
            Map<String,String> m=a.result.summary;
            hint.setText(a.wb()?(p.autoBands?"逐图估计泳道和框尺寸 · 需复核":"固定框尺寸 · 每图重新识别位置和背景"):"C"+p.channel+"  /  "+threshold.getSelectedItem()+"  /  "+region.getSelectedItem());
            if(a.cellPlan!=null)hint.setText(a.cellPlan.membrane?(p.expectedBits==32?"膜定位用副本 · 原始 32 位定量":"亮膜整细胞 · 通过工作流复用"):p.expectedBits==32?(a.cellPlan.compact?"核":"核与标记")+"定位用副本 · 原始 32 位定量":a.cellPlan.compact?"核与核周估计 · 通过工作流复用":"核引导整细胞 · 通过工作流复用");
            String msg=a.wb()?"泳道  "+p.lanes+"     条带排数  "+p.rows+"    锁定框  "+a.locked.size()+
                   "\n"+(p.rows==2?"目标 / 内参   "+m.get("ratios"):"点击「明细表」查看各泳道净灰度"):
                   "颗粒  "+m.get("count")+"   过滤后面积率  "+shortn(m,"positivePercent")+"%\n阈值面积率  "+shortn(m,"thresholdPercent")+"%   全区均值  "+shortn(m,"mean")+
                   "\n阳性面积  "+shortn(m,"positiveArea")+" "+m.get("areaUnit")+"    小颗粒排除  "+m.get("removedSmall");
            if(a.cellPlan!=null)msg=(a.cellPlan.smart?CellPlan.explain(a.result.summary):a.cellOutput.summary.containsKey("seedFallback")?"已回退原核引导":a.cellPlan.label())+(a.cellPlan.compact?"\n候选区域 ":"\n整细胞 ")+m.get("count")+" 个   覆盖率 "+shortn(m,"positivePercent")+"%   区内均值 "+shortn(m,"positiveMean")+"   测量 C"+p.channel;
            if(CellAudit.undecided(m))msg=CellPlan.explain(m)+"\n计数未定 · 覆盖率及细胞均值留空 · 测量 C"+p.channel;
            if(a.wbPlaceholder()){msg="尚未建立 WB 测量框";hint.setText("占位框 · 请手动设置框或在副本移动后采纳");}
            if(!a.result.warnings.isEmpty())msg+="\n需复核 · "+String.join(" / ",a.result.warnings);
            report.setText(msg);report.setCaretPosition(0);log.setText(String.join("\n",a.events));log.setCaretPosition(log.getText().length());
            say(a.result.warnings.isEmpty()?"预览已更新 · 原图未修改":"请复核 "+a.result.warnings.size()+" 项，见测量摘要");
        }finally{sync=false;}
        draw();flow.watch();
    }
    static String shortn(Map<String,String> m,String k){
        try{return String.format(Locale.ROOT,"%.3f",Double.parseDouble(m.get(k)));}catch(Exception e){return "—";}
    }
    void ready(){
        if(a==null)throw new IllegalStateException("先绑定 Fiji 图片或打开合成示例");
        if(a.wb()!=(mode.getSelectedIndex()==1))throw new IllegalStateException("模式已改变，请先用当前图重新绑定");
        if(work==null||work.getWindow()==null)throw new IllegalStateException("副本已关闭，点击「用当前图」重建工作图");
        if(work.changes||!PixelGuard.same(a.gray,work))
            throw new IllegalStateException("工作图像已改写，请重新绑定原图。调节阈值不需要 Apply");
        if(work.getRoi()!=null&&work.getRoi().getState()!=Roi.NORMAL)throw new IllegalStateException("请先完成当前选区");
    }
    public String commandExecuting(String command){
        if(recording&&a!=null&&WindowManager.getCurrentImage()==work){
            Analysis target=a;
            SwingUtilities.invokeLater(()->{if(a==target&&recording)note("菜单（仅记录） "+command);});
        }
        return command;
    }
    public void roiModified(ImagePlus im,int kind){
        if(im!=null&&im==work&&inspector.pending()&&(kind==COMPLETED||kind==MODIFIED||kind==MOVED||kind==DELETED))
            SwingUtilities.invokeLater(()->{if(im==work&&inspector.pending())inspector.inset.showEdit();});
        if(recording&&!sync&&im==work&&im!=null&&(kind==COMPLETED||kind==MODIFIED||kind==MOVED||kind==DELETED)){
            SwingUtilities.invokeLater(()->{if(recording&&im==work&&!sync)
                note(im.getRoi()==null?"清除活动选区":"当前选区 "+im.getRoi().getBounds());});
        }
    }
    void note(String msg){
        if(a==null||batch.busy||msg.equals(lastLog))return;
        lastLog=msg;a.events.add(msg);log.append("\n"+msg);
        log.setCaretPosition(log.getText().length());
    }
    void recordChange(String source){
        if(!recording||a.history.isEmpty())return;
        Params old=a.history.getLast().p;
        StringJoiner changes=new StringJoiner("，");
        Map<String,String> names=new LinkedHashMap<>(Advice.labels);
        names.put("review","复核");names.put("autoBands","逐图估计");names.put("region","范围");
        names.put("pair","同区双通道");names.put("splitTouching","粘连核");names.put("dense","密集核");names.put("structureChannel","结构通道");names.put("background","背景");
        try{
            for(java.lang.reflect.Field field:Params.class.getFields()){
                String key=field.getName();
                if(!names.containsKey(key))continue;
                Object from=field.get(old),to=field.get(a.p);
                if(!Objects.equals(from,to))changes.add(names.get(key)+" "+Advice.display(key,""+from)+" → "+Advice.display(key,""+to));
            }
        }catch(IllegalAccessException e){throw new IllegalStateException(e);}
        if(changes.length()>0)note("采纳 · "+source+"  "+changes);
    }
    void observe(){
        if(a==null||sync||batch.busy||flow.busy||vision.busy||boundary.busy||personal.busy||vision.visible()||work==null||hidden||slider.getValueIsAdjusting()||work.getWindow()==null)return;
        if(!a.wb()&&!nativeLevels().equals(lastNative)){
            lastNative=nativeLevels();
            if(lastNative.isEmpty()){say("阈值已重置，请重新设置后采纳");return;}
            if(work.changes||work.getBitDepth()!=a.gray.getBitDepth()){say("副本已改写，请重新绑定");return;}
            sync=true;
            try{
                low.setText(num(work.getProcessor().getMinThreshold()));high.setText(num(work.getProcessor().getMaxThreshold()));
                threshold.setSelectedIndex(1);
            }finally{sync=false;}
            try{capture("levels");}catch(Exception e){fail(e);}
        }
    }
    void applyFields(Params p){
        p.review=fullReview.isSelected()?"all":"errors";
        if(a.wb()){
            p.autoBands=autoBands.isSelected();p.lanes=integer(lanes);p.rows=ref.isSelected()?2:1;
            p.boxW=integer(width);p.boxH=integer(height);p.gap=integer(gap);p.dark=dark.isSelected();
        }else{
            p.structureChannel=integer(structure);p.minArea=real(minimum);p.physical=units.isSelected();p.watershed=watershed.isSelected();p.splitTouching=p.watershed&&splitTouching.isSelected();p.dense=p.splitTouching&&dense.isSelected();p.excludeEdge=edges.isSelected();
            p.region=new String[]{"full","manual","fixed","auto"}[region.getSelectedIndex()];
            p.threshold=new String[]{"otsu","fixed","review","triangle","li"}[threshold.getSelectedIndex()];
            if(!hidden&&!nativeLevels().isEmpty()&&!nativeLevels().equals(lastNative)){
                p.low=work.getProcessor().getMinThreshold();p.high=work.getProcessor().getMaxThreshold();
                p.threshold="fixed";
            }else{p.low=real(low);p.high=real(high);}
            if((p.automatic()||"review".equals(p.threshold))&&(a.p.low!=p.low||a.p.high!=p.high))p.threshold="fixed";
            if(a.p.expectedBits==8&&p.threshold.equals("fixed")&&(p.high>255||p.low<0)||
               a.p.expectedBits==16&&p.threshold.equals("fixed")&&(p.high>65535||p.low<0))
                throw new IllegalArgumentException("固定阈值超出了当前位深，请检查上下限");
        }
    }
    void capture(String what){
        ready();Params p=a.p.copy();applyFields(p);
        boolean wb=a.wb();Roi r=work.getRoi();
        if(!wb&&p.region.equals("auto")&&a.p.region.equals("auto")&&p.structureChannel!=a.p.structureChannel&&!what.equals("whole"))
            throw new IllegalArgumentException("更换结构通道后，请点「预选前景」重新定位");
        boolean direction=p.dark!=a.p.dark;
        boolean enteringAuto=!wb&&"auto".equals(p.region)&&!"auto".equals(a.p.region);
        boolean enteringReview=!wb&&"review".equals(p.threshold)&&!"review".equals(a.p.threshold);
        if(enteringAuto&&!what.equals("whole")&&(!a.regions.isEmpty()||r!=null||what.equals("minus")||what.equals("plus")))
            throw new IllegalArgumentException("已有选区。请点「预选前景」确认后重新定位，或保留手绘规则");
        if(what.equals("resize")){
            if(r==null||r.getType()!=Roi.RECTANGLE)throw new IllegalArgumentException("先画一个矩形条带框");
            p.boxW=r.getBounds().width;p.boxH=r.getBounds().height;
        }
        boolean geometry=p.boxH!=a.p.boxH||p.boxW!=a.p.boxW||p.lanes!=a.p.lanes||p.rows!=a.p.rows;
        boolean active=r!=null&&!selectedBefore.equals(fingerprint(r))&&!what.equals("levels");
        if(a.cellPlan!=null){
            if(what.equals("capture")&&!active&&!dirty()&&nativeLevels().equals(lastNative))return;
            throw new IllegalArgumentException("核引导请在计数复核页分合。切换分析规则请导出后重新绑定原图");
        }
        if(what.equals("capture")&&!active&&!dirty()&&nativeLevels().equals(lastNative)&&!hidden){
            if(r!=null){editing=-1;selectedBefore="";work.deleteRoi();}
            return;
        }
        if(wb&&geometry&&!a.locked.isEmpty()&&!yes("改变框尺寸或泳道数会重建选框并解除本图手工锁定，继续吗？"))
            throw new IllegalStateException("已取消重建，原框保留");
        p.validate();a.saveUndo();
        try{
            assign(a.p,p);
            if(wb){
                if(geometry){a.locked.clear();a.rowMoved.clear();a.regions.clear();a.detect();}
                if(active&&!geometry&&editing<0&&!what.equals("resize"))
                    throw new IllegalArgumentException("请先点「编辑该框」绑定泳道，再拖动选框；也可用「照此框统一尺寸」");
                if(active&&!geometry&&editing>=0)move(editing,r);
                if(what.equals("resize"))a.capture(Math.max(0,roi.getSelectedIndex()),r);
                if(what.equals("unlock")){a.locked.remove(roi.getSelectedIndex());a.rowMoved.remove(roi.getSelectedIndex());}
                if((direction||what.equals("detect"))&&!geometry)a.detect();
            }else{
                if(what.equals("whole")){
                    a.regions.clear();a.locked.clear();a.vision=null;a.visionScoped=false;a.p.region="full";a.p.background=false;
                }else if(what.equals("nobg")){
                    if(a.regions.size()>1)a.regions.remove(1);a.locked.remove(1);a.p.background=false;
                }else if(what.equals("plus")||what.equals("minus")){
                    a.checkRoi(r);
                    if(a.regions.isEmpty()&&!what.equals("minus"))throw new IllegalArgumentException("先取手绘区或预选前景，然后再添加区域");
                    Roi base=a.regions.isEmpty()?new Roi(0,0,a.gray.getWidth(),a.gray.getHeight()):a.regions.get(0);
                    ShapeRoi original=new ShapeRoi((Roi)base.clone()),shape=new ShapeRoi((Roi)r.clone());
                    Roi combined=what.equals("plus")?original.or(shape):original.not(shape);
                    a.capture(0,combined);a.p.region=p.region.equals("full")?"manual":p.region;
                    a.events.add(what.equals("plus")?"纳入手绘区域":"排除手绘区域");
                }else if(active||what.equals("bg")||what.equals("target")){
                    a.capture(what.equals("bg")?1:0,r);
                    if(!what.equals("bg")&&what.equals("target")){a.vision=null;a.visionScoped=false;}
                    if(p.region.equals("fixed")||p.region.equals("auto"))a.p.region=p.region;
                }else if(!a.regions.isEmpty()&&a.p.region.equals("full")&&
                    (a.regions.get(0).getType()!=Roi.RECTANGLE||a.regions.get(0).getCornerDiameter()!=0||!a.regions.get(0).getBounds().equals(new Rectangle(0,0,a.gray.getWidth(),a.gray.getHeight()))))
                    throw new IllegalArgumentException("要移除已有分析区域，请点击「恢复整图」");
                if(!a.p.region.equals("manual")){a.vision=null;a.visionScoped=false;}
                if(what.equals("otsu"))a.p.threshold="otsu";
                if(what.equals("algorithm"))a.p.threshold=new String[]{"otsu","fixed","review","triangle","li"}[threshold.getSelectedIndex()];
                if(a.p.region.equals("auto")&&(a.regions.isEmpty()||!a.locked.contains(0)&&!"Foreground".equals(a.regions.get(0).getName())))a.propose();
                boolean changedArea=enteringAuto||active&&!what.equals("bg")||Arrays.asList("plus","minus","whole","target").contains(what);
                if(a.p.automatic()||a.p.threshold.equals("review")&&(enteringReview||changedArea))a.autoThreshold();
                if(a.p.region.equals("fixed")&&a.regions.isEmpty())throw new IllegalArgumentException("请先手绘要复用的区域");
            }
            a.compute();
        }catch(RuntimeException e){a.undo();throw e;}
        if(!what.equals("levels")){editing=-1;selectedBefore="";work.deleteRoi();}
        if(recording)recordChange(buttons.containsKey(what)?buttons.get(what).getText():
            what.equals("levels")?"原生阈值":what.equals("algorithm")?"更换算法":"手动调整");
        hidden=false;refresh();
    }
    static void assign(Params to,Params from){
        try{for(java.lang.reflect.Field f:Params.class.getFields())f.set(to,f.get(from));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    void edit(){
        ready();if(!a.wb())return;
        int j=roi.getSelectedIndex();
        if(editing>=0&&work.getRoi()!=null&&!selectedBefore.equals(fingerprint(work.getRoi())))capture("capture");
        editing=j;work.setRoi((Roi)a.regions.get(j).clone());
        selectedBefore=fingerprint(work.getRoi());work.getWindow().toFront();
        say("拖动 "+a.regions.get(j).getName()+" 后点击「采纳并重算」");
    }
    void details(){
        ready();if(a.wbPlaceholder())throw new IllegalStateException(Analysis.WB_PLACEHOLDER);
        List<Map<String,String>> rows=a.result.rows;
        if(rows.isEmpty()){say("本图没有符合条件的对象");return;}
        String[] keys=rows.get(0).keySet().toArray(new String[0]);
        Object[][] cells=new Object[rows.size()][keys.length];
        for(int i=0;i<rows.size();i++)for(int j=0;j<keys.length;j++)cells[i][j]=rows.get(i).get(keys[j]);
        JTable table=new JTable(cells,keys){public boolean isCellEditable(int row,int col){return false;}};
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for(int j=0;j<keys.length;j++)table.getColumnModel().getColumn(j).setPreferredWidth(120);
        JFrame win=new JFrame("明细 · "+a.src.getTitle());win.setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        win.add(new JScrollPane(table));win.setSize(850,320);win.setLocationRelativeTo(null);win.setVisible(true);
    }
    Path choose(String label,boolean dir,boolean save,String defaultName){
        JFileChooser c=new JFileChooser();c.setDialogTitle(label);
        if(dir)c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(defaultName!=null)c.setSelectedFile(new File(defaultName));
        if((save?c.showSaveDialog(this):c.showOpenDialog(this))!=JFileChooser.APPROVE_OPTION)return null;
        return c.getSelectedFile().toPath();
    }
    void toggleRecord(boolean local){
        ready();
        if(recording){capture("capture");collect();}
        recording=!recording;revision++;lastLog="";
        if(local&&recording&&!flow.recording&&flow.size()==0&&!dirty()&&work.getRoi()==null)flow.start(true);
        else if(!recording&&flow.linked)flow.stop();
        note(recording?"开始示范记录 "+a.p.mode:"停止示范；模板仅包含像析支持的计算步骤和已采纳参数");
        buttons.get("record").setText(recording?"停止记录":"开始记录");
        tabs.setTitleAt(3,recording?"● 示范":"示范");
        lessonStatus();say(recording?"正在记录 · 调整后收录本图，或换图继续":"已收录示范，请审核规则后保存模板");
    }
    void quickCommand()throws Exception{
        String q=quick.getText().trim();tabs.setSelectedIndex(2);
        if(q.isEmpty()){question.requestFocusInWindow();return;}
        question.setText(q);quick.setText("");advice.local(advice.question());
    }
    static Path newRoot(Path parent,String prefix)throws IOException{
        return Files.createTempDirectory(parent,prefix+"-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date())+"-");
    }
    static void sampleOutline(Overlay overlay,Roi sample,Color color,String name){
        if(sample==null)return;
        Roi copy=(Roi)sample.clone();copy.setStrokeColor(color);copy.setStrokeWidth(2);copy.setName(name);overlay.add(copy);
    }
    void clearSamples(){
        positiveSample=null;negativeSample=null;
        buttons.get("positive").setText("取阳性");buttons.get("negative").setText("取阴性");
        for(String k:Arrays.asList("positive","negative","fit","resetFit"))buttons.get(k).setEnabled(!a.wb());
    }
    void sample(boolean positive){
        ready();if(a.wb())throw new IllegalStateException("示教只用于 IF");
        if(advice.id!=null)throw new IllegalStateException("请先等候或取消上个问题");
        if(dirty())throw new IllegalStateException("请先采纳参数调整");
        Roi r=work.getRoi();a.checkRoi(r);
        Roi value=(Roi)r.clone();value.setImage(null);
        if(positive)positiveSample=value;else negativeSample=value;
        advice.reset();
        buttons.get(positive?"positive":"negative").setText(positive?"阳性 ✓":"阴性 ✓");
        work.deleteRoi();selectedBefore="";hidden=false;draw();
        String msg=(positive?"阳性 · 绿色":"阴性 · 橙色")+" 已取样，"+(positiveSample==null?"请手绘亮阳性区":negativeSample==null?"请手绘阴性区":"点「学习阈值」查看建议");
        say(msg);advice.append(msg);
        if(recording)note("示教取样 "+(positive?"阳性":"阴性")+" "+value.getBounds());
    }
    void learnThreshold()throws Exception{
        ready();noEdits();
        if(advice.id!=null)throw new IllegalStateException("请先等候或取消上个问题");
        if(a.wb()||positiveSample==null||negativeSample==null)throw new IllegalArgumentException("在工作图分别画出阳性和阴性区域，每次取样一类");
        advice.reset();
        Guided.Fit fit=Guided.fit(a.gray,positiveSample,negativeSample);
        Map<String,String> patch=new LinkedHashMap<>();patch.put("action","preview");patch.put("threshold","fixed");
        patch.put("low",num(fit.low));patch.put("high",num(fit.high));
        advice.append("本地示教 · "+fit.summary);advice.offer(patch);say("请核对示教阈值，采纳后可微调或撤销");
        if(recording)note("本地阈值候选 "+num(fit.low)+" · "+fit.summary);
    }
    void collectBeforeSwitch(){
        int requested=mode.getSelectedIndex();String newChannel=channel.getText();
        sync=true;mode.setSelectedIndex(a.wb()?1:0);sync=false;
        try{capture("capture");a.requireReady();}
        finally{sync=true;channel.setText(newChannel);mode.setSelectedIndex(requested);showMode(requested==1);sync=false;}
    }
    ReviewGate exportCheck(boolean batchMode){
        ReviewGate check=new ReviewGate(a,boundary.count(false),boundary.count(true),batchMode);
        if(!check.message.isEmpty()&&!yes(check.message)){say("导出已取消，可继续核对");return null;}
        return check;
    }
    void action(String id){
        try{
            if((boundary.busy||personal.busy||vision.busy||flow.busy||inspector.busy)&&!id.equals("stop"))throw new IllegalStateException("请等本次计算结束");
            if(inspector.pending()&&!Arrays.asList("qcUse","qcKeep","qcSwitch","qcBrush","qcRetry","qcCancel","countQC","original","detailsQC","qcLabels","stop").contains(id)){
                tabs.setSelectedComponent(inspector.page);
                throw new IllegalStateException("尚有点选轮廓，请先采纳、返回点位或清除预览");
            }
            if(pairs.dirty&&Arrays.asList("export","save","batch","trial","next","fileNext","learn","record","fRec","fBatch","fTrial","fRestart","fStep","fContinue","bind","open","channel","import","demo","tissue","labRun","fSave").contains(id)){
                tabs.setSelectedComponent(pairs.page);
                throw new IllegalStateException("双通道有未应用的修改，请点「更新双通道」或「还原草稿」");
            }
            if(vision.draft!=null&&Arrays.asList("export","save","batch","trial","next","fileNext","learn","record","fRec","fBatch","fTrial","fRestart","fStep","fContinue",
                "bind","open","channel","demo","import","tissue").contains(id)){
                tabs.setSelectedComponent(vision.page);
                throw new IllegalStateException("尚有视觉候选，请先采纳或清除候选");
            }
            if(recording&&!batch.active&&Arrays.asList("bind","open","channel","import","demo","tissue").contains(id)&&a!=null&&work!=null&&work.getWindow()!=null)collectBeforeSwitch();
            if(!batch.active&&Arrays.asList("bind","open","channel","import","demo","tissue").contains(id)&&a!=null&&
                (a.survey!=null&&a.survey.started()||!recording&&(!a.locked.isEmpty()||a.hasFeedback()||work!=null&&work.getRoi()!=null))&&
                !yes("当前手动选区、逐块查漏进度与核定的对象不会转移到新任务。已导出结果不会改变，继续切换吗？"))return;
            if(batch.active){
                if(id.equals("stop")){batch.stop();return;}
                if(id.equals("pause")){batch.pause();return;}
                if(id.equals("skip")){batch.skip();return;}
                if(batch.busy)throw new IllegalStateException("批量处理中，可暂停或结束");
                if(Arrays.asList("demo","tissue","bind","open","channel","import","batch","trial","export").contains(id))
                    throw new IllegalStateException("请先完成当前批量任务");
            }
            if(id.startsWith("pair")){pairs.action(id);return;}
            if(id.startsWith("adv")){boundary.action(id);return;}
            if(id.startsWith("lab")){personal.action(id);return;}
            if(a!=null&&a.cellPlan!=null&&Arrays.asList("learn","record","foreground","algorithm","compare","native","fit","vApply","vAll","vScope","vAdjust","vLearn").contains(id))
                throw new IllegalStateException("当前按核引导实例测量，复用请转工作流，分析其他范围请重新绑定原图");
            if(id.equals("membrane")){
                if(batch.active||vision.draft!=null)throw new IllegalStateException("请先完成批量或视觉候选复核");
                WholeBlotPanel.open(this);return;
            }
            if(id.equals("countQC")||id.startsWith("qc")){inspector.action(id);return;}
            if(id.matches("v[A-Z].*")){vision.action(id);return;}
            if(id.matches("f[A-Z].*")){flow.action(id);return;}
            boolean wb=mode.getSelectedIndex()==1;
            switch(id){
            case "tissue":{
                ImagePlus src=VisualDemo.make(++demoSeed);src.show();
                Params p=fresh(false);p.channel=2;p.structureChannel=1;bind(src,p);
                tabs.setSelectedComponent(vision.page);
                vision.info.setText("双通道合成图 · C1 找范围，C2 测量。点「整图识别」，再圈出上方中间的小圆干扰，点「排除」。");break;
            }
            case "demo":demo(wb);break;
            case "pick":ready();if(dirty()||work.getRoi()!=null&&!fingerprint(work.getRoi()).equals(selectedBefore))throw new IllegalStateException("请先采纳当前编辑");
                picking=!picking;say(picking?"请在工作图点击一个框，再拖动或按方向键":"已退出点选");break;
            case "left":case "right":case "up":case "down":nudge(id);break;
            case "estimate":ready();estimate(false);break;
            case "compare":ready();compare(true);break;
            case "foreground":ready();foreground(false);break;
            case "refine":ready();
                if(a.regions.isEmpty())throw new IllegalArgumentException("先画出分析区或预选前景");
                work.setRoi((Roi)a.regions.get(0).clone());selectedBefore=fingerprint(work.getRoi());
                work.getWindow().toFront();say("可拖动选区或用手绘工具增减区域");break;
            case "positive":case "negative":sample(id.equals("positive"));break;
            case "fit":learnThreshold();break;
            case "resetFit":ready();if(advice.id==null)advice.reset();clearSamples();draw();say("已清除示教样本，当前测量不变");break;
            case "local":advice.local(advice.question());break;
            case "ask":{
                String q=advice.question();
                if(!bridge.running())throw new IllegalStateException("先点「启用 DSH 连接」，且同机 DSH 插件需运行");
                if(yes("仅向 DSH 配置的模型发送本次问题、参数、数值摘要和警告。\n不发送图像、标题、路径或日志。模型可能计费。\n请确认问题中无敏感信息。发送一次？"))advice.begin(q);
                break;
            }
            case "cancelAI":advice.reset();advice.append("已取消，已发出的模型调用可能仍计费。");break;
            case "applyAI":advice.apply();break;
            case "study":tabs.setSelectedIndex(3);break;
            case "learn":capture("capture");collect();say("已收录本图的最终设置");break;
            case "review":teacher.review(this);lessonStatus();break;
            case "clearTeach":if(teacher.size()>0&&yes("清空本次学习的所有示范？已保存的模板不会改变。")){teacher.clear();lessonStatus();}break;
            case "bind":{
                ImagePlus im=WindowManager.getCurrentImage();
                if(im==work&&a!=null)im=a.src;
                if(im==null)throw new IllegalArgumentException("请在 Fiji 打开原图");
                Params p=fresh(wb);p.channel=im.getC();if(wb)configureWb(p);
                bind(im,p);break;
            }
            case "open":{
                Path file=choose("选择分析图像",false,false,null);if(file==null)return;
                ImagePlus im=IJ.openImage(file.toString());
                if(im==null)throw new IOException("请改用 Fiji 导入原图后绑定");
                im.show();Params p=fresh(wb);if(wb)configureWb(p);bind(im,p);break;
            }
            case "channel":{
                ready();Params p=a.p.copy();p.channel=integer(channel);p.expectedBits=0;
                if(!a.wb()){
                    if(a.cellPlan!=null){int c=p.channel;p=fresh(false);p.channel=c;}
                    p.threshold="otsu";p.background=false;p.region="full";
                }
                bind(a.src,p);break;
            }
            case "connect":
                if(bridge.running())bridge.stop();else bridge.start();
                buttons.get(id).setText(bridge.running()?"断开 DSH":"启用 DSH 连接");
                live.setText(bridge.running()?"本机已启用":"未连接");
                say(bridge.running()?LINK_WAIT:"已断开本机连接");break;
            case "back":tabs.setSelectedIndex(0);break;
            case "plan":if(a!=null)capture("capture");tabs.setSelectedIndex(1);break;
            case "record":toggleRecord(true);break;
            case "history":ready();log.setText(String.join("\n",a.events));break;
            case "logsave":{
                ready();Path f=choose("保存本图示范记录",false,true,"FijiPilot-events.txt");
                if(f!=null)Files.write(f,a.events,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);break;
            }
            case "native":ready();if(hidden){hidden=false;draw();}work.getWindow().toFront();WindowManager.setCurrentWindow(work.getWindow());
                IJ.run(work,"Threshold...","");say("只调滑块，不点 Apply，完成后采纳");break;
            case "original":ready();hidden=!hidden;draw();break;
            case "undo":ready();a.undo();editing=-1;work.deleteRoi();selectedBefore="";refresh();break;
            case "manager":{
                ready();
                RoiManager m=RoiManager.getInstance2();
                if(m==null||m.selected()==0)throw new IllegalArgumentException("先在 ROI Manager 选中一个或多个面积选区");
                ShapeRoi all=null;
                for(Roi item:m.getSelectedRoisAsArray()){
                    a.checkRoi(item);ShapeRoi shape=new ShapeRoi((Roi)item.clone());
                    all=all==null?shape:all.or(shape);
                }
                work.setRoi(all);capture("target");say("已合并选中区域，重叠面积只计一次");break;
            }
            case "edit":edit();break;
            case "detailsQC":case "details":details();break;
            case "mask":ready();if(a.result.mask!=null){ImagePlus m=a.result.mask.duplicate();m.setTitle("Mask · "+a.src.getTitle());m.show();}
                else say("仅 IF 有颗粒掩膜");break;
            case "quick":quickCommand();break;
            case "export":{
                capture("capture");a.requireReady();
                ReviewGate check=exportCheck(false);if(check==null)return;
                Path dir=choose("选择结果父目录，将新建独立目录",true,false,null);if(dir==null)return;
                check.record(a);Path out=newRoot(dir,"FijiPilot");a.logMeasure();
                Store.export(out,a.sourceName,a.gray,a.p,a.regions,a.result,a.events);
                say("已保存 · "+out.getFileName());JOptionPane.showMessageDialog(this,"已导出到\n"+out);break;
            }
            case "save":{
                capture("capture");
                if(a.vision!=null||a.cellPlan!=null||a.instanceModel!=null){
                    flow.prepareCurrent();break;
                }
                Params p=a.p.copy();
                if(p.region.equals("fixed")){
                    if(!yes("固定坐标只用于本批。保存模板时改为逐图手绘？"))return;
                    p.region="manual";
                }
                if(!yes(describe(p)+"\n\n不会复用单张图的手工修正或执行未适配的菜单操作。\n确认后选择模板文件名。"))return;
                Path f=choose("另存为新模板",false,true,"FijiPilot-"+p.mode+".properties");
                if(f!=null){Store.saveTemplate(f,p);say("已保存模板 · "+f.getFileName());}break;
            }
            case "import":{
                Path f=choose("选择 FijiPilot 模板",false,false,null);
                if(f==null)return;
                Params p=Store.loadTemplate(f);
                ImagePlus im=WindowManager.getCurrentImage();
                if(im==null||im==work)im=a==null?null:a.src;
                if(im==null)throw new IllegalArgumentException("请先打开原图");
                view(new Analysis(im,p,null));say("已载入 · "+f.getFileName());break;
            }
            case "trial":case "batch":{
                if(recording||flow.recording)throw new IllegalStateException("请先停止记录并审核示范，再开始批量");
                capture("capture");
                if(a.vision!=null||a.cellPlan!=null||a.instanceModel!=null){flow.prepareCurrent();break;}
                Path in=choose("输入图片目录（仅这一层）",true,false,null);
                if(in==null)return;
                if(!yes(describe(a.p)+"\n\n"+(id.equals("trial")?"按文件名试跑前 5 张。":"将处理本层全部支持的图片。")+"\n确认后选择输出目录。"))return;
                Path dir=choose("结果父目录，将新建独立批次",true,false,null);
                if(dir==null)return;
                batch.start(in,newRoot(dir,id.equals("trial")?"Trial":"Batch"),id.equals("trial"));break;
            }
            case "fileNext":if(batch.active){capture("capture");batch.defer();}break;
            case "next":if(batch.active){capture("capture");a.requireReady();batch.confirm();}break;
            case "skip":if(batch.active)batch.skip();break;
            case "stop":case "pause":say("没有活动批次");break;
            default:capture(id);
            }
        }catch(Exception e){fail(e);}
    }
    String describe(Params p){
        String where=p.region.equals("fixed")?"复用当前坐标，核对标尺和已对齐情况":p.region.equals("manual")?"每张手绘分析区":p.region.equals("auto")?"由 C"+(p.structureChannel==0?p.channel:p.structureChannel)+" 预选前景并人工复核":"整图";
        String levels=p.threshold.equals("fixed")?("固定原始强度 "+num(p.low)+" 至 "+num(p.high)):
            p.threshold.equals("review")?"每张重新预设并人工确认":"每张依分析区重算 "+p.threshold;
        String rules=p.mode.equals("WB")?(p.autoBands?"逐图估计泳道、排数与框尺寸，需要人工复核":"每图重新定位 "+p.lanes+" 泳道 · "+p.rows+" 排"+(p.dark?"暗带":"亮带")+
            "\n等大框 "+p.boxW+" × "+p.boxH+" px，背景间距 "+p.gap+" px"):(
            where+" · "+levels+"\n最小面积 "+num(p.minArea)+(p.physical?" μm²":" px²")+(p.excludeEdge?" · 排除边缘":"")+(p.dense?" · 密集核":p.splitTouching?" · 粘连核":p.watershed?" · 分水岭":"")+
            (p.background?(p.region.equals("fixed")?" · 复用背景":" · 逐张取背景"):" · 不扣背景"));
        if(!p.pair.isEmpty())rules+="\n"+new PairPlan(p.pair).label();
        return p.mode+"  /  通道 "+p.channel+" · "+p.expectedBits+" bit"+ "\n"+rules+
            "\n"+(p.review.equals("all")?"每张确认":"有警告或需手动操作时确认");
    }
    void configureWb(Params p){
        p.autoBands=autoBands.isSelected();p.lanes=integer(lanes);p.rows=ref.isSelected()?2:1;p.boxW=integer(width);p.boxH=integer(height);p.gap=integer(gap);p.dark=dark.isSelected();
    }
    static void checkMode(String m){
        if(!"WB".equals(m)&&!"IF".equals(m))throw new IllegalArgumentException("仅支持 IF 或 WB");
    }
    /** Only the first DSH bind has no size controls. Never resize a user's
     * manually configured layout, a replay or a saved WB template. */
    void bindFreshPreview(ImagePlus im,Params p){
        if(im==null||im==work||!p.mode.equals("WB")||
            (long)p.lanes*p.boxW<=im.getWidth()&&(long)p.rows*p.boxH<=im.getHeight()){
            bind(im,p);return;
        }
        if(im.getWidth()<2||im.getHeight()<4)
            throw new IllegalArgumentException("图像过小，无法容纳完整条带与背景。请选择原始 WB 图");
        int z=im.getZ(),t=im.getT();
        Params q;String warning;List<String> notes=new ArrayList<>();
        ImagePlus plane=Engine.plane(im,p.channel);
        try{
            q=Suggest.wb(plane,p.copy(),notes);
            warning="图像小于默认布局。已按图像估计，须核对排数、泳道、方向和框位，特别是内参。";
        }catch(IllegalArgumentException unsupported){
            q=p.copy();q.rows=q.lanes=1;
            q.boxW=Math.max(2,Math.min(q.boxW,im.getWidth()/2));
            q.boxH=Math.max(2,Math.min(q.boxH,im.getHeight()/4));
            q.gap=Math.min(q.gap,Math.max(0,(im.getHeight()-q.boxH*2)/3));
            notes.clear();
            warning=Analysis.WB_PLACEHOLDER;
        }
        q.autoBands=false;
        Analysis next=new Analysis(im,q,null);
        if(im.getZ()!=z||im.getT()!=t||!BlotColor.sameSource(plane,next.gray))
            throw new IllegalStateException("绑定时原图或平面已改变，请重新选择");
        notes.add(0,warning);next.recognitionWarnings.addAll(notes);
        if(next.wbPlaceholder())next.compute();else next.result.warnings.addAll(0,notes);
        next.events.addAll(notes);next.needsReview=true;
        view(next);say(warning);
    }
    boolean localAI;
    String remote(Map<String,String> f)throws Exception{
        PeakDialog peaks=blotWindow!=null&&blotWindow.isDisplayable()?blotWindow.peakReview:null;
        if(peaks!=null&&peaks.isShowing()&&f!=null){
            if(!"focus".equals(f.get("action")))throw new IllegalStateException("正在核定泳道曲线，请先在 Fiji 完成或关闭");
            if(blotWindow.getState()==Frame.ICONIFIED)blotWindow.setState(Frame.NORMAL);
            peaks.toFront();f=null;
        }
        if(f!=null){
            String action=f.get("action");
            if(action==null)throw new IllegalArgumentException("缺少操作");
            if(!action.equals("focus")&&KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() instanceof javax.swing.JDialog)
                throw new IllegalStateException("Fiji 正在确认设置，请稍后刷新");
            if(!action.equals("focus")&&(boundary.busy||personal.busy||vision.busy||flow.busy||inspector.busy))throw new IllegalStateException("Fiji 正在计算，请稍后刷新");
            if(!action.equals("focus"))checkRevision(f);
            if(inspector.pending()&&!Arrays.asList("focus","showCountReview").contains(action))throw new IllegalStateException("点选轮廓尚未确认，请在 Fiji 计数复核页操作");
            if(vision.edited()&&!Arrays.asList("focus","showFlow","showVision").contains(action))
                throw new IllegalStateException("Fiji 中有未采纳的视觉修正，请先复核");
            if(pairs.dirty&&!Arrays.asList("focus","showPair").contains(action))throw new IllegalStateException("双通道草稿未确认，请在 Fiji 操作");
            if(a!=null&&a.cellPlan!=null&&!Arrays.asList("focus","showPair","showFlow","showPersonal","showBoundaries","showCountReview").contains(action))
                throw new IllegalStateException("核引导结果请在 Fiji 复核并导出");
            if(a!=null&&(a.hasFeedback()||a.instanceModel!=null)&&!Arrays.asList("focus","showPair","showFlow","showVision","showPersonal","showBoundaries","showCountReview","showMembrane","record").contains(action))
                throw new IllegalStateException("有个人模型预览或分合记录，请在 Fiji 操作，避免丢失本图修正");
            if(a!=null&&a.survey!=null&&a.survey.started()&&!Arrays.asList("focus","showPair","showFlow","showPersonal","showBoundaries","showCountReview","showVision","record").contains(action))
                throw new IllegalStateException("本图有逐块查漏进度或已核定对象，请在 Fiji 核对并操作");
            if((action.equals("demo")||action.equals("bind"))&&a!=null&&!a.locked.isEmpty())
                throw new IllegalStateException("此图有手工选区，请先在 Fiji 保存后从本地切换");
            if(!action.equals("focus")&&batch.active&&!localAI)throw new IllegalStateException("批量任务中，请在 Fiji 操作");
            if(!action.equals("focus")&&!action.equals("capture")&&dirty())throw new IllegalStateException("Fiji 有尚未采纳的调整，请先在本机采纳");
            if(!action.equals("focus")&&f.containsKey("revision")&&Integer.parseInt(f.get("revision"))!=revision)
                throw new IllegalStateException("Fiji 状态已变化，请刷新");
            if(!action.equals("focus")&&!action.equals("record")&&!action.equals("capture")&&!(action.equals("showCountReview")&&inspector.pending())&&work!=null&&work.getWindow()!=null&&
                (work.getRoi()!=null&&!fingerprint(work.getRoi()).equals(selectedBefore)||!hidden&&!nativeLevels().equals(lastNative)))
                throw new IllegalStateException("Fiji 正在编辑，请先采纳修改或取消选区");
            switch(action){
                case "showPair":
                    ready();if(a.wb())throw new IllegalStateException("双通道需要先绑定 IF");
                    tabs.setSelectedComponent(pairs.page);pairs.update();setVisible(true);setState(NORMAL);toFront();break;
                case "showCountReview":
                    ready();inspector.action("countQC");setVisible(true);setState(NORMAL);toFront();break;
                case "showMembrane":
                    ready();
                    if(!a.wb()||vision.draft!=null)throw new IllegalStateException("请先绑定 WB 图并完成当前候选复核");
                    WholeBlotPanel.open(this);break;
                case "showBoundaries":ready();if(a.wb())throw new IllegalStateException("分合建议请先绑定 IF");tabs.setSelectedComponent(boundary.page);boundary.update();setVisible(true);setState(NORMAL);toFront();break;
                case "showPersonal":tabs.setSelectedComponent(personal.page);personal.reload();setVisible(true);setState(NORMAL);toFront();break;
                case "showVision":case "showFlow":case "vision":
                    ready();
                    if(!action.equals("showFlow")&&a.wb())throw new IllegalArgumentException("视觉分割请绑定 IF");
                    if(action.equals("vision")&&vision.draft!=null)throw new IllegalArgumentException("已有候选，请在 Fiji 中处理或清除");
                    tabs.setSelectedComponent(action.equals("showFlow")?flow.page:vision.page);
                    setVisible(true);setState(NORMAL);toFront();
                    if(action.equals("vision"))vision.predict("vAll");break;
                case "focus":setVisible(true);setState(NORMAL);toFront();break;
                case "record":checkRevision(f);toggleRecord(false);break;
                case "demo":checkMode(f.get("mode"));demo("WB".equals(f.get("mode")));break;
                case "bind":{
                    checkMode(f.get("mode"));int id=Integer.parseInt(f.get("imageId"));
                    if(id>=0)throw new IllegalArgumentException("无效图像 ID");
                    ImagePlus im=WindowManager.getImage(id);Params p=fresh("WB".equals(f.get("mode")));
                    if(im!=null&&blotWindow!=null&&im==blotWindow.work)throw new IllegalStateException("请绑定原图，不要选择整膜工作副本");
                    if(im!=null)p.channel=im.getC();
                    bindFreshPreview(im,p);break;
                }
                case "capture":checkRevision(f);capture("capture");break;
                case "undo":ready();a.undo();editing=-1;work.deleteRoi();selectedBefore="";refresh();break;
                case "suggest":ready();if(a.wb())estimate(true);else compare(false);break;
                case "foreground":ready();foreground(true);break;
                case "preview":case "detect":{
                    ready();checkRevision(f);
                    Params p=a.p.copy();
                    for(Map.Entry<String,String> e:f.entrySet()){
                        String key=e.getKey(),v=e.getValue();
                        if(key.equals("action")||key.equals("revision"))continue;
                        if(!Arrays.asList("channel","threshold","low","high","minArea","physical","watershed","excludeEdge","lanes","rows","boxW","boxH","dark","gap").contains(key))
                            throw new IllegalArgumentException("不支持的参数 "+key);
                        setField(p,key,v);
                    }
                    if(!p.watershed){p.splitTouching=false;p.dense=false;}
                    p.validate();
                    if(p.channel!=a.p.channel){
                        if(!p.pair.isEmpty())throw new IllegalStateException("已启用双通道，请在 Fiji 重新绑定");
                        if(!a.locked.isEmpty())throw new IllegalStateException("已手动修改选框，请在 Fiji 切换通道");
                        p.expectedBits=0;bind(a.src,p);break;
                    }
                    boolean direction=p.dark!=a.p.dark;
                    boolean reviewChange=p.threshold.equals("review")&&!a.p.threshold.equals("review");
                    boolean geom=p.lanes!=a.p.lanes||p.rows!=a.p.rows||p.boxW!=a.p.boxW||p.boxH!=a.p.boxH;
                    if(geom&&!a.locked.isEmpty())throw new IllegalStateException("修改框尺寸会重建手工框，请在 Fiji 确认");
                    a.saveUndo();
                    try{
                        assign(a.p,p);
                        if(a.wb()&&(direction||geom||action.equals("detect"))){if(geom)a.regions.clear();a.detect();}
                        if(!a.wb()&&(p.automatic()||reviewChange))a.autoThreshold();a.compute();
                    }catch(Exception error){a.undo();throw error;}
                    recordChange(localAI?"助手建议":"DSH 预览");
                    hidden=false;refresh();break;
                }
                default:throw new IllegalArgumentException("未支持的指令");
            }
        }
        Map<String,Object> out=new LinkedHashMap<>();out.put("ok",true);out.put("version",Preview.VERSION);
        out.put("experimentActive",!library.name().isEmpty());
        out.put("pairAvailable",a!=null&&!a.wb()&&a.src.getBitDepth()!=24&&a.src.getNChannels()>1);
        out.put("cellInstances",a!=null&&a.cellPlan!=null);
        if(inspector.pending())out.put("draftKind",inspector.preview instanceof PointSplit?"split":inspector.preview instanceof PointContour?((PointContour)inspector.preview).draftKind():"outline");
        out.put("countAvailable",a!=null&&!a.wb()&&a.result!=null&&a.result.instances!=null);
        out.put("blotOpen",blotWindow!=null&&blotWindow.isDisplayable());
        if(a!=null&&a.wbPlaceholder())out.put("wbPlaceholder",true);
        if(peaks!=null&&peaks.isShowing()){
            Map<String,Object> progress=new LinkedHashMap<>();
            int skip=0,excluded=0;
            for(LanePeaks.Trace q:peaks.book.lanes){
                if(q.state==LanePeaks.State.SKIPPED)skip++;
                if(q.state==LanePeaks.State.EXCLUDED)excluded++;
            }
            progress.put("pending",peaks.book.pending());progress.put("confirmed",peaks.book.accepted());
            progress.put("skipped",skip);progress.put("excluded",excluded);
            progress.put("flagged",peaks.flagged.cardinality());
            progress.put("exporting",peaks.busy);progress.put("saved",peaks.saved!=null&&peaks.savedRevision==peaks.book.revision);
            progress.put("samePlane",a!=null&&a.wb()&&a.src==blotWindow.source&&a.p.channel==peaks.book.source.settings.channel&&
                a.z==peaks.z&&a.t==peaks.frame&&a.src.getProcessor()!=null&&a.src.getZ()==a.z&&a.src.getT()==a.t);
            out.put("peakReview",true);out.put("peakProgress",progress);
        }
        out.put("instanceExperience",a!=null&&a.instanceModel!=null&&!a.instanceModel.ordering);
        out.put("reviewExperience",a!=null&&a.instanceModel!=null&&a.instanceModel.ordering);
        out.put("priorityCount",boundary.count(false));out.put("deferredCount",boundary.count(true));
        boundary.evidenceTotals(out);
        out.put("irregularCells",a!=null&&a.cellPlan!=null&&(a.cellPlan.irregular||ProSpc.usesTissue(a.cellOutput.summary.get("seedAlgorithm"))));
        if(a!=null&&a.cellOutput!=null){
            out.put("cellMethod",a.cellOutput.summary.getOrDefault("seedAlgorithm",""));
            out.put("cellBroadOption","FP-Broad-1".equals(a.cellOutput.summary.get("seedAlternative")));
            if(a.cellOutput.summary.containsKey("seedSecondary"))
                out.put("cellSecondary",Integer.parseInt(a.cellOutput.summary.get("seedSecondary")));
            out.put("cellHandled",a.cellEdits.size());
            for(String name:new String[]{"cellChosen","cellAutomatic","cellReshaped"})
                if(a.result.summary.containsKey(name))out.put(name,Integer.parseInt(a.result.summary.get(name)));
            out.put("pointAvailable",PointContour.supported(a)&&PointContour.editable(a));
            out.put("pointHandled",Integer.parseInt(a.result.summary.getOrDefault("pointAssisted","0")));
            out.put("cellGlare",a.cellOutput.summary.containsKey("seedClippedZone"));
            out.put("cellRankLearned","personal".equals(a.result.summary.get("cellPriority")));
            if(ScaleOrder.grouped(a)){
                out.put("reviewFirstIncluded",ReviewPins.priorityCount(a.result.suspects,false));
                out.put("reviewFirstOmitted",ReviewPins.priorityCount(a.result.suspects,true));
            }
            out.put("cellCaution",Integer.parseInt(a.result.summary.getOrDefault("pendingCells",a.cellOutput.summary.getOrDefault("seedCaution","0"))));
            out.put("cellOmitted",Integer.parseInt(a.result.summary.getOrDefault("possibleMisses",a.cellOutput.summary.getOrDefault("seedUnassigned","0"))));
        }
        out.put("irregularFallback",a!=null&&a.cellOutput!=null&&a.cellOutput.summary.containsKey("seedFallback"));
        out.put("boundaryCount",boundary.remaining());out.put("boundaryKeeps",a==null?0:a.kept.size());
        out.put("instanceEditCount",a==null?0:a.instanceEdits.size());
        List<Object> images=new ArrayList<>();int[] ids=WindowManager.getIDList();
        if(ids!=null)for(int id:ids){ImagePlus im=WindowManager.getImage(id);if(im==null||im==work||blotWindow!=null&&im==blotWindow.work)continue;
            Map<String,Object> info=new LinkedHashMap<>();info.put("id",id);info.put("title",im.getTitle());images.add(info);}
        out.put("visionModel",MethodChoice.IDS[vision.modelBox.getSelectedIndex()]);
        ReviewNotes info=vision.draft!=null?vision.draft.audit:a!=null&&a.vision!=null?a.reviewInfo:null;
        out.put("visionReview",info==null?0:info.zones.size());
        out.put("countReview",a==null?0:a.result.suspects.size());
        if(a!=null&&a.survey!=null&&a.survey.matches(a)){
            a.survey.synchronize(a);
            out.put("surveyBlocks",a.survey.total);out.put("surveyReviewed",a.survey.reviewed());
            out.put("checkedObjects",a.survey.checks.count());out.put("surveyActive",a.survey.started());
        }
        out.put("visionReady",vision.draft!=null);out.put("visionPixels",vision.draft==null?0:vision.draft.size());
        out.put("visionBusy",vision.busy||personal.busy||boundary.busy||inspector.busy);out.put("pointDraft",inspector.pending());out.put("learningRounds",vision.rounds());
        out.put("flowSteps",flow.size());out.put("flowRecording",flow.recording);
        out.put("images",images);out.put("imageId",a==null?0:a.sourceId);out.put("title",a==null?"":a.src.getTitle());
        out.put("revision",revision);out.put("recording",recording);String statusLine=batch.active?progress.getText():phase.getText();
        if(!library.name().isEmpty()&&statusLine.contains(library.name()))statusLine="已选择本地实验，请在 Fiji 核对";
        out.put("phase",statusLine);
        out.put("roiCount",a==null?0:a.regions.size());out.put("summary",a==null?Collections.emptyMap():CellAudit.report(a.result.summary));
        out.put("warnings",a==null?Collections.emptyList():a.result.warnings);
        Map<String,Object> params=new LinkedHashMap<>();Params p=a==null?new Params():a.p;
        for(java.lang.reflect.Field field:Params.class.getFields())params.put(field.getName(),field.get(p));
        out.put("params",params);return Bridge.json(out);
    }
    void checkRevision(Map<String,String> f){
        if(!f.containsKey("revision"))throw new IllegalStateException("缺少版本，请刷新");
    }
    static void setField(Params p,String key,String v)throws Exception{
        java.lang.reflect.Field field=Params.class.getField(key);
        if(field.getType()==int.class)field.setInt(p,Integer.parseInt(v));
        else if(field.getType()==double.class)field.setDouble(p,Double.parseDouble(v));
        else if(field.getType()==boolean.class){
            if(!v.equals("true")&&!v.equals("false"))throw new IllegalArgumentException("开关值无效");
            field.setBoolean(p,Boolean.parseBoolean(v));
        }else field.set(p,v);
    }
    void lessonStatus(){
        lessons.setText((recording?"● 正在记录":"已收录")+"    "+teacher.size()+" 张示范");
        if(teacher.size()>0)lessonInfo.setText(teacher.summary());
        else lessonInfo.setText("绑定图片后开始记录。修改选区与阈值，收录本图，再换图示范。审核时可排除例外，一次微调不会自动推广到整批。");
        lessonInfo.setCaretPosition(0);
    }
    void collect(){
        a.requireReady();teacher.add(a);lessonStatus();
    }
    boolean dirty(){
        if(a==null||sync||work==null||work.getWindow()==null)return false;
        try{
            Params p=a.p;
            if(a.wb()!=(mode.getSelectedIndex()==1)||integer(channel)!=p.channel||fullReview.isSelected()!=p.review.equals("all"))return true;
            if(a.wb())return integer(lanes)!=p.lanes||integer(width)!=p.boxW||integer(height)!=p.boxH||
                integer(gap)!=p.gap||ref.isSelected()!=(p.rows==2)||dark.isSelected()!=p.dark||autoBands.isSelected()!=p.autoBands;
            return integer(structure)!=p.structureChannel||real(low)!=p.low||real(high)!=p.high||real(minimum)!=p.minArea||units.isSelected()!=p.physical||
                watershed.isSelected()!=p.watershed||splitTouching.isSelected()!=p.splitTouching||dense.isSelected()!=p.dense||edges.isSelected()!=p.excludeEdge||
                threshold.getSelectedIndex()!=Arrays.asList("otsu","fixed","review","triangle","li").indexOf(p.threshold)||
                region.getSelectedIndex()!=Arrays.asList("full","manual","fixed","auto").indexOf(p.region);
        }catch(Exception e){return true;}
    }
    void applySuggestion(Map<String,String> f)throws Exception{
        localAI=true;
        try{
            if("suggest".equals(f.get("action"))&&!a.wb())compare(true);
            else remote(f);
            if(recording)note("确认助手建议 · "+Advice.labels.get(f.get("action")));
        }finally{localAI=false;}
    }
    void move(int k,Roi r){
        if(!linkRow.isSelected()){a.capture(k,r);return;}
        Rectangle old=a.regions.get(k).getBounds(),next=r.getBounds();
        int col=a.p.lanes,start=k/col*col;
        if(!old.getSize().equals(next.getSize()))throw new IllegalArgumentException("平移时请保持原框尺寸");
        for(int i=start;i<start+col;i++){
            if(i!=k&&a.locked.contains(i)&&!a.rowMoved.contains(i))continue;
            Roi copy=(Roi)a.regions.get(i).clone();Rectangle b=copy.getBounds();
            copy.setLocation(b.x+next.x-old.x,b.y+next.y-old.y);a.capture(i,copy);a.rowMoved.add(i);
        }
    }
    void nudge(String id){
        ready();
        if(!a.wb())return;
        int k=roi.getSelectedIndex();
        if(editing!=k||work.getRoi()==null)edit();
        Roi r=work.getRoi();Rectangle b=r.getBounds();
        r.setLocation(b.x+(id.equals("left")?-1:id.equals("right")?1:0),b.y+(id.equals("up")?-1:id.equals("down")?1:0));
        capture("capture");
    }
    void pickAt(int x,int y){
        try{
            ready();
            for(int i=0;i<a.regions.size();i++)if(a.regions.get(i).contains(x,y)){
                roi.setSelectedIndex(i);editing=-1;edit();return;
            }
            say("未点到框，请重试或在列表中选择");
        }catch(Exception e){fail(e);}
    }
    void noEdits(){
        if(dirty()||work.getRoi()!=null&&!fingerprint(work.getRoi()).equals(selectedBefore))
            throw new IllegalStateException("有未采纳的编辑，请先点「采纳并重算」");
    }
    void estimate(boolean remote){
        noEdits();
        if(!a.wb())throw new IllegalArgumentException("请选 WB");
        if(!a.locked.isEmpty()&&(remote||!yes("重新估计会重建所有框，包括手动修改。是否继续？")))
            throw new IllegalStateException("已保护人工调整。可用「重找未锁定框」。");
        a.saveUndo();
        try{
            a.locked.clear();a.rowMoved.clear();a.estimate();a.compute();recordChange("WB 估计");
        }catch(RuntimeException e){a.undo();throw e;}
        work.deleteRoi();editing=-1;selectedBefore="";refresh();say("已估计 "+a.p.lanes+" 泳道 · 请核对框和背景");
    }
    void foreground(boolean remote){
        if(a.wb())throw new IllegalArgumentException("仅 IF 支持前景预选");
        int desired=integer(structure);
        if(remote)noEdits();
        else{
            int regionChoice=region.getSelectedIndex();
            try{
                structure.setText(""+a.p.structureChannel);
                if(regionChoice==3)region.setSelectedIndex(Arrays.asList("full","manual","fixed","auto").indexOf(a.p.region));
                noEdits();
            }finally{structure.setText(""+desired);region.setSelectedIndex(regionChoice);}
        }
        if(a.locked.contains(0)&&(remote||!yes("预选会替换当前手绘分析区，确认继续？")))
            throw new IllegalStateException("保留手动区域。请在工作图确认是否重选。");
        a.saveUndo();
        try{
            a.vision=null;a.visionScoped=false;a.p.structureChannel=desired;a.p.validate();a.propose();if(a.p.automatic()||a.p.threshold.equals("review"))a.autoThreshold();a.compute();recordChange("预选前景");
        }catch(RuntimeException e){a.undo();throw e;}
        work.deleteRoi();editing=-1;selectedBefore="";refresh();
        say("C"+(desired==0?a.p.channel:desired)+" 前景 → C"+a.p.channel+" 测量 · 核对范围，手绘增减");
    }
    void compare(boolean show){
        noEdits();if(a.wb())throw new IllegalArgumentException("仅 IF 支持阈值比较");
        List<String> ids=new ArrayList<>(),texts=new ArrayList<>();StringJoiner msg=new StringJoiner("\n");
        JPanel gallery=new JPanel(new GridLayout(1,0,10,0));
        for(String method:Arrays.asList("otsu","triangle","li")){
            try{
                Params test=a.p.copy();test.threshold=method;test.low=Suggest.threshold(a.gray,a.regions.isEmpty()?null:a.regions.get(0),method);
                test.high=test.expectedBits==8?255:test.expectedBits==16?65535:a.gray.getRawStatistics().max;
                Result r=Engine.analyze(a.gray,test,a.regions);
                String label=method.equals("li")?"Li":method.equals("otsu")?"Otsu":"Triangle";
                ids.add(method);texts.add(label);
                msg.add(label+"    ≥ "+num(test.low)+"    "+r.rows.size()+" 个    "+shortn(r.summary,"positivePercent")+"%");
                a.comparisons.put(method,num(test.low));
                if(show){
                    int w=r.mask.getWidth(),h=r.mask.getHeight();
                    double scale=Math.min(185.0/w,142.0/h);
                    int iw=Math.max(1,(int)Math.round(w*scale)),ih=Math.max(1,(int)Math.round(h*scale));
                    java.awt.image.BufferedImage tile=new java.awt.image.BufferedImage(185,142,java.awt.image.BufferedImage.TYPE_INT_RGB);
                    Graphics2D g=tile.createGraphics();
                    try{
                        g.setColor(NAVY);g.fillRect(0,0,185,142);
                        g.drawImage(r.mask.getBufferedImage().getScaledInstance(iw,ih,Image.SCALE_AREA_AVERAGING),(185-iw)/2,(142-ih)/2,null);
                    }finally{g.dispose();}
                    JPanel panel=new JPanel(new BorderLayout(0,6));
                    panel.add(new JLabel(label+"   ≥ "+num(test.low),SwingConstants.CENTER),BorderLayout.NORTH);
                    panel.add(new JLabel(new ImageIcon(tile)),BorderLayout.CENTER);
                    panel.add(new JLabel(r.rows.size()+" 个   ·   "+shortn(r.summary,"positivePercent")+"%",SwingConstants.CENTER),BorderLayout.SOUTH);
                    gallery.add(panel);
                }
            }catch(IllegalArgumentException e){msg.add(method+"  "+message(e));}
        }
        a.result.summary.putAll(a.comparisons);
        if(ids.isEmpty())throw new IllegalArgumentException("当前区域无有效阈值，请手动设置");
        report.setText("算法   下限   保留颗粒   过滤后面积率\n"+msg);say("比较基于同一 ROI，未改变当前算法");
        if(!show)return;
        texts.add("保留当前");
        Object[] contents={"同一 ROI 和筛选条件下的掩膜预览",gallery,"下方显示保留颗粒数和面积占比。选择算法以更新预览。"};
        int v=JOptionPane.showOptionDialog(this,contents, "比较三种阈值", JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,texts.toArray(),texts.get(texts.size()-1));
        if(v>=0&&v<ids.size()){
            sync=true;threshold.setSelectedIndex(Arrays.asList("otsu","fixed","review","triangle","li").indexOf(ids.get(v)));sync=false;
            capture("algorithm");
        }
    }
}
