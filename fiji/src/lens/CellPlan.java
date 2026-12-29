package lens;
import ij.ImagePlus;
import java.util.*;
import static lens.Segments.check;

/** Channel rules only. The seed map is recomputed on each new field. */
final class CellPlan {
    final int nucleus,body,min;
    final boolean weak,irregular,smart;
    final String method;
    final boolean compact,membrane,single;
    CellPlan(int nucleus,int body,boolean weak,int min){this(nucleus,body,weak,min,false);}
    CellPlan(int nucleus,int body,boolean weak,int min,boolean irregular){
        this(nucleus,body,weak,min,irregular?"irregular":"classic");
    }
    CellPlan(int nucleus,int body,boolean weak,int min,String method){
        compact=CompactNuclei.method(method);
        membrane=MembraneCells.METHOD.equals(method);single=compact||membrane;
        check(single||Arrays.asList("classic","irregular","auto","auto-tissue","auto-tissue-check","broad",ProSpc.METHOD,ShoreCells.METHOD,ScaleCells.LARGE).contains(method),"无效的整细胞选法");
        this.method=method;smart=single||ScaleCells.LARGE.equals(method)||ProSpc.targeted(method)||method.startsWith("auto")||method.equals("broad");irregular=method.equals("irregular");
        check(!(smart||irregular)||weak,"所选方法需要开启自适应弱信号");
        check(nucleus>0&&body>0&&nucleus<=1024&&body<=1024&&(single?nucleus==body:nucleus!=body),membrane?"亮膜分割只使用一个膜定位通道":compact?"核分割流程只使用一个定位通道":"核与胞质需要不同通道");
        check(min>=0&&min<=1000000,"面积下限应为 0–1000000 px²");
        this.nucleus=nucleus;this.body=body;this.min=min;this.weak=weak;
    }
    String code(){return "CELLS "+nucleus+" "+body+" "+weak+" "+min+("classic".equals(method)?"":" "+method);}
    String label(){
        if(membrane)return "亮膜整细胞 · 膜 C"+nucleus+" · 细胞面积下限 "+(min==0?"自动（14 或 56 px²）":min+" px²");
        if(compact)return CompactNuclei.title(method)+" · 核 C"+nucleus+" · "+(CompactNuclei.radius(method)==0?"仅核":"含核外扩 "+CompactNuclei.radius(method)+" px 估计区")+" · 核面积下限 "+(min==0?"自动":min+" px²");
        if(ScaleCells.LARGE.equals(method))return "U2OS 双通道 · 核 C"+nucleus+" / 胞质 C"+body+" · 核支持至少 "+(min==0?16:min)+" px²";
        if(ShoreCells.METHOD.equals(method))return "肺组织 proSPC 2 · 仅非商业 · 核 C"+nucleus+" / 标记 C"+body+" · "+(min==0?"允许无明显核切面":"核面积下限 "+min+" px²");
        if(ProSpc.METHOD.equals(method))return "肺组织 proSPC 试用 · 仅非商业 · 核 C"+nucleus+" / 标记 C"+body+" · 核面积 "+(min==0?"自动":min+" px²");
        return "核引导 · 核 C"+nucleus+" / 胞质 C"+body+" · "+(method.equals("broad")?"宽胞质核引导":smart?(method.equals("auto-tissue-check")?"组织＋弱标记补查 · 仅非商业":method.equals("auto-tissue")?"自动含非商业组织模型":"自动选法"):irregular?"旧版组织 · 非商业":weak?"弱信号":"标准")+" · 核面积 "+(min==0?"自动":min+" px²");}
    static String explain(SeedCells.Output result){return explain(result.summary);}
    static String explain(Map<String,String> fields){
        String due=fields.getOrDefault("pendingCells",fields.getOrDefault("seedCaution","0"));
        String missed=fields.containsKey("possibleMisses")?" · 待查漏 "+fields.get("possibleMisses")+" 处":"";
        String code=fields.get("seedAlgorithm");
        if(CompactNuclei.NAME.equals(code)||CompactNuclei.SECTION.equals(code)||MosaicNuclei.NAME.equals(code)||ScaleCells.SCALES.equals(code)){
            String rim=fields.getOrDefault("nuclearRimPx","0");
            return (ScaleCells.SCALES.equals(code)?"多尺度组织核 · ":MosaicNuclei.NAME.equals(code)?"DAPI 组织核 · ":CompactNuclei.SECTION.equals(code)?"切片亮核 · ":"密集小核 · ")+("0".equals(rim)?"仅核":"含核外扩 "+rim+" px 估计区")+" · 待核 "+due+" 个"+missed;
        }
        if(MembraneCells.NAME.equals(code)){
            if("abstained".equals(fields.get("membraneStructureCheck")))return "亮膜定位暂停 · 未能判断，请核对原图与通道";
            if("no_supported_proposal".equals(fields.get("membraneCountStatus")))return "亮膜整细胞 · 暂无可靠候选，请检查是否漏检"+missed;
            return ("2".equals(fields.get("membraneDetectorScale"))?"亮膜整细胞 · 细密膜纹":"亮膜整细胞")+" · 需核对 "+due+" 个"+missed;
        }
        if(ScaleCells.U2OS.equals(code))return "U2OS 双通道 · 需核对 "+due+" 个"+missed;
        if(ShoreCells.NAME.equals(code))return "肺组织 proSPC 2 · 仅非商业 · 需核对 "+due+" 个"+missed;
        if(ProSpc.NAME.equals(code))return "肺组织 proSPC · 仅非商业 · 需核对 "+due+" 个"+missed;
        if("FP-Tissue-2".equals(code))return "稀疏组织 · 仅非商业 · 需核对 "+due+" 个"+missed;
        if("FP-Culture-1".equals(code))return "培养细胞 · 需核对 "+due+" 个"+missed+(fields.containsKey("seedAlternative")?" · 可比较宽胞质":"");
        if("FP-Broad-1".equals(code))return "宽胞质 · 核引导扩展";
        if(fields.containsKey("seedFallback"))return "sparse".equals(fields.get("seedDomain"))?"稀疏标记 · 已用核引导":"适用性待核对 · 已用核引导";
        return "核引导";
    }
    static ij.process.ImageProcessor reference(Analysis a,boolean useNucleus){
        check(a!=null&&a.cellOutput!=null&&a.cellPlan!=null,"缺少本次实例分割图像，请重新分析");
        ij.process.ImageProcessor plane=useNucleus?a.cellOutput.nuclearImage:a.cellOutput.bodyImage;
        check(plane!=null&&plane.getWidth()==a.gray.getWidth()&&plane.getHeight()==a.gray.getHeight()
                &&plane.getBitDepth()==a.p.expectedBits,"复核用的平面丢失，请重新分析");
        return plane;
    }
    static ij.process.ImageProcessor locator(Analysis a,boolean useNucleus){
        ij.process.ImageProcessor raw=reference(a,useNucleus);
        if(raw.getBitDepth()!=32)return raw;
        ij.process.ImageProcessor loc=useNucleus?a.cellOutput.nuclearDetector:a.cellOutput.bodyDetector;
        check(loc!=null&&loc.getWidth()==raw.getWidth()&&loc.getHeight()==raw.getHeight()&&loc.getBitDepth()==16,
              "定位副本丢失，请重新分析");
        return loc;
    }
    void run(Analysis a){
        Params p=a.p;
        check(!a.wb()&&(p.expectedBits==8||p.expectedBits==16||p.expectedBits==32),
                "请使用 8、16 或 32 位灰度荧光图");
        check(a.src.getProcessor()!=null&&a.src.getZ()==a.z&&a.src.getT()==a.t,"请重新绑定分割所用的同一 Z/T 平面");
        check(!a.hasFeedback()&&a.instanceModel==null&&a.regions.isEmpty()&&a.vision==null,"请在完整视野上执行实例分割。已有标注请先导出再重新绑定");
        PixelGuard.check(a);
        boolean rgb=PixelGuard.rgb(a.src);
        if(rgb&&(membrane||ScaleCells.LARGE.equals(method)||CompactNuclei.scales(method)||ProSpc.targeted(method)))
            throw new IllegalArgumentException("该方法需要独立采集的灰度通道。来源标记为 RGB（含 48 位），请核对原始文件，勿从合成图拆色定量");
        ImagePlus nuclei=nucleus==p.channel?a.gray:Engine.plane(a.src,nucleus);
        ImagePlus cytoplasm=single&&body==nucleus?nuclei:body==p.channel?a.gray:Engine.plane(a.src,body);
        check(nuclei.getWidth()==a.gray.getWidth()&&nuclei.getHeight()==a.gray.getHeight()
             &&cytoplasm.getWidth()==a.gray.getWidth()&&cytoplasm.getHeight()==a.gray.getHeight(),"平面尺寸变化，请重新绑定");
        check(nuclei.getBitDepth()==p.expectedBits&&cytoplasm.getBitDepth()==p.expectedBits,"通道位深不符");
        check(a.src.getProcessor()!=null&&a.src.getZ()==a.z&&a.src.getT()==a.t,"读取时 Z/T 已改变，请重新绑定");
        PixelGuard.check(a);
        boolean duplicate=!single&&PixelGuard.same(nuclei,cytoplasm);
        if(ScaleCells.LARGE.equals(method)){
            check(!duplicate,"U2OS 需要已配准的核与胞质灰度通道，不支持重复图或 RGB 合成图");
        }
        if(ProSpc.targeted(method)){
            check(!duplicate,"DAPI 与 proSPC 像素完全相同，请核对原始灰度通道");
        }
        NuclearInput input=new NuclearInput(nuclei.getProcessor(),membrane?"膜通道":"核通道",!compact);
        NuclearInput marker=single?null:new NuclearInput(cytoplasm.getProcessor(),"胞质或标记通道",true);
        boolean fp=p.expectedBits==32;
        if(fp&&!single)check(!PixelGuard.same(input.detector,marker.detector),
            "两个通道的定位副本完全相同，请核对是否重复导入或仅改变了比例");
        NuclearInput.Range measured=!fp?null:nucleus==p.channel?input.nucleus:body==p.channel?marker.nucleus:
                new NuclearInput.Range(a.gray.getProcessor(),"测量通道");
        SeedCells.Output output=membrane?new MembraneCells(input.detector,min).run():ScaleCells.LARGE.equals(method)?
            new ScaleCells(input.detector,marker.detector,min,0).run():CompactNuclei.scales(method)?
            new ScaleCells(input.detector,null,min,CompactNuclei.radius(method)).run():CompactNuclei.mosaic(method)?
            new MosaicNuclei(input.detector,min,CompactNuclei.radius(method)).run():compact?new CompactNuclei(input.detector,min,CompactNuclei.radius(method),CompactNuclei.section(method)).run():
            SeedCells.run(fp?new ImagePlus("nucleus",input.detector):nuclei,
                fp?new ImagePlus("marker",marker.detector):cytoplasm,weak,min,method);
        if(ProSpc.targeted(method))check((ShoreCells.METHOD.equals(method)?ShoreCells.NAME:ProSpc.NAME).equals(output.summary.get("seedAlgorithm")),
            "缺少符合条件的核或标记信号，本图未使用 proSPC 模型。请核对通道和核面积，或改选经典核引导");
        if(method.equals("broad"))check("FP-Broad-1".equals(output.summary.get("seedAlgorithm")),
            "本图无法稳定识别适合扩展的细胞核。请检查核通道、范围与信号，或使用经典核引导");
        if(duplicate)output.warnings.add("核与胞质通道像素完全相同，请检查是否重复导入了同一平面");
        if(rgb)output.warnings.add("来源为 RGB 图，核与胞质可能经过显示合成，请核对原始独立灰度通道");
        if(fp){
            if(membrane)input.describeMembrane(output,measured);else input.describe(output,measured,marker);
            output.nuclearDetector=input.detector;
            output.bodyDetector=single?input.detector:marker.detector;
        }
        output.nuclearImage=nuclei.getProcessor();
        output.bodyImage=cytoplasm.getProcessor();
        if("auto-tissue-check".equals(method)&&!output.summary.containsKey("seedSecondary"))
            output.warnings.add("本图未采用稀疏组织模型，未执行额外弱标记补查");
        p.threshold="fixed";p.low=measured==null?0:measured.low;p.high=measured!=null?measured.high:p.expectedBits==8?255:65535;
        p.region="full";p.structureChannel=nucleus;p.background=false;p.dense=false;p.excludeEdge=false;
        p.splitTouching=true;p.watershed=true;p.physical=false;p.minArea=0;p.review="all";
        a.cellPlan=this;a.cellOutput=output;a.needsReview=true;
        if(measured!=null)a.events.add("定位副本 · "+(membrane?"膜":"核")+input.how()+(single?"":" · 标记"+marker.how())+" · 定量保留原始 32 位");
        a.events.add(label()+" · 原始强度 C"+p.channel+(membrane?" · 请检查断膜和粘连":" · 请检查漏核、双核和弱边"));
        a.compute();
    }
    private boolean coversRawPlane(Params p,SeedCells.Output x){
        if(p.expectedBits!=32)return p.low==0&&p.high==(p.expectedBits==8?255:65535);
        return NuclearInput.raw(x.summary,compact)&&
            p.low==Double.parseDouble(x.summary.get("measuredRawMin"))&&p.high==Double.parseDouble(x.summary.get("measuredRawMax"));
    }
    Result measure(Analysis a){
        Params p=a.p;
        check(a.cellOutput!=null&&a.vision==null&&a.regions.isEmpty()&&p.structureChannel==nucleus&&
            coversRawPlane(p,a.cellOutput)&&"fixed".equals(p.threshold)&&
            p.watershed&&p.splitTouching&&!p.dense&&!p.background&&!p.excludeEdge&&p.minArea==0&&!p.physical&&"full".equals(p.region),
            "以实例轮廓测量。改用阈值或 ROI 请先导出并重新绑定原图");
        SeedCells.Output x=a.cellOutput;
        Result r=Engine.recount(a.gray,p,a.regions,null,CellCheck.labels(x,a.cellEdits));
        r.summary.putAll(x.summary);
        r.summary.put("instanceSeparation",compact?"nuclear_regions":"cells");
        if(membrane){
            r.summary.put("membraneChannel",""+nucleus);
            String initial=x.summary.get("membraneCountStatus");
            if(!r.rows.isEmpty()&&!"provisional".equals(initial)){
                r.summary.put("membraneInitialStatus",initial);
                r.summary.put("membraneCountStatus","provisional");
            }
        }
        else{
            r.summary.put("nucleusChannel",""+nucleus);
            if(!compact)r.summary.put("bodyChannel",""+body);
        }
        r.summary.put("adaptiveWeak",""+weak);r.summary.put(membrane?"minimumCellPixels":"minimumNucleusPixels",""+min);
        r.summary.put("maskSource",membrane?"bright-membrane":compact?CompactNuclei.detector(method)+"-nuclei":"nuclear-guidance");
        r.summary.put("percentMeaning","instance_coverage");
        if(!compact){
            r.summary.put("cellPercent",r.summary.get("positivePercent"));
            r.summary.put("cellArea",r.summary.get("positiveArea"));
            r.summary.put("cellMean",r.summary.get("positiveMean"));
        }
        if(irregular||ProSpc.usesTissue(x.summary.get("seedAlgorithm")))r.summary.put("irregularCells","true");
        r.suspects.addAll(Analysis.cloneAll(x.suspects));r.warnings.addAll(x.warnings);
        CellCheck.mark(a,r);
        if(CellAudit.undecided(r.summary))r.warnings.add("亮膜计数未定，汇总表计数与覆盖率留空。分组表只记录当前轮廓，不能当作阴性或实测零值");
        if(p.channel==nucleus||!compact&&p.channel==body)r.warnings.add("测量通道参与分割，面积率为实例覆盖率。请核对分母");
        return r;
    }
}
