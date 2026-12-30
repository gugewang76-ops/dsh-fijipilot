package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.gui.ShapeRoi;
import java.awt.geom.PathIterator;
import ij.measure.Calibration;
import ij.plugin.filter.EDM;
import ij.plugin.filter.ThresholdToSelection;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Measurements use original raw intensities, independent of display LUT and Results/ROI Manager. */
public final class Engine {
    private Engine() {}

    private static void require(boolean ok, String reason) {
        if (!ok) throw new IllegalArgumentException(reason);
    }

    /** Duplicate exactly one displayed Z/T plane. RGB channel order is R,G,B. */
    public static ImagePlus plane(ImagePlus src, int channel) {
        require(src != null && src.getProcessor() != null, "请先选择一张已打开的图片");
        boolean rgb = src.getBitDepth() == 24;
        require(!rgb || src.getNChannels() == 1, "不支持带多个 RGB 通道的堆栈，请先拆分");
        int n = rgb ? 3 : src.getNChannels();
        require(channel > 0 && channel <= n, "未找到通道 " + channel + "，当前图仅有 " + n + " 个通道");
        int index = src.getStackIndex(rgb ? 1 : channel, src.getZ(), src.getT());
        ImageProcessor ip = src.getStack().getProcessor(index);
        ImageProcessor dst;
        if (rgb) {
            int shift = (3 - channel) * 8;
            byte[] data = new byte[ip.getPixelCount()];
            int[] pixels = (int[]) ip.getPixels();
            for (int i=0; i<data.length; i++) data[i] = (byte)(pixels[i] >>> shift);
            dst = new ByteProcessor(ip.getWidth(), ip.getHeight(), data);
        } else {
            dst = ip.duplicate();
            dst.resetRoi();
            dst.resetThreshold();
            dst.setCalibrationTable(null);
        }
        ImagePlus out = new ImagePlus(src.getTitle() + " · C" + channel, dst);
        copyScale(src, out);
        if(rgb)BlotColor.attach(out,(int[])ip.getPixels());
        return out;
    }

    static void copyScale(ImagePlus src, ImagePlus target) {
        Calibration c = src.getCalibration().copy();
        c.disableDensityCalibration();
        target.setIgnoreGlobalCalibration(true);
        target.setCalibration(c);
    }

    private static ImageProcessor gray(ImagePlus image) {
        require(image != null && image.getStackSize()==1 && image.getBitDepth()!=24, "请先提取单个灰度平面");
        return image.getProcessor();
    }

    private static Rectangle bounds(ImageProcessor ip, Roi roi) {
        if (roi == null) return new Rectangle(ip.getWidth(), ip.getHeight());
        Rectangle r = roi.getBounds();
        require(roi.isArea() && !r.isEmpty(), "需要面积选区，请勿使用点或线");
        require(new Rectangle(ip.getWidth(),ip.getHeight()).contains(r), "选区超出图像边界，请调整后重试");
        return r;
    }

    /**
     * ImageJ ShapeRoi.contains traverses every segment for every pixel. Reuse the
     * native binary mask for integer pixel-edge outlines only. Keep native point
     * tests for freehand diagonals, subpixel, curved and custom ROI semantics.
     */
    static final class RegionMask {
        private final Roi roi;
        private final Rectangle bounds;
        private final ImageProcessor bitmap;
        RegionMask(Roi roi, Rectangle bounds) {
            this.roi=roi;
            this.bounds=bounds;
            bitmap=roi!=null&&roi.getClass()==ShapeRoi.class&&roi.getXBase()==bounds.x
                &&roi.getYBase()==bounds.y&&orthogonal((ShapeRoi)roi)?roi.getMask():null;
        }
        boolean contains(int x,int y) {
            if(!bounds.contains(x,y))return false;
            if(roi==null)return true;
            return bitmap==null?roi.contains(x,y):bitmap.get(x-bounds.x,y-bounds.y)!=0;
        }
        private static boolean orthogonal(ShapeRoi r) {
            if(r.getShape()==null)return false;
            PathIterator path=r.getShape().getPathIterator(null);
            double[] coords=new double[6];
            double startX=0,startY=0,x=0,y=0;
            boolean closed=true;
            while(!path.isDone()) {
                int kind=path.currentSegment(coords);
                if(kind==PathIterator.SEG_CLOSE){
                    if(x!=startX&&y!=startY)return false;
                    closed=true;
                } else {
                    double xx=coords[0],yy=coords[1];
                    if(xx!=Math.rint(xx)||yy!=Math.rint(yy))return false;
                    if(kind==PathIterator.SEG_MOVETO){
                        if(!closed)return false;
                        startX=xx;startY=yy;closed=false;
                    } else if(kind!=PathIterator.SEG_LINETO||x!=xx&&y!=yy)return false;
                    x=xx;y=yy;
                }
                path.next();
            }
            return closed;
        }
    }

