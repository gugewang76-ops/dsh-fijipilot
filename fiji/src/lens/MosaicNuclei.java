package lens;

import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** DAPI tissue detector, activated only by explicit selection or its saved
 * CELLS step. Support changes queue order, never the counted/omitted partition.
 */
final class MosaicNuclei {
    static final String NAME="FP-Mosaic-1";
    static final int MIN=46, RESERVE=16;
    static final double TRIGGER=.90, PRIOR=.60, CAUTION_FIRST=.60;
    static final MosaicRegions.Settings DEFAULT=new MosaicRegions.Settings(.45f,.82f,.55f,10,0);
    private static final class Ranking {
        static final EvidenceForest counted=new EvidenceForest("mosaic-counted-1.bin",16);
        static final EvidenceForest missed=new EvidenceForest("mosaic-outside-1.bin",16);
    }
    final int w,h,n,minimum,rim;
    final ImageProcessor ip;
    final SeedCells.Output out;
    private final CompactNuclei geometry;
    MosaicNuclei(ImageProcessor input,int min,int expansion){
        check(input!=null,"请选择 DAPI 灰度平面");
        ip=input;w=ip.getWidth();h=ip.getHeight();n=ip.getPixelCount();
        check(w>=32&&h>=32&&n<=16777216,"DAPI 组织核要求灰度视野，边长至少 32 px，总像素不超过 16777216");
        check(Segments.room(100L*n+96L*1024*1024+1),"DAPI 组织核所需内存不足，请裁小视野或调高 Fiji 内存后重试");
        geometry=new CompactNuclei(ip,min,expansion,true);
        minimum=min;rim=expansion;out=geometry.output;
    }
    static double[] descriptors(MosaicRegions.Part p){
        int length=p.pixels.length,small=Math.min(p.width,p.height),large=Math.max(p.width,p.height);
        return new double[]{length,p.seeded?1:0,p.clipped?1:0,p.average,p.edge,p.core,p.centre,p.peak,p.signal,
          small,large,small/(double)large,length/(double)(p.width*p.height),Math.sqrt(length)*p.edge,
          (double)p.signal-p.average,(double)p.peak-p.core};
    }
    private void warn(String message){out.warnings.add(message);}
    private void populate(String key,int value){out.summary.put(key,Integer.toString(value));}
    private void defaults(){
        out.summary.put("seedAlgorithm",NAME);out.summary.put("priorityModel","FP-Mosaic-Order-1");
        out.summary.put("seedDomain","mosaic");out.summary.put("seedRouting","mosaic"+rim);
        out.summary.put("regionEstimate",rim==0?"nuclear_mask":"nucleus_plus_rim");
        populate("nuclearRimPx",rim);
        populate("seedMinPixels",minimum>0?minimum:MIN);populate("seedEdgeMinPixels",minimum>0?minimum:MIN);
        for(String key:"seedNuclei seedSupported seedReviewCandidates seedCaution seedUnassigned seedWithoutCore nuclearCorePixels".split(" "))populate(key,0);
        warn("DAPI 组织核试用 · 仅适合相似切片。请核对核径、暗核、触边与粘连。未提示的位置也可能漏检或误分");
        if(rim>0)warn("含核外扩 "+rim+" px 为最近核分区估计，未检测细胞膜。请核对间隙与相邻对象");
        else warn("仅测核内区域，不能据此判断整细胞边界或阳性比例");
    }
    static float[][] full(MosaicMap.Maps maps){
        return new float[][]{maps.plane(0),maps.plane(1),maps.plane(2),maps.plane(3)};
    }
    private List<MosaicRegions.Part> infer(){
        MosaicMap.Maps maps=MosaicMap.predict(ip);
        populate("mosaicLow",maps.lo);populate("mosaicHigh",maps.hi);
        if(maps.half==null){
            warn("DAPI 通道灰度单一，无法定位。请检查核通道、采集和原图");
            return Collections.emptyList();
        }
        if(maps.outliers)warn("DAPI 的 1% 和 99.8% 分位相同，少数极值可能主导定位。请更换视野核对");
        return new MosaicRegions(w,h,full(maps),DEFAULT).parts();
    }
    SeedCells.Output run(){
        defaults();
        List<MosaicRegions.Part> parts=infer();
        int count=0,typical=0;
        for(MosaicRegions.Part p:parts){
            if(!p.seeded||p.pixels.length<(minimum==0?MIN:minimum))continue;
            check(count<100000,"超过 10 万个核，请裁小视野并核对通道");
            p.label=++count;
            if(!p.clipped&&p.pixels.length>=180&&p.pixels.length<=1700)typical++;
            for(int k:p.pixels){out.labels[k]=count;out.nuclearCore.set(k);}
        }
        int core=out.nuclearCore.cardinality();
        populate("seedNuclei",count);populate("seedSupported",count);populate("nuclearCorePixels",core);
        if(count==0)warn("未找到通过筛选的核，请回看原图、核面积下限及未计入候选");
        if(count>0&&(typical*2<count||core>.80*n))warn("核面积、触边或覆盖范围偏离练习图，建议在原像素比例下核对。可对照切片亮核或密集小核");
        CompactNuclei.expand(w,h,out.labels,out.nuclearCore,rim);
        reviews(parts);
        return out;
    }
    private void reviews(List<MosaicRegions.Part> parts){
        int pending=0,omitted=0,overlap=0,first=0;
        for(MosaicRegions.Part p:parts){
            Segments.interrupted();
            int length=p.pixels.length;
            boolean miss=p.label==0;
            if(miss&&length<(minimum==0?RESERVE:minimum))continue;
            boolean blocked=false;double raw=0;
            for(int j:p.pixels){
                if(miss&&out.labels[j]!=0)blocked=true;
                raw+=ip.getf(j);
            }
            if(blocked){check(rim>0,"候选核与已计入的核重叠");overlap++;}
            raw/=length;
            double[] x=descriptors(p);
            double evidence=(miss?Ranking.missed:Ranking.counted).score(x);
            boolean review=miss||p.clipped||evidence<TRIGGER;
            if(miss){omitted++;if(evidence>=PRIOR)first++;}else if(review)pending++;
            String reason=miss?(evidence>=PRIOR?"未计入 · 先核对是否漏核":"未计入 · 需排除碎片和背景"):
                    p.clipped?"触边核，检查是否截断":!review?"DAPI 核候选，仍需核对":
                    length<180?"偏小，核对碎片或弱核":length>1300||x[11]<.48||x[12]<.46?"偏大或细长，检查是否粘连":
                    p.average<.83||p.peak<.70?"核信号或中心证据有限":"核轮廓需复核，留意分合";
            if(blocked)reason="未计入 · 与外扩区相交，纳入前检查重分范围";
            double[] personal={evidence,length,p.width,p.height,raw,p.width*p.height,Math.round(800*p.average),
                Math.round(800*p.core),7*p.peak-2,x[11],18*x[12],3*p.edge,6*p.signal,10*p.average-8,
                p.clipped?1:0,p.centre,p.core};
            out.checks.add(new CellCheck(p.anchor%w,p.anchor/w,personal,evidence,p.label,miss?p.pixels:null,review,reason,evidence,blocked));
        }
        if(rim>0&&omitted>overlap)geometry.extendMisses(out.checks,new int[n],new int[n]);
        if(overlap>0){
            populate("seedRimConflicts",overlap);
            warn(overlap+" 个未计入候选与外扩区相交。纳入前需单独确认重分范围，建议先比较「仅核」");
        }
        populate("seedReviewCandidates",pending+omitted);populate("seedCaution",pending);
        populate("seedUnassigned",omitted);
        if(omitted>0)warn("初始未计入 "+omitted+" 处，其中 "+first+" 处建议先核对是否漏核。排序供复核，不能直接当作核数量");
    }
}
