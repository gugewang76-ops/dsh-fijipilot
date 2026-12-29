package lens;

import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** Explicit methods only. Shared geometry, separately trained weights, labels
 * and per-method feedback keys. A rank is a review heuristic, not a probability. */
final class ScaleCells {
    static final String LARGE="u2os", U2OS="FP-U2OS-1", SCALES="FP-Scales-1";
    static final ScaleRegions.Settings LARGE_RULES=new ScaleRegions.Settings(.70f,.35f,4,64,.65f,.85);
    static final ScaleRegions.Settings NUC_RULES=new ScaleRegions.Settings(.59f,.27f,3,6,.55f,.42);
    final ScaleMap m;
    final int min,rim,w,h;
    final boolean paired;
    final CompactNuclei geometry;
    final SeedCells.Output out;
    ScaleCells(ImageProcessor nuc,ImageProcessor body,int minimum,int expansion){
        paired=body!=null;
        check(minimum>=0&&minimum<=1000000&&expansion>=0&&expansion<=(paired?0:8),"核面积下限或外扩范围无效");
        min=minimum;rim=expansion;m=new ScaleMap(nuc,body);w=m.w;h=m.h;
        geometry=paired?null:new CompactNuclei(nuc,min,rim,true);
        out=paired?new SeedCells.Output(m.n):geometry.output;
    }
    private void put(String key,int value){out.summary.put(key,""+value);}
    private void warn(String text){out.warnings.add(text);}
    SeedCells.Output run(){
        List<ScaleRegions.Part> parts=new ScaleRegions(m,paired?LARGE_RULES:NUC_RULES).parts();
        int count=0,pending=0,omitted=0,reassign=0,edge=0,dim=0,noCore=0,filtered=0;
        if(paired){
            float[] core=m.full(2);
            for(int i=0;i<m.n;i++)if(core[i]>=.50f)out.nuclearCore.set(i);
        }
        int floor=min>0?min:paired?16:28;
        for(ScaleRegions.Part p:parts){
            if(p.reserve||p.core<floor||paired&&p.size<480)continue;
            p.id=++count;
            for(int i:p.pixels){out.labels[i]=count;if(!paired)out.nuclearCore.set(i);}
        }
        int cores=out.nuclearCore.cardinality();
        if(rim>0)CompactNuclei.expand(w,h,out.labels,out.nuclearCore,rim);
        for(ScaleRegions.Part p:parts){
            Segments.interrupted();
            boolean miss=p.id==0;
            if(miss){
                if(min>0&&p.core<min){filtered++;continue;}
                if(p.size<(paired?240:12)||p.reserve&&p.support<(paired?.66:.53))continue;
            }
            boolean conflict=false;
            if(miss)for(int i:p.pixels)if(out.labels[i]>0){conflict=true;break;}
            check(!conflict||rim>0,"待核对区域与已计入区域相交");
            boolean scarce=paired&&(p.core<120||p.fraction()<.018);
            boolean weak=p.shade<(paired?.26:.235)||p.peak<(paired?.48:.37);
            boolean touches=p.adjacent>p.perimeter*.14;
            boolean unusual=p.shape()>(paired?65:44)||p.aspect()<.32||p.box()<.43;
            boolean atypical=paired?p.size<1800||p.size>30000:p.size<65||p.size>2700;
            // Features use local proportions and geometry only. Never learn image
            // locations, raw expression values, field identifiers or test labels.
            double evidence=Math.min(.99,.55*p.support+.32*p.peak+.13*Math.min(1,2*p.radial));
            if(weak)evidence-=.07;
            if(p.clipped)evidence-=.075;
            if(unusual||atypical)evidence-=.07;
            if(scarce)evidence-=.10;
            evidence=Math.max(.025,evidence);
            double attention=miss?evidence:ScaleOrder.attention(p,paired,evidence);
            boolean review=miss||attention>=.30||p.clipped||scarce||weak||unusual||atypical||touches||evidence<.76;
            String reason;
            if(miss){
                omitted++;
                if(conflict)reassign++;
                reason=conflict?"与外扩区相交，核定前请检查重新分配范围":
                    paired&&p.core<floor?"核支持不足，请区分无核切面、截边及碎片":
                    paired?"弱轮廓，请看核与胞质是否属于同一细胞":"请区分弱核与碎片";
            }else{
                if(review)pending++;
                if(p.clipped)edge++;
                if(weak)dim++;
                if(scarce)noCore++;
                reason=p.clipped?"触边，请看是否截断":scarce?"核支持偏少，检查胞质是否属于邻居":
                    touches?"与相邻区域接触，请核对分界":unusual?"细长或形状不规则，请核对分合":
                    weak?"信号或中心偏弱，请核对轮廓":atypical?"面积偏小或偏大，请核对比例和粘连":
                    paired?"U2OS 轮廓，需核对":"多尺度组织核，需核对";
            }
            out.checks.add(new CellCheck(p.anchor%w,p.anchor/w,p.features(evidence),evidence,p.id,
                miss?p.pixels:null,review,reason,miss?evidence:1-attention,conflict));
        }
        if(rim>0&&omitted>reassign)geometry.extendMisses(out.checks,new int[m.n],new int[m.n]);
        if(reassign>0){
            put("seedRimConflicts",reassign);
            warn(reassign+" 个候选核与外扩区相交。纳入前请核对重新分配的范围");
        }
        Map<String,String> fields=out.summary;
        fields.put("seedAlgorithm",paired?U2OS:SCALES);
        fields.put("seedRouting",paired?LARGE:"scales"+rim);
        fields.put("seedDomain",paired?"u2os":"scales");
        fields.put("seedReviewPolicy",paired?"u2os-1":"scales-1");
        put("seedSupported",count);put("nuclearCorePixels",cores);
        put("seedMinPixels",floor);put("seedCaution",pending);put("seedReviewCandidates",pending+omitted);
        put("seedUnassigned",omitted);put("seedWeakOnly",dim);put("seedWithoutCore",noCore);
        put("seedHigherSupport",count-pending);put("seedAtEdge",edge);
        put("detectorNuclearLow",m.nuclear.low);put("detectorNuclearHigh",m.nuclear.high);
        if(paired){
            put("detectorBodyLow",m.stain.low);put("detectorBodyHigh",m.stain.high);
            fields.put("coreSource","u2os_nuclear_mask");
            warn("U2OS 试用 · 仅在 Hoechst 与 EGFP-Galectin-3 培养细胞图上开发。请确认通道、尺度和染色相符，不能替代组织或其他标记模型");
            warn("本图核支持下限 "+floor+" px，整细胞面积下限 480 px。核支持按轮廓内预测核区像素计，不能据此推算核数");
        }else{
            put("seedNuclei",count);put("nuclearRimPx",rim);
            fields.put("regionEstimate",rim==0?"nuclear_mask":"nucleus_plus_rim");
            warn("多尺度组织核试用 · DAPI 灰度切片。请检查暗核、粘连、亮点及截边，尤其是原始动态范围窄的图");
            warn(rim>0?"核外扩 "+rim+" px 按最近核估计区域，不代表细胞膜":"仅核区，不代表整细胞");
        }
        if(m.nuclear.rare||paired&&m.stain.rare)warn("分位数过于集中，定位改用极值。请核对背景和极亮点");
        if(m.nuclear.high-m.nuclear.low<6)warn("核通道可用灰度级很少，请尽量核对高位深原图");
        if(min>0)warn("核面积下限 "+min+" px²，排除 "+filtered+" 个未达下限的候选");
        if(count==0)warn("未找到通过筛选的轮廓，请核对图像与方法。没有提示也不能排除漏检");
        warn("初始计入 "+count+" 个，其中待核对 "+pending+" 个，另有 "+omitted+" 个候选未计入。复核顺序不表示概率");
        return out;
    }
}