    /** Background class ends at the maximizing bin. Return first included foreground value.
     * Integer images use their native histogram. Float data uses 65536 bins over ROI min..max. */
    public static double otsu(ImagePlus image, Roi region) {
        ImageProcessor ip = gray(image);
        Rectangle b = bounds(ip,region);
        RegionMask test=new RegionMask(region,b);
        boolean real = ip.getBitDepth()==32;
        double min=0, max=ip.getBitDepth()==8?255:65535;
        if (real) {
            Stats s = stats(ip,region); min=s.min; max=s.max;
            require(max>min, "ROI 灰度单一，无法确定 Otsu 阈值，请指定固定阈值");
        }
        int[] hist = new int[ip.getBitDepth()==8?256:65536];
        long num=0, sum=0;
        for(int y=b.y; y<b.y+b.height; y++) for(int x=b.x; x<b.x+b.width; x++) {
            if(!test.contains(x,y)) continue;
            double v=ip.getf(x,y);
            require(Double.isFinite(v), "ROI 存在非有限像素，无法计算阈值");
            int bin = real ? Math.min(hist.length-1, (int)((v-min)/(max-min)*hist.length)) : (int)v;
            hist[bin]++; num++; sum+=bin;
        }
        long below=0, partial=0;
        double best=-1;
        int split=-1;
        for(int i=0; i<hist.length; i++) {
            below+=hist[i]; partial+=(long)hist[i]*i;
            if (below==0 || below==num) continue;
            double diff = (double)partial/below - (double)(sum-partial)/(num-below);
            double score = diff*diff*below*(num-below);
            if(score>best) {best=score; split=i;}
        }
        require(split>=0, "ROI 灰度单一，无法确定 Otsu 阈值，请指定固定阈值");
        return real ? min+(max-min)*((split+1.0)/hist.length) : split+1.0;
    }

    private static final class Stats {
        int n;
        double sum, avg, m2, min=Double.POSITIVE_INFINITY, max=Double.NEGATIVE_INFINITY;
        int black, white;
        void add(double value, double limit) {
            require(Double.isFinite(value), "检测到非有限像素，请检查分析区域或背景区域");
            n++; sum+=value;
            double d=value-avg; avg+=d/n; m2+=d*(value-avg);
            if (value<min) min=value;
            if (value>max) max=value;
            if (value==0) black++;
            if (value==limit) white++;
        }
        double mean() { return n==0 ? Double.NaN : sum/n; }
        double std() { return n>1 ? Math.sqrt(Math.max(0,m2/(n-1))) : 0; }
    }

    private static int white(ImageProcessor ip) {
        return ip.getBitDepth()==16 ? 65535 : ip.getBitDepth()==8 ? 255 : -1;
    }

    private static Stats stats(ImageProcessor ip, Roi roi) {
        Stats s=new Stats();
        Rectangle b=bounds(ip,roi);
        RegionMask test=new RegionMask(roi,b);
        int max=white(ip);
        FloatIntegral nativeValues=ip.getBitDepth()==32?new FloatIntegral():null;
        for(int y=b.y; y<b.y+b.height; y++) for(int x=b.x; x<b.x+b.width; x++)
            if(test.contains(x,y)){
                float v=ip.getf(x,y);s.add(v,max);
                if(nativeValues!=null)nativeValues.add(v);
            }
        if(nativeValues!=null)s.sum=nativeValues.value();
        require(s.n>0, "选区内没有有效像素");
        return s;
    }

    static void put(Map<String,String> map, String key, double v) {
        map.put(key, !Double.isFinite(v) ? "" :
            (v==(long)v && Math.abs(v)<9e18 ? Long.toString((long)v) : Double.toString(v)));
    }

    private static double toMicrons(String unit) {
        String u=unit==null?"":unit.trim().toLowerCase(Locale.ROOT).replace('μ','u').replace('µ','u');
        if(u.equals("um") || u.matches("micron(s)?|micromet(er|re)(s)?")) return 1;
        if(u.equals("nm")) return 0.001;
        if(u.equals("mm")) return 1000;
        if(u.equals("cm")) return 10000;
        if(u.equals("m")) return 1e6;
        throw new IllegalArgumentException("标尺缺失或单位不支持，请设置真实标尺或改用 px²");
    }

