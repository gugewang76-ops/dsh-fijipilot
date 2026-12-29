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
    final JTextArea text=area(4);
    final JPanel settingsRow,pointRow,priorityRow;
    final JPanel group=new JPanel(new BorderLayout(5,0));
    final JLabel priorityCount=new JLabel("");
    final JComboBox<String> density=new JComboBox<>(new String[]{"每组 8 处","仅当前","整组标记"});
    final JCheckBox red=Controls.check("红色阈值");
    final JCheckBox mark=Controls.check("显示疑点");
    final ReviewCrop.Thumbnail inset=new ReviewCrop.Thumbnail();
    int focus=-1;
    boolean busy;
    PointDraft preview;
    private static final String TIP="先在工作副本点目标中心。可用多点工具再点 1 至 6 处邻居，点「点选预览」。只在确认轮廓后计数。";
    ReviewUI(Desk host){
        d=host;
        section(page,"01   逐个检查细胞或核    /    原图不变");
        page.add(row(stats,d.primary("advScan","查找分合建议 →")));
        mark.setSelected(true);
        mark.addActionListener(e->{if(d.a!=null)d.draw();});
        red.addActionListener(e->{if(d.a!=null)d.draw();});
        page.add(row(d.b("qcPrevious","上个疑点"),d.primary("qcNext","下个疑点"),d.b("qcMiss","查漏检候选")));
        priorityRow=row(d.b("qcFirst","下一优先项"),priorityCount);
        priorityRow.setVisible(false);page.add(priorityRow);
        d.buttons.get("qcFirst").setToolTipText("优先看轮廓依据偏弱的已计入对象、较有标记支持的漏检候选和类似过往修正的位置。「下个疑点」保留查漏位置，可能穿插其余待核项。");
        density.setVisible(false);
        density.setToolTipText("仅改变屏幕标记数量。所有疑点仍可逐一查看，导出保留完整列表。");
        density.addActionListener(e->{if(d.a!=null)d.draw();});
        settingsRow=row(mark,red,d.b("qcLabels","查看编号图"),d.b("qcTrial","疑点试画"));
        page.add(settingsRow);
        d.buttons.get("qcTrial").setToolTipText("用当前疑点的内部点试画另一版轮廓。只供比较，未必更准。点右图核对后再决定。");
        guide.setText("在分析页选择「粘连核」或「密集核」，点「采纳并重算」。");
        JScrollPane pane=new JScrollPane(guide);
        group.setMaximumSize(new Dimension(2000,110));group.setOpaque(false);
        group.setPreferredSize(new Dimension(340,100));group.setMinimumSize(new Dimension(215,76));
        group.add(pane,BorderLayout.CENTER);group.add(inset,BorderLayout.EAST);page.add(group);
        section(page,"02   在工作副本标记    /    手动纠错");
        page.add(row(d.primary("qcInclude","纳入此处"),d.b("qcExclude","排除此处"),d.b("qcOutline","改画此处"),d.b("qcNew","手绘补入")));
        page.add(row(d.b("qcSplit","沿线分开"),d.primary("qcDual","双点试分"),d.b("qcMerge","合并选中实例")));
        d.buttons.get("qcDual").setToolTipText(PointSplit.TIP);
        pointRow=row(d.b("qcPoint","点选预览"),d.primary("qcUse","采纳轮廓"),d.b("qcRetry","返回点位"),d.b("qcCancel","清除预览"));
        page.add(pointRow);
        d.b("qcSwitch","看模型分界").setVisible(false);
        d.buttons.get("qcSwitch").setToolTipText("用相同两点比较两版分界。只改变双色预览，确认前不改计数。");
        d.b("qcKeep","核定原轮廓").setFont(d.buttons.get("qcPoint").getFont());
        d.buttons.get("qcKeep").setVisible(false);
        d.buttons.get("qcKeep").setToolTipText("放弃这个试画，明确核定原决定。只记入本图，另点「学习本图复核」后才影响个人排序。");
        d.buttons.get("qcCancel").setToolTipText("仅放弃预览，原结果不变。不会留下采纳、修改或拒绝记录。");
        d.b("qcBox","粗框试画").setFont(d.buttons.get("qcPoint").getFont());
        d.buttons.get("qcBox").setVisible(false);
        d.buttons.get("qcBox").setToolTipText(BoxContour.TIP);
        for(String k:new String[]{"qcPoint","qcUse","qcRetry","qcCancel"})d.buttons.get(k).setEnabled(false);
        d.buttons.get("qcUse").setToolTipText("将当前选区作为本图轮廓，重算面积与强度。需要另点「学习本图复核」才会更新个人经验。");
        text.setText("点选预览只勾第一个目标，其余点排除邻居。双点试分请在一个轮廓内点两个目标。合并请点选不同的相邻实例。");
        text.setMaximumSize(new Dimension(2000,60));page.add(text);
        page.add(row(d.b("qcBrush","局部修边"),d.b("qcUndo","撤销修正"),d.b("qcClear","清除计数修正")));
        d.buttons.get("qcBrush").setToolTipText(ContourBrush.TIP);
        page.add(row(d.primary("qcSurvey","逐块查漏"),d.b("qcEdges","触边与查漏"),d.b("qcCompare","对照标注")));
        d.buttons.get("qcEdges").setToolTipText("查看触边统计。按图边、图内和未计入等条件筛选待核对象，选中后回工作图定位。");
        page.add(row(d.b("qcMethods","比较分割方法"),d.b("qcMarker","对照 proSPC"),d.b("qcShore","对照 proSPC 2")));
        d.buttons.get("qcShore").setVisible(false);
        d.buttons.get("qcShore").setToolTipText("仅用于 DAPI 与 proSPC 的稀疏肺组织，非商业试用。在同一张原图核对两版轮廓，可逐个取用。");
        d.buttons.get("qcMarker").setVisible(false);
        d.buttons.get("qcMarker").setToolTipText("仅用于 DAPI 与 proSPC 配对的稀疏肺组织，非商业研究试用。可点右图取一个轮廓，未确认不改变测量。");
        d.buttons.get("qcMethods").setToolTipText("同一张图看原信号、当前轮廓和另一种方法。已有修正或核定时只比较，不替换。");
        d.buttons.get("qcSurvey").setToolTipText("按区域核对当前轮廓，也检查没有提示的位置。点击目标可把点送回工作图。");
        d.buttons.get("qcCompare").setToolTipText("先打开同视野的实例编号图或二值掩膜，比较完整视野并定位差异。不改变测量或训练模型。");
        section(page,"03   个人经验    /    先看建议，再决定是否学习");
        page.add(row(d.b("labOpen","个人模型"),d.primary("labRankQC","只排复核顺序"),d.b("labApplyQC","整图预览经验")));
        d.buttons.get("labRankQC").setToolTipText("只改变提示顺序和复核标记，保留所有轮廓、计数和强度。");
        page.add(row(d.primary("labLearnQC","学习本图复核"),new JLabel("手动确认后才写入本机")));
        page.add(row(d.b("qcBack","← 分析"),d.b("detailsQC","明细表"),d.b("labUndo","撤销模型预览")));
        // Keep room for a readable cue and its local crop even on a narrow display.
        for(Component item:page.getComponents()){
            if(item instanceof JPanel&&item!=group){
                ((JPanel)item).setMaximumSize(new Dimension(2000,31));
                ((JPanel)item).setPreferredSize(new Dimension(340,30));
            }else if(item instanceof JLabel){
                ((JLabel)item).setMaximumSize(new Dimension(2000,23));
                ((JLabel)item).setBorder(javax.swing.BorderFactory.createEmptyBorder(3,0,2,0));
            }
        }
        d.tabs.addTab("计数复核",page);
    }
    void reset(){focus=-1;preview=null;}
    void update(){
        if(d.a==null)return;
        Result r=d.a.result;
        boolean small=d.a.cellPlan!=null&&d.a.cellPlan.compact;
        boolean editable=PointContour.editable(d.a)&&!busy&&preview==null;
        boolean enabled=PointContour.supported(d.a);
        boolean clicks=ScalePrompt.supported(d.a),showPoints=!small||clicks;
        boolean split=preview instanceof PointSplit;
        d.buttons.get("qcBrush").setEnabled(ContourBrush.supported(d.a)&&!busy&&!split);
        if(d.a.survey!=null){
            if(!d.a.survey.matches(d.a))d.a.survey=null;
            else d.a.survey.synchronize(d.a);
        }
        String other=MethodTrial.alternative(d.a);
        d.buttons.get("qcMethods").setVisible(!other.isEmpty());
        d.buttons.get("qcMethods").setEnabled(!other.isEmpty()&&!busy&&preview==null);
        boolean tissue=d.a.cellPlan!=null&&"FP-Tissue-2".equals(MethodTrial.algorithm(d.a));
        boolean specific=tissue||d.a.cellPlan!=null&&ShoreCells.NAME.equals(MethodTrial.algorithm(d.a));
        boolean second=tissue||d.a.cellPlan!=null&&ProSpc.NAME.equals(MethodTrial.algorithm(d.a));
        d.buttons.get("qcShore").setVisible(second);
        d.buttons.get("qcShore").setEnabled(second&&!busy&&preview==null);
        d.buttons.get("qcMarker").setVisible(specific||small);
        d.buttons.get("qcMarker").setEnabled((specific||small)&&!busy&&preview==null);
        d.buttons.get("qcMarker").setText(small?(CompactNuclei.scales(d.a.cellPlan.method)?"对照 DAPI 组织核":CompactNuclei.section(d.a.cellPlan.method)?"对照密集小核":"对照切片亮核"):"对照 proSPC");
        d.buttons.get("qcMarker").setToolTipText(small?"在同一核通道上比较两种方法，外扩像素保持一致。有人工修改时只比较。":"仅用于 DAPI 与 proSPC 配对的稀疏肺组织，非商业研究试用。可点右图取一个轮廓，未确认不改变测量。");
        if(!other.isEmpty())d.buttons.get("qcMethods").setText("比较"+MethodTrial.label(other));
        d.buttons.get("qcSurvey").setEnabled(r.instances!=null&&!busy&&preview==null);
        boolean grouped=ScaleOrder.grouped(d.a);
        int openTiles=grouped?(d.a.survey!=null?d.a.survey.remaining():
                ((d.a.gray.getWidth()+FieldSurvey.SPAN-1)/FieldSurvey.SPAN)*((d.a.gray.getHeight()+FieldSurvey.SPAN-1)/FieldSurvey.SPAN)):0;
        String progress=grouped?" · "+(openTiles>0?"还有 "+openTiles+" 块待核":"已核完各块")+" · 已核定 "+(d.a.survey==null?0:d.a.survey.checks.count())+" 个":
            d.a.survey==null?"":" · "+d.a.survey.summary()+" · 核定 "+d.a.survey.checks.count();
        JButton survey=d.buttons.get("qcSurvey");
        int remaining=d.a.survey==null?openTiles:d.a.survey.remaining();
        survey.setText(grouped||d.a.survey!=null?"逐块查漏"+(remaining>0?" · 余 "+remaining:" · 已查看"):"逐块查漏");
        survey.setToolTipText("逐块查漏"+progress+"。点击目标可把点送回工作图。");
        d.buttons.get("qcCompare").setEnabled(r.instances!=null&&!busy&&preview==null);
        d.buttons.get("qcEdges").setEnabled(CellAudit.active(r)&&r.instances!=null&&!busy&&preview==null);
        d.buttons.get("qcDual").setEnabled(r.instances!=null&&!busy&&preview==null);
        boolean beside=preview instanceof PointContour&&((PointContour)preview).addingBeside();
        d.buttons.get("qcUse").setText(split?"采纳试分":beside?"确认补入":"采纳轮廓");
        d.buttons.get("qcUse").setToolTipText(beside?"确认独立目标后计数加一。邻居轮廓和原值积分保留。可撤销，不会自动学习。":split?"采纳双色预览。若副本有分界线则按手改线分开，两点需在不同侧。":"确认当前面积选区，重算本图。需要另点学习才会更新个人经验。");
        boolean box=preview instanceof PointContour&&((PointContour)preview).retryBox();
        boolean boxReady=BoxContour.supported(d.a);
        PointContour cell=preview instanceof PointContour?(PointContour)preview:null;
        boolean allowKeep=cell!=null&&cell.canKeep();
        boolean choice=split&&((PointSplit)preview).alternate!=null;
        JButton first=d.buttons.get(choice?"qcSwitch":allowKeep?"qcKeep":"qcPoint");
        d.buttons.get("qcSwitch").setVisible(choice);
        d.buttons.get("qcSwitch").setEnabled(choice&&!busy);
        if(choice)first.setText(((PointSplit)preview).assisted?"看图像分界":"看模型分界");
        if(pointRow.getComponent(0)!=first){
            pointRow.remove(0);pointRow.add(first,0);
            pointRow.revalidate();pointRow.repaint();
        }
        d.buttons.get("qcKeep").setVisible(allowKeep);
        d.buttons.get("qcKeep").setEnabled(allowKeep&&!busy);
        if(allowKeep)d.buttons.get("qcKeep").setText(cell.target.id>0?"核定原轮廓":"确认不计入");
        d.buttons.get("qcPoint").setEnabled(editable&&enabled);
        d.buttons.get("qcBox").setEnabled(editable&&boxReady);
        boolean showBox=boxReady&&preview==null;
        JButton action=d.buttons.get(showBox?"qcBox":"qcRetry");
        if(pointRow.getComponent(2)!=action){
            pointRow.remove(2);pointRow.add(action,2);
            pointRow.revalidate();pointRow.repaint();
        }
        d.buttons.get("qcBox").setVisible(showBox);
        d.buttons.get("qcRetry").setText(box?"返回粗框":"返回点位");
        d.buttons.get("qcTrial").setEnabled(editable&&enabled&&focus>=0&&ReviewPins.cell(r.suspects,focus)!=null);
        d.buttons.get("qcPoint").setToolTipText(enabled?TIP:small?"多尺度组织核的点选限仅核范围，无外扩":"请先选择支持点选的核引导方法");
        for(String k:new String[]{"qcUse","qcRetry","qcCancel"})d.buttons.get(k).setEnabled(preview!=null&&!busy);
        for(String name:new String[]{"qcInclude","qcExclude","qcOutline","qcNew"})d.buttons.get(name).setEnabled(editable);
        d.buttons.get("countQC").setText(r.suspects.isEmpty()?"计数复核":"复核 "+r.suspects.size()+" 处");
        stats.setText(r.instances==null?"请先分割实例":r.rows.size()+" 个实例 · 疑点 "+r.suspects.size()+" 处");
        stats.setToolTipText("已修正 "+(d.a.instanceEdits.size()+d.a.cellEdits.size())+" 次");
        d.buttons.get("qcMiss").setEnabled(ReviewPins.nextMiss(r.suspects,-1)>=0);
        if(focus>=r.suspects.size())focus=-1;
        inset.set(d.a,focus);red.setEnabled(d.a.cellPlan==null);
        int urgent=grouped?ReviewPins.priorityCount(r.suspects,false):0;
        int recover=grouped?ReviewPins.priorityCount(r.suspects,true):0;
        priorityRow.setVisible(grouped);
        priorityCount.setText("已计入 "+urgent+" · 未计入 "+recover+" · 其余 "+Math.max(0,r.suspects.size()-urgent-recover));
        d.buttons.get("qcFirst").setEnabled(grouped&&urgent+recover>0&&preview==null&&!busy);
        if((small||grouped)!=density.isVisible()||settingsRow.getComponentCount()!=(showPoints?4:3)){
            settingsRow.removeAll();
            settingsRow.add(mark);settingsRow.add(small||grouped?density:red);settingsRow.add(d.buttons.get("qcLabels"));
            if(showPoints)settingsRow.add(d.buttons.get("qcTrial"));
            settingsRow.revalidate();settingsRow.repaint();
        }
        density.setVisible(small||grouped);red.setVisible(!small&&!grouped);
        pointRow.setVisible(showPoints&&(!grouped||enabled)||preview!=null);
        d.buttons.get("qcTrial").setVisible(showPoints&&(!grouped||enabled));
        CellCheck active=small?CellCheck.lookup(d.a,focus):null;
        boolean conflict=active!=null&&active.rimConflict;
        d.buttons.get("qcInclude").setText(conflict?"核对并重分":"纳入此处");
        d.buttons.get("qcInclude").setToolTipText(conflict?"将先显示受影响的编号、像素数和新积分，确认后重新分配外扩区":"加入当前结果，原图不变");
        d.buttons.get("qcPoint").setVisible(showPoints);
        d.buttons.get("qcRetry").setVisible(preview!=null||showPoints&&!boxReady);
        d.buttons.get("qcCancel").setVisible(showPoints||preview!=null);
        d.buttons.get("qcUse").setVisible(showPoints||preview!=null);
        String help=choice?"双色为当前分法。可切换分界或直接画线修改。确认后会按所见版本重算两个对象，前景总像素不变。":
            cell!=null&&cell.drawn()?"黄色为手动修边预览。可再点「局部修边」。采纳后更新本图，清除预览不留记录。":allowKeep?"「"+first.getText()+"」记录本图拒绝决定。「清除预览」仅取消。确认后可撤销，另点学习才更新排序。":
            beside?"请核对两个细胞是否独立。点右图看大图，可在副本改画。":
            box?"请核对是否确有新对象。清除预览不改变原结果。":
            clicks&&preview==null?"橙圈优先，蓝圈待核，黄色为当前位置。点选预览只圈第一点，其余点排除邻居。双点试分的两点都是目标。":
            grouped&&preview==null?"橙圈为优先，蓝圈为其他待核，黄色为当前对象。"+(boxReady?"可点选或框一个细胞试画，粗框仅限非商业研究。":"可改画轮廓或双点试分，确认后才改计数。"):
            boxReady?"副本上可点选或框住一个细胞试画。粗框仅限肺组织非商业试用。双点试分请点同一轮廓内两个中心。":
            small?"橙圈按复核顺序分组。备选核须确认后计入。双点试分请在同一个轮廓内选两点，合并请点选相邻实例。":
            "点选预览只勾第一个目标，其余点排除邻居。双点试分请在一个轮廓内点两个目标。合并请点选不同的相邻实例。";
        if(!help.equals(text.getText()))text.setText(help);
        if(preview!=null){
            inset.point(preview,d.work);
            if(split)guide.setText("尚未分开 · "+preview.describe()+"\n青色与黄色代表两侧。可在副本画线代替预览，或返回点位再选。请核对后点「采纳试分」。");
            else if(beside){
                PointContour b=(PointContour)preview;
                guide.setText((b.brushed()?"已修边 · ":"")+"紫红为邻居 #"+b.fringe.number+"，黄色为新选区\n初稿 "+b.count+" px，避让 "+b.fringe.blocked.length+" px\n确认后新增 1 个，邻居不变");
            }
            else guide.setText((box?"尚未采纳 · ":preview.uncertain?"建议补点或改画 · ":"待确认 · ")+preview.describe()+
                "\n点右图比较面积和原始强度，青为原候选，黄为当前选区。可直接改画，核对后采纳。清除预览可保留原结果。");
            guide.setCaretPosition(0);return;
        }
        if(busy){guide.setText("正在本机勾画轮廓，请保留选区或点位…");return;}
        guide.setText(r.instances==null?"在分析页勾选「粘连核」或「密集核」，点击「采纳并重算」。":
            ReviewNotes.label(r.suspects,focus)+(d.a.cellPlan==null?"":"\n"+(d.a.cellPlan.smart?CellPlan.explain(r.summary):d.a.cellPlan.label())+" · 测量 C"+d.a.p.channel+
            (inset.isVisible()?d.buttons.get("qcTrial").isEnabled()?"\n可点「疑点试画」对照第二版，未必更准。点右图放大。":d.a.cellPlan.membrane?"\n点右图放大 · "+(d.a.cellPlan.nucleus==d.a.p.channel?"膜与测量同通道":"紫为膜，绿为测量")+"，黄圈为中心":d.a.cellPlan.compact?"\n点右图放大 · "+(d.a.cellPlan.nucleus==d.a.p.channel?"核与测量同通道":"紫为核，绿为测量")+"，黄圈为中心":"\n点右图放大 · 紫为核，绿为胞质，黄圈为中心":""))+(d.a.instanceModel==null?"":d.a.instanceModel.ordering?"\n只调整复核优先级。"+r.summary.getOrDefault("cellOrderPolicy","单细胞继续使用图像证据")+(r.summary.containsKey("cellOrderMatched")?" · 本图匹配 "+r.summary.get("cellOrderMatched")+" 处":""):"\n已应用分开 "+r.summary.get("learnedSplits")+"、合并 "+r.summary.get("learnedMerges")+"。")+(grouped?"\n橙圈为优先，蓝圈为其他待核，黄色标出当前对象。"+(conflict?"确认纳入后才重新分配外扩区。":""):small?"\n橙圈为本组提示，黄圈为当前疑点。切换标记数量不影响导出。"+(conflict?"拟重分区域为黄线，确认前不改变计量。":""):"\n橙框为自动结果的原始提示，黄框为当前疑点。修改后重新编号，并移除已改对象的提示。"));guide.setCaretPosition(0);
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
        boolean small=d.a.cellPlan!=null&&d.a.cellPlan.compact;
        if(small||ScaleOrder.grouped(d.a))paintNuclei(marks);
        else ReviewNotes.paint(marks,d.a.result.suspects,focus,d.work.getWidth(),d.work.getHeight());
        CellCheck c=CellCheck.lookup(d.a,focus);
        if(c!=null&&c.missed!=null){
            int w=d.work.getWidth();
            int[] pixels=c.rimConflict?RimReview.region(d.a,c):c.missed;
            Roi proposed=RimReview.outline(pixels,w);
            if(proposed!=null){proposed.setStrokeColor(Color.YELLOW);proposed.setStrokeWidth(2);marks.add(proposed);}
        }
    }
    private void paintNuclei(Overlay marks){
        List<Roi> cues=d.a.result.suspects;
        boolean grouped=ScaleOrder.grouped(d.a);
        int mode=density.getSelectedIndex();
        int batch=mode==0?8:mode==1?1:ReviewPins.PAGE;
        int first=Math.max(0,focus)/batch*batch;
        if(mode==1&&focus<0)return;
        for(int i=first;i<Math.min(first+batch,cues.size());i++){
            Rectangle b=cues.get(i).getBounds();
            int pad=grouped&&!d.a.cellPlan.single?(i==focus?15:10):i==focus?7:2;
            Roi ring=new OvalRoi(b.x-pad,b.y-pad,2*pad+1,2*pad+1);
            ring.setName("Review-"+(i+1));ring.setStrokeColor(i==focus?Color.YELLOW:grouped&&!ReviewPins.priority(cues,i)?new Color(80,183,255):new Color(255,132,31));
            ring.setStrokeWidth(i==focus?1.8:1.15);marks.add(ring);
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
    private void startPoint(boolean dual,BoundaryAdvisor.Hint hint,CellCheck preset){startDraft(dual,hint,preset,false);}
    private void startDraft(boolean dual,BoundaryAdvisor.Hint hint,CellCheck preset,boolean box){
        check(!busy&&preview==null&&(dual||PointContour.supported(d.a)&&PointContour.editable(d.a)),"请先选择支持点选的细胞或核分割方法");
        final ImagePlus image=d.work;
        final String help=box?BoxContour.TIP:dual?PointSplit.TIP:TIP;
        if(preset==null){
            if(image.getRoi()==null){guide.setText(help);d.say(help);image.getWindow().toFront();return;}
            if(box)BoxContour.rectangle(image.getRoi(),image.getWidth(),image.getHeight());
            else check(image.getRoi() instanceof PointRoi,help);
        }else check(image.getRoi()==null,"工作图上有选区，请先处理选区或取消选择再试画");
        final Analysis a=d.a;
        final Result state=a.result;
        final Rectangle target=box?new Rectangle(image.getRoi().getBounds()):null;
        final PointRoi points=preset==null&&!box?(PointRoi)image.getRoi().clone():null;
        final String before=Desk.fingerprint(image.getRoi());
        busy=true;update();d.say("正在本机生成一处轮廓预览…");
        new SwingWorker<PointDraft,Void>(){
            protected PointDraft doInBackground(){return box?BoxContour.prepare(a,target,null):preset!=null?OutlineTrial.preview(a,preset,null):dual?PointSplit.prepare(a,points,hint,null):PointContour.prepare(a,points,null);}
            protected void done(){
                busy=false;
                if(a!=d.a||image!=d.work||!d.isDisplayable())return;
                try{
                    PointDraft shape=get();
                    d.ready();
                    check(state==a.result&&before.equals(Desk.fingerprint(image.getRoi()))&&!d.dirty()&&d.nativeLevels().equals(d.lastNative),
                        "选区、参数或结果已改变，保留当前操作。请重新预览");
                    if(dual){image.deleteRoi();d.selectedBefore="";}else image.setRoi((Roi)shape.roi.clone());
                    preview=shape;d.hidden=false;mark.setSelected(true);d.revision++;
                    d.tabs.setSelectedComponent(page);update();d.draw();reveal(image,shape.roi);
                    d.say((box?"尚未采纳 · ":dual?"预览中 · ":shape.uncertain?"建议补点或改画 · ":"待确认 · ")+shape.describe());
                }catch(Exception e){
                    update();Throwable x=e.getCause()==null?e:e.getCause();
                    d.fail(x);guide.setText(Desk.message(x)+"\n"+help+(dual?"":"\n可在目标内单击或保留粗框，点「局部修边」手动勾画。"));guide.setCaretPosition(0);
                }
            }
        }.execute();
    }
    boolean pending(){return preview!=null;}
    private void clearPoint(boolean restore){
        check(preview!=null,"请先点选预览");
        boolean active=preview.owner==d.a&&d.work!=null&&d.work.getWindow()!=null;
        if(restore)check(active,"副本已关闭，请清除预览后重新绑定");
        boolean box=preview instanceof PointContour&&((PointContour)preview).retryBox();
        if(active){
            if(restore)d.work.setRoi(box?((PointContour)preview).retrySelection():(Roi)preview.points.clone());else d.work.deleteRoi();
            d.selectedBefore="";
        }
        preview=null;d.revision++;update();d.draw();d.say(restore&&box?"已恢复粗框，可调整后重新试画":restore?"已恢复点位，调整后请重新预览":"已清除预览，原计数未改变");
    }
    void action(String id){
        if(id.equals("qcCancel")||id.equals("qcRetry")){clearPoint(id.equals("qcRetry"));return;}
        if(id.equals("qcBack")){d.tabs.setSelectedIndex(0);return;}
        d.ready();Analysis a=d.a;
        check(d.vision.draft==null,"请先采纳或清除视觉候选");
        check(!a.wb()&&a.result.instances!=null,"请先在 IF 分析中勾选粘连核或密集核并采纳");
        check(!d.dirty()&&d.nativeLevels().equals(d.lastNative),"请先采纳参数修改");
        if(id.equals("countQC")){d.tabs.setSelectedComponent(page);update();d.draw();return;}
        if(id.equals("qcSwitch")){
            check(preview instanceof PointSplit&&!busy,"请先在同一轮廓内点两处，生成试分预览");
            check(d.work.getRoi()==null,"副本已有手绘线或选区。为保留你的标记，未切换分界");
            preview=((PointSplit)preview).otherDraft(a);
            d.hidden=false;mark.setSelected(true);d.work.setHideOverlay(false);d.revision++;
            update();d.draw();d.say("尚未采纳 · "+preview.describe());return;
        }
        if(id.equals("qcBrush")){BrushDialog.open(this);return;}
        if(id.equals("qcBox")){startDraft(false,null,null,true);return;}
        if(id.equals("qcPoint")||id.equals("qcDual")){startPoint(id.equals("qcDual"),null);return;}
        if(id.equals("qcTrial")){
            CellCheck target=ReviewPins.cell(a.result.suspects,focus);
            check(target!=null,"请先用「下个疑点」定位待核的对象");
            startPoint(false,null,target);return;
        }
        if(id.equals("qcShore")){MethodTrial.open(this,true,true);return;}
        if(id.equals("qcMarker")){MethodTrial.open(this,true);return;}
        if(id.equals("qcMethods")){MethodTrial.open(this);return;}
        if(id.equals("qcSurvey")){SurveyWindow.open(this);return;}
        if(id.equals("qcCompare")){CompareWindow.choose(this);return;}
        if(id.equals("qcEdges")){EdgeDialog.open(this);return;}
        if(id.equals("qcLabels")){
            ImagePlus labels=a.result.instances.duplicate();labels.setTitle("Instances · "+a.src.getTitle());
            labels.setDisplayRange(0,Math.max(1,a.result.rows.size()));labels.show();return;
        }
        if(id.equals("qcNext")||id.equals("qcPrevious")||id.equals("qcMiss")||id.equals("qcFirst")){
            check(d.work.getRoi()==null,"副本上有未处理的标记。请先完成本处修改，或取消选区后再切换疑点");
            List<Roi> cues=a.result.suspects;
            check(!cues.isEmpty(),"没有明显疑点，仍请检查漏分和过分割");
            int proposed=id.equals("qcFirst")?ReviewPins.nextFirst(cues,focus):id.equals("qcMiss")?ReviewPins.nextMiss(cues,focus):
                id.equals("qcPrevious")?(focus<=0?cues.size()-1:focus-1):(focus+1)%cues.size();
            check(proposed>=0,id.equals("qcFirst")?"没有优先项。请查看其他疑点和未核图块":"没有标出的漏检候选，仍请核对原图");
            focus=proposed;mark.setSelected(true);
            d.hidden=false;update();d.draw();reveal(d.work,cues.get(focus));d.say(ReviewNotes.label(cues,focus));return;
        }
        if(id.equals("qcKeep")){
            check(preview instanceof PointContour&&((PointContour)preview).canKeep(),"请先选取有原始候选的试画");
            if(!Desk.fingerprint(preview.roi).equals(Desk.fingerprint(d.work.getRoi()))&&
                !d.yes("当前试画已手动调整。要放弃调整、明确核定试画前的决定吗？"))return;
            ((PointContour)preview).keepOriginal(a);
            if(a.editExperiment.isEmpty())a.editExperiment=d.library.name();
            if(d.flow.recording&&d.flow.owner==a&&d.flow.size()<Workflow.LIMIT-1){d.flow.append("CHECK");d.flow.render(d.flow.size()-1);}
        }else if(id.equals("qcUse")){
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
            if(mode==1&&q!=null&&q.rimConflict){
                int rev=d.revision;
                if(!d.yes(RimReview.detail(a,q)))return;
                check(d.a==a&&d.revision==rev,"分析结果已改变，请再次核对");
                PixelGuard.check(a);
            }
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
