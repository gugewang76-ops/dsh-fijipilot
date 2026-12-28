package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.plugin.filter.ThresholdToSelection;
import ij.process.AutoThresholder;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Local and deterministic candidate generation. No display thresholds, Results tables,
 * ROI Manager, source pixels or existing rules are changed. Check all suggestions.
 */
public final class Suggest {
    private Suggest() {}
    private static void require(boolean ok,String reason) {
        if(!ok)throw new IllegalArgumentException(reason);
    }
    private static ImageProcessor gray(ImagePlus image){
        require(image!=null && image.getStackSize()==1 && image.getBitDepth()!=24,"请先提取单个灰度平面");
        return image.getProcessor();
    }

    /** First included foreground intensity. Never derive it from a display LUT. */
    public static double threshold(ImagePlus gray,Roi target,String method) {
        if("otsu".equals(method))return Engine.otsu(gray,target);
        require("li".equals(method)||"triangle".equals(method),"阈值方法应为 otsu、triangle 或 li");
        ImageProcessor ip=gray(gray);
        Rectangle image=new Rectangle(ip.getWidth(),ip.getHeight());
        Rectangle b=target==null?image:target.getBounds();
        require(target==null||target.isArea()&&image.contains(b)&&!b.isEmpty(),"分析区必须完整位于图像内");
        Engine.RegionMask test=new Engine.RegionMask(target,b);
        boolean real=ip.getBitDepth()==32;
        int[] hist=new int[ip.getBitDepth()==8?256:65536];
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++) {
            if(!test.contains(x,y))continue;
            double v=ip.getf(x,y);
            require(Double.isFinite(v),"ROI 含非有限像素");
            lo=Math.min(lo,v);hi=Math.max(hi,v);
            if(!real)hist[(int)v]++;
        }
        require(hi>lo,"ROI 灰度单一，不能确定自动阈值");
        if(real)for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++){
            if(!test.contains(x,y))continue;
            int idx=Math.min(hist.length-1,(int)((ip.getf(x,y)-lo)/(hi-lo)*hist.length));
            hist[idx]++;
        }
        int start=-1,end=-1,n=0;
        for(int i=0;i<hist.length;i++)if(hist[i]>0){if(start<0)start=i;end=i;n++;}
        int split=n==2?start:"li".equals(method)?li(hist,start,end):AutoThresholder.Triangle(hist);
        split=Math.max(start,Math.min(end-1,split));
        return real?lo+(hi-lo)*((split+1.0)/hist.length):split+1;
    }

    /** Li minimum cross-entropy. Long sums prevent 16-bit count*value overflow. */
    private static int li(int[] hist,int start,int end){
        long count=0,sum=0;
        for(int i=start;i<=end;i++){count+=hist[i];sum+=(long)i*hist[i];}
        int cut=(int)Math.round((double)sum/count);
        for(int k=0;k<256;k++){
            cut=Math.max(start,Math.min(end-1,cut));
            long left=0,low=0;
            for(int i=start;i<=cut;i++){left+=hist[i];low+=(long)i*hist[i];}
            double a=(double)low/left,b=(double)(sum-low)/(count-left);
            if(a==0)return 0;
            int next=(int)Math.round((b-a)/(Math.log(b)-Math.log(a)));
            next=Math.max(start,Math.min(end-1,next));
            if(next==cut)return cut;
            cut=next;
        }
        throw new IllegalArgumentException("Li 阈值未收敛，请改用另一规则");
    }

    /** Block averages limit candidate scratch space. Measurements stay at full resolution. */
    private static final class Grid {
        final int w,h,step,W,H;
        final float[] values;
        Grid(ImagePlus source){
            ImageProcessor ip=gray(source);
            W=ip.getWidth();H=ip.getHeight();
            require(W>=8&&H>=8,"图片过小，无法可靠推测选区");
            step=Math.max(1,(Math.max(W,H)+1279)/1280);
            w=(W+step-1)/step;h=(H+step-1)/step;
            values=new float[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int x1=Math.min(W,x*step+step), y1=Math.min(H,y*step+step);
                double sum=0;
                for(int j=y*step;j<y1;j++)for(int i=x*step;i<x1;i++)sum+=ip.getf(i,j);
                require(Double.isFinite(sum),"请先检查非有限像素");
                values[y*w+x]=(float)(sum/((x1-x*step)*(y1-y*step)));
            }
        }
    }
    private static float quantile(float[] sorted,double q){
        return sorted[(int)Math.round((sorted.length-1)*q)];
    }
    private static int quantile(int[] sorted,double q){
        return sorted[(int)Math.round((sorted.length-1)*q)];
    }
    private static float[] sorted(float[] a){
        float[] copy=a.clone();Arrays.sort(copy);return copy;
    }

    /** Robust signal excess over a smooth background, for an editable suggestion only. */
    public static Roi foreground(ImagePlus gray){
        Grid g=new Grid(gray);
        float[] values=sorted(g.values);
        double foot=quantile(values,.05), tail=quantile(values,.998);
        if(tail<=foot)tail=values[values.length-1];
        require(tail>foot,"灰度单一，未找到可用的前景候选");
        // Neighbour differences estimate readout noise without using the brightest ROI.
        float[] change=new float[g.values.length];
        for(int y=0;y<g.h;y++)for(int x=1;x<g.w;x++){
            int j=y*g.w+x;
            change[j]=Math.abs(g.values[j]-g.values[j-1]);
        }
        Arrays.sort(change);
        double noise=quantile(change,.50)/.954;
        double gate=foot+Math.max(noise*5.5,(tail-foot)*.07);
        byte[] mask=new byte[g.values.length];
        for(int j=0;j<mask.length;j++)if(g.values[j]>=gate)mask[j]=1;
        int radius=Math.max(1,Math.min(g.w,g.h)/240);
        // Reject isolated bright pixels and keep *all* connected regions above the size limit.
        int min=Math.max(6,mask.length/65000);
        components(mask,g.w,g.h,min,false);
        mask=expand(expand(mask,g.w,g.h,radius,true),g.w,g.h,radius,false);
        int count=0;for(byte p:mask)if(p!=0)count++;
        require(count>0,"没有稳定亮前景，请手动框选");
        require(count<mask.length*.96,"候选覆盖几乎整图，请核对通道或手绘区域");
        ByteProcessor binary=new ByteProcessor(g.W,g.H);
        byte[] dst=(byte[])binary.getPixels();
        for(int y=0;y<g.H;y++)for(int x=0;x<g.W;x++)
            if(mask[(y/g.step)*g.w+x/g.step]!=0)dst[y*g.W+x]=(byte)255;
        binary.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
        Roi result=new ThresholdToSelection().convert(binary);
        require(result!=null&&result.isArea(),"无法形成有效前景");
        result.setName("Foreground");return result;
    }

    /** Square closing with truncated border footprints. */
    private static byte[] expand(byte[] a,int w,int h,int radius,boolean grow) {
        byte[] dst=new byte[a.length];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            boolean set=!grow;
            scan:for(int j=Math.max(y-radius,0);j<=Math.min(h-1,y+radius);j++)
                for(int i=Math.max(x-radius,0);i<=Math.min(w-1,x+radius);i++)
                    if((a[j*w+i]!=0)==grow){set=grow;break scan;}
            if(set)dst[y*w+x]=1;
        }
        return dst;
    }
    private static final class Blob {
        int x0,y0,x1,y1,n;
        Blob(int x,int y){x0=x1=x;y0=y1=y;}
        int w(){return x1-x0+1;}int h(){return y1-y0+1;}
        double x(){return .5*(x1+x0+1);}
        double y(){return .5*(y1+y0+1);}
    }
    /** Visit eight-connected components; remove undersized islands from mask. */
    private static List<Blob> components(byte[] mask,int w,int h,int min,boolean bands) {
        int[] queue=new int[mask.length];List<Blob> objects=new ArrayList<>();
        for(int i=0;i<mask.length;i++){
            if(mask[i]!=1)continue;
            Blob b=new Blob(i%w,i/w);mask[i]=2;queue[b.n++]=i;
            for(int k=0;k<b.n;k++){
                int p=queue[k],x=p%w,y=p/w;
                b.x0=Math.min(x,b.x0);b.y0=Math.min(y,b.y0);
                b.x1=Math.max(x,b.x1);b.y1=Math.max(y,b.y1);
                for(int j=Math.max(0,y-1);j<=Math.min(h-1,y+1);j++)
                    for(int t=Math.max(0,x-1);t<=Math.min(w-1,x+1);t++){
                        int q=j*w+t;
                        if(mask[q]==1){queue[b.n++]=q;mask[q]=2;}
                    }
            }
            if(b.n<min){for(int k=0;k<b.n;k++)mask[queue[k]]=0;}
            else if(bands&&b.w()>=4&&b.h()>=2&&b.w()>=b.h()*1.2&&b.w()<w*.55&&b.h()<h*.6
                        &&b.n>=.25*b.w()*b.h())objects.add(b);
        }
        return objects;
    }

    /** WB suggestions are only meaningful for a cropped, roughly regular horizontal layout. */
    public static Params wb(ImagePlus gray,Params seed,List<String> warnings){
        return suggestBands(gray,seed,warnings,true);
    }

    /** Frozen 0.3 connected-component path, also used by the offline comparison. */
    static Params wb03(ImagePlus gray,Params seed,List<String> warnings){
        return suggestBands(gray,seed,warnings,false);
    }

    private static Params suggestBands(ImagePlus gray,Params seed,List<String> warnings,boolean rescue){
        Grid g=new Grid(gray);
        // Subtract per-column medians in temporary space to suppress lateral illumination gradients.
        float[] col=new float[g.h];
        for(int x=0;x<g.w;x++){
            for(int y=0;y<g.h;y++)col[y]=g.values[y*g.w+x];
            Arrays.sort(col);float median=col[g.h/2];
            for(int y=0;y<g.h;y++)g.values[y*g.w+x]-=median;
        }
        float[] sorted=sorted(g.values);
        double dark=-quantile(sorted,.002),light=quantile(sorted,.998);
        double noise=(quantile(sorted,.75)-quantile(sorted,.25))/1.349;
        require(Math.max(dark,light)>0,"缺少足够的条带信号，请手动指定");
        BlotDirection auto=rescue?BlotDirection.detect(g.values,g.w,g.h,dark,light):null;
        boolean isDark=auto==null?dark>=light:auto.dark;
        if(auto!=null&&auto.uncertain)
            warnings.add(auto.reversed?"亮暗方向证据不一致，按局部对比预览，请核对条带与背景":"请核对亮暗方向和背景");
        else if(Math.min(dark,light)>.65*Math.max(dark,light))
            warnings.add("两侧灰度尾部相近，请核对亮暗方向和背景");
        double gate=Math.max(noise*4,Math.max(dark,light)*.12);
        if(!rescue)return bandComponents(gray,g,seed,warnings,isDark,gate,null);
        List<String> primary=new ArrayList<>();
        boolean[] regular={false};
        Params first=null;
        IllegalArgumentException rejection=null;
        try{first=bandComponents(gray,g,seed,primary,isDark,gate,regular);}
        catch(IllegalArgumentException error){rejection=error;}
        if(!regular[0]&&Math.min(dark,light)<.65*Math.max(dark,light)){
            Params projection=BlotProfile.fit(g.values,g.w,g.h,g.W,g.H,g.step,isDark,gray.getBitDepth(),seed,warnings);
            if(projection!=null)return projection;
        }
        warnings.addAll(primary);
        if(rejection!=null)throw rejection;
        return first;
    }
    private static Params bandComponents(ImagePlus gray,Grid g,Params seed,List<String> warnings,
                                         boolean isDark,double gate,boolean[] regular){
        byte[] mask=new byte[g.values.length];
        for(int i=0;i<mask.length;i++)if((isDark?-1:1)*g.values[i]>gate)mask[i]=1;
        List<Blob> blobs=components(mask,g.w,g.h,Math.max(8,mask.length/90000),true);
        require(blobs.size()>=2&&blobs.size()<=512,"没有识别出稳定的水平条带组，请裁齐或手动设置");
        int[] widths=blobs.stream().mapToInt(Blob::w).sorted().toArray();
        int[] heights=blobs.stream().mapToInt(Blob::h).sorted().toArray();
        int mw=quantile(widths,.60),mh=quantile(heights,.60);
        int before=blobs.size();
        blobs.removeIf(b->b.w()<mw*.45||b.w()>mw*2.2||b.h()<mh*.35||b.h()>mh*2.5);
        if(blobs.size()!=before)warnings.add("已忽略几何离群候选，请核对杂带和弱带");
        require(blobs.size()>=2,"匹配条带太少，请手动调整");
        blobs.sort(Comparator.comparingDouble(Blob::y));
        List<List<Blob>> rows=new ArrayList<>();
        double tolerance=Math.max(3,Math.max(1.4*mh,.037*g.h));
        double center=0;
        for(Blob b:blobs){
            if(rows.isEmpty()||b.y()-center>tolerance){
                rows.add(new ArrayList<>());center=b.y();
            }
            List<Blob> r=rows.get(rows.size()-1);r.add(b);center+=(b.y()-center)/r.size();
        }
        int largest=rows.stream().mapToInt(List::size).max().getAsInt();
        if(rows.removeIf(row->row.size()<Math.max(2,largest*.40)))
            warnings.add("另有孤立带或杂点，请核对蛋白排数");
        require(!rows.isEmpty()&&rows.size()<=2,"未找到可靠的单排或双排结构，请裁齐后重试");
        if(rows.size()==2&&(rows.get(0).stream().anyMatch(b->b.y()>=g.h*.5)||
                            rows.get(1).stream().anyMatch(b->b.y()<g.h*.5)))
            warnings.add("两排信号不在上下半区内，请先裁齐再定位");
        List<Double> spacings=new ArrayList<>();
        for(List<Blob> row:rows){
            row.sort(Comparator.comparingDouble(Blob::x));
            for(int i=1;i<row.size();i++)spacings.add(row.get(i).x()-row.get(i-1).x());
        }
        spacings.sort(Double::compare);
        double pitch=spacings.get((spacings.size()-1)/2);
        require(pitch>0,"泳道间距不可用");
        int inferred=(int)Math.round(g.w/pitch),lanes=largest;
        // If slots are visibly empty, add holes only when the whole lattice fits.
        if(inferred>largest&&inferred<=Math.min(128,largest*2)&&fits(rows,g.w,inferred)){
            lanes=inferred;
            warnings.add("泳道间距提示可能有空位，已保留推测位置，请按样本表核对");
        }
        require(lanes>=2&&lanes<=128,"泳道数超出可自动建议的范围");
        if(!fits(rows,g.w,lanes))warnings.add("泳道间距或裁剪边缘不均，请逐条复核");
        else if(regular!=null)regular[0]=true;
        for(List<Blob> row:rows)if(row.size()!=lanes){
            warnings.add("部分泳道缺少对应条带，请保留编号并逐条核对");break;
        }
        int qw=quantile(widths,.8)*g.step,qh=quantile(heights,.8)*g.step;
        int boxW=Math.max(2,(int)Math.ceil(qw*1.17)+2),boxH=Math.max(2,(int)Math.ceil(qh*1.35)+2);
        int maxW=g.W/lanes,maxH=g.H/rows.size();
        if(boxW>=maxW||2*boxH+seed.gap>maxH)
            warnings.add("相邻条带或可用背景过近，请检查框大小和背景");
        Params p=seed.copy();p.mode="WB";p.dark=isDark;p.lanes=lanes;p.rows=rows.size();
        p.boxW=Math.min(maxW,boxW);p.boxH=Math.min(maxH,boxH);p.expectedBits=gray.getBitDepth();
        p.review="all";
        if(p.lanes!=seed.lanes||p.rows!=seed.rows)warnings.add("与原设泳道或排数不同，请按样本表确认");
        p.validate();return p;
    }
    private static boolean fits(List<List<Blob>> rows,int width,int count){
        double pitch=(double)width/count;
        for(List<Blob> row:rows){
            int last=-1;
            for(Blob b:row){
                int slot=(int)(b.x()/pitch);
                if(slot<=last||Math.abs(b.x()/pitch-slot-.5)>.22)return false;
                last=slot;
            }
        }
        return true;
    }
}
