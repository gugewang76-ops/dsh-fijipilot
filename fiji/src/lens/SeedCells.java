package lens;

import ij.ImagePlus;
import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.plugin.filter.EDM;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import java.util.*;

/** One-plane marker-controlled cytoplasm growth. Inputs are read as raw counts, never altered. */
public final class SeedCells {
    private SeedCells(){}
    public static final class Output {
        public final int[] labels;
        // The registered nuclear footprint is reused for local review, never for intensity measurement.
        final BitSet nuclearCore=new BitSet();
        ContactMap contact;
        // Auxiliary segmentations are read-only. Never feed them into measurement.
        int[] fineLabels,coarseLabels;
        // Source planes already duplicated by Engine.plane. Never re-open a live
        // stack when reviewing or learning an existing segmentation.
        ImageProcessor nuclearImage,bodyImage;
        ImageProcessor nuclearDetector,bodyDetector; // optional 16-bit feature planes for 32-bit inputs
        public final List<Roi> suspects=new ArrayList<>();
        final List<CellCheck> checks=new ArrayList<>();
        public final Map<String,String> summary=new LinkedHashMap<>();
        public final List<String> warnings=new ArrayList<>();
        Output(int n){labels=new int[n];}
    }
    private static void require(boolean b,String msg){if(!b)throw new IllegalArgumentException(msg);}
    private static String fmt(double x){return String.format(Locale.ROOT,"%.4f",x);}
    private static int quantile(int[] hist,int n,double frac){
        int left=Math.max(1,(int)Math.ceil(frac*n));
        for(int i=0;i<hist.length;i++)if((left-=hist[i])<=0)return i;
        return hist.length-1;
    }
    private static float otsu(int[] hist,int n){
        double total=0,best=-1,partial=0;int count=0,at=0;
        for(int j=0;j<hist.length;j++)total+=hist[j]*(double)j;
        for(int j=0;j<hist.length-1;j++){
            count+=hist[j];partial+=hist[j]*(double)j;
            if(count==0 || count==n)continue;
            double d=partial/count-(total-partial)/(n-count);
            double gain=count*(double)(n-count)*d*d;
            if(gain>best){best=gain;at=j;}
        }
        return at+.5f;
    }
    /** Estimate a common high gate and a separate lower noise floor from a smooth copy. */
    static final class Plane {
        final float[] values;
        final float gate,base,floor;
        final boolean faint;
        private static void line(float[] a,float[] b,int base,int stride,int n,int r){
            double sum=0;
            for(int j=-r;j<=r;j++)sum+=a[base+Math.max(0,Math.min(j,n-1))*stride];
            for(int i=0;i<n;i++){
                b[base+i*stride]=(float)(sum/(2*r+1));
                sum+=a[base+Math.min(n-1,i+r+1)*stride]-a[base+Math.max(0,i-r)*stride];
            }
        }
        Plane(ImageProcessor p,double sigma){
            int w=p.getWidth(),h=p.getHeight();
            values=new float[p.getPixelCount()];
            for(int i=0;i<values.length;i++)values[i]=p.getf(i);
            // Three separable box filters approximate a Gaussian without starting worker threads.
            float[] tmp=new float[values.length];
            int r=Math.max(1,(int)Math.round(sigma-.4));
            for(int pass=0;pass<3;pass++){
                Segments.interrupted();
                for(int y=0;y<h;y++)line(values,tmp,y*w,1,w,r);
                for(int x=0;x<w;x++)line(tmp,values,x,w,h,r);
            }
            int n=values.length;
            int[] hist=new int[65536];
            for(float v:values)hist[Math.max(0,Math.min(65535,Math.round(v)))]++;
            int low=quantile(hist,n,.01), top=quantile(hist,n,.9995);
            int max=quantile(hist,n,1);
            int high=Math.max(top,low+(max-low)/6);
            base=quantile(hist,n,.15);
            floor=base+Math.max(.5f,2.6f*(base-low));
            faint=high-base<Math.max(2,5.0f*(base-low));
            if(high<=base){gate=Float.POSITIVE_INFINITY;return;}
            // Clip outliers for threshold estimation only.
            int[] bins=new int[Math.max(2,high-low+1)];
            for(int i=0;i<hist.length;i++)bins[Math.min(bins.length-1,Math.max(0,i-low))]+=hist[i];
            gate=Math.max(base+.5f,low+otsu(bins,n));
        }
    }
    private static final class Marker {
        final int id,at,size;
        int hits,bright,outer,border,neighbors;
        float high,threshold;
        double priority;
        String note;
        Marker(int k,int i,int n){id=k;at=i;size=n;}
    }
    /** Index heap with one slot per pixel. A claimed pixel always has a connected parent. */
    static final class Heap {
        final int[] slot,data;final float[] cost;
        int n;
        Heap(int[] reuse){
            int len=reuse.length;
            data=reuse;slot=new int[len];cost=new float[len];
        }
        void offer(int i,float d){
            int j=slot[i]==0?n++:slot[i]-1;
            cost[i]=d;
            while(j>0){
                int p=(j-1)/2;
                if(cost[data[p]]<=d)break;
                data[j]=data[p];slot[data[j]]=j+1;j=p;
            }
            data[j]=i;slot[i]=j+1;
        }
        int pop(){
            int i=data[0],v=data[--n];slot[i]=-1;
            if(n>0){
                int j=0;
                while(j*2+1<n){
                    int child=2*j+1;if(child+1<n&&cost[data[child+1]]<cost[data[child]])child++;
                    if(cost[data[child]]>=cost[v])break;
                    data[j]=data[child];slot[data[j]]=j+1;j=child;
                }
                data[j]=v;slot[v]=j+1;
            }
            return i;
        }
    }

