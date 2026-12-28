package lens;
import ij.ImagePlus;
import java.util.*;
import static lens.Segments.check;

/** Channel rules only. The seed map is recomputed on each new field. */
final class CellPlan {
    final int nucleus,body,min;
    final boolean weak,irregular,smart;
    final String method;
    CellPlan(int nucleus,int body,boolean weak,int min){this(nucleus,body,weak,min,false);}
    CellPlan(int nucleus,int body,boolean weak,int min,boolean irregular){
        this(nucleus,body,weak,min,irregular?"irregular":"classic");
    }
    CellPlan(int nucleus,int body,boolean weak,int min,String method){
        check(Arrays.asList("classic","irregular","auto","auto-tissue","auto-tissue-check","broad").contains(method),"无效的整细胞选法");
        this.method=method;smart=method.startsWith("auto")||method.equals("broad");irregular=method.equals("irregular");
        check(!(smart||irregular)||weak,"专用胞质模型需要开启自适应弱信号");
        check(nucleus>0&&body>0&&nucleus<=1024&&body<=1024&&nucleus!=body,"核与胞质需要不同通道");
        check(min>=0&&min<=1000000,"最小核面积应为 0–1000000 px²");
        this.nucleus=nucleus;this.body=body;this.min=min;this.weak=weak;
    }
    String code(){return "CELLS "+nucleus+" "+body+" "+weak+" "+min+("classic".equals(method)?"":" "+method);}
    String label(){return "核引导 · 核 C"+nucleus+" / 胞质 C"+body+" · "+(method.equals("broad")?"宽胞质核引导":smart?(method.equals("auto-tissue-check")?"组织＋弱标记补查 · 仅非商业":method.equals("auto-tissue")?"自动含非商业组织模型":"自动选法"):irregular?"旧版组织 · 非商业":weak?"弱信号":"标准")+" · 核面积 "+(min==0?"自动":min+" px²");}
    static String explain(SeedCells.Output result){return explain(result.summary);}
    static String explain(Map<String,String> fields){
        String due=fields.getOrDefault("pendingCells",fields.getOrDefault("seedCaution","0"));
        String missed=fields.containsKey("possibleMisses")?" · 待查漏 "+fields.get("possibleMisses")+" 处":"";
        String code=fields.get("seedAlgorithm");
        if("FP-Tissue-2".equals(code))return "稀疏组织 · 仅非商业 · 需核对 "+due+" 个"+missed;
        if("FP-Culture-1".equals(code))return "培养细胞 · 需核对 "+due+" 个"+missed+(fields.containsKey("seedAlternative")?" · 可比较宽胞质":"");
        if("FP-Broad-1".equals(code))return "宽胞质 · 核引导扩展";
        if(fields.containsKey("seedFallback"))return "sparse".equals(fields.get("seedDomain"))?"稀疏标记 · 已用核引导":"适用性待核对 · 已用核引导";
        return "核引导";
    }
    static ij.process.ImageProcessor reference(Analysis a,boolean useNucleus){
        check(a!=null&&a.cellOutput!=null&&a.cellPlan!=null,"缺少本次核引导图像，请重新分析");
        ij.process.ImageProcessor plane=useNucleus?a.cellOutput.nuclearImage:a.cellOutput.bodyImage;
        check(plane!=null&&plane.getWidth()==a.gray.getWidth()&&plane.getHeight()==a.gray.getHeight()
                &&plane.getBitDepth()==a.p.expectedBits,"复核用的平面丢失，请重新分析");
        return plane;
    }
    void run(Analysis a){
        Params p=a.p;
        check(!a.wb()&&(p.expectedBits==8||p.expectedBits==16),"请选择 8 或 16 位的多通道荧光图");
        check(a.src.getProcessor()!=null&&a.src.getZ()==a.z&&a.src.getT()==a.t,"请重新绑定核和胞质所在的同一 Z/T 平面");
        check(!a.hasFeedback()&&a.instanceModel==null&&a.regions.isEmpty()&&a.vision==null,"请在完整视野上执行核引导。已有标注请先导出再重新绑定");
        PixelGuard.check(a);
        ImagePlus nuclei=nucleus==p.channel?a.gray:Engine.plane(a.src,nucleus);
        ImagePlus cytoplasm=body==p.channel?a.gray:Engine.plane(a.src,body);
        check(nuclei.getWidth()==a.gray.getWidth()&&nuclei.getHeight()==a.gray.getHeight()
             &&cytoplasm.getWidth()==a.gray.getWidth()&&cytoplasm.getHeight()==a.gray.getHeight(),"平面尺寸变化，请重新绑定");
        check(nuclei.getBitDepth()==p.expectedBits&&cytoplasm.getBitDepth()==p.expectedBits,"通道位深不符");
        check(a.src.getProcessor()!=null&&a.src.getZ()==a.z&&a.src.getT()==a.t,"读取时 Z/T 已改变，请重新绑定");
        PixelGuard.check(a);
        boolean duplicate=PixelGuard.same(nuclei,cytoplasm);
        SeedCells.Output output=SeedCells.run(nuclei,cytoplasm,weak,min,method);
        if(method.equals("broad"))check("FP-Broad-1".equals(output.summary.get("seedAlgorithm")),
            "本图无法稳定识别适合扩展的细胞核。请检查核通道、范围与信号，或使用经典核引导");
        if(duplicate)output.warnings.add("核与胞质通道像素完全相同，请检查是否重复导入了同一平面");
        if(a.src.getBitDepth()==24)output.warnings.add("来源为 RGB 图，核与胞质可能经过显示合成，请核对原始独立灰度通道");
        output.nuclearImage=nuclei.getProcessor();
        output.bodyImage=cytoplasm.getProcessor();
        if("auto-tissue-check".equals(method)&&!output.summary.containsKey("seedSecondary"))
            output.warnings.add("本图未采用稀疏组织模型，未执行额外弱标记补查");
        p.threshold="fixed";p.low=0;p.high=p.expectedBits==8?255:65535;
        p.region="full";p.structureChannel=nucleus;p.background=false;p.dense=false;p.excludeEdge=false;
        p.splitTouching=true;p.watershed=true;p.physical=false;p.minArea=0;p.review="all";
        a.cellPlan=this;a.cellOutput=output;a.needsReview=true;
        a.events.add(label()+" · 原始强度 C"+p.channel+" · 请检查漏核、双核和弱边");
        a.compute();
    }
    Result measure(Analysis a){
        Params p=a.p;
        check(a.cellOutput!=null&&a.vision==null&&a.regions.isEmpty()&&p.structureChannel==nucleus&&
            p.low==0&&p.high==(p.expectedBits==8?255:65535)&&"fixed".equals(p.threshold)&&
            p.watershed&&p.splitTouching&&!p.dense&&!p.background&&!p.excludeEdge&&p.minArea==0&&!p.physical&&"full".equals(p.region),
            "核引导以实例轮廓测量。改用阈值或 ROI 请先导出并重新绑定原图");
        SeedCells.Output x=a.cellOutput;
        Result r=Engine.recount(a.gray,p,a.regions,null,CellCheck.labels(x,a.cellEdits));
        r.summary.putAll(x.summary);
        r.summary.put("instanceSeparation","cells");
        r.summary.put("nucleusChannel",""+nucleus);r.summary.put("bodyChannel",""+body);
        r.summary.put("adaptiveWeak",""+weak);r.summary.put("minimumNucleusPixels",""+min);
        r.summary.put("maskSource","nuclear-guidance");
        r.summary.put("percentMeaning","instance_coverage");
        r.summary.put("cellPercent",r.summary.get("positivePercent"));
        r.summary.put("cellArea",r.summary.get("positiveArea"));
        r.summary.put("cellMean",r.summary.get("positiveMean"));
        if(irregular||"FP-Tissue-2".equals(x.summary.get("seedAlgorithm")))r.summary.put("irregularCells","true");
        r.suspects.addAll(Analysis.cloneAll(x.suspects));r.warnings.addAll(x.warnings);
        CellCheck.mark(a,r);
        if(p.channel==nucleus||p.channel==body)r.warnings.add("测量通道参与分割，面积率为实例覆盖率。请核对分母");
        return r;
    }
}