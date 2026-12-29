package lens;

import ij.process.ImageProcessor;
import java.util.*;

/** Explicit opt-in for paired DAPI + proSPC. A seed supports a section, but
 * absence of a visible nucleus alone does not remove the marker-positive rim.
 * Object feedback is confined to this method's bank and review ordering. */
final class ShoreCells {
    static final String METHOD="prospc2",NAME="FP-proSPC-2";
    static final double COUNT=.45,REVIEW=.925,LOW=.10;
    private ShoreCells(){}
    static void run(SeedCells.Output out,ImageProcessor nu,ImageProcessor body,SeedCells.Plane signal,
                    float high,float low,int[] queue,int minimum,int typical){
        ShoreMap map=new ShoreMap(nu,body);
        ShoreRegions regions=new ShoreRegions(map,queue);
        List<ShoreRegions.Part> candidates=regions.parts();
        collect(out,map,signal.values,high,low,candidates,minimum,typical);
        if(!"0".equals(out.summary.get("seedSupported"))&&CellContacts.room(out)){
            out.fineLabels=alternate(map,queue,minimum,out.nuclearCore,.59f,.62f);
            out.coarseLabels=alternate(map,queue,minimum,out.nuclearCore,.50f,.38f);
        }
        int moved=ShoreFocus.reorder(map,out.checks,out.summary);
        if(moved>0)out.warnings.add("局部复查调整 "+moved+" 处查漏顺序。所有候选仍可查阅，须手动核定才计入。顺序不代表概率");
    }
    private static int[] alternate(ShoreMap map,int[] queue,int minimum,BitSet core,float cut,float centre){
        int[] ids=new int[map.n];int id=0;
        for(ShoreRegions.Part p:new ShoreRegions(map,queue,cut,centre).parts()){
            if(p.rank<LOW||p.pixels.length<ShoreRegions.MIN)continue;
            int n=0;
            for(int k:p.pixels)if(core.get(k))n++;
            if(n<minimum)continue;
            id++;
            for(int k:p.pixels)ids[k]=id;
        }
        return ids;
    }
    static void collect(SeedCells.Output out,ShoreMap map,float[] values,float high,float low,
                        List<ShoreRegions.Part> candidates,int minimum,int typical){
        int kept=0,weak=0,absent=0,review=0,omitted=0,dropped=0,edge=0,thin=0;
        Arrays.fill(out.labels,0);
        // Do not apply the older six-channel contact model to five different scores.
        out.contact=null;
        for(ShoreRegions.Part part:candidates){
            Segments.interrupted();
            double rank=part.rank;
            if(rank<LOW)continue;
            int core=0,strong=0,faint=0,area=part.pixels.length;
            for(int p:part.pixels){
                if(out.nuclearCore.get(p))core++;
                if(values[p]>=high)strong++;
                else if(values[p]>=low)faint++;
            }
            if(core<minimum){dropped++;continue;}
            int at=part.position;
            double[] f=part.info;
            // ObjectVotes uses a fixed 17-value scaling. Supply independent
            // descriptors in those units, never a location or intensity sum.
            double[] features={f[2],area,strong,faint,core,f[8]*area,f[15],part.seeds,
                9*f[1]-2,1.5*f[21],18*f[12],3*f[9],6*f[34],10*f[19]-8,
                (double)strong/area,(double)core/area,f[17]};
            if(rank<COUNT){
                int[] footprint=part.pixels;
                Arrays.sort(footprint);
                out.checks.add(new CellCheck(at%map.w,at/map.w,features,rank,0,footprint,true,
                    "proSPC 可能漏检 · 先排除背景和碎片"));
                omitted++;
                continue;
            }
            boolean sparse=core<Math.max(16,Math.min(.09*typical,.048*area));
            boolean dim=strong<.22*area;
            boolean clipped=f[15]!=0,ragged=f[13]>48.0||f[9]<.36;
            boolean multiple=part.seeds>1;
            boolean uncertain=rank<REVIEW||sparse||dim||clipped||ragged||part.seeds!=1;
            String reason=sparse?"核弱或切面无明显核":dim?"proSPC 信号偏弱":clipped?"图像边缘截断":
                ragged?"轮廓不规则":multiple?"同一区域有多个中心，请看相邻边界":part.seeds==0?"中心依据不足":"proSPC 轮廓待核";
            if(sparse)absent++;if(dim)weak++;if(clipped)edge++;if(ragged)thin++;
            if(uncertain)review++;
            kept++;
            for(int p:part.pixels)out.labels[p]=kept;
            out.checks.add(new CellCheck(at%map.w,at/map.w,features,rank,kept,null,uncertain,reason));
        }
        Map<String,String> s=out.summary;
        s.put("seedAlgorithm",NAME);
        s.put("seedRankGate","0.4500");
        s.put("seedReviewPolicy","prospc-review-2");
        s.put("seedWithoutCore",""+absent);
        s.put("seedSupported",""+kept);
        s.put("seedWeakOnly",""+weak);
        s.put("seedUnassigned",""+omitted);
        s.put("seedCaution",""+review);
        s.put("seedReviewCandidates",""+(omitted+review));
        s.put("seedHigherSupport",""+(kept-review));
        s.put("seedSecondary","0");
        s.put("proSpcIrregular",""+thin);
        s.put("proSpcEdge",""+edge);
        s.put("proSpcNuclearMinimum",""+minimum);
        s.put("proSpcFiltered",""+dropped);
        out.warnings.add("肺组织 proSPC 2 · 仅限非商业研究。计入 "+kept+" 个，需核对 "+review+" 个。另有 "+omitted+" 处未计入");
        out.warnings.add("请按 DAPI 与 proSPC 原图逐块核查，尤其是弱阳性、无明显核及不规则轮廓。分合仅提示位置，修改需手动。不可用于 CD68 或其他标记");
        if(map.nuclear.rare||map.stain.rare)out.warnings.add("通道亮度集中，已按极值定位，请检查亮斑和背景");
        if(minimum>0)out.warnings.add("按设定的核像素下限排除 "+dropped+" 处，可能漏掉切面无核的细胞。核面积设 0 可取消此限制");
    }
}
