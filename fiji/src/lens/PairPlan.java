package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.awt.image.IndexColorModel;
import java.util.*;
import static lens.Segments.check;
import static lens.Engine.put;

/** Local two-channel measurements on the active field, its ROI and the exact set
 * of retained instances. The second plane never contributes to segmentation.
 * The template stores four settings only. No image pixels enter a template. */
final class PairPlan {
    final int channel;
    final String a,b;
    final double fraction;
    static final String PREFIX="双通道 · ";
    static final class Plane {
        final int channel;
        final ImagePlus image;
        Plane(int ch,ImagePlus im){channel=ch;image=im;}
    }
    static String level(String v){
        if(v.equals("otsu")||v.equals("li")||v.equals("triangle"))return v;
        check(v.matches("[1-9][0-9]{0,4}")&&Integer.parseInt(v)<=65535,"固定阳性下限应为 1 至 65535 的整数");
        return v;
    }
    PairPlan(String text){
        check(text!=null&&text.length()<=72,"双通道参数无效");
        String[] item=text.split(" ",-1);
        check(item.length==4&&item[0].matches("[1-9][0-9]{0,3}")&&item[3].matches("[0-9]{1,3}([.][0-9]{1,4})?"),"请填写第二通道、两路阈值策略与阳性占比");
        channel=Integer.parseInt(item[0]);a=level(item[1]);b=level(item[2]);
        fraction=Double.parseDouble(item[3]);
        check(channel<=1024&&fraction>=0&&fraction<=100,"通道或阳性占比超出范围");
    }
    void validate(int first,int depth){
        check(channel!=first,"请选择与定量通道不同的第二通道");
        check(depth==0||depth==8||depth==16,"双通道仅支持 8 / 16 位配准灰度平面");
        for(String v:new String[]{a,b})if(depth==8&&Character.isDigit(v.charAt(0)))
            check(Integer.parseInt(v)<=255,"固定阳性下限超出 8 位范围");
    }
    String label(){
        return "同区 C"+channel+" · 下限 "+a+" / "+b+(fraction>0?" · 阳性占比 ≥ "+Desk.num(fraction)+"%":" · 不作对象判定");
    }
    static void set(Analysis task,String code,boolean remember){
        Params trial=task.p.copy();
        trial.pair=code;trial.validate();
        Plane next=code.isEmpty()?null:new PairPlan(code).resolve(task);
        if(remember)task.saveUndo();
        String saved=task.p.pair;Plane old=task.second;
        try{
            task.second=next;task.p.pair=code;task.compute();
        }catch(RuntimeException error){
            if(remember)task.undo();
            else{task.p.pair=saved;task.second=old;task.compute();}
            throw error;
        }
        task.events.add(PREFIX+(code.isEmpty()?"已关闭":new PairPlan(code).label()));
    }
    private Plane resolve(Analysis t){
        validate(t.p.channel,t.p.expectedBits);
        check(!t.wb()&&t.gray.getProcessor().getPixelCount()<=16777216,"双通道仅用于不超过 16777216 像素的 IF 平面");
        if(t.second!=null&&t.second.channel==channel)return t.second;
        ImagePlus im;
        if(t.cellPlan!=null&&(t.cellPlan.nucleus==channel||t.cellPlan.body==channel)){
            im=new ImagePlus("reference",CellPlan.reference(t,t.cellPlan.nucleus==channel).duplicate());
        }else{
            check(t.src.getProcessor()!=null&&t.src.getZ()==t.z&&t.src.getT()==t.t,"原图已关闭或 Z/T 已变，请重新绑定同一平面");
            check(t.src.getBitDepth()!=24,"请使用独立灰度通道，彩色合成图不适合双通道定量");
            im=PixelGuard.read(t,channel);
            check(t.src.getZ()==t.z&&t.src.getT()==t.t,"读取时 Z/T 改变，请重试");
        }
        check(im.getBitDepth()==t.p.expectedBits&&im.getWidth()==t.gray.getWidth()&&im.getHeight()==t.gray.getHeight(),
            "第二通道的尺寸或位深不一致");
        return new Plane(channel,im);
    }
    private static double low(ImagePlus im,Roi roi,String how){
        if(Character.isDigit(how.charAt(0)))return Integer.parseInt(how);
        try{return Suggest.threshold(im,roi,how);}
        catch(IllegalArgumentException err){
            if(!String.valueOf(err.getMessage()).contains("灰度单一"))throw err;
            return Double.NaN;
        }
    }
    /** Online centered moments avoid cancellation on almost-uniform 16-bit fields. */
    static final class Stats {
        int n,posA,posB,joint,clipB,core,peakA,peakB;
        double sumA,sumB,meanA,meanB,aa,bb,ab,coreA,coreB,inB,inA;
        void add(int x,int y,boolean pa,boolean pb,boolean isCore,int max){
            n++;sumA+=x;sumB+=y;
            peakA=Math.max(peakA,x);peakB=Math.max(peakB,y);
            double dx=x-meanA,dy=y-meanB;
            meanA+=dx/n;meanB+=dy/n;
            aa+=dx*(x-meanA);bb+=dy*(y-meanB);ab+=dx*(y-meanB);
            if(pa){posA++;inA+=y;}
            if(pb){posB++;inB+=x;}
            if(pa&&pb)joint++;
            if(y==max)clipB++;
            if(isCore){core++;coreA+=x;coreB+=y;}
        }
        double pearson(){
            return n>=2&&aa>0&&bb>0?Math.max(-1,Math.min(1,ab/Math.sqrt(aa*bb))):Double.NaN;
        }
        boolean above(int value,double cutoff){return n>0&&value*100.>=cutoff*n;}
        void report(Map<String,String> out,boolean levels,double bg,double scale,boolean includeCore){
            check(n>0,"双通道范围为空");
            put(out,"pairMeanB",sumB/n);put(out,"pairSumB",sumB);
            put(out,"pairCorrectedMeanB",sumB/n-bg);put(out,"pairCTCFB",sumB-n*bg);
            put(out,"pairPearson",pearson());
            put(out,"pairAPercent",levels?100.*posA/n:Double.NaN);
            put(out,"pairBPercent",levels?100.*posB/n:Double.NaN);
            put(out,"pairBothPercent",levels?100.*joint/n:Double.NaN);
            put(out,"pairBothPixels",levels?joint:Double.NaN);
            put(out,"pairBothArea",levels?joint*scale:Double.NaN);
            // The full intensity in the corresponding channel is the denominator.
            put(out,"pairTM1",levels&&sumA>0?inB/sumA:Double.NaN);
            put(out,"pairTM2",levels&&sumB>0?inA/sumB:Double.NaN);
            if(includeCore){
                put(out,"pairCorePixels",core);
                put(out,"pairCoreMeanA",core>0?coreA/core:Double.NaN);
                put(out,"pairCoreMeanB",core>0?coreB/core:Double.NaN);
                put(out,"pairRestMeanA",n>core?(sumA-coreA)/(n-core):Double.NaN);
                put(out,"pairRestMeanB",n>core?(sumB-coreB)/(n-core):Double.NaN);
            }
        }
    }
    static void measure(Analysis t,Result r){
        if(t.p.pair.isEmpty()){t.second=null;return;}
        PairPlan spec=new PairPlan(t.p.pair);
        t.second=spec.resolve(t);
        spec.run(t,r,t.second.image);
    }
    private void run(Analysis t,Result r,ImagePlus second){
        ImageProcessor x=t.gray.getProcessor(),y=second.getProcessor();
        int w=x.getWidth(),h=x.getHeight(),max=t.p.expectedBits==8?255:65535;
        check(r.rows.size()<=30000,"双通道单视野最多三万个对象，请裁剪或提高面积下限");
        r.warnings.removeIf(s->s.startsWith(PREFIX));
        Roi roi=t.regions.isEmpty()?null:t.regions.get(0);
        Rectangle rect=roi==null?new Rectangle(w,h):roi.getBounds();
        Engine.RegionMask mask=new Engine.RegionMask(roi,rect);
        double lowA=low(t.gray,roi,a),lowB=low(second,roi,b);
        boolean valid=Double.isFinite(lowA)&&Double.isFinite(lowB);
        double bg=0;
        if(t.regions.size()>1){
            Roi background=t.regions.get(1);
            Rectangle box=background.getBounds();
            Engine.RegionMask sample=new Engine.RegionMask(background,box);
            int n=0;
            for(int j=box.y;j<box.y+box.height;j++)for(int i=box.x;i<box.x+box.width;i++)
                if(sample.contains(i,j)){bg+=y.get(i,j);n++;}
            check(n>0,"第二通道背景为空");bg/=n;
        }
        Stats roiStats=new Stats();
        byte[] classes=valid?new byte[w*h]:null;
        ImageProcessor ids=r.instances==null?null:r.instances.getProcessor();
        int[] labels=r.pairIds;
        check(ids!=null||labels!=null&&labels.length==w*h,"缺失双通道对象编号，请重新预览");
        Stats[] objects=new Stats[r.rows.size()+1];
        for(int j=1;j<objects.length;j++)objects[j]=new Stats();
        BitSet core=t.cellOutput==null?null:t.cellOutput.nuclearCore;
        for(int j=rect.y;j<rect.y+rect.height;j++){
            if((j&63)==0)Segments.interrupted();
            for(int i=rect.x;i<rect.x+rect.width;i++){
                if(!mask.contains(i,j))continue;
                int k=i+w*j,m=x.get(k),n=y.get(k);
                boolean pa=m>=lowA,pb=n>=lowB;
                roiStats.add(m,n,pa,pb,false,max);
                if(valid)classes[k]=(byte)(1+(pa?1:0)+(pb?2:0));
                int id=ids==null?labels[k]:(int)ids.getf(k);
                if(id!=0)objects[id].add(m,n,pa,pb,core!=null&&core.get(k),max);
            }
        }
        r.pairIds=null;
        Map<String,String> out=r.summary;
        check(roiStats.n==Integer.parseInt(out.get("roiPixels"))&&roiStats.sumA==Double.parseDouble(out.get("rawSum")),
            "双通道区域与主测量不匹配，已停止");
        double scale=Double.parseDouble(out.get("roiArea"))/roiStats.n;
        int ca=0,cb=0,both=0;
        boolean classify=valid&&fraction>0;
        for(int j=1;j<objects.length;j++){
            Stats z=objects[j];
            Map<String,String> row=r.rows.get(j-1);
            check(z.n==Integer.parseInt(row.get("pixels"))&&z.sumA==Double.parseDouble(row.get("rawSum")),
                "双通道对象与当前轮廓不匹配，已停止");
            put(row,"pairChannel",channel);z.report(row,valid,bg,scale,core!=null);
            if(classify){
                boolean pa=z.above(z.posA,fraction),pb=z.above(z.posB,fraction);
                if(pa)ca++;if(pb)cb++;if(pa&&pb)both++;
                row.put("pairClass",pa?(pb?"AB":"A"):(pb?"B":"neither"));
            }
        }
        put(out,"pairPeakA",roiStats.peakA);put(out,"pairPeakB",roiStats.peakB);
        put(out,"pairChannel",channel);put(out,"pairLowA",lowA);put(out,"pairLowB",lowB);
        put(out,"pairBackgroundB",bg);put(out,"pairClippedB",roiStats.clipB);
        put(out,"pairMinPercent",fraction>0?fraction:Double.NaN);
        put(out,"pairCountA",classify?ca:Double.NaN);put(out,"pairCountB",classify?cb:Double.NaN);
        put(out,"pairCountBoth",classify?both:Double.NaN);
        roiStats.report(out,valid,bg,scale,false);
        if(PixelGuard.same(t.gray,t.second.image))r.warnings.add(PREFIX+"两通道原始像素完全一致，请检查是否重复导入。");
        if(!valid)r.warnings.add(PREFIX+"ROI 有恒定通道，自动下限未定义。已留空依赖阈值的结果，可使用对照确定固定下限");
        if(roiStats.clipB!=0)r.warnings.add(PREFIX+"第二通道有 "+roiStats.clipB+" 个像素达到位深上限");
        if(!Double.isFinite(roiStats.pearson()))r.warnings.add(PREFIX+"像素太少或强度恒定，Pearson 相关系数未定义");
        if(roiStats.sumA==0||roiStats.sumB==0)r.warnings.add(PREFIX+"总信号为零，对应的 Manders 系数未定义");
        if(valid&&(roiStats.posA==0||roiStats.posB==0||roiStats.posA==roiStats.n||roiStats.posB==roiStats.n))
            r.warnings.add(PREFIX+"存在全阳性或全阴性通道，请核对下限和串色");
        if(t.p.background&&t.regions.size()>1)r.warnings.add(PREFIX+"背景仅用于校正均值和积分，共定位使用原始强度");
        if(t.cellPlan!=null&&(channel==t.cellPlan.body||channel==t.cellPlan.nucleus))
            r.warnings.add(PREFIX+"第二通道参与分割，请留意选区偏倚");
        if(valid){
            ByteProcessor bp=new ByteProcessor(w,h,classes);
            byte[] red=new byte[256],green=new byte[256],blue=new byte[256];
            int[] rgb={0,0x283446,0xe972cd,0x36d9c6,0xffe478};
            for(int j=0;j<rgb.length;j++){red[j]=(byte)(rgb[j]>>16);green[j]=(byte)(rgb[j]>>8);blue[j]=(byte)rgb[j];}
            bp.setColorModel(new IndexColorModel(8,256,red,green,blue));
            r.pairMask=new ImagePlus("Paired ROI classes",bp);
            Engine.copyScale(t.gray,r.pairMask);
        }
        r.pairRule=t.p.pair;
    }
}