    private static double pixelArea(ImagePlus image, boolean physical) {
        if(!physical) return 1;
        Calibration c=image.getCalibration();
        double size=c.pixelWidth*c.pixelHeight*toMicrons(c.getXUnit())*toMicrons(c.getYUnit());
        require(c.pixelWidth>0 && c.pixelHeight>0 && size>0 && Double.isFinite(size), "标尺无效，无法将面积换算为 µm²");
        return size;
    }

    public static Result analyze(ImagePlus image, Params p, List<Roi> rois) {
        require(p!=null && rois!=null, "缺少分析参数或选区列表");
        if("IF".equals(p.mode)) return analyzeIF(image,p,rois);
        require("WB".equals(p.mode), "请选择 IF 或 WB 分析");
        return analyzeWB(image,p,rois);
    }

    private static Result analyzeIF(ImagePlus image, Params p, List<Roi> rois) {
        return recount(image,p,rois,null,null);
    }

    /** Reuse the measurement path for explicit splits and merges of the accepted label image. */
    static Result recount(ImagePlus image,Params p,List<Roi> rois,Result previous,int[] edited){
        boolean editing=previous!=null;
        boolean guided=edited!=null&&!editing || editing&&CellAudit.active(previous);
        if(guided)require(p.watershed&&p.splitTouching&&edited!=null&&edited.length==image.getProcessor().getPixelCount(),
            "核引导标签或测量平面不匹配");
        require(rois!=null,"缺少分析区");
        if(editing)require(p.watershed && p.splitTouching && edited!=null &&
            edited.length==image.getProcessor().getPixelCount() &&
            p.low==Double.parseDouble(previous.summary.get("low")) &&
            p.high==Double.parseDouble(previous.summary.get("high")),"阈值或模式已改变，请先重新测量");
        require(rois.size()<=2, "IF 仅支持一个目标区域及一个可选背景区域，请先合并多个目标区");
        require(Double.isFinite(p.low) && Double.isFinite(p.high) && p.low<=p.high, "阈值上下限无效");
        require(Double.isFinite(p.minArea) && p.minArea>=0, "最小面积需为非负数");
        ImageProcessor ip=gray(image);
        int w=ip.getWidth(), h=ip.getHeight(), max=white(ip);
        Roi region=rois.isEmpty()?null:rois.get(0);
        Roi background=rois.size()==2?rois.get(1):null;
        Rectangle b=bounds(ip,region);
        RegionMask test=new RegionMask(region,b);
        double scale=pixelArea(image,p.physical);
        double bg=background==null?0:stats(ip,background).mean();
        Result r=new Result();
        Stats all=new Stats();
        boolean fp=ip.getBitDepth()==32;
        FloatIntegral entire=fp?new FloatIntegral():null,part=fp?new FloatIntegral():null,accepted=fp?new FloatIntegral():null;
        byte[] pixels=new byte[ip.getPixelCount()];
        ByteProcessor mask=new ByteProcessor(w,h,pixels);
        int original=0;
        for(int y=b.y; y<b.y+b.height; y++) for(int x=b.x; x<b.x+b.width; x++) {
            if(!test.contains(x,y)) continue;
            double v=ip.getf(x,y);
            all.add(v,max);
            if(fp)entire.add((float)v);
            if (p.low<=v && v<=p.high) {
                if(edited==null||edited[y*w+x]!=0)pixels[y*w+x]=(byte)255;
                if(!guided||edited[y*w+x]!=0)original++;
            }
        }
        if(fp)all.sum=entire.value();
        require(all.n>0, "分析区内没有有效像素");
        SignalRange.Totals totals=new SignalRange.Totals();
        String caution=SignalRange.caution(all.n,all.min,all.max,all.black);
        if(!caution.isEmpty())r.warnings.add(SignalRange.PREFIX+caution);
        if(max>=0 && all.white>0) r.warnings.add("ROI 中有 " +all.white+ " 个像素达到位深上限，请核对饱和情况");
        if(!guided&&original==all.n) r.warnings.add("阈值覆盖了整个分析区域，请核对阈值");
        if(!guided&&original==0)r.warnings.add("阈值内没有像素，请核对通道、阴性对照与阈值");
        if(background!=null&&region!=null){
            Rectangle clip=background.getBounds().intersection(b);
            long n=0;
            if(!clip.isEmpty()){
                RegionMask back=new RegionMask(background,background.getBounds());
                for(int y=clip.y;y<clip.y+clip.height;y++)for(int x=clip.x;x<clip.x+clip.width;x++)
                    if(test.contains(x,y)&&back.contains(x,y))n++;
            }
            put(r.summary,"backgroundOverlapPixels",n);
            if(n>0)r.warnings.add("手绘背景与分析区重叠 "+n+" 像素，请核对扣背景的范围");
        }
        boolean instances=p.watershed && p.splitTouching;
        if(!p.pair.isEmpty()){
            require(ip.getPixelCount()<=16777216,"双通道支持不超过 16777216 像素的平面");
            if(!instances)r.pairIds=new int[ip.getPixelCount()];
        }
        int[] labels=null;
        if(edited!=null)labels=edited;
        else if(instances){
            labels=original>0 && original<pixels.length?
                SplitProfile.partition(ip,mask,original,p.low,r):new int[pixels.length];
        }else if(p.watershed && original>0 && original<all.n) new EDM().toWatershed(mask);

        // Eight-neighbour flood fill; use marker 1 for accepted pixels until all objects are visited.
        int positive=0, small=0, edgeRejected=0;
        double positiveSum=0;
        int[] queue=new int[Math.min(pixels.length,4096)];
        for(int seed=0; seed<pixels.length; seed++) {
            if (pixels[seed]!=(byte)255) continue;
            queue[0]=seed;
            pixels[seed]=1;
            int count=1, xmin=w, ymin=h, xmax=0, ymax=0;
            double sum=0, sx=0, sy=0, objMin=Double.POSITIVE_INFINITY,objMax=Double.NEGATIVE_INFINITY;
            int zeros=0,limits=0;
            if(fp)part.clear();
            boolean edge=false;
            for(int i=0; i<count; i++) {
                int index=queue[i], x=index%w, y=index/w;
                float value=ip.getf(index);
                if(fp)part.add(value);else sum+=value;
                if(value<objMin)objMin=value;if(value>objMax)objMax=value;
                if(value==0)zeros++;
                if(!fp&&value==max)limits++;
                sx+=x+0.5; sy+=y+0.5;
                xmin=Math.min(x,xmin); xmax=Math.max(x,xmax);
                ymin=Math.min(y,ymin); ymax=Math.max(y,ymax);
                for(int ny=y-1; ny<=y+1; ny++) for(int nx=x-1; nx<=x+1; nx++) {
                    if(nx<0 || ny<0 || nx>=w || ny>=h) {edge=true;continue;}
                    int pos=ny*w+nx;
                    if(pixels[pos]!=(byte)255) {
                        if(p.excludeEdge && !edge && region!=null && pixels[pos]==0 && !test.contains(nx,ny)) edge=true;
                        continue;
                    }
                    if(instances && labels[pos]!=labels[seed])continue;
                    if(count>=queue.length) queue=Arrays.copyOf(queue,(int)Math.min(pixels.length,2L*queue.length));
                    queue[count++]=pos;
                    pixels[pos]=1;
                }
            }
            if((p.excludeEdge && edge) || count*scale+Math.ulp(p.minArea)*4<p.minArea) {
                if (p.excludeEdge && edge) edgeRejected++; else small++;
                for(int k=0;k<count;k++) pixels[queue[k]]=0;
                continue;
            }
            int id=r.rows.size()+1;
            require(id<=100000,"颗粒超过十万个，请缩小 ROI 或提高过滤条件");
            if(instances)for(int k=0;k<count;k++)labels[queue[k]]=id;
            else if(r.pairIds!=null)for(int k=0;k<count;k++)r.pairIds[queue[k]]=id;
            if(fp){sum=part.value();accepted.include(part);}
            positive+=count; positiveSum+=sum;
            Map<String,String> item=new LinkedHashMap<>();
            put(item,"id",id); put(item,"x",sx/count); put(item,"y",sy/count);
            put(item,"pixels",count); put(item,"area",count*scale);
            put(item,"mean",sum/count); put(item,"rawSum",sum);
            SignalRange.describe(item,count,objMin,objMax,zeros,limits,max>=0);
            totals.add(count,objMin,objMax,zeros,limits);
            put(item,"correctedMean",sum/count-bg); put(item,"ctcf",sum-count*bg);
            if(editing&&guided&&!previous.rows.isEmpty()&&previous.rows.get(0).containsKey("cellReview")){
                ImageProcessor before=previous.instances.getProcessor();
                int old=(int)before.getf(seed);
                boolean unchanged=old>0&&old<=previous.rows.size()&&
                     count==Integer.parseInt(previous.rows.get(old-1).get("pixels"));
                for(int pos=0;pos<count&&unchanged;pos++)unchanged=before.getf(queue[pos])==old;
                item.put("cellReview",unchanged?previous.rows.get(old-1).getOrDefault("cellReview","ungraded"):"boundary_changed");
            }
            r.rows.add(item);
            if (id<=5000) {
                Roi outline=particle(queue,count,w,xmin,ymin,xmax,ymax);
                outline.setName("Particle-"+id);
                r.outlines.add(outline);
            }
        }
        if(!guided&&positive==0&&original>0)r.warnings.add("阈值内有信号，筛选后未保留对象，请核对面积单位和排边缘设置");
        if(r.rows.size()>5000) r.warnings.add("仅显示和导出前 5000 个轮廓，全量数据保留在颗粒表和 Mask");
        for(int i=0;i<pixels.length;i++) if(pixels[i]!=0) pixels[i]=(byte)255;
        if(instances){
            ImageProcessor ids;
            if(r.rows.size()<=65535)ids=new ij.process.ShortProcessor(w,h);
            else ids=new ij.process.FloatProcessor(w,h);
            for(int i=0;i<labels.length;i++)if(pixels[i]!=0)ids.setf(i,labels[i]);
            ids.setMinAndMax(0,Math.max(1,r.rows.size()));
            r.instances=new ImagePlus("Instances",ids);
            copyScale(image,r.instances);
            r.summary.put("instanceSeparation",guided?"cells":"nuclei");
        }
        r.mask=new ImagePlus("Mask",mask);
        copyScale(image,r.mask);
        Map<String,String> m=r.summary;
        m.put("mode","IF"); m.put("areaUnit",p.physical?"µm²":"px²");
        put(m,"roiPixels",all.n); put(m,"roiArea",all.n*scale);
        put(m,"mean",all.mean()); put(m,"rawSum",all.sum);
        m.put("backgroundMethod",background==null?"none":"roi");
        put(m,"backgroundMean",bg); put(m,"correctedMean",all.mean()-bg); put(m,"ctcf",all.sum-all.n*bg);
        put(m,"low",p.low); put(m,"high",p.high);
        put(m,"thresholdPixels",original); put(m,"thresholdArea",original*scale);
        put(m,"thresholdPercent",100.0*original/all.n);
        put(m,"positivePixels",positive); put(m,"positiveArea",positive*scale);
        put(m,"positivePercent",100.0*positive/all.n);
        if(fp)positiveSum=accepted.value();
        put(m,"positiveMean",positive==0?Double.NaN:positiveSum/positive);
        SignalRange.describe(m,all.n,all.min,all.max,all.black,all.white,max>=0);
        totals.describe(r,max>=0,false);
        if(!r.rows.isEmpty()&&totals.zero==r.rows.size()&&all.black!=all.n)
            r.warnings.add(SignalRange.PREFIX+"分析区有非零读数，但保留对象内原始像素全为 0。请核对分割与测量平面是否对齐。");
        put(m,"count",r.rows.size()); put(m,"removedSmall",small); put(m,"removedEdge",edgeRejected);
        if(editing){
            require(Arrays.equals(pixels,(byte[])previous.mask.getProcessor().getPixels()),
                    "修改后有像素会被最小面积或边缘条件排除，已保留原实例");
            for(Map.Entry<String,String> entry:previous.summary.entrySet())m.putIfAbsent(entry.getKey(),entry.getValue());
            m.put("removedSmall",previous.summary.get("removedSmall"));
            m.put("removedEdge",previous.summary.get("removedEdge"));
            for(String warning:previous.warnings)if(!warning.startsWith(SignalRange.PREFIX)&&!r.warnings.contains(warning))r.warnings.add(warning);
            for(Map<String,String> stage:previous.stages)r.stages.add(new LinkedHashMap<>(stage));
            r.visionChecks=new ArrayList<>();
            for(Roi zone:previous.visionChecks)r.visionChecks.add((Roi)zone.clone());
            m.put("instanceSeparation",previous.summary.get("instanceSeparation"));
        }else if(instances && p.dense)return DenseSplit.refine(image,p,rois,r,scale);
        return r;
    }

