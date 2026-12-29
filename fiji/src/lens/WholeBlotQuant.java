package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Full precision raw sums and independent robust per-strip background estimates. */
final class WholeBlotQuant {
    static final class Item {
        final int row,lane;
        final Band band;
        final List<Rectangle> strips=new ArrayList<>();
        final List<String> flags=new ArrayList<>();
        long n,bgPixels;
        int clipped,marked,backgroundMarked;
        double minimum=Double.POSITIVE_INFINITY,maximum=Double.NEGATIVE_INFINITY;
        int lowCount,highCount;
        double columnBg=Double.NaN,columnNet=Double.NaN;
        double upperBg=Double.NaN,lowerBg=Double.NaN,upperNet=Double.NaN,lowerNet=Double.NaN;
        double localBg=Double.NaN,localNet=Double.NaN;
        Rectangle profileRect;
        double profileRaw=Double.NaN,profileBg=Double.NaN,profileNet=Double.NaN;
        final List<Rectangle> localStrips=new ArrayList<>();
        double raw,mean,bg=Double.NaN,net=Double.NaN,sigma=Double.NaN;
        Item(int row,int lane,Band b){this.row=row;this.lane=lane;band=b;}
        String notes(){return flags.isEmpty()?"OK":String.join(" / ",flags);}
    }
    private static final class Sample {
        final double median,noise;
        Sample(ImageProcessor ip,Rectangle r){
            int n=Math.multiplyExact(r.width,r.height);
            // Bound scratch memory even for large, manually selected background patches.
            int step=1+(n-1)/1000000;
            double[] sample=new double[1+(n-1)/step];
            for(int k=0;k<sample.length;k++){
                int j=k*step;
                sample[k]=ip.getf(r.x+j%r.width,r.y+j/r.width);
                check(Double.isFinite(sample[k]),"背景含非有限像素");
            }
            if(step>1&&ip.getBitDepth()==32){
                // Sub-sampling for the median must not hide invalid pixels.
                for(int j=0;j<n;j++)if(j%step!=0)check(Float.isFinite(ip.getf(r.x+j%r.width,r.y+j/r.width)),"背景含非有限像素");
            }
            median=median(sample);
            for(int j=0;j<sample.length;j++)sample[j]=Math.abs(sample[j]-median);
            noise=1.4826*median(sample);
        }
        private static double median(double[] v){
            Arrays.sort(v);
            return (v[(v.length-1)/2]+v[v.length/2])/2;
        }
    }
    static boolean clash(Analysis a,Rectangle r,Band skip){
        for(Row row:a.rows)for(Band b:row.bands)if(b!=skip&&r.intersects(b.rect))return true;
        return false;
    }
    /** Neumaier summation also protects mixed-sign floating background strips. */
    private static final class ColumnSum {
        double sum,correction;
        void add(double x){
            double s=sum+x;
            correction+=Math.abs(sum)>=Math.abs(x)?(sum-s)+x:(x-s)+sum;
            sum=s;
        }
        double value(){return sum+correction;}
        double net(boolean dark,double raw,Rectangle r){
            // Width cancels before division. Avoid rounding a mean and then
            // multiplying it back across the ROI. Exact for integer planes.
            return (dark?-1:1)*(raw-value()*.5*r.height);
        }
    }
    // The user supplied row bounds form a hard limit. Never borrow background
    // from the neighbouring row. The main reported net and manual overrides stay intact.
    private static void local(Analysis a,Row group,Item m){
        Band band=m.band;Rectangle r=band.rect,span=group.gridArea;
        if(span==null||band.background!=null)return;
        if(!span.contains(r)){m.flags.add("带框越出已确认排框，排内净积分留空");return;}
        int room=Math.min(r.y-span.y,span.y+span.height-r.y-r.height);
        int height=Math.min(Math.max(3,(r.height+1)/2),room-1);
        if(height<2){m.flags.add("排内背景空间不足，排内净积分留空。请调整排框或手绘背景");return;}
        if((long)height*r.width>1000000){m.flags.add("排内背景过大，排内净积分留空");return;}
        int gap=Math.min(room-height,Math.max(1,a.settings.gap));
        Rectangle above=new Rectangle(r.x,r.y-gap-height,r.width,height);
        Rectangle below=new Rectangle(r.x,r.y+r.height+gap,r.width,height);
        if(clash(a,above,null)||clash(a,below,null)){
            m.flags.add("排内背景碰到条带，排内净积分留空");return;
        }
        ImageProcessor ip=a.plane.getProcessor();
        ColumnSum total=new ColumnSum();double[] strip=new double[height];
        for(Rectangle box:new Rectangle[]{above,below}){
            for(int x=box.x;x<box.x+r.width;x++){
                for(int y=0;y<height;y++){
                    strip[y]=ip.getf(x,box.y+y);
                    if(!Double.isFinite(strip[y])){m.flags.add("排内背景含非有限像素，排内净积分留空");return;}
                }
                total.add(Sample.median(strip));
            }
        }
        m.localStrips.add(above);m.localStrips.add(below);
        m.localBg=total.value()/(2.*r.width);m.localNet=total.net(a.dark,m.raw,r);
        if(gap<a.settings.gap)m.flags.add("排内背景间距缩为 "+gap+" px");
        if(height<3)m.flags.add("排内背景过窄");
    }
    static Item measure(Analysis a,int row,int lane) {return calculate(a,row,lane,true);}
    static Item conventional(Analysis a,int row,int lane) {return calculate(a,row,lane,false);}
    private static Item calculate(Analysis a,int row,int lane,boolean details) {
        ImageProcessor ip=a.plane.getProcessor();
        Row group=a.rows.get(row);
        Band band=group.bands.get(lane);Rectangle r=band.rect;
        a.validate(r);
        Item m=new Item(row+1,lane+1,band);
        if(a.printed)m.flags.add(BlotAnnotation.WARNING);
        if(a.panel!=null)m.flags.add(BlotCaption.WARNING);
        if(group.frameRisk)m.flags.add(BlotFrame.CAUTION);
        int limit=ip.getBitDepth()==8?255:65535;
        double compensation=0;
        for(int y=r.y;y<r.y+r.height;y++)for(int x=r.x;x<r.x+r.width;x++){
            double v=ip.getf(x,y);check(Double.isFinite(v),"条带含非有限像素");
            double sum=m.raw+v;
            if(ip.getBitDepth()==32)compensation+=Math.abs(m.raw)>=Math.abs(v)?(m.raw-sum)+v:(v-sum)+m.raw;
            m.raw=sum;m.n++;
            if(v<m.minimum){m.minimum=v;m.lowCount=1;}else if(v==m.minimum)m.lowCount++;
            if(v>m.maximum){m.maximum=v;m.highCount=1;}else if(v==m.maximum)m.highCount++;
        }
        m.raw+=compensation;m.mean=m.raw/m.n;
        double extreme=a.dark?m.minimum:m.maximum;int plateau=a.dark?m.lowCount:m.highCount;
        if(ip.getBitDepth()!=32&&extreme==(a.dark?0:limit))m.clipped=plateau;
        boolean overlap=clash(a,r,band);
        if(overlap)m.flags.add("条带框重叠，净积分留空");
        else if(details){
            local(a,group,m);
            BlotProfileCheck.calculate(a,group,m);
        }
        if(band.weakProposal)m.flags.add("同行弱峰，人工保留");
        if(m.clipped>0)m.flags.add("信号到达位深极值 "+m.clipped+" px");
        if(r.x==0||r.y==0||r.x+r.width==ip.getWidth()||r.y+r.height==ip.getHeight())m.flags.add("条带触边");
        if(group.bands.stream().anyMatch(b->!b.rect.getSize().equals(r.getSize())))m.flags.add("同行框尺寸不一致");
        if(band.lowerBackground!=null){
            check(band.background!=null,"两侧背景缺少上框");
            a.validate(band.background);a.validate(band.lowerBackground);
            m.flags.add("已单独核定两侧背景，暂不计算内参比值");
            if(clash(a,band.background,null)||clash(a,band.lowerBackground,null))
                m.flags.add("核定背景与候选条带重叠，两侧均不使用");
            else{
                m.strips.add(new Rectangle(band.background));
                m.strips.add(new Rectangle(band.lowerBackground));
            }
        }else if(band.background!=null){
            a.validate(band.background);
            if(band.reviewedSide!=0)m.flags.add("已单独核定"+(band.reviewedSide<0?"上":"下")+"侧背景，暂不计算内参比值");
            if(clash(a,band.background,null))m.flags.add(band.reviewedSide==0?"手绘背景与候选条带重叠":"核定背景与候选条带重叠");
            else m.strips.add(new Rectangle(band.background));
        }else{
            int gap=a.settings.gap,h=Math.max(2,(r.height+1)/2);
            for(int y:new int[]{r.y-gap-h,r.y+r.height+gap}){
                Rectangle s=new Rectangle(r.x,y,r.width,h);
                if(y<0||y+h>ip.getHeight()){m.flags.add("背景越界，跳过该侧");continue;}
                if(clash(a,s,null)){m.flags.add("背景碰到候选带，跳过该侧");continue;}
                m.strips.add(s);
            }
            if(m.strips.size()==1)m.flags.add("仅单侧背景");
            if(group.gridArea!=null)for(Rectangle s:m.strips)if(!group.gridArea.contains(s)){
                m.flags.add("常规背景越出排框，请排除相邻行干扰");break;
            }
        }
        if(a.marks!=null){
            m.marked=a.marks.count(r);m.backgroundMarked=a.marks.count(m.strips);
            if(m.marked+m.backgroundMarked>0)m.flags.add(a.marks.note(m.marked,m.backgroundMarked));
            if(details&&(a.marks.count(m.localStrips)>0||a.marks.count(m.profileRect)>0))
                m.flags.add("排内背景或轮廓试算区含疑似彩色标记");
        }
        if(m.strips.isEmpty()){m.flags.add("常规背景不可用，常规净积分留空");return m;}
        Sample[] samples=new Sample[m.strips.size()];
        m.bg=m.sigma=0;
        for(int i=0;i<samples.length;i++){
            Rectangle s=m.strips.get(i);
            long pixels=(long)s.width*s.height;m.bgPixels+=pixels;
            if(pixels>1000000)m.flags.add("大背景等距抽样");
            Sample q=new Sample(ip,s);samples[i]=q;
            m.bg+=q.median/samples.length;m.sigma+=q.noise/samples.length;
        }
        if(m.bgPixels<16)m.flags.add("背景像素过少");
        double signal=(a.dark?-1:1)*(m.mean-m.bg);
        // A 16-bit acquisition may only use a small part of the container
        // range. Require proximity relative to actual local background too.
        double distance=a.dark?extreme:limit-extreme,room=a.dark?m.bg:limit-m.bg;
        if(ip.getBitDepth()!=32&&m.clipped==0&&plateau>=Math.max(12,.09*m.n)&&
                distance<=.03*limit&&distance<.075*room)
            m.flags.add("近位深边界处有大片同灰度平台，请检查显示截断或过曝");
        if(samples.length==2&&Math.abs(samples[0].median-samples[1].median)>Math.max(4*m.sigma,.25*Math.abs(signal)))
            m.flags.add("上下背景差异较大");
        if(!overlap){
            m.net=(a.dark?-1:1)*(m.raw-m.bg*m.n);
            if(samples.length==2){
                m.upperBg=samples[0].median;m.lowerBg=samples[1].median;
                m.upperNet=(a.dark?-1:1)*(m.raw-m.upperBg*m.n);
                m.lowerNet=(a.dark?-1:1)*(m.raw-m.lowerBg*m.n);
            }
            if(!details)return m;
            // Estimate each column independently. The two strips have equal vertical offsets.
            // This preserves slowly varying local illumination, lane shading and vertical streaks.
            if((band.background==null||band.lowerBackground!=null)&&m.strips.size()==2&&m.strips.get(0).height>=3&&m.bgPixels<=2000000){
                if(m.strips.stream().anyMatch(s->s.x!=r.x||s.width!=r.width||s.height!=m.strips.get(0).height)){
                    m.flags.add("两侧背景与带框未按列对齐，逐列净积分留空");
                    return m;
                }
                ColumnSum sum=new ColumnSum();
                for(Rectangle s:m.strips){
                    double[] v=new double[s.height];
                    for(int x=s.x;x<s.x+s.width;x++){
                        for(int k=0;k<s.height;k++)v[k]=ip.getf(x,s.y+k);
                        sum.add(Sample.median(v));
                    }
                }
                m.columnBg=sum.value()/(2.*r.width);
                // Cancel the equal strip width analytically. For integer images
                // twice the sum of column medians and the final product are exact.
                m.columnNet=sum.net(a.dark,m.raw,r);
                if(Math.abs(m.columnNet-m.net)>.15*Math.max(1e-9,Math.abs(m.net)))m.flags.add("逐列与整块净积分差异 >15%");
            }
            if(Double.isFinite(m.localNet)&&!m.localStrips.equals(m.strips)&&Math.abs(m.localNet-m.net)>.15*Math.max(1e-9,Math.abs(m.net)))
                m.flags.add("排内与常规净积分差异 >15%");
            if(signal<=0)m.flags.add("净信号非正，核对方向或空道");
            else if(signal<=3*m.sigma)m.flags.add("信号接近局部噪声");
        }
        BlotProfileCheck.compare(m);
        return m;
    }
}
