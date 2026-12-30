package lens;

import ij.*;
import ij.gui.*;
import ij.process.ImageProcessor;
import java.util.*;
import java.awt.Rectangle;
import java.awt.Color;

/** One image, one pinned C/Z/T plane. Never draw into, or measure, a thresholded display copy. */
final class Analysis {
    final ImagePlus src,gray;
    final String sourceName;
    FieldSurvey survey;
    final int z,t,sourceId;
    final Params p;
    final List<Roi> regions=new ArrayList<>();
    final List<String> events=new ArrayList<>();
    final Set<Integer> locked=new HashSet<>(),rowMoved=new HashSet<>();
    final Deque<Snapshot> history=new ArrayDeque<>();
    Result result,instanceStart;
    List<BoundaryAdvisor.Hint> advisory;
    boolean nuclearDisagreement;
    void decisions(){
        CellAudit.describe(result);
        result.boundaryReview.clear();
        for(CellCheck.Edit op:cellEdits)result.boundaryReview.add(op.audit(gray.getWidth()));
        for(InstanceChange edit:instanceEdits)if(edit.review!=null)result.boundaryReview.add(edit.review);
        for(BoundaryAdvisor.Hint hint:kept)result.boundaryReview.add(decision("keep",hint));
    }
    static String decision(String choice,BoundaryAdvisor.Hint h){
        return choice+"\t"+(h.split?"split":"merge")+"\t"+h.x+"\t"+h.y+"\t"+(h.viewScale>0?"nuclear_scale_"+h.viewScale+(h.feedback!=0?"_with_feedback":""):h.orderOnly?(h.centreCheck?(h.sample!=null&&h.sample.group==VisitPreference.MEMBRANE?"membrane_centres":"tissue_review_centres"):h.contrast?"nuclear_sensitivity":"tissue_review")+(h.feedback!=0?"_with_feedback":""):h.contrast?(h.feedback!=0?"nuclear_comparison_with_feedback":"nuclear_comparison"):h.place!=null&&h.place.moved()?"context_and_preference_order":h.visual>=0?(h.feedback!=0?"context_and_feedback":"context"):(h.personal?"experience":"geometry"))+"\t"+(h.prompt.isEmpty()?"":h.prompt+" · ")+h.reason+h.evidenceNote();
    }
    PairPlan.Plane second;
    CellPlan cellPlan;
    SeedCells.Output cellOutput;
    ShapeModel instanceModel;
    String editExperiment="";
    void attach(CellPlan cell,SeedCells.Output pixels,ShapeModel model,String experiment){
        cellPlan=cell;cellOutput=pixels;instanceModel=model;editExperiment=experiment;
    }
    ReviewNotes reviewInfo;
    final List<CellCheck.Edit> cellEdits=new ArrayList<>();
    final List<InstanceChange> instanceEdits=new ArrayList<>();
    final List<BoundaryAdvisor.Hint> kept=new ArrayList<>();
    boolean hasFeedback(){return !cellEdits.isEmpty()||!instanceEdits.isEmpty()||!kept.isEmpty();}
    void keep(BoundaryAdvisor.Hint hint){
        Segments.check(hint.stillFits(result),"实例已变动，请重新查找建议");
        saveUndo();kept.add(hint);decisions();
        events.add("保留原状 · "+hint.title()+hint.evidenceNote()+" · 待确认反例");
    }
    void adjust(BoundaryAdvisor.Hint hint,Roi stroke){
        Segments.check(hint.stillFits(result),"实例已变动，请重新查找建议");
        if((hint.viewScale>0||hint.centreCheck)&&!hint.split&&hint.locationOnly())
            Segments.check(stroke!=null&&stroke.getType()==Roi.POINT&&stroke.getPolygon().npoints==2,
                "仅提示位置，请用多点工具在两个待核对象内各点一次");
        InstanceChange edit=new InstanceChange(this,hint.split,stroke);edit.original=hint;edit.review=decision("redraw",hint);
        Result next=edit.apply(this,result);
        Segments.check(!hint.stillFits(next),"标记没有修正当前建议位置，请核对后再试");
        if(!hint.split){
            if(hint.viewScale>0||hint.centreCheck)Segments.check(next.rows.size()==result.rows.size()-1,"仅能改动当前两个对象。请核对标记内有无第三个对象");
            ImageProcessor after=next.instances.getProcessor();
            Segments.check(after.getf(hint.first[0])==after.getf(hint.second[0]),"请同时标记建议中的两个相邻对象");
        }
        commitEdit(edit,hint.split,"改画 · "+hint.title()+" · "+stroke.getBounds());
    }
    void fixCount(boolean split,Roi selection){
        InstanceChange edit=new InstanceChange(this,split,selection);
        commitEdit(edit,split,selection.getBounds().toString());
    }
    void commitEdit(InstanceChange edit,boolean split,String detail){
        int before=result.rows.size();
        Result next=edit.apply(this,result);
        PairPlan.measure(this,next);
        saveUndo();kept.removeIf(q->!q.stillFits(next));if(instanceEdits.isEmpty())instanceStart=result;instanceEdits.add(edit);result=next;result.stages=stages;decisions();
        result.visionChecks=vision!=null&&reviewInfo!=null?reviewInfo.zones:Collections.emptyList();
        if(!result.suspects.isEmpty())result.warnings.add("计数疑点 "+result.suspects.size()+" 处，位置基于自动结果");
        events.add((edit.hint==null?"手动":"确认建议 · ")+(split?"分开":"合并")+" · "+before+" → "+result.rows.size()+" · "+detail+(edit.hint!=null?edit.hint.evidenceNote():edit.original!=null?edit.original.evidenceNote():"")+" · 仅本图");
    }
    void resetCounts(){
        saveUndo();instanceEdits.clear();kept.clear();cellEdits.clear();editExperiment="";
        try{compute();events.add("清除本图计数修正");}catch(RuntimeException e){undo();throw e;}
    }
    VisionRecipe vision;
    boolean visionScoped;
    Workflow program;
    int position;
    String hold="";
    final List<Map<String,String>> stages=new ArrayList<>();
    Analysis fork(){
        return new Analysis(this);
    }
    private Analysis(Analysis a){
        src=a.src;gray=a.gray;sourceName=a.sourceName;z=a.z;t=a.t;sourceId=a.sourceId;p=a.p.copy();
        regions.addAll(cloneAll(a.regions));events.addAll(a.events);locked.addAll(a.locked);rowMoved.addAll(a.rowMoved);
        second=a.second;attach(a.cellPlan,a.cellOutput,a.instanceModel,a.editExperiment);
        cellEdits.addAll(a.cellEdits);kept.addAll(a.kept);reviewInfo=a.reviewInfo;instanceEdits.addAll(a.instanceEdits);vision=a.vision;visionScoped=a.visionScoped;recognitionWarnings.addAll(a.recognitionWarnings);gaps.addAll(BandGaps.copy(a.gaps));manualBands=a.manualBands;
        program=a.program;position=a.position;hold=a.hold;stages.addAll(a.stages);needsReview=a.needsReview;compute();
        FieldSurvey.restore(this,FieldSurvey.save(a));
    }
    void remeasure(){
        if(!wb()&&!p.threshold.equals("fixed")){
            try{autoThreshold();}
            catch(IllegalArgumentException err){
                if(!err.getMessage().contains("灰度单一"))throw err;
                p.threshold="review";p.low=p.high=gray.getBitDepth()==8?255:gray.getBitDepth()==16?65535:gray.getRawStatistics().max;
                needsReview=true;events.add("自动阈值不可用 · 区域灰度单一，请手动选择阈值");
            }
        }
        compute();
    }
    static final String WB_PLACEHOLDER="没有可靠的横带，请拖框手动画带，或框选一排重试。";
    boolean wbPlaceholder(){return wb()&&recognitionWarnings.contains(WB_PLACEHOLDER);}
    final List<String> recognitionWarnings=new ArrayList<>();
    final List<Rectangle> gaps=new ArrayList<>();
    final Map<Integer,int[]> dividers=new LinkedHashMap<>();
    boolean manualBands;
    boolean protectedRegions(){return !locked.isEmpty()||wb()&&manualBands;}
    final Map<String,String> comparisons=new LinkedHashMap<>();
    void estimate(){
        HorizontalBands.Plan line=HorizontalBands.find(gray,null,0);
        if(line==null)throw new IllegalArgumentException("未定位到可靠的横带，请保留原图并手动画框，或选择固定布局");
        line.apply(this);
    }
    void propose(){
        ImagePlus structure=gray;
        if(p.structureChannel>0&&p.structureChannel!=p.channel){
            if(src.getProcessor()==null||src.getZ()!=z||src.getT()!=t)
                throw new IllegalArgumentException("原图已关闭或 Z/T 改变，请重新绑定目标平面");
            structure=PixelGuard.read(this,p.structureChannel);
            if(structure.getWidth()!=gray.getWidth()||structure.getHeight()!=gray.getHeight())
                throw new IllegalArgumentException("原图大小已改变，请重新绑定");
        }
        Roi mask=Suggest.foreground(structure);
        checkRoi(mask);mask.setName("Foreground");
        if(regions.isEmpty())regions.add(mask);else regions.set(0,mask);
        locked.remove(0);p.region="auto";needsReview=true;
        events.add("自动前景 C"+(p.structureChannel==0?p.channel:p.structureChannel)+" → 测量 C"+p.channel+"，请核对");
    }
    boolean needsReview=false;
    static class Snapshot{
        final VisionRecipe vision; final boolean scoped; final Params p; final List<Roi> regions;final Set<Integer> locked,rowMoved;final List<String> suggestions;
        final List<BoundaryAdvisor.Hint> kept;
        final List<CellCheck.Edit> objects;final List<InstanceChange> edits;final ReviewNotes review;
        final CellPlan cells;final SeedCells.Output pixels;final ShapeModel model;final String experiment;
        final PairPlan.Plane second;
        final List<Rectangle> gaps;final boolean manualBands;
        Snapshot(Analysis a){this(a,true);}
        Snapshot(Analysis a,boolean keepPixels){second=keepPixels?a.second:null;objects=new ArrayList<>(a.cellEdits);cells=a.cellPlan;pixels=keepPixels?a.cellOutput:null;model=a.instanceModel;experiment=a.editExperiment;kept=new ArrayList<>(a.kept);edits=new ArrayList<>(a.instanceEdits);review=a.reviewInfo;vision=a.vision;scoped=a.visionScoped;suggestions=new ArrayList<>(a.recognitionWarnings);gaps=BandGaps.copy(a.gaps);manualBands=a.manualBands;p=a.p.copy();regions=cloneAll(a.regions);locked=new HashSet<>(a.locked);rowMoved=new HashSet<>(a.rowMoved);}
    }
    static List<Roi> cloneAll(List<Roi> values){
        List<Roi> c=new ArrayList<>();for(Roi roi:values)c.add((Roi)roi.clone()); return c;
    }
    Analysis(ImagePlus src,Params recipe,List<Roi> fixed){this(src,recipe,fixed,false);}
    // Initial interactive WB preview. Explicit fixed-size templates retain
    // their original behavior, even when the user supplied an unusual size.
    Analysis(ImagePlus src,Params recipe,List<Roi> fixed,boolean interactive){
        this.src=Objects.requireNonNull(src,"请选择图片");sourceName=src.getTitle();
        this.p=recipe.copy(); p.validate();sourceId=src.getID();z=src.getZ();t=src.getT();
        gray=Engine.plane(src,p.channel);
        if(p.expectedBits!=0&&gray.getBitDepth()!=p.expectedBits)
            throw new IllegalArgumentException("位深与方案不匹配，需另行复核");
        p.expectedBits=gray.getBitDepth();
        events.add("source="+src.getTitle()+" id="+sourceId+" C="+p.channel+" Z="+z+" T="+t+" depth="+p.expectedBits);
        ExactPlanes.mention(this);
        if(src.getNSlices()>1||src.getNFrames()>1)events.add("仅测当前 Z/T 平面");
        if(wb()){
            if(interactive){
                int w=gray.getWidth(),h=gray.getHeight();
                if(w<2||h<4)throw new IllegalArgumentException("图太小，无法容纳条带和背景");
                boolean small=(long)p.lanes*p.boxW>w||(long)p.rows*p.boxH>h;
                HorizontalBands.Plan plan=HorizontalBands.find(gray,null,0);
                if(plan==null){
                    p.autoBands=false;p.lanes=p.rows=1;
                    p.boxW=Math.max(2,Math.min(p.boxW,w/2));p.boxH=Math.max(2,Math.min(p.boxH,h/4));
                    p.gap=Math.min(p.gap,Math.max(0,(h-p.boxH*2)/3));
                    Roi seed=new Roi((w-p.boxW)/2,(h-p.boxH)/2,p.boxW,p.boxH);seed.setName("T1");
                    regions.add(seed);
                    if(small)recognitionWarnings.add("图像小于默认布局，未使用预设泳道和尺寸");
                    recognitionWarnings.add(WB_PLACEHOLDER);needsReview=true;
                }else{
                    plan.apply(this);p.autoBands=!small;
                    if(small)recognitionWarnings.add(0,"图像小于默认布局。已按图像估计，请核对框位。");
                }
            }else if(p.autoBands)estimate();else regions.addAll(Engine.bands(gray,p));
        }
        else {
            if(p.region.equals("fixed")&&(fixed==null||fixed.isEmpty()))throw new IllegalArgumentException("没有可复用的选区，请重新绘制");
            if(p.region.equals("auto"))propose();
            if(fixed!=null&&!fixed.isEmpty()){
                for(Roi roi:fixed)checkRoi(roi);
                regions.addAll(cloneAll(fixed));
            }
            if(p.region.equals("manual")||p.background&&regions.size()<2||p.threshold.equals("review"))needsReview=true;
            if(!p.threshold.equals("fixed")){
                try{autoThreshold();}
                catch(IllegalArgumentException ex){
                    if(!ex.getMessage().contains("灰度单一"))throw ex;
                    p.threshold="review";p.low=p.high=gray.getBitDepth()==8?255:gray.getBitDepth()==16?65535:gray.getRawStatistics().max;
                    needsReview=true;events.add("自动阈值不可用 · 当前平面灰度单一，请手动选择阈值");
                }
            }
        }
        compute();
    }
    boolean wb(){return "WB".equals(p.mode);}
    void autoThreshold(){
        p.low=Suggest.threshold(gray,regions.isEmpty()?null:regions.get(0),p.threshold.equals("review")?"otsu":p.threshold);
        int depth=gray.getBitDepth();p.high=depth==8?255:depth==16?65535:Math.max(p.low,gray.getRawStatistics().max);
    }
    void checkRoi(Roi roi){
        if(roi==null||!roi.isArea()||!new Rectangle(0,0,gray.getWidth(),gray.getHeight()).contains(roi.getBounds()))
            throw new IllegalArgumentException("请在工作图内画一个完整的面积选区");
    }
    void saveUndo(){
        if(history.size()==30)history.removeFirst();
        history.addLast(new Snapshot(this));
    }
    void undo(){
        if(history.isEmpty())throw new IllegalArgumentException("没有可撤销的编辑");
        Snapshot s=history.removeLast();
        try{for(java.lang.reflect.Field f:Params.class.getFields())f.set(p,f.get(s.p));}
        catch(Exception e){throw new IllegalStateException(e);}
        second=s.second;attach(s.cells,s.pixels,s.model,s.experiment);
        cellEdits.clear();cellEdits.addAll(s.objects);kept.clear();kept.addAll(s.kept);reviewInfo=s.review;instanceEdits.clear();instanceEdits.addAll(s.edits);vision=s.vision;visionScoped=s.scoped;regions.clear();regions.addAll(s.regions);locked.clear();locked.addAll(s.locked);rowMoved.clear();rowMoved.addAll(s.rowMoved);recognitionWarnings.clear();recognitionWarnings.addAll(s.suggestions);gaps.clear();gaps.addAll(BandGaps.copy(s.gaps));manualBands=s.manualBands;
        events.add("撤销编辑");compute();
    }
    void capture(int index,Roi roi){
        checkRoi(roi);Roi item=(Roi)roi.clone();item.setImage(null);
        if(wb()){
            if(index<0||index>=regions.size())throw new IllegalArgumentException("请选择条带编号");
            if(item.getType()!=Roi.RECTANGLE)throw new IllegalArgumentException("WB 请使用矩形框");
            if(item.getBounds().width<2||item.getBounds().height<2)throw new IllegalArgumentException("选框至少为 2 × 2 像素");
            if(!p.autoBands&&!regions.get(index).getBounds().getSize().equals(item.getBounds().getSize())&&
                (item.getBounds().width!=p.boxW||item.getBounds().height!=p.boxH))
                throw new IllegalArgumentException("等大模板请保留尺寸，或回到简洁页直接调框");
            item.setName(regions.get(index).getName());
            if(index<p.rows*p.lanes)recognitionWarnings.remove(WB_PLACEHOLDER);
        }else if(index==1){
            if(p.region.equals("manual")&&!locked.contains(0))throw new IllegalArgumentException("请先在工作图手绘目标区域，再取背景");
            if(regions.isEmpty())regions.add(new Roi(0,0,gray.getWidth(),gray.getHeight()));
            p.background=true;item.setName("Background");
        }else{
            index=0;item.setName("Target");p.region="manual";
        }
        if(index<regions.size())regions.set(index,item);else regions.add(item);
        rowMoved.remove(index);locked.add(index);events.add("手工修改并锁定 "+item.getName()+" "+item.getBounds());
    }
    void detect(){
        int n=p.lanes*p.rows;
        List<Roi> next;
        if(p.autoBands){
            HorizontalBands.Plan fit=HorizontalBands.find(gray,null,p.dark?-1:1);
            if(fit==null||fit.lanes()!=p.lanes||fit.boxes.size()!=n)
                throw new IllegalArgumentException("新识别结果和现有道数不一致，已保留原框。请框一排重试。");
            next=new ArrayList<>();
            for(int k=0;k<n;k++){
                Roi r=new Roi(fit.boxes.get(k));r.setName(HorizontalBands.name(k,p.lanes));next.add(r);
            }
        }else next=Engine.bands(gray,p);
        if(regions.isEmpty()){recognitionWarnings.clear();gaps.clear();}
        for(int i:locked)if(i<n&&i<regions.size()&&i<next.size())next.set(i,regions.get(i));
        List<Roi> old=new ArrayList<>(regions);regions.clear();regions.addAll(next);
        if(old.size()==2*n){
            Result r=Engine.analyze(gray,p,regions);
            if(r.outlines.size()==n)for(int i=0;i<n;i++)regions.add(locked.contains(n+i)?old.get(n+i):r.outlines.get(i));
        }
        events.add("重新识别未锁定条带");
    }
    void compute(){
        p.validate();
        if(wb()&&regions.size()==2*p.lanes*p.rows){
            int n=p.lanes*p.rows;
            Result auto=Engine.analyze(gray,p,regions.subList(0,n));
            if(auto.outlines.size()!=n)throw new IllegalStateException("无法生成完整背景框");
            for(int i=0;i<n;i++)if(!locked.contains(n+i))regions.set(n+i,(Roi)auto.outlines.get(i).clone());
        }
        if(!wb() && (gray.getBitDepth()==8||gray.getBitDepth()==16) &&
            (p.low<0||p.high>(gray.getBitDepth()==8?255:65535)))throw new IllegalArgumentException("阈值超出当前图像位深");
        if(!instanceEdits.isEmpty())instanceEdits.get(0).verify(this);
        result=cellPlan==null?Engine.analyze(gray,p,regions):cellPlan.measure(this);
        if(instanceModel!=null)result=instanceModel.apply(this,result);
        instanceStart=instanceEdits.isEmpty()?null:result;
        for(InstanceChange change:instanceEdits)result=change.apply(this,result);
        result.stages=stages;ExactPlanes.write(this);
        for(BoundaryAdvisor.Hint hint:kept)Segments.check(hint.stillFits(result),"保留意见对应的对象已变更，请在建议页撤销后调整设置");
        if(vision!=null){
            if(reviewInfo!=null)reviewInfo.record(result);
            result.summary.put("visionSource",vision.modelId());
            result.summary.put("structureChannel",String.valueOf(vision.channel));
            result.summary.put("visionScore",String.valueOf(vision.cutoff/100.0));
            result.summary.put("learningRounds",String.valueOf(vision.model.rounds()));
            if(vision.channel==p.channel)result.warnings.add("同一通道选区和定量可能高估阳性率，请核对分母");
        }
        comparisons.clear();
        result.warnings.addAll(recognitionWarnings);
        if(wb()){
            int n=p.lanes*p.rows;
            if(regions.size()==n&&result.outlines.size()==n)regions.addAll(cloneAll(result.outlines));
            BandGaps.reconcile(this);BandDividers.update(this);
            if(wbPlaceholder()){result.rows.clear();result.summary.clear();return;}
            if(p.rows==2){
                StringJoiner ratios=new StringJoiner(" / ");
                for(Map<String,String> row:result.rows){String v=row.get("ratio");ratios.add(v==null||v.isEmpty()?"—":String.format(Locale.ROOT,"%.3f",Double.parseDouble(v)));}
                result.summary.put("ratios",ratios.toString());
            }
        }else{
            if(events.stream().anyMatch(e->e.startsWith("自动阈值不可用")))result.warnings.add("灰度单一，无法自动分割，请手动复核");
            if("auto".equals(p.region)){
                int c=p.structureChannel==0?p.channel:p.structureChannel;
                result.summary.put("structureChannel",String.valueOf(c));
                if(c==p.channel)result.warnings.add("同一通道选区和定量可能高估阳性率，请核对分母");
            }
            if(p.background&&regions.size()<2)result.warnings.add("请指定背景选区");
            if(p.region.equals("manual")&&!locked.contains(0))result.warnings.add("请在工作图手绘分析区");
        }
        if(src.getNSlices()>1||src.getNFrames()>1)result.warnings.add("仅测量 Z="+z+"  T="+t+" 平面");
        if(!result.suspects.isEmpty()){
            result.summary.put("countReviewZones",""+result.suspects.size());
            result.warnings.add("计数疑点 "+result.suspects.size()+" 处，请点计数复核");
        }else result.summary.remove("countReviewZones");
        PairPlan.measure(this,result);
        decisions();result.summary.put("channel",String.valueOf(p.channel));
        result.summary.put("z",String.valueOf(z));result.summary.put("t",String.valueOf(t));
    }
    void requireReady(){
        if(wbPlaceholder())throw new IllegalArgumentException(WB_PLACEHOLDER);
        if(!wb()&&p.background&&regions.size()<2)throw new IllegalArgumentException("缺少背景选区");
        if(!wb()&&p.region.equals("manual")&&!locked.contains(0))throw new IllegalArgumentException("请先绘制本图的目标区域");
        if(result==null||!p.pair.equals(result.pairRule))throw new IllegalArgumentException("请先计算预览");
    }
    void logMeasure(){
        events.add("确认 "+p.mode+" strategy="+p.threshold+" low="+p.low+" high="+p.high+" minArea="+p.minArea+
            " region="+p.region+" ROI="+regions.size()+" warnings="+result.warnings);
    }
    Overlay overlay(){
        Overlay o=new Overlay();
        if(wbPlaceholder())return o;
        if(!wb())for(Roi r:result.outlines){Roi c=(Roi)r.clone();c.setStrokeColor(new Color(59,222,208));o.add(c);}
        for(int i=0;i<regions.size();i++){
            Roi c=(Roi)regions.get(i).clone();boolean bg=wb()?i>=p.lanes*p.rows:i==1;
            c.setStrokeColor(locked.contains(i)?new Color(57,230,123):bg?new Color(213,141,255):new Color(255,188,43));
            c.setStrokeWidth(1.5);o.add(c);
        }
        if(wb()){
            BlotColor marks=BlotColor.read(gray);if(marks!=null)marks.overlay(o);
            java.awt.Font label=new java.awt.Font("SansSerif",java.awt.Font.BOLD,11);
            int n=p.lanes*p.rows;
            for(int i=0;i<n;i++){
                Roi r=regions.get(i);Rectangle box=r.getBounds();
                Rectangle bg=regions.get(i+n).getBounds();
                int y=bg.y<box.y?box.y+box.height+1:box.y-16;
                if(y<0||y+15>gray.getHeight())y=box.y;
                TextRoi text=new TextRoi(box.x, y,r.getName(),label);
                text.setStrokeColor(Color.WHITE);text.setFillColor(new Color(24,46,59,220));o.add(text);
            }
        }
        o.selectable(false);o.setDraggable(false);return o;
    }
}