    private static Roi particle(int[] queue,int count,int w,int x0,int y0,int x1,int y1) {
        int width=x1-x0+1, height=y1-y0+1;
        if (count==width*height) return new Roi(x0,y0,width,height);
        ByteProcessor bp=new ByteProcessor(width,height);
        for(int i=0;i<count;i++) bp.set(queue[i]%w-x0,queue[i]/w-y0,255);
        bp.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
        Roi roi=new ThresholdToSelection().convert(bp);
        require(roi!=null, "无法转换颗粒轮廓");
        roi.setLocation(x0,y0);
        return roi;
    }


    /** WB prescreen for cropped horizontal blots. Each slot has an independent identity.
     * Optimize a weighted peak within the slot; a weak lane cannot change downstream IDs. */
    public static List<Roi> bands(ImagePlus image, Params p) {
        ImageProcessor ip=gray(image);
        int w=ip.getWidth(), h=ip.getHeight();
        require(p.rows>=1 && p.rows<=2 && p.lanes>=1 && p.lanes<=128 && p.boxW>0 && p.boxH>0, "泳道或框大小无效");
        require((long)p.lanes*p.boxW<=w && (long)p.rows*p.boxH<=h,
                "等大条带框无法放入当前图像，请减小宽高或调整行数、泳道数");
        List<Roi> rois=new ArrayList<>();
        double sign=p.dark?-1:1;
        for(int row=0;row<p.rows;row++) {
            int top=h*row/p.rows, height=h*(row+1)/p.rows-top;
            double[] vertical=new double[height];
            for(int y=0; y<height; y++) for(int x=0; x<w; x++) {
                double v=ip.getf(x,top+y);
                require(Double.isFinite(v),"WB 存在非有限像素，无法定位条带");
                vertical[y]+=sign*v;
            }
            int commonY=peak(vertical,p.boxH,(height-p.boxH)/2);
            for(int lane=0; lane<p.lanes; lane++){
                int left=(int)((long)w*lane/p.lanes), width=(int)((long)w*(lane+1)/p.lanes)-left;
                double[] profile=new double[width];
                for(int x=0; x<width; x++) for(int y=commonY; y<commonY+p.boxH; y++)
                    profile[x]+=sign*ip.getf(left+x,top+y);
                int xx=left+peak(profile,p.boxW,(width-p.boxW)/2);
                Arrays.fill(vertical,0);
                for(int y=0; y<height; y++) for(int x=xx; x<xx+p.boxW; x++)
                    vertical[y]+=sign*ip.getf(x,top+y);
                int yy=top+peak(vertical,p.boxH,commonY);
                Roi roi=new Roi(xx,yy,p.boxW,p.boxH);
                roi.setName(bandName(row*p.lanes+lane,p.lanes));
                rois.add(roi);
            }
        }
        return rois;
    }

