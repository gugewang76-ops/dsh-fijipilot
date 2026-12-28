package lens;

import ij.ImagePlus;
import ij.gui.*;
import java.awt.*;
import java.util.List;
import javax.swing.*;
import static lens.Controls.*;
import static lens.Segments.check;

final class ReviewUI {
    final Desk d;
    final JPanel page=stack();
    final JLabel stats=new JLabel("请先在分析页勾选粘连核或密集核");
    final JTextArea guide=area(5);
    final JCheckBox red=Controls.check("红色阈值");
    final JCheckBox mark=Controls.check("显示疑点");
    final ReviewCrop.Thumbnail inset=new ReviewCrop.Thumbnail();
    int focus=-1;
    boolean busy;
    PointDraft preview;
    private static final String TIP="先在工作副本点细胞中心。可用多点工具再点 1 至 6 处邻居，点「点选预览」。只在确认轮廓后计数。";
    ReviewUI(Desk host){
        d=host;
        section(page,"01   逐个检查细胞或核    /    原图不变");
        page.add(row(stats,d.primary("advScan","查找分合建议 →")));
        mark.setSelected(true);
        mark.addActionListener(e->{if(d.a!=null)d.draw();});
        red.addActionListener(e->{if(d.a!=null)d.draw();});
        page.add(row(d.b("qcPrevious","上个疑点"),d.primary("qcNext","下个疑点"),d.b("qcMiss","查漏检候选")));
        page.add(row(mark,red,d.b("qcLabels","查看编号图"),d.b("qcTrial","疑点试画")));
        d.buttons.get("qcTrial").setToolTipText("用当前疑点的内部点试画另一版轮廓。只供比较，未必更准。点右图核对后再决定。");
        guide.setText("在分析页选择「粘连核」或「密集核」，点「采纳并重算」。");
        JScrollPane pane=new JScrollPane(guide);
        JPanel group=new JPanel(new BorderLayout(5,0));group.setMaximumSize(new Dimension(2000,110));group.setOpaque(false);
        group.add(pane,BorderLayout.CENTER);group.add(inset,BorderLayout.EAST);page.add(group);
        section(page,"02   在工作副本标记    /    手动纠错");
        page.add(row(d.primary("qcInclude","纳入此处"),d.b("qcExclude","排除此处"),d.b("qcOutline","改画此处"),d.b("qcNew","手绘补入")));
        page.add(row(d.b("qcSplit","沿线分开"),d.primary("qcDual","双点试分"),d.b("qcMerge","合并选中实例")));
        d.buttons.get("qcDual").setToolTipText(PointSplit.TIP);
        page.add(row(d.b("qcPoint","点选预览"),d.primary("qcUse","采纳轮廓"),d.b("qcRetry","返回点位"),d.b("qcCancel","清除预览")));
        for(String k:new String[]{"qcPoint","qcUse","qcRetry","qcCancel"})d.buttons.get(k).setEnabled(false);
        d.buttons.get("qcUse").setToolTipText("将当前选区作为本图轮廓，重算面积与强度。需要另点「学习本图复核」才会更新个人经验。");
        JTextArea text=area(4);
        text.setText("点选预览只勾第一个目标，其余点排除邻居。双点试分请在一个轮廓内点两个目标。合并请点选不同的相邻实例。");
        text.setMaximumSize(new Dimension(2000,60));page.add(text);
        page.add(row(d.b("qcUndo","撤销修正"),d.b("qcClear","清除计数修正")));
        page.add(row(d.primary("qcSurvey","逐块查漏"),d.b("qcCompare","对照标注")));
        page.add(row(d.b("qcMethods","比较分割方法")));
        d.buttons.get("qcMethods").setToolTipText("同一张图看原信号、当前轮廓和另一种方法。已有修正或核定时只比较，不替换。");
        d.buttons.get("qcSurvey").setToolTipText("按区域核对当前轮廓，也检查没有提示的位置。点击目标可把点送回工作图。");
        d.buttons.get("qcCompare").setToolTipText("先打开同视野的实例编号图或二值掩膜，比较完整视野并定位差异。不改变测量或训练模型。");
        section(page,"03   个人经验    /    先看建议，再决定是否学习");
        page.add(row(d.b("labOpen","个人模型"),d.primary("labRankQC","只排复核顺序"),d.b("labApplyQC","整图预览经验")));
        d.buttons.get("labRankQC").setToolTipText("只改变提示顺序和复核标记，保留所有轮廓、计数和强度。");
        page.add(row(d.primary("labLearnQC","学习本图复核"),new JLabel("手动确认后才写入本机")));
        page.add(row(d.b("qcBack","← 分析"),d.b("detailsQC","明细表"),d.b("labUndo","撤销模型预览")));
        d.tabs.addTab("计数复核",page);
    }
    void reset(){focus=-1;preview=null;}
    void update(){
        if(d.a==null)return;
        Result r=d.a.result;
        boolean editable=PointContour.editable(d.a)&&!busy&&preview==null;
        boolean enabled=PointContour.supported(d.a);
        boolean split=preview instanceof PointSplit;
        if(d.a.survey!=null){
            if(!d.a.survey.matches(d.a))d.a.survey=null;
            else d.a.survey.synchronize(d.a);
        }
        String other=MethodTrial.alternative(d.a);
        d.buttons.get("qcMethods").setVisible(!other.isEmpty());
        d.buttons.get("qcMethods").setEnabled(!other.isEmpty()&&!busy&&preview==null);
        if(!other.isEmpty())d.buttons.get("qcMethods").setText("比较"+MethodTrial.label(other));
        d.buttons.get("qcSurvey").setEnabled(r.instances!=null&&!busy&&preview==null);
        d.buttons.get("qcSurvey").setText("逐块查漏"+(d.a.survey==null?"":" · "+d.a.survey.summary()+" · 核定 "+d.a.survey.checks.count()));
        d.buttons.get("qcCompare").setEnabled(r.instances!=null&&!busy&&preview==null);
        d.buttons.get("qcDual").setEnabled(r.instances!=null&&!busy&&preview==null);
        d.buttons.get("qcUse").setText(split?"采纳试分":"采纳轮廓");
        d.buttons.get("qcUse").setToolTipText(split?"采纳双色预览。若副本有分界线则按手改线分开，两点需在不同侧。":"确认当前面积选区，重算本图。需要另点学习才会更新个人经验。");
        d.buttons.get("qcPoint").setEnabled(editable&&enabled);
        d.buttons.get("qcTrial").setEnabled(editable&&enabled&&focus>=0&&ReviewPins.cell(r.suspects,focus)!=null);
        d.buttons.get("qcPoint").setToolTipText(enabled?TIP:"先用核引导自动分析。点选仅用于已匹配的培养细胞或非商业组织模型");
        for(String k:new String[]{"qcUse","qcRetry","qcCancel"})d.buttons.get(k).setEnabled(preview!=null&&!busy);
        for(String name:new String[]{"qcInclude","qcExclude","qcOutline","qcNew"})d.buttons.get(name).setEnabled(editable);
        d.buttons.get("countQC").setText(r.suspects.isEmpty()?"计数复核":"复核 "+r.suspects.size()+" 处");
        stats.setText(r.instances==null?"请先分割实例":r.rows.size()+" 个实例 · 疑点 "+r.suspects.size()+" 处");
        stats.setToolTipText("已修正 "+(d.a.instanceEdits.size()+d.a.cellEdits.size())+" 次");
        d.buttons.get("qcMiss").setEnabled(ReviewPins.nextMiss(r.suspects,-1)>=0);
        if(focus>=r.suspects.size())focus=-1;
        inset.set(d.a,focus);red.setEnabled(d.a.cellPlan==null);
        if(preview!=null){
            inset.point(preview,d.work);
            if(split)guide.setText("尚未分开 · "+preview.describe()+"\n青色与黄色代表两侧。可在副本画线代替预览，或返回点位再选。请核对后点「采纳试分」。");
            else guide.setText((preview.uncertain?"建议补点或改画 · ":"待确认 · ")+preview.describe()+
                "\n点右图比较面积和原始强度，青为原候选，黄为当前选区。可直接改画，核对后采纳。清除预览可保留原结果。");
            guide.setCaretPosition(0);return;
        }
        if(busy){guide.setText("正在本机勾画细胞，请保留点位…");return;}
        guide.setText(r.instances==null?"在分析页勾选「粘连核」或「密集核」，点击「采纳并重算」。":
            ReviewNotes.label(r.suspects,focus)+(d.a.cellPlan==null?"":"\n"+(d.a.cellPlan.smart?CellPlan.explain(r.summary):d.a.cellPlan.label())+" · 测量 C"+d.a.p.channel+
            (inset.isVisible()?d.buttons.get("qcTrial").isEnabled()?"\n可点「疑点试画」对照第二版，未必更准。点右图放大。":"\n点右图放大 · 紫为核，绿为胞质，黄圈为中心":""))+(d.a.instanceModel==null?"":d.a.instanceModel.ordering?"\n只调整复核优先级。"+r.summary.getOrDefault("cellOrderPolicy","单细胞继续使用图像证据")+(r.summary.containsKey("cellOrderMatched")?" · 本图匹配 "+r.summary.get("cellOrderMatched")+" 处":""):"\n已应用分开 "+r.summary.get("learnedSplits")+"、合并 "+r.summary.get("learnedMerges")+"。")+"\n橙框为自动结果的原始提示，黄框为当前疑点。修改后重新编号，并移除已改对象的提示。");guide.setCaretPosition(0);
    }
    void paint(Overlay marks){
        if(d.tabs.getSelectedComponent()!=page||!mark.isSelected()||d.a==null||d.a.wb())return;
        if(preview!=null){
            if(preview instanceof PointSplit){
                Roi a=(Roi)preview.roi.clone(),b=(Roi)((PointSplit)preview).other.clone();
                a.setStrokeColor(new Color(56,221,235));b.setStrokeColor(new Color(255,220,66));
                a.setFillColor(new Color(56,221,235,70));b.setFillColor(new Color(255,220,66,72));
                marks.add(a);marks.add(b);
            }
            Polygon p=preview.points.getPolygon();
            for(int i=0;i<p.npoints;i++){
                Roi ring=new OvalRoi(p.xpoints[i]-3,p.ypoints[i]-3,7,7);
                ring.setStrokeColor(preview instanceof PointSplit?Color.WHITE:i==0?Color.YELLOW:new Color(255,113,88));marks.add(ring);
            }
            return;
        }
        ReviewNotes.paint(marks,d.a.result.suspects,focus,d.work.getWidth(),d.work.getHeight());
        CellCheck c=CellCheck.lookup(d.a,focus);
        if(c!=null&&c.missed!=null){
            int w=d.work.getWidth();
            ij.process.ByteProcessor bp=new ij.process.ByteProcessor(w,d.work.getHeight());
            for(int i:c.missed)bp.set(i,255);
            bp.setThreshold(255,255,0);
            Roi proposed=new ij.plugin.filter.ThresholdToSelection().convert(bp);
            if(proposed!=null){proposed.setStrokeColor(Color.YELLOW);proposed.setStrokeWidth(2);marks.add(proposed);}
        }
    }
    static void reveal(ImagePlus work,Roi roi){
        ImageCanvas canvas=work.getCanvas();
        if(canvas==null)return;
        Rectangle b=roi.getBounds(),src=new Rectangle(canvas.getSrcRect());
        src.x=Math.max(0,Math.min(work.getWidth()-src.width,b.x+b.width/2-src.width/2));
        src.y=Math.max(0,Math.min(work.getHeight()-src.height,b.y+b.height/2-src.height/2));
        canvas.setSourceRect(src);canvas.repaint();
    }
    void startPoint(boolean dual,BoundaryAdvisor.Hint hint){startPoint(dual,hint,null);}
    private void startPoint(boolean dual,BoundaryAdvisor.Hint hint,CellCheck preset){
        check(!busy&&preview==null&&(dual||PointContour.supported(d.a)&&PointContour.editable(d.a)),"请先进行匹配的整细胞分析");
        final ImagePlus image=d.work;
        final String help=dual?PointSplit.TIP:TIP;
        if(preset==null){
            if(image.getRoi()==null){guide.setText(help);d.say(help);image.getWindow().toFront();return;}
            check(image.getRoi() instanceof PointRoi,help);
        }else check(image.getRoi()==null,"工作图上有选区，请先处理选区或取消选择再试画");
        final Analysis a=d.a;
        final Result state=a.result;
        final PointRoi points=preset==null?(PointRoi)image.getRoi().clone():null;
        final String before=Desk.fingerprint(image.getRoi());
        busy=true;update();d.say("正在本机生成一处轮廓预览…");
        new SwingWorker<PointDraft,Void>(){
            protected PointDraft doInBackground(){return preset!=null?OutlineTrial.preview(a,preset,null):dual?PointSplit.prepare(a,points,hint,null):PointContour.prepare(a,points,null);}
            protected void done(){
                busy=false;
                if(a!=d.a||image!=d.work||!d.isDisplayable())return;
                try{
                    PointDraft shape=get();
                    d.ready();
                    check(state==a.result&&before.equals(Desk.fingerprint(image.getRoi()))&&!d.dirty()&&d.nativeLevels().equals(d.lastNative),
                        "点位、参数或结果已改变，保留当前操作。请重新预览");
                    if(dual){image.deleteRoi();d.selectedBefore="";}else image.setRoi((Roi)shape.roi.clone());
                    preview=shape;d.hidden=false;mark.setSelected(true);d.revision++;
                    d.tabs.setSelectedComponent(page);update();d.draw();reveal(image,shape.roi);
                    d.say((dual?"预览中 · ":shape.uncertain?"建议补点或改画 · ":"待确认 · ")+shape.describe());
                }catch(Exception e){
                    update();Throwable x=e.getCause()==null?e:e.getCause();
                    d.fail(x);guide.setText(Desk.message(x)+"\n"+help);guide.setCaretPosition(0);
                }
            }
        }.execute();
    }
    boolean pending(){return preview!=null;}
    private void clearPoint(boolean restore){
        check(preview!=null,"请先点选预览");
        boolean active=preview.owner==d.a&&d.work!=null&&d.work.getWindow()!=null;
        if(restore)check(active,"副本已关闭，请清除预览后重新绑定");
        if(active){
            if(restore)d.work.setRoi((PointRoi)preview.points.clone());else d.work.deleteRoi();
            d.selectedBefore="";
        }
        preview=null;d.revision++;update();d.draw();d.say(restore?"已恢复点位，调整后请重新预览":"已清除预览，原计数未改变");
    }
    void action(String id){
        if(id.equals("qcCancel")||id.equals("qcRetry")){clearPoint(id.equals("qcRetry"));return;}
        if(id.equals("qcBack")){d.tabs.setSelectedIndex(0);return;}
        d.ready();Analysis a=d.a;
        check(d.vision.draft==null,"请先采纳或清除视觉候选");
        check(!a.wb()&&a.result.instances!=null,"请先在 IF 分析中勾选粘连核或密集核并采纳");
        check(!d.dirty()&&d.nativeLevels().equals(d.lastNative),"请先采纳参数修改");
        if(id.equals("countQC")){d.tabs.setSelectedComponent(page);update();d.draw();return;}
        if(id.equals("qcPoint")||id.equals("qcDual")){startPoint(id.equals("qcDual"),null);return;}
        if(id.equals("qcTrial")){
            CellCheck target=ReviewPins.cell(a.result.suspects,focus);
            check(target!=null,"请先用「下个疑点」定位待核的整细胞");
            startPoint(false,null,target);return;
        }
        if(id.equals("qcMethods")){MethodTrial.open(this);return;}
        if(id.equals("qcSurvey")){SurveyWindow.open(this);return;}
        if(id.equals("qcCompare")){CompareWindow.choose(this);return;}
        if(id.equals("qcLabels")){
            ImagePlus labels=a.result.instances.duplicate();labels.setTitle("Instances · "+a.src.getTitle());
            labels.setDisplayRange(0,Math.max(1,a.result.rows.size()));labels.show();return;
        }
        if(id.equals("qcNext")||id.equals("qcPrevious")||id.equals("qcMiss")){
            check(d.work.getRoi()==null,"副本上有未处理的标记。请先完成本处修改，或取消选区后再切换疑点");
            List<Roi> cues=a.result.suspects;
            check(!cues.isEmpty(),"没有明显疑点，仍请检查漏分和过分割");
            int proposed=id.equals("qcMiss")?ReviewPins.nextMiss(cues,focus):
                id.equals("qcPrevious")?(focus<=0?cues.size()-1:focus-1):(focus+1)%cues.size();
            check(proposed>=0,"没有标出的漏检候选，仍请核对原图");
            focus=proposed;mark.setSelected(true);
            d.hidden=false;update();d.draw();reveal(d.work,cues.get(focus));d.say(ReviewNotes.label(cues,focus));return;
        }
        if(id.equals("qcUse")){
            check(preview!=null,"请先点选预览");
            if(preview instanceof PointSplit&&(d.hidden||!mark.isSelected()||d.work.getHideOverlay())){
                d.work.setHideOverlay(false);mark.setSelected(true);d.hidden=false;d.draw();
                d.say("已恢复试分边界。请看清两侧，确认后再点「采纳试分」");return;
            }
            BoundaryAdvisor.Hint original=preview instanceof PointSplit?((PointSplit)preview).suggestion:null;
            preview.commit(a,d.work.getRoi());
            if(original!=null)d.boundary.recordPointDecision(a,original);
            if(a.editExperiment.isEmpty())a.editExperiment=d.library.name();
            if(d.flow.recording&&d.flow.owner==a&&d.flow.size()<Workflow.LIMIT-1){d.flow.append("CHECK");d.flow.render(d.flow.size()-1);}
        }else if(id.equals("qcInclude")||id.equals("qcExclude")||id.equals("qcOutline")||id.equals("qcNew")){
            int mode=id.equals("qcInclude")?1:id.equals("qcExclude")?0:id.equals("qcOutline")?2:3;
            Roi selection=d.work.getRoi();
            check(mode>1||selection==null||selection instanceof PointRoi,"当前标记不是单点。请点「改画此处」或「手绘补入」，也可取消选区");
            CellCheck q=selection instanceof PointRoi?CellCheck.point(a,selection):CellCheck.lookup(a,focus);
            CellCheck.edit(a,q,mode,selection);
            if(a.editExperiment.isEmpty())a.editExperiment=d.library.name();
            if(d.flow.recording&&d.flow.owner==a&&d.flow.size()<Workflow.LIMIT-1){d.flow.append("CHECK");d.flow.render(d.flow.size()-1);}
        }else if(id.equals("qcClear")){
            check(a.hasFeedback(),"尚无计数修正");
            if(!d.yes("清除这张图的纳入、排除、手绘、分合和保留记录，回到自动编号？"))return;
            a.resetCounts();
        }else if(id.equals("qcUndo")){
            check(!a.history.isEmpty()&&(a.history.getLast().edits.size()<a.instanceEdits.size()||
                a.history.getLast().objects.size()<a.cellEdits.size()||a.history.getLast().kept.size()<a.kept.size()),
                "请先在分析页撤销后续操作");
            a.undo();
        }else if(id.equals("qcSplit")||id.equals("qcMerge")){
            a.fixCount(id.equals("qcSplit"),d.work.getRoi());
            if(a.editExperiment.isEmpty())a.editExperiment=d.library.name();
            if(d.flow.recording&&d.flow.owner==a&&d.flow.size()<Workflow.LIMIT-1){d.flow.append("CHECK");d.flow.render(d.flow.size()-1);}
        }else throw new IllegalArgumentException("未知复核动作");
        reset();d.work.deleteRoi();d.selectedBefore="";d.hidden=false;d.refresh();d.say("当前 "+a.result.rows.size()+" 个实例，修改只用于本图");
    }
}
