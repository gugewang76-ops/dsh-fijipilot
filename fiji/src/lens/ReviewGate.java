package lens;
import java.util.Map;
import java.util.Objects;

/** Final, local check before writing uncertain results. Choosing to export never
 * labels an instance or trains a model. The record describes the export only. */
final class ReviewGate {
    final int priority,deferred;
    final boolean batch;
    final String message,change;
    private static int number(Map<String,String> m,String key){
        return Integer.parseInt(m.getOrDefault(key,"0"));
    }
    ReviewGate(Analysis a,int priority,int deferred,boolean batch){
        this.priority=priority;this.deferred=deferred;this.batch=batch;
        Map<String,String> m=a.result.summary;
        StringBuilder out=new StringBuilder();
        String problem=PixelGuard.change(a);
        if(!Objects.equals(a.src.getTitle(),a.sourceName))problem+=(problem.isEmpty()?"":"，")+"原图已改名";
        change=problem;
        if(!change.isEmpty())out.append(change).append("。\n只导出绑定时的测量快照及原文件名。若需更新，请取消并重新绑定。\n");
        if(a.cellPlan!=null){
            out.append("当前计入 ").append(a.result.rows.size()).append(" 个整细胞。");
            if(m.containsKey("pendingCells")){
                out.append("其中 ").append(number(m,"pendingCells")).append(" 个待核对。\n")
                    .append("另有 ").append(number(m,"possibleMisses")).append(" 处可能漏检，未计入。");
            }else if(!a.result.suspects.isEmpty())out.append("目前标有 ").append(a.result.suspects.size()).append(" 个疑点。");
            if(m.containsKey("cellAutomatic"))out.append("\n按当前实例分组，自动计入 ").append(number(m,"cellAutomatic"))
                .append("，人工纳入或改画 ").append(number(m,"cellChosen")).append("，人工分合后 ").append(number(m,"cellReshaped")).append("。");
            out.append("\n未标记区域仍可能存在误分和漏检。\n");
            if(m.containsKey("seedClippedZone"))out.append("核通道有大片过曝，遮挡范围的计数不可靠。\n");
        }
        if(a.survey!=null&&a.survey.matches(a)){
            a.survey.synchronize(a);
            out.append("逐块查漏 · ").append(a.survey.summary());
            if(a.survey.remaining()>0)out.append("，仍有 ").append(a.survey.remaining()).append(" 块待核");
            out.append("。查看范围不代表准确率。\n");
            int checked=a.survey.checks.count();
            out.append("单独核定 ").append(checked).append(" / ").append(a.result.rows.size()).append(" 个对象。");
            if(checked>0)out.append("将另存核定子集，主表保留全部对象。");
            out.append("\n");
        }
        if(!a.p.pair.isEmpty())
            out.append("双通道结果取自同一 ROI。请核对配准、对照与两路下限。双阳性对象和双阳性像素分别统计。\n");
        if(a.instanceModel!=null&&!a.instanceModel.ordering)
            out.append("个人模型预览含 ").append(number(m,"learnedSplits")).append(" 次分开和 ")
               .append(number(m,"learnedMerges")).append(" 次合并，请先核实轮廓。\n");
        if(priority+deferred>0)
            out.append("尚有分合建议 ").append(priority).append(" 处优先，").append(deferred).append(" 处备查，均未应用。\n");
        if(!batch&&a.wb()&&!a.result.warnings.isEmpty()){
            out.append("WB 存在 ").append(a.result.warnings.size()).append(" 项提示，请核对条带与背景，尤其注意空道、饱和与内参。\n");
            if(!a.gaps.isEmpty())out.append("虚线空框未纳入测量，请按上样表核对道号。\n");
            if(!a.dividers.isEmpty())out.append("带建议分界的宽框仍按一条计算。\n");
            int count=BandEdits.count(a),shorter=0,missing=0;
            if(a.p.rows==1&&a.regions.size()==count*2){
                for(int i=0;i<count;i++){
                    if(a.result.rows.get(i).getOrDefault("targetNet","").isEmpty())missing++;
                    else if(a.regions.get(i+count).getBounds().height<a.regions.get(i).getBounds().height)shorter++;
                }
            }
            if(shorter>0)out.append(shorter).append(" 个背景框较短，请检查是否有拖尾或杂带。\n");
            if(missing>0)out.append(missing).append(" 条净灰度不可用，导出值留空。\n");
        }
        if(out.length()>0)out.append("\n导出会保留质控提示，不会应用剩余建议或学习。\n已检查当前结果，继续导出吗？");
        message=out.toString();
    }
    void record(Analysis a){
        if(change.isEmpty()){
            PixelGuard.check(a);
            if(!Objects.equals(a.src.getTitle(),a.sourceName))throw new IllegalArgumentException("导出确认期间原图已改名，请重新确认");
        }
        a.result.summary.put("sourceCheck",change.isEmpty()?"measurement_snapshot_verified":"saved_snapshot_acknowledged");
        if(message.isEmpty())return;
        if(a.survey!=null&&a.survey.matches(a))a.survey.record(a);
        a.result.summary.put("exportReview","warnings_acknowledged");
        a.result.summary.put("unappliedPriority",Integer.toString(priority));
        a.result.summary.put("unappliedDeferred",Integer.toString(deferred));
        a.events.add("确认按当前结果导出 · "+message.substring(0,message.indexOf("\n\n")).replace('\n',' '));
    }
}