    /** Center-weighted running sum. O(length) even on very wide blots. */
    private static int peak(double[] a,int size,int fallback) {
        double mid=(size-1)/2.0, b=mid+1, best=Double.NEGATIVE_INFINITY;
        double total=0, linear=0, quadratic=0;
        int pos=fallback;
        for(int j=0;j<size;j++) {
            total+=a[j]; linear+=a[j]*j; quadratic+=a[j]*j*j;
        }
        for(int i=0;i<=a.length-size;i++) {
            double score=total-(quadratic-2*mid*linear+mid*mid*total)/(b*b);
            if(score>best || (score==best && Math.abs(i-fallback)<Math.abs(pos-fallback))) {
                best=score; pos=i;
            }
            if(i==a.length-size) break;
            total-=a[i];
            quadratic+=total-2*linear+a[i+size]*(size-1)*(size-1);
            linear+=a[i+size]*(size-1)-total;
            total+=a[i+size];
        }
        return pos;
    }

    private static String bandName(int i,int n) {return (i<n?"T":"R")+(i%n+1);}

    private static boolean overlap(Rectangle a,List<Roi> rois,int n,int skip) {
        for(int i=0;i<n;i++) if(i!=skip && a.intersects(rois.get(i).getBounds())) return true;
        return false;
    }

