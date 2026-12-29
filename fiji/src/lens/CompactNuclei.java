package lens;

import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** Preview detector for small, closely packed fluorescent nuclei.
 * A positive rim is a geometric neighbourhood, never a learned membrane.
 * The DAPI plane and all measurement planes remain unmodified.
 */
final class CompactNuclei {
    static final String NAME="FP-Compact-1",SECTION="FP-Section-1";
    static final String SLIDE="/lens/section-nuclei-1.bin";
    static final float MIN_HEAT=.62f;
    static final int AUTO_AREA=21;
    static final String RESOURCE="/lens/compact-nuclei-1.bin";
    static boolean method(String s){return s!=null&&s.matches("(?:compact|section|mosaic|scales)[0-8]");}
    static boolean scales(String method){return method!=null&&method.startsWith("scales");}
    static boolean mosaic(String method){return method!=null&&method.startsWith("mosaic");}
    static String title(String s){return scales(s)?"多尺度组织核":mosaic(s)?"DAPI 组织核":section(s)?"切片亮核":"密集小核";}
    static String detector(String s){return scales(s)?"scales":mosaic(s)?"mosaic":section(s)?"section":"compact";}
    static int route(String s){return scales(s)?12:mosaic(s)?9:section(s)?8:6;}
    static boolean section(String method){return method!=null&&method.startsWith("section");}
    static int radius(String method){check(method(method),"密集小核外扩范围应为 0–8 px");return method.charAt(method.length()-1)-'0';}
    static final class Order {
        static final EvidenceForest counted=new EvidenceForest("compact-check-1.bin",16);
        static final EvidenceForest missed=new EvidenceForest("compact-miss-1.bin",16);
        static final EvidenceForest sectionCounted=new EvidenceForest("section-check-1.bin",16);
        static final EvidenceForest sectionMissed=new EvidenceForest("section-miss-1.bin",16);
        static double attention(double[] raw,boolean omitted){return attention(raw,omitted,false);}
        static double attention(double[] raw,boolean omitted,boolean onSlide){
            float[] values=ObjectVotes.features(raw);
            double[] x=new double[16];
            for(int i=0,j=0;i<values.length;i++)if(i!=4)x[j++]=values[i]; // no raw intensity
            return (onSlide?(omitted?sectionMissed:sectionCounted):(omitted?missed:counted)).score(x);
        }
    }
    final int w,h,n;
    final ImageProcessor ip;
    final SeedCells.Output output;
    final int minimum,rim;
    final boolean slide;
    final float minHeat;
    CompactNuclei(ImageProcessor p,int min,int expansion){
        this(p,min,expansion,false);
    }
    CompactNuclei(ImageProcessor p,int min,int expansion,boolean section){
        slide=section;
        minHeat=slide?.55f:MIN_HEAT;
        check(p!=null&&(p.getBitDepth()==8||p.getBitDepth()==16),"密集小核需要 8 或 16 位灰度核通道");
        ip=p;w=p.getWidth();h=p.getHeight();n=p.getPixelCount();
        check(w>=32&&h>=32&&n<=16777216,"密集小核建议完整视野，边长至少 32 px，最多 16777216 个像素");
        check(min>=0&&min<=1000000&&expansion>=0&&expansion<=8,"核面积或核外扩范围不符");
        check(Segments.room(80L*n+64L*1024*1024+1),"密集小核计算所需内存不足，请裁小视野或调高 Fiji 内存后重试");
        output=new SeedCells.Output(n);minimum=min;rim=expansion;
    }
    private static int reflect(int p,int n){return p<0?-1-p:p>=n?2*n-1-p:p;}
    private static int clamp(int p,int n){return Math.max(0,Math.min(p,n-1));}
    static float[] blur(float[] input,int w,int h,double sigma,int r,boolean box,boolean nearest){
        double[] k=new double[2*r+1];
        double sum=0;
        for(int i=-r;i<=r;i++){
            double a=box?1:Math.exp(-.5*i*i/(sigma*sigma));
            sum+=a;k[i+r]=a;
        }
        for(int i=0;i<k.length;i++)k[i]/=sum;
        float[] tmp=new float[input.length],out=new float[input.length];
        for(int y=0;y<h;y++){
            if((y&63)==0)Segments.interrupted();
            for(int x=0;x<w;x++){
                double s=0;for(int j=-r;j<=r;j++)s+=k[j+r]*input[x+(nearest?clamp(y+j,h):reflect(y+j,h))*w];
                tmp[y*w+x]=(float)s;
            }
        }
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double s=0;for(int j=-r;j<=r;j++)s+=k[j+r]*tmp[y*w+(nearest?clamp(x+j,w):reflect(x+j,w))];
            out[y*w+x]=(float)s;
        }
        return out;
    }
    float[][] predict(){
        float[] raw=new float[n];
        for(int i=0;i<n;i++)raw[i]=ip.getf(i);
        float[] a=slide?raw.clone():blur(raw,w,h,.60,2,false,false);
        System.arraycopy(a,0,raw,0,n);
        Arrays.sort(raw);
        float p10=raw[(int)Math.ceil(n*.1)-1],hi=raw[(int)Math.ceil(n*.998)-1],span=Math.max(1,hi-p10);
        output.summary.put("smallNuclearLow",""+p10);output.summary.put("smallNuclearHigh",""+hi);
        if(hi-p10<1)return null;
        for(int i=0;i<n;i++)a[i]=(float)Math.pow(Math.min(1.5f,Math.max(0,(a[i]-p10)/span)),slide?.50:.85);
        float[] b=blur(a,w,h,1,6,true,true);
        for(int i=0;i<n;i++)b[i]=(a[i]-b[i])/(b[i]+.27f);
        return new CellMap(w,h,a,b,CompactNuclei.class.getResourceAsStream(slide?SLIDE:RESOURCE)).maps;
    }
    private static float sigmoid(float v){return (float)(1/(1+Math.exp(-v)));}
    private boolean edge(int x,int y){return x==0||y==0||x==w-1||y==h-1;}
    private static final class Peak {
        final int at;
        final float heat;
        int area,start=-1,output,anchor=-1;
        boolean clipped;
        Peak(int at,float h){this.at=at;heat=h;}
    }
    private List<Peak> peaks(float[][] z,float[] heat,int[] sites){
        ArrayList<Peak> list=new ArrayList<>();list.add(null); // one-based IDs
        for(int k=0;k<n;k++){
            if((k&65535)==0)Segments.interrupted();
            if(heat[k]<=.40f||z[0][k]<=.2006707f)continue;
            int cy=k/w,cx=k%w;
            boolean peak=true;
            for(int y=Math.max(0,cy-2);peak&&y<=Math.min(h-1,cy+2);y++)for(int x=Math.max(0,cx-2);x<=Math.min(w-1,cx+2);x++){
                int j=y*w+x;
                if(heat[j]>heat[k]||heat[j]==heat[k]&&j<k){peak=false;break;}
            }
            if(!peak)continue;
            check(list.size()<=150000,"密集小核候选过多，请检查是否为核通道或切小视野");
            sites[k]=list.size();list.add(new Peak(k,heat[k]));
        }
        return list;
    }
    private void vote(float[][] z,int[] sites,List<Peak> p,int[] labels){
        // A nearby weak maximum is secondary. It cannot steal an assigned pixel.
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            if(z[0][i]<=.2006707f)continue;
            int x=i%w,y=i/w;
            double fx=x+5.22*z[3][i],fy=y+5.22*z[4][i];
            if(Math.abs(fx-x)>16.8||Math.abs(fy-y)>16.8)continue;
            double best=4.8*4.8,alt=best;
            int first=0,second=0;
            for(int v=Math.max(0,(int)Math.ceil(fy-4.8));v<=Math.min(h-1,(int)(fy+4.8));v++)
                for(int u=Math.max(0,(int)Math.ceil(fx-4.8));u<=Math.min(w-1,(int)(fx+4.8));u++){
                    int id=sites[v*w+u];if(id==0)continue;
                    double d=(fx-u)*(fx-u)+(fy-v)*(fy-v);
                    if(p.get(id).heat>minHeat){
                        if(d<best){best=d;first=id;}
                    }else if(d<alt){alt=d;second=id;}
                }
            int id=first!=0?first:second;
            if(id!=0){
                int k=p.get(id).at,dx=x-k%w,dy=y-k/w;
                if(dx*dx+dy*dy<144)labels[i]=id;
            }
        }
    }
    private int collect(int start,int[] ids,BitSet seen,int[] q){
        q[0]=start;seen.set(start);int id=ids[start],len=1;
        for(int j=0;j<len;j++){
            int x=q[j]%w,y=q[j]/w;
            for(int v=Math.max(0,y-1);v<=Math.min(h-1,y+1);v++)for(int u=Math.max(0,x-1);u<=Math.min(w-1,x+1);u++){
                int i=v*w+u;
                if(ids[i]==id&&!seen.get(i)){seen.set(i);q[len++]=i;}
            }
        }
        return len;
    }
    private int select(int[] ids,List<Peak> peaks,int[] queue){
        BitSet seen=new BitSet(n);
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            if(ids[i]==0||seen.get(i))continue;
            Peak p=peaks.get(ids[i]);int size=collect(i,ids,seen,queue);
            if(size>p.area){
                p.area=size;p.start=i;p.clipped=false;
                for(int j=0;j<size;j++)if(edge(queue[j]%w,queue[j]/w)){p.clipped=true;break;}
            }
        }
        int count=0;seen.clear();
        for(int id=1;id<peaks.size();id++){
            Peak p=peaks.get(id);
            int required=minimum>0?minimum:p.clipped?AUTO_AREA/2:AUTO_AREA;
            if(p.area<required||p.start<0||p.heat<=minHeat)continue;
            check(count<100000,"密集小核超过 10 万个，请减小视野");
            p.output=++count;
            int size=collect(p.start,ids,seen,queue);
            check(p.area==size,"核连通域已改变");
            for(int j=0;j<size;j++){
                output.labels[queue[j]]=count;
                output.nuclearCore.set(queue[j]);
            }
        }
        return count;
    }
    /** Exact Euclidean expansion with stable left-to-right, then top-to-bottom tie resolution. */
    static void expand(int w,int h,int[] labels,BitSet core,int radius){
        if(radius==0||core.isEmpty())return;
        int n=labels.length,rr=radius*radius;
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            if(core.get(i))continue;
            int cx=i%w,cy=i/w,best=rr+1,tie=Integer.MAX_VALUE;
            for(int y=Math.max(0,cy-radius);y<=Math.min(h-1,cy+radius);y++){
                int dy=(y-cy)*(y-cy);
                if(dy>best)continue;
                for(int x=Math.max(0,cx-radius);x<=Math.min(w-1,cx+radius);x++){
                    int j=y*w+x;if(!core.get(j))continue;
                    int d=(x-cx)*(x-cx)+dy,order=x*h+y;
                    if(d<=rr&&(d<best||d==best&&order<tie)){
                        labels[i]=labels[j];best=d;tie=order;
                    }
                }
            }
        }
    }
    private void reviews(float[][] z,int[] ids,List<Peak> peaks,int[] q){
        int pending=0,omitted=0,overlaps=0;
        List<CellCheck> checks=output.checks;
        BitSet seen=new BitSet(n);
        for(int id=1;id<peaks.size();id++){
            Peak p=peaks.get(id);
            if(p.start<0||p.output==0&&p.area<Math.max(7,minimum))continue;
            boolean missed=p.output==0;
            if(missed&&p.area<(minimum>0?minimum:p.clipped?9:14))continue;
            int length=collect(p.start,ids,seen,q);
            double avg=0,max=0,inner=0,interfaceScore=0,anchor=-1,raw=0;
            boolean blocked=false;int x0=w,x1=-1,y0=h,y1=-1;
            for(int j=0;j<length;j++){
                int k=q[j];
                if(missed&&output.labels[k]!=0)blocked=true;
                int x=k%w,y=k/w;
                x0=Math.min(x,x0);x1=Math.max(x,x1);y0=Math.min(y0,y);y1=Math.max(y1,y);
                float a=sigmoid(z[0][k]);
                avg+=a;max=Math.max(max,a);inner+=sigmoid(z[1][k]);interfaceScore+=sigmoid(z[5][k]);raw+=ip.getf(k);
                if(z[2][k]>anchor||p.anchor<0){p.anchor=k;anchor=z[2][k];}
            }
            if(blocked){overlaps++;check(rim>0,"核定位重叠");}
            avg/=length;inner/=length;interfaceScore/=length;raw/=length;
            int dx=x1-x0+1,dy=y1-y0+1;
            double ratio=Math.min(dx,dy)/(double)Math.max(dx,dy);
            double solidity=length/(double)(dx*dy);
            double rank=Math.max(0,Math.min(1,p.heat*.76+.24*avg));
            boolean small=length<32,large=length>170,crowded=interfaceScore>.20,unclear=p.heat<.72||avg<.80;
            boolean review=missed||p.clipped||small||large||unclear||crowded||ratio<.50;
            String reason=missed?"小核备选，须核对原始核信号":p.clipped?"触边小核，核对截断":
                    large||ratio<.50?"长形或偏大，核对粘连":small?"面积偏小，核对碎片":
                    crowded?"相邻核边界待检查":unclear?"小核形态证据偏弱":"密集小核候选";
            double[] features={rank,length,dx,dy,raw,dx*dy,Math.round(800*avg),Math.round(800*inner),
                7*p.heat-2,ratio,18*solidity,interfaceScore*3,6*max,10*avg-8,p.clipped?1:0,Math.min(1,p.heat),inner};
            int[] proposed=null;
            if(missed){proposed=Arrays.copyOf(q,length);Arrays.sort(proposed);omitted++;}
            if(review&&!missed)pending++;
            double risk=Order.attention(features,missed,slide);
            if(blocked)reason="与外扩区相交，补入将重分核周范围";
            checks.add(new CellCheck(p.anchor%w,p.anchor/w,features,missed?risk:rank,p.output,proposed,review,reason,1-risk,blocked));
        }
        if(rim>0&&omitted>overlaps)extendMisses(checks,ids,q);
        if(overlaps>0){
            output.summary.put("seedRimConflicts",String.valueOf(overlaps));
            output.warnings.add(overlaps+" 个备选核与外扩区相交，未计入。纳入前需单独确认重分范围，建议比较「仅核」");
        }
        output.summary.put("seedReviewCandidates",""+(pending+omitted));
        output.summary.put("seedCaution",""+pending);
        output.summary.put("seedUnassigned",""+omitted);
    }
    /** Misses do not compete with the counted instances. Give each the same
     * requested rim, clipped to available space, with no overlaps between
     * proposals. Keep just the component containing the nuclear anchor. */
    void extendMisses(List<CellCheck> checks,int[] map,int[] queue){
        Arrays.fill(map,0);BitSet core=new BitSet(n);
        for(int j=0;j<checks.size();j++){
            CellCheck c=checks.get(j);
            if(c.id==0)for(int v:c.missed){map[v]=j+1;core.set(v);}
        }
        expand(w,h,map,core,rim);
        for(int i=0;i<n;i++)if(output.labels[i]!=0)map[i]=0;
        core.clear();
        for(int j=0;j<checks.size();j++){
            CellCheck c=checks.get(j);
            if(c.id!=0||c.rimConflict)continue;
            int at=c.y*w+c.x;
            check(map[at]==j+1,"备选核中心被覆盖，请切回「仅核」核查");
            int size=collect(at,map,core,queue);
            int[] region=Arrays.copyOf(queue,size);
            Arrays.sort(region);
            checks.set(j,new CellCheck(c,region,"备选核及可用外扩区，补入前核对轮廓"));
        }
    }
    SeedCells.Output run(){
        Map<String,String> summary=output.summary;
        summary.put("seedAlgorithm",slide?SECTION:NAME);summary.put("priorityModel",slide?"FP-Section-Order-1":"FP-Compact-Order-1");summary.put("seedDomain","compact");
        summary.put("seedRouting",(slide?"section":"compact")+rim);summary.put("nuclearRimPx",""+rim);
        summary.put("regionEstimate",rim==0?"nuclear_mask":"nucleus_plus_rim");
        summary.put("seedMinPixels",String.valueOf(minimum>0?minimum:AUTO_AREA));
        summary.put("seedEdgeMinPixels",String.valueOf(minimum>0?minimum:AUTO_AREA/2));
        for(String key:"seedNuclei seedSupported seedReviewCandidates seedCaution seedUnassigned seedWithoutCore".split(" "))summary.put(key,"0");
        output.warnings.add(slide?"切片亮核试用 · 请逐区检查暗核、碎片、粘连和过分割。小核与切片方法可能给出不同数量。":"密集小核试用 · 适合直径约 6–17 px 的亮核。请检查粘连、碎片、暗核和触边对象");
        if(rim>0)output.warnings.add("核连同外扩 "+rim+" px 仅为估计区，最近核分配重叠部分。未检测细胞膜，不能据此判定整细胞边界");
        else output.warnings.add("当前测量核区域，请勿作为整细胞计数或整细胞强度");
        float[][] z=predict();
        if(z==null){
            output.warnings.add("核通道缺乏可比较的对比度，未生成实例。请检查核通道或另选方法");return output;
        }
        int[] q=new int[n],ids=new int[n];
        float[] heat=blur(z[2],w,h,.70,3,false,true);
        List<Peak> p=peaks(z,heat,q);
        vote(z,q,p,ids);
        int count=select(ids,p,q);
        summary.put("seedNuclei",""+count);summary.put("seedSupported",""+count);
        summary.put("nuclearCorePixels",""+output.nuclearCore.cardinality());
        expand(w,h,output.labels,output.nuclearCore,rim);
        reviews(z,ids,p,q);
        if(count==0)output.warnings.add("未找到通过筛选的小核，请在原图检查是否漏检");
        return output;
    }
}
