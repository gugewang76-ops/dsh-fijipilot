package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import java.util.*;
import java.nio.file.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Immutable inference settings. Pin source channel and raw depth even without feedback. */
final class VisionRecipe {
    static final String VERSION="FP-BrightNet-1";
    final int channel,bits,cutoff,min;
    final boolean fill,nuclear;
    final int mode;
    String modelId(){return MethodChoice.IDS[mode];}
    final CorrectionModel model;
    VisionRecipe(int channel,int bits,int cutoff,int min,boolean fill,CorrectionModel model){
        this(channel,bits,cutoff,min,fill,model,false);
    }
    VisionRecipe(int channel,int bits,int cutoff,int min,boolean fill,CorrectionModel model,boolean nuclear){
        this(channel,bits,cutoff,min,fill,model,nuclear?1:0);
    }
    VisionRecipe(int channel,int bits,int cutoff,int min,boolean fill,CorrectionModel model,int mode){
        Segments.check(mode>=0&&mode<MethodChoice.IDS.length,"分割模型不存在");
        this.nuclear=mode==1;this.mode=mode;
        Segments.check(channel>0&&channel<=1024&&(bits==8||bits==16||bits==32),"请核对视觉通道和位深");
        Segments.check(cutoff>0&&cutoff<100&&min>0&&min<=100000000,"分数下限 1–99，最小连通域至少 1 像素");
        this.channel=channel;this.bits=bits;this.cutoff=cutoff;this.min=min;this.fill=fill;this.model=Objects.requireNonNull(model);
    }
    boolean fits(int c,int depth){return channel==c&&bits==depth;}
    String describe(){return MethodChoice.NAMES[mode]+" · C"+channel+" · 分数 ≥ "+cutoff+"% · ≥ "+min+" px²"+(fill?" · 填孔":"")+" · 纠错 "+model.rounds()+" 轮";}
    String code(){
        return modelId()+"|"+channel+"|"+bits+"|"+cutoff+"|"+min+"|"+(fill?1:0)+"|"+(model.rounds()==0?"-":model.encode());
    }
    static VisionRecipe decode(String s){
        Segments.check(s!=null&&s.length()<1100000,"模型文件过大或缺少模型");
        String[] v=s.split("\\|",-1);
        Segments.check(v.length==7&&("0".equals(v[5])||"1".equals(v[5])),"模型版本或格式不符");
        return new VisionRecipe(Integer.parseInt(v[1]),Integer.parseInt(v[2]),Integer.parseInt(v[3]),Integer.parseInt(v[4]),"1".equals(v[5]),
            v[6].equals("-")?new CorrectionModel():CorrectionModel.decode(v[6]),MethodChoice.mode(v[0]));
    }
    static String read(Path f,int max)throws IOException{
        if(!Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)||Files.size(f)>max)throw new IOException("文件不是常规文件或内容太大");
        return new String(Files.readAllBytes(f),StandardCharsets.UTF_8);
    }
    void save(Path path)throws IOException{Files.write(path,code().getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);}
    ImagePlus source(Analysis a){
        Segments.check(!a.wb()&&a.p.expectedBits==bits,"请绑定匹配位深的 IF 图");
        if(channel==a.p.channel)return a.gray;
        Segments.check(a.src.getProcessor()!=null&&a.src.getZ()==a.z&&a.src.getT()==a.t,"原图已关闭或 Z/T 已变化，请重新绑定");
        ImagePlus basis=PixelGuard.read(a,channel);
        Segments.check(basis.getWidth()==a.gray.getWidth()&&basis.getHeight()==a.gray.getHeight()&&basis.getBitDepth()==bits,"视觉通道尺寸或位深不匹配");
        return basis;
    }
    static float[] predict(ImagePlus im){return predict(im,false);}
    static float[] predict(ImagePlus im,boolean nuclear){
        return infer(im,nuclear?1:0).base;
    }
    static MethodChoice.Pick infer(ImagePlus im,int mode){
        long n=(long)im.getWidth()*im.getHeight();Runtime j=Runtime.getRuntime();
        if(n*(mode>=3?62L:45L)>j.maxMemory()-j.totalMemory()+j.freeMemory())throw new IllegalArgumentException("视觉分割可用内存不足，请裁剪图像或提高 Fiji 内存");
        if(mode==6)return WeakGuard.extend(im,infer(im,4));
        if(mode==5)return WeakSignal.extend(im,infer(im,4));
        int specialist=mode>=3?mode-2:mode;
        float[] scores=specialist==1?NuclearNet.predict(im):specialist==2?WholeCell.predict(im):BrightNet.predict(im);
        return MethodChoice.choose(im,mode,scores);
    }
    float[] corrected(ImagePlus im,float[] raw){
        if(model.rounds()==0)return raw;
        return mode>=2?model.conservative(im,raw,cutoff):model.predict(im,raw,cutoff);
    }
    void run(Analysis a,boolean inside){
        ImagePlus im=source(a);Segments frame=new Segments(im.getWidth(),im.getHeight());
        MethodChoice.Pick pick=infer(im,mode);float[] raw=pick.base;float[] score=corrected(im,raw);
        BitSet scope=inside?frame.pixels(a.regions.get(0)):null;
        BitSet b=frame.segment(score,this,scope,null);
        a.reviewInfo=ReviewNotes.from(pick,score,cutoff,frame.w,frame.h,scope);
        apply(a,frame.contour(b),false);a.visionScoped=inside;
    }
    void apply(Analysis a,Roi roi,boolean corrected){
        a.checkRoi(roi);Roi r=(Roi)roi.clone();r.setImage(null);r.setName("Vision");
        if(a.regions.isEmpty())a.regions.add(r);else a.regions.set(0,r);
        a.locked.add(0);a.p.region="manual";a.p.structureChannel=channel;a.vision=this;
        a.needsReview=true;
        if(a.reviewInfo!=null)a.events.add("本图方法 "+a.reviewInfo.actual+" · "+a.reviewInfo.reason+" · 疑点 "+a.reviewInfo.zones.size());
        a.events.add("视觉分割 "+describe()+(corrected?" · 本图有局部修正":""));
        a.remeasure();
    }
}