    // For a tight, single adaptive strip, use the taller available
    // same-column region with the specified gap. Prefer the usual top
    // box if both sides fit. Never rank background patches by brightness.
    private static Rectangle partialBackground(int h,Rectangle band,List<Roi> rois,int n,int gap){
        int top=band.y-gap,bottom=band.y+band.height+gap;
        int up=Math.min(band.height,top),down=Math.min(band.height,h-bottom);
        for(int k=0;k<n;k++){
            Rectangle neighbor=rois.get(k).getBounds();
            if(neighbor.x>=band.x+band.width||neighbor.x+neighbor.width<=band.x)continue;
            if(neighbor.y<top)up=Math.min(up,top-neighbor.y-neighbor.height);
            if(neighbor.y+neighbor.height>bottom)down=Math.min(down,neighbor.y-bottom);
        }
        int height=Math.max(up,down);
        if(height<4||height*2<band.height||height*(long)band.width<16)return null;
        Rectangle b=new Rectangle(band.x,up>=down?top-height:bottom,band.width,height);
        return overlap(b,rois,n,-1)?null:b;
    }
    private static Roi autoBG(int h,Rectangle a,List<Roi> rois,int n,int gap,boolean adaptive) {
        if(adaptive){
            Rectangle b=partialBackground(h,a,rois,n,gap);
            if(b!=null)return new Roi(b);
        }
        // Choose nearest available box above or below, never rank backgrounds by intensity.
        Rectangle first=null, fallback=null;
        for(int margin:new int[]{gap,0}) for(int direction:new int[]{-1,1}) {
            int y=a.y+direction*(a.height+margin);
            Rectangle bg=new Rectangle(a.x,Math.max(0,Math.min(y,h-a.height)),a.width,a.height);
            if(first==null) first=bg;
            if(!overlap(bg,rois,n,-1)) {
                if(bg.y==y) return new Roi(bg);
                if(fallback==null) fallback=bg;
            }
        }
        return new Roi(fallback==null?first:fallback);
    }