    /** Minimum is nuclear seed area in pixels. Zero estimates the limit from this field. */
    public static Output run(ImagePlus nuclei, ImagePlus body, boolean adaptive, int minArea){
        return run(nuclei,body,adaptive,minArea,false);
    }
    public static Output run(ImagePlus nuclei, ImagePlus body, boolean adaptive, int minArea, boolean irregular){
        return run(nuclei,body,adaptive,minArea,irregular?"irregular":"classic");
    }
    static Output run(ImagePlus nuclei,ImagePlus body,boolean adaptive,int minArea,String method){
        if((method.startsWith("auto")||method.equals("broad"))&&nuclei!=null&&body!=null&&nuclei.getProcessor()!=null&&body.getProcessor()!=null
                &&nuclei.getProcessor().getPixels()!=body.getProcessor().getPixels()
                &&(nuclei.getBitDepth()==8||nuclei.getBitDepth()==16)
                &&nuclei.getProcessor().getPixelCount()<=16777216){
            NuclearGlare glare=NuclearGlare.find(nuclei.getProcessor());
            if(glare!=null){
                Output probe=run(glare.copy(nuclei),body,adaptive,minArea,method,null);
                boolean multiple=Integer.parseInt(probe.summary.getOrDefault("seedNuclei","0"))>=12
                    &&Integer.parseInt(probe.summary.getOrDefault("seedMedianByArea","99999"))<900;
                Output out=multiple?probe:run(nuclei,body,adaptive,minArea,method,null);
                glare.flag(out,multiple);return out;
            }
        }
        return run(nuclei,body,adaptive,minArea,method,null);
    }
    static final class Wide {
        final double smooth;
        final float mask,floor,min;
        final boolean divide;
        Wide(double smooth,double mask,double floor,double min,boolean divide){
            this.smooth=smooth;this.mask=(float)mask;this.floor=(float)floor;this.min=(float)min;this.divide=divide;
        }
    }
    static Output run(ImagePlus nuclei, ImagePlus body, boolean adaptive, int minArea,String method,Wide wide){
        boolean irregular=method.equals("irregular");
        boolean more=method.equals("auto-tissue-check");
        boolean forceBroad=method.equals("broad");
        boolean specific=ProSpc.targeted(method);
        boolean smart=specific||forceBroad||more||method.equals("auto")||method.equals("auto-tissue");
        require(smart||irregular||method.equals("classic"),"未知细胞模式");
        if(irregular||smart)adaptive=true;
        require(nuclei!=null && body!=null && nuclei.getProcessor()!=null && body.getProcessor()!=null,"请指定配准后的核和胞质平面");
        ImageProcessor nuclear=nuclei.getProcessor(),cyto=body.getProcessor();
        int w=nuclear.getWidth(),h=nuclear.getHeight(),n=nuclear.getPixelCount();
        require(cyto.getWidth()==w && cyto.getHeight()==h,"核及胞质通道尺寸不一致");
        require(nuclear.getPixels()!=cyto.getPixels(),"核与胞质需要两个不同通道");
        require((nuclei.getBitDepth()==8||nuclei.getBitDepth()==16)&&(body.getBitDepth()==8||body.getBitDepth()==16),"核与胞质须为 8/16 位灰度平面");
        require(minArea>=0,"核最小面积不能为负数");
        require(w>=8&&h>=8&&n<=16777216,"核引导支持至少 8×8、最多 16777216 个像素的单个平面，请先裁剪");
        Output out=new Output(n);
        int[] ids=out.labels;
        out.summary.put("seedAlgorithm",irregular?"FP-Irregular-1":"FP-Seed-1");
        if(smart||irregular)out.summary.put("seedWithoutCore","0");
        if(smart)out.summary.put("seedRouting",method);
        out.summary.put("seedAdaptive",Boolean.toString(adaptive));
        for(String key:new String[]{"seedNuclei","seedSupported","seedWeakOnly","seedReviewCandidates","seedUnassigned"})
            out.summary.put(key,"0");
        Plane nu=new Plane(nuclear,wide==null?1.25:wide.smooth);
        if(nu.faint)out.warnings.add("核通道信号与噪声接近，请检查核分离情况");
        float nGate=Math.min(nu.gate,Math.max(nu.floor,nu.base+(wide==null?.61f:wide.mask)*(nu.gate-nu.base)));
        if(Float.isFinite(nGate))out.summary.put("seedNuclearGate",fmt(nGate));
        byte[] raw=new byte[n];int occupied=0;
        for(int i=0;i<n;i++)if(nu.values[i]>=nGate){
            raw[i]=(byte)255;occupied++;
            if(nu.values[i]>=nu.gate)out.nuclearCore.set(i);
        }
        if(occupied==0||occupied>n*.8){
            out.warnings.add("未检出可分辨的亮核，请检查核通道与背景");return out;
        }
        Segments.interrupted();
        if(wide==null||wide.divide)new EDM().toWatershed(new ByteProcessor(w,h,raw,null));
        int[] queue=new int[n];
        ArrayList<Marker> all=new ArrayList<>();
        int[] sizes=new int[65536];int weight=0;
        for(int i=0;i<n;i++)if(raw[i]!=0){
            int count=1;queue[0]=i;raw[i]=0;
            for(int j=0;j<count;j++){
                int q=queue[j],x=q%w,y=q/w;
                for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                    for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                        int k=r*w+c;if(raw[k]!=0){queue[count++]=k;raw[k]=0;}
                    }
            }
            if(count<Math.max(1,minArea==0?6:minArea))continue;
            int id=all.size()+1;
            require(id<=100000,"候选过多，请增大最小核面积并检查通道");
            for(int j=0;j<count;j++)ids[queue[j]]=id;
            all.add(new Marker(id,queue[count/2],count));
            sizes[Math.min(sizes.length-1,count)]+=count;weight+=count;
        }
        if(all.isEmpty()){out.warnings.add("没有通过面积条件的核，请检查最小核面积和核通道");return out;}
        int typical=quantile(sizes,weight,.5);
        int minimum=minArea==0?Math.max(8,Math.min(1024,Math.round(typical*(wide==null?.16f:wide.min)))):minArea;
        float radius=(float)Math.max(2,Math.min(120,Math.sqrt(typical/Math.PI)));
        out.summary.put("seedMedianByArea",Integer.toString(typical));
        out.summary.put("seedMinPixels",Integer.toString(minimum));
        Plane b=new Plane(cyto,Math.max(.9,.15*radius));
        if(b.faint)out.warnings.add("胞质通道信噪比较低，请在阴性对照上核对误选");
        if(!Float.isFinite(b.gate)){
            Arrays.fill(ids,0);out.warnings.add("胞质平面缺少对比度，未给出细胞实例");return out;
        }
        float high=b.gate,delta=high-b.base;
        float global=b.base+.80f*delta;
        float weak=Math.min(global,Math.max(b.floor,b.base+(wide==null?.36f:wide.floor)*delta));
        out.summary.put("seedBodyGate",fmt(global));out.summary.put("seedWeakFloor",fmt(weak));
        boolean broad=false;
        if(smart||irregular){
            int bright=0,candidates=0;
            for(float value:b.values)if(value>=global)bright++;
            for(Marker m:all)if(m.size>=minimum)candidates++;
            out.summary.put("seedNuclei",Integer.toString(candidates));
            if(candidates==0){
                Arrays.fill(ids,0);out.warnings.add("没有达到核面积要求的候选");return out;
            }
            CellDomain scene=new CellDomain(out.nuclearCore,typical,candidates,b.values,global,weak);
            scene.record(out.summary);
            boolean calibrated=w>=96&&h>=96&&occupied<=n*.48&&!nu.faint&&!b.faint;
            if(smart){
                boolean allowTissue=more||method.equals("auto-tissue");
                boolean useNetwork=scene.culture||scene.tissue&&allowTissue;
                if(specific){
                    require(scene.tissue&&calibrated,"本图不符合稀疏肺组织模型的信号或尺寸条件，请先核对 DAPI 与 proSPC 通道。可改选经典核引导并逐块检查");
                    if(ShoreCells.METHOD.equals(method))ShoreCells.run(out,nuclear,cyto,b,global,weak,queue,minArea,typical);
                    else ProSpc.run(out,nuclear,cyto,b,global,weak,queue,minArea,typical);
                    return out;
                }
                if(!forceBroad&&useNetwork&&calibrated&&CellMap.available(scene.tissue)){
                    boolean tissue=scene.tissue;
                    CellMap map=new CellMap(nuclear,cyto,tissue);
                    CellRegions regions=new CellRegions(w,h,map.maps,tissue,ids);
                    regions.grow(queue,out.nuclearCore,b.values,global,weak,b.base,
                            tissue?-.55f:.90f,.17f,tissue?7:3);
                    CellSupport quality=tissue?null:new CellSupport(regions,ids,out.nuclearCore,nu,b,typical,queue);
                    regions.finish(out,minArea,typical,quality);
                    if(scene.culture&&scene.broad){
                        out.summary.put("seedAlternative","FP-Broad-1");
                        out.warnings.add("本图也符合宽胞质特征。在计数复核页点「比较宽胞质」，结合原图核对方法选择");
                    }
                    if(more&&tissue)TissueRescue.find(out,nuclear,cyto,regions,b,global,weak,queue,minArea);
                    out.contact=new ContactMap(w,map.maps);
                    return out;
                }
                broad=(scene.broad||forceBroad)&&calibrated;
                if(broad){
                    boolean dense=scene.cores>.19;
                    Wide config=new Wide(Math.max(2,Math.min(8,.23*radius)),.50,dense?.19:.40,.03,true);
                    Output wideOut=run(nuclei,body,true,minArea,"classic",config);
                    scene.record(wideOut.summary);
                    wideOut.summary.put("seedRouting",method);
                    wideOut.summary.put("seedAlgorithm","FP-Broad-1");
                    if(forceBroad&&!scene.broad)wideOut.warnings.add("本图不具备典型宽胞质特征，请核对是否过度扩展");
                    if(!forceBroad&&useNetwork)wideOut.warnings.add("缺少对应模型，已使用宽胞质核引导，请检查助手安装");
                    return wideOut;
                }
                if(!broad){
                    out.summary.put("seedFallback","FP-Seed-1");
                    if(scene.tissue&&!allowTissue)out.warnings.add("可能是稀疏组织。已用自适应核引导，非商业研究可在个人模型页启用组织识别后对比");
                    else if(useNetwork&&calibrated)out.warnings.add("缺少配套模型，已采用自适应核引导，请检查安装");
                    else out.warnings.add("信号、核尺度或视野范围不足以选用专用模型，已用自适应核引导，请核对通道与分割");
                }
            }else if(typical>=105 && typical<=2400 && occupied<=n*.30 && bright<=n*.22 && w>=72 && h>=72
                    && scene.coreOverlap<.64){
                IrregularCells.grow(out,nuclear,cyto,b.values,global,weak,minArea,queue);
                return out;
            }
            if(irregular){
                out.summary.put("seedFallback","FP-Seed-1");
                out.warnings.add("视野、核尺度或信号分布不适合旧版组织模型，已改用自适应核引导");
            }
        }
        // Estimate per-marker support in the nuclear footprint and its narrow, exclusive halo.
        int end=0;
        for(int i=0;i<n;i++)if(ids[i]>0){
            Marker m=all.get(ids[i]-1);
            if(m.size<minimum)ids[i]=0;else queue[end++]=i;
        }
        int nuclearPixels=end,head=0;
        int halo=Math.max(2,Math.round(.65f*radius));
        for(int step=0;step<halo;step++){
            Segments.interrupted();
            int stop=end;
            while(head<stop){
                int q=queue[head++],x=q%w,y=q/w;
                for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                    for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                        int k=r*w+c;
                        if(ids[k]==0){queue[end++]=k;ids[k]=ids[q];}
                    }
            }
        }
        for(int j=0;j<end;j++){
            int i=queue[j]; Marker m=all.get(ids[i]-1);
            float v=b.values[i];
            if(v>=global)m.bright++;
            if(v>=weak)m.hits++;
            m.high=Math.max(v,m.high);
            if(j>=nuclearPixels)ids[i]=0;
        }
        Marker[] accepted=new Marker[all.size()+1];
        int kept=0,weakOnly=0,candidates=0;
        int[] index=new int[all.size()+1];
        for(Marker m:all)if(m.size>=minimum){
            candidates++;
            double area=Math.max(m.size,typical*.50);
            boolean strong=m.bright>=Math.max(3,(wide==null?.30:.12)*area);
            boolean haloSupport=wide!=null&&m.hits>=.32*area&&m.high>b.base+.32f*delta;
            if(!strong&&!haloSupport&&!(adaptive&&m.hits>=.90*area&&m.high>b.base+.65f*delta&&m.high<b.base+1.7f*delta))continue;
            if(!strong)weakOnly++;
            // Small punctate rings benefit less from broad dilation than well-supported halos.
            float coverage=Math.min(1f,(float)(m.bright/(1.20*area)));
            float cutoff=wide==null?.82f-.46f*coverage:wide.floor+.08f*(1-coverage);
            m.threshold=adaptive?Math.max(weak,Math.min(global,b.base+Math.max(cutoff*delta,.10f*(m.high-b.base)))):global;
            accepted[++kept]=m;index[m.id]=kept;
        }
        out.summary.put("seedNuclei",Integer.toString(candidates));
        out.summary.put("seedWeakOnly",Integer.toString(weakOnly));
        out.summary.put("seedSupported",Integer.toString(kept));
        if(kept<candidates)out.warnings.add("有 "+(candidates-kept)+" 个核附近的胞质信号不足，未作为实例，请复核通道及配准");
        Heap heap=new Heap(queue);
        for(int i=0;i<n;i++)if(ids[i]!=0){
            ids[i]=index[ids[i]];
            if(ids[i]>0)heap.offer(i,0);
        }
        // Weighted geodesic competition. Below-gate pixels can only bridge a short marker gap.
        int step=0;float maxCost=radius*5f,bridge=.28f*radius;
        while(heap.n>0){
            if((++step&16383)==0)Segments.interrupted();
            int q=heap.pop(),x=q%w,y=q/w;
            Marker m=accepted[ids[q]];
            float from=heap.cost[q];
            if(from>0)m.outer++;
            if(from>0&&b.values[q]<global)m.border++;
            for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                    int k=r*w+c;
                    if(heap.slot[k]<0){
                        if(ids[k]!=ids[q])m.neighbors++;
                        continue;
                    }
                    float signal=b.values[k];
                    if(signal<m.threshold&&from>=bridge)continue;
                    float penalty=1f+.75f*Math.max(0,(high-signal)/delta)+.28f*Math.min(2,Math.abs(b.values[q]-signal)/delta);
                    float cost=from+penalty*(r!=y&&c!=x?1.41421356f:1f);
                    if(cost<=maxCost && (heap.slot[k]==0||cost<heap.cost[k])){
                        ids[k]=ids[q];heap.offer(k,cost);
                    }
                }
        }
        ArrayList<Marker> review=new ArrayList<>();
        for(int i=1;i<=kept;i++){
            Marker m=accepted[i];
            if(m.outer<.24*m.size){m.note="胞质延伸过小";m.priority=5;}
            else if(m.bright<.30*Math.max(m.size,typical*.50)){m.note="仅弱信号支持";m.priority=4;}
            else if(m.size>2.25*typical){m.note="核较大，检查粘连";m.priority=3;}
            else if(m.border>.48*m.outer){m.note="弱边缘占比较高";m.priority=2+m.border/(double)m.outer;}
            else if(m.neighbors>radius*18){m.note="相邻细胞接触";m.priority=1;}
            if(m.note!=null)review.add(m);
        }
        // Large bright islands lacking any accepted seed deserve review, never invented cells.
        int islands=0;
        for(int i=0;i<n;i++)raw[i]=(byte)(ids[i]==0&&b.values[i]>=global?1:0);
        for(int i=0;i<n;i++)if(raw[i]!=0){
            int count=1;queue[0]=i;raw[i]=0;
            for(int j=0;j<count;j++){
                if((j&65535)==0)Segments.interrupted();
                int q=queue[j],x=q%w,y=q/w;
                for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                    for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                        int k=r*w+c;if(raw[k]!=0){queue[count++]=k;raw[k]=0;}
                    }
            }
            if(count>=Math.max(64,typical)){
                Marker m=new Marker(0,queue[count/2],count);
                m.note="明亮区域未归入细胞，请核对漏检或无核切面";
                m.priority=2+Math.min(1.5,count/(double)typical*.4);
                review.add(m);islands++;
            }
        }
        out.summary.put("seedUnassigned",Integer.toString(islands));
        if(islands>0)out.warnings.add("有 "+islands+" 处较大亮区未归入细胞，请结合核通道检查");
        review.sort((u,v)->Double.compare(v.priority,u.priority));
        for(Marker m:review){
            PointRoi r=new PointRoi(m.at%w,m.at/w);r.setName(m.note);out.suspects.add(r);
            if(out.suspects.size()==30)break;
        }
        out.summary.put("seedReviewCandidates",Integer.toString(review.size()));
        if(kept>0)out.warnings.add("一个受支持的核对应一个候选细胞。无核切面、多核细胞及膜染色请人工复核");
        return out;
    }
}
