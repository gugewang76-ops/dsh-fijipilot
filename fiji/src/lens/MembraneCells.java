package lens;

import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** Dedicated single-plane, bright-rim / dark-centre model. No inferred nucleus,
 * no nuclear-area threshold, no automatic routing from a generic IF image. */
final class MembraneCells {
    static final String METHOD="membrane", NAME="FP-Membrane-1";
    static final int DEFAULT_MIN=56;
    static final ScaleRegions.Settings RULES=new ScaleRegions.Settings(.50f,.43f,13,72,.70f,.78);
    private static final ScaleRegions.Settings FINE=new ScaleRegions.Settings(.50f,.32f,5,72,.70f,.78,.38);
    private static final ScaleRegions.Settings COARSE=new ScaleRegions.Settings(.50f,.52f,13,72,.70f,.78,.68);
    final ScaleMap m;
    final int floor,minimum;
    final SeedCells.Output out;
    MembraneCells(ImageProcessor signal,int min){
        check(min>=0&&min<=1000000,"细胞面积下限无效");
        m=new ScaleMap(signal,null,512,true);
        minimum=min;floor=min>0?min:m.dense?14:DEFAULT_MIN;
        out=new SeedCells.Output(m.n);
    }
    private MembraneCells(MembraneCells source){
        m=source.m;floor=source.floor;minimum=source.minimum;
        out=new SeedCells.Output(m.n);
    }
    // Mean rim minus interior in normalized detector units. Ignore the outside
    // of the observed field: the frame itself is not evidence of a membrane.
    static double contrast(float[] z,int w,int h,int[] ids,int[] pixels,int radius){
        double edge=0,centre=0;int nEdge=0,nCentre=0;
        for(int k:pixels){
            int id=ids[k],x=k%w,y=k/w;
            boolean rim=false;
            for(int d=1;d<=radius&&!rim;d++)
                rim=x>=d&&ids[k-d]!=id||x+d<w&&ids[k+d]!=id||
                    y>=d&&ids[k-d*w]!=id||y+d<h&&ids[k+d*w]!=id;
            if(rim){edge+=z[k];nEdge++;}else{centre+=z[k];nCentre++;}
        }
        return nEdge>4&&nCentre>3?edge/nEdge-centre/nCentre:0;
    }
    static double roughness(float[] z,int w,int h){
        double sum=0,sq=0,diff=0;int edges=0;
        for(int i=0;i<z.length;i++){
            if((i&65535)==0)Segments.interrupted();
            double f=z[i];sum+=f;sq+=f*f;
            if(i%w!=0){double d=f-z[i-1];diff+=d*d;edges++;}
            if(i>=w){double d=f-z[i-w];diff+=d*d;edges++;}
        }
        double variance=(sq-sum*sum/z.length)/z.length;
        return variance<=1.e-8?1:diff/(2.*edges*variance);
    }
    static boolean plausible(float[] z,int w,int h){
        double f=roughness(z,w,h);
        if(f<.003||f>.72)return false;
        double dx=0,dy=0,mean=0,ss=0,third=0;
        for(float v:z)mean+=v;
        mean/=z.length;
        for(int i=0;i<z.length;i++){
            if((i&65535)==0)Segments.interrupted();
            double d=z[i]-mean;ss+=d*d;third+=d*d*d;
            if(i%w!=0){double t=z[i]-z[i-1];dx+=t*t;}
            if(i>=w){double t=z[i]-z[i-w];dy+=t*t;}
        }
        // Reject near-unidirectional stripes, smooth shading and nearly symmetric
        // noise. This is a conservative guard for a bright-rim method only.
        return ss>0&&Math.min(dx,dy)>.09*Math.max(dx,dy)&&third>.25*ss*Math.sqrt(ss/z.length);
    }
    double support(ScaleRegions.Part p){
        double total=0;
        for(int k:p.pixels)total+=m.membraneSupport[(k/m.w/m.stride)*m.nx+(k%m.w/m.stride)];
        return total/p.size;
    }
    private void put(String k,int n){out.summary.put(k,""+n);}
    SeedCells.Output run(){
        segment(RULES);
        int kept=Integer.parseInt(out.summary.get("seedSupported"));
        if(kept>0){
            int[] area=new int[kept+1];
            for(int id:out.labels)area[id]++;
            Arrays.sort(area,1,area.length);
            put("membraneMedianArea",area[1+kept/2]);
            if(CellContacts.room(out)){
                out.fineLabels=new MembraneCells(this).segment(FINE).labels;
                out.coarseLabels=new MembraneCells(this).segment(COARSE).labels;
            }
        }
        return out;
    }
    private SeedCells.Output segment(ScaleRegions.Settings rule){
        ScaleRegions segments=new ScaleRegions(m,rule);
        List<ScaleRegions.Part> parts=segments.parts();
        double avg=0;
        for(float score:m.membraneSupport)avg+=score;
        avg/=m.membraneSupport.length;
        boolean unstructured=m.nuclear.rare||!plausible(m.nuclear.z,m.w,m.h)||avg<.025;
        int kept=0,omitted=0,review=0,edge=0,dim=0,filtered=0,unsupported=0;
        for(ScaleRegions.Part p:parts){
            Segments.interrupted();
            if(p.size<minimum){filtered++;continue;}
            double rim=contrast(m.nuclear.z,m.w,m.h,segments.ids,p.pixels,m.dense?2:3);
            if(unstructured||support(p)<.28||p.size<(m.dense?11:30)||rim<-.02||p.peak<.24||p.reserve&&p.support<.60){unsupported++;continue;}
            boolean weak=rim<.07||p.peak<.48;
            boolean miss=p.reserve||p.size<floor||rim<.005;
            boolean large=p.size>(m.dense?575:2300),odd=p.aspect()<.34||p.box()<.44||p.shape()>53;
            double strength=Math.min(1,Math.max(0,rim/.24));
            double evidence=.27*p.support+.31*p.peak+.26*strength+.16*Math.min(1,p.radial*2);
            if(p.clipped)evidence-=.07;
            if(odd||large)evidence-=.09;
            evidence=Math.max(.025,Math.min(.99,evidence));
            double attention=Math.min(.99,1.12*(1.-evidence)+(weak?.09:0)+(large?.09:0));
            boolean pending=miss||weak||large||odd||p.clipped||attention>=.30;
            String reason;
            if(miss){
                omitted++;
                reason="未计入 · "+(p.size<floor?"小片段，检查是否断膜":"膜证据弱，请核对是否为完整细胞");
            }else{
                p.id=++kept;
                for(int k:p.pixels)out.labels[k]=kept;
                if(pending)review++;
                if(p.clipped)edge++;
                if(weak)dim++;
                reason=large?"面积偏大，请看有无内部膜线，必要时双点试分":
                    weak?"膜线不清，核对断膜、粘连或局部空隙":
                    odd?"形态不规则，核对相邻轮廓是否过拆":p.clipped?"视野边缘，核对截断范围":"膜内区域，请核对轮廓";
            }
            p.core=0;
            double[] features=p.features(evidence);
            features[4]=0;features[15]=strength;
            out.checks.add(new CellCheck(p.anchor%m.w,p.anchor/m.w,features,evidence,p.id,miss?p.pixels:null,
                pending,reason,miss?evidence:1-attention));
        }
        Map<String,String> s=out.summary;
        s.put("seedAlgorithm",NAME);s.put("seedRouting",METHOD);s.put("seedDomain",METHOD);
        put("membraneDetectorScale",m.dense?2:1);
        s.put("membraneDetectorFilter",!m.dense?"native":MembraneScale.noisy(m.nuclear.z,m.w,m.h)?"smooth":"detail");
        s.put("membraneStructureCheck",unstructured?"abstained":"review");
        s.put("membraneCountStatus",unstructured?"unresolved":kept==0?"no_supported_proposal":"provisional");
        s.put("seedReviewPolicy","membrane-1");s.put("regionEstimate","membrane_interior");
        put("seedSupported",kept);put("seedMinPixels",floor);
        put("seedCaution",review);put("seedReviewCandidates",review+omitted);
        put("seedUnassigned",omitted);put("seedWeakOnly",dim);put("seedAtEdge",edge);
        put("seedHigherSupport",kept-review);put("membraneFiltered",filtered);put("membraneUnsupported",unsupported);
        put("detectorMembraneLow",m.nuclear.low);put("detectorMembraneHigh",m.nuclear.high);
        out.warnings.add("亮膜整细胞试用 · 限与开发图相近的亮膜暗心 mIF，不适用于亮核、弥散胞质或反相图。按膜围成的区域估计，不提供核数");
        if(m.dense&&!unstructured)out.warnings.add("检测到细密膜纹，定位副本按 2 倍采样。面积和灰度均取原图，请检查过拆和弱边");
        if(unstructured)out.warnings.add("膜通道灰度过于集中或缺少相符结构，已暂停自动计入，请核对通道、方向与原始信号");
        if(m.nuclear.high-m.nuclear.low<6)out.warnings.add("膜通道灰度级很少，建议用高位深原图");
        if(kept==0)out.warnings.add("没有通过筛选的轮廓，不能据此排除细胞。请回看原始视野");
        out.warnings.add("面积下限 "+floor+" px²。初始计入 "+kept+" 个，其中 "+review+" 个待核，另有 "+omitted+" 个未计入。请逐块检查断膜、截边和粘连");
        return out;
    }
}