    // Verify a single-sided background against its geometric reflection. The
    // original signed integral is retained. A secondary reading never replaces it.
    private static void mirroredCheck(ImageProcessor ip,List<Roi> regions,int count,Rectangle rect,Rectangle bg,
            Stats band,Stats reference,double net,boolean dark,String label,String prefix,
            Map<String,String> fields,List<String> flags){
        if(bg.x!=rect.x||bg.width!=rect.width)return;
        long opposite=2L*rect.y+rect.height-bg.y-bg.height;
        if(opposite<0||opposite+bg.height>ip.getHeight())return;
        Rectangle other=new Rectangle(bg.x,(int)opposite,bg.width,bg.height);
        if(overlap(other,regions,count,-1))return;
        Stats second=new Stats();int maximum=white(ip);
        for(int y=other.y;y<other.y+other.height;y++)for(int x=other.x;x<other.x+other.width;x++){
            double v=ip.getf(x,y);
            if(!Double.isFinite(v)){flags.add(label+" 另一侧背景有非有限值，请检查原图");return;}
            second.add(v,maximum);
        }
        double average=(reference.mean()+second.mean())/2;
        double symmetric=(dark?-1:1)*(band.sum-band.n*average);
        double uncertainty=band.n*.5*Math.hypot(reference.std()/Math.sqrt(reference.n),second.std()/Math.sqrt(second.n));
        put(fields,prefix+"CheckBackground",average);put(fields,prefix+"CheckNet",symmetric);
        fields.put(prefix+"CheckBox",other.x+" "+other.y+" "+other.width+" "+other.height);
        if(net>0&&(symmetric<=0||Math.abs(net-symmetric)>Math.max(4*uncertainty,.20*net)))
            flags.add(label+" 双侧背景对照后净积分变号或偏差超过 20%，核对渐变与邻带");
    }

    private static Result analyzeWB(ImagePlus image,Params p,List<Roi> rois) {
        ImageProcessor ip=gray(image);
        require(p.rows>=1 && p.rows<=2 && p.lanes>=1 && p.lanes<=128 && p.gap>=0, "泳道、行数或背景间距无效");
        int n=p.rows*p.lanes;
        require(rois.size()==n || rois.size()==2*n, "条带或背景框数量不匹配，请重新识别");
        for (Roi roi:rois) {
            require(roi!=null && roi.getType()==Roi.RECTANGLE, "WB 需要完整矩形框");
            bounds(ip,roi);
        }
        Result r=new Result();
        r.summary.put("mode","WB"); put(r.summary,"lanes",p.lanes);
        BlotColor marks=BlotColor.read(image);
        if(marks!=null){put(r.summary,"rgbMarkPixels",marks.size());r.warnings.add(marks.warning());}
        put(r.summary,"rows",p.rows); r.summary.put("dark",String.valueOf(p.dark));
        for(int i=0;i<n;i++){
            Roi bg=rois.size()==2*n?(Roi)rois.get(n+i).clone():autoBG(ip.getHeight(),rois.get(i).getBounds(),rois,n,p.gap,p.autoBands&&p.rows==1);
            bg.setName("BG-"+bandName(i,p.lanes));
            r.outlines.add(bg);
        }
        for(int j=0;j<p.lanes;j++) {
            Map<String,String> m=new LinkedHashMap<>();
            put(m,"lane",j+1);
            List<String> flags=new ArrayList<>();
            double[] net={Double.NaN,Double.NaN};
            for(int row=0; row<p.rows; row++) {
                int index=row*p.lanes+j;
                String label=bandName(index,p.lanes), prefix=row==0?"target":"reference";
                Roi band=rois.get(index), bg=r.outlines.get(index);
                Rectangle rect=band.getBounds(), br=bg.getBounds();
                Stats a=stats(ip,band), b=stats(ip,bg);
                if(marks!=null){
                    int ink=marks.count(rect),back=marks.count(br);
                    put(m,prefix+"MarkPixels",ink);put(m,prefix+"BackgroundMarkPixels",back);
                    if(ink+back>0)flags.add(label+" "+marks.note(ink,back));
                }
                put(m,prefix+"Pixels",a.n); put(m,prefix+"Mean",a.mean());
                put(m,prefix+"Background",b.mean());
                put(m,prefix+"RawSum",a.sum);put(m,prefix+"BackgroundPixels",b.n);
                put(m,prefix+"NoiseSD",b.std());
                put(m,prefix+"CheckBackground",Double.NaN);put(m,prefix+"CheckNet",Double.NaN);
                m.put(prefix+"CheckBox","");
                if(rect.x==0||rect.y==0||rect.x+rect.width==ip.getWidth()||rect.y+rect.height==ip.getHeight())
                    flags.add(label+" 条带框触边，核对是否截断");
                if(b.n<8)flags.add(label+" 背景像素过少");
                if(j>0&&rect.getCenterX()<=rois.get(index-1).getBounds().getCenterX())
                    flags.add(label+" 泳道左右次序异常");
                if(j+1<p.lanes&&rect.getCenterX()>=rois.get(index+1).getBounds().getCenterX())
                    flags.add(label+" 泳道左右次序异常");
                if(row==1&&Math.abs(rect.getCenterX()-rois.get(j).getBounds().getCenterX())>Math.max(rect.width*.68,ip.getWidth()*.37/p.lanes))
                    flags.add(label+" 与目标条带横向错位，请核实上样次序");
                boolean bad=false;
                if(overlap(rect,rois,n,index)) {
                    flags.add(label+" 条带框重叠"); bad=true;
                }
                if(overlap(br,rois,n,-1)) {
                    flags.add(label+" 背景与条带重叠，请移动背景框"); bad=true;
                } else if(br.x==rect.x && Math.max(rect.y-br.y-br.height,br.y-rect.y-rect.height)<p.gap) {
                    flags.add(label+" 背景间距小于设定值");
                }
                if(p.rows==1&&br.width==rect.width&&br.height<rect.height&&!bad)
                    flags.add(label+" 背景框较短（"+br.height+" / "+rect.height+" px），请核对两侧背景和拖尾");
                if(!rect.getSize().equals(rois.get(0).getBounds().getSize())){
                    if(p.rows==2)flags.add(label+" 条带框大小不统一");
                    else {
                        String note="各带框大小不统一，比较前请核对覆盖范围或统一尺寸";
                        if(!r.warnings.contains(note))r.warnings.add(note);
                    }
                }
                if(!bad) {
                    net[row]=(p.dark?-1:1)*(a.sum-a.n*b.mean());
                    mirroredCheck(ip,rois,n,rect,br,a,b,net[row],p.dark,label,prefix,m,flags);
                    if(net[row]<=0)
                        flags.add(label+" 净信号非正，核对弱带、缺带及明暗方向");
                    else if(net[row] <= 3*b.std()*Math.sqrt(a.n*(1.0+(double)a.n/b.n)))
                        flags.add(label+" 净信号较低，请核对");
                    if(ip.getBitDepth()!=32 && (p.dark?a.black:a.white)>0)
                        flags.add(label+" 信号达到位深极值，请核对饱和");
                }
                put(m,prefix+"Net",net[row]);
            }
            put(m,"ratio",flags.isEmpty() && p.rows==2 && net[1]>0 ? net[0]/net[1] : Double.NaN);
            m.put("status",flags.isEmpty()?"OK":String.join(" / ",flags));
            r.rows.add(m);
            r.warnings.addAll(flags);
        }
        return r;
    }
}
