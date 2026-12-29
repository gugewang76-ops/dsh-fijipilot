package lens;
import ij.ImagePlus;
import ij.io.FileInfo;
import ij.process.ImageProcessor;
import ij.measure.Calibration;
import java.util.Objects;
import java.util.Arrays;

/** Work windows may be edited by Fiji commands or macros that do not set
 * ImagePlus.changes. LUT, threshold and ROI edits need no re-analysis. */
final class PixelGuard {
    // ImageJ opens some RGB TIFFs as 3 x 16-bit CompositeImage stacks.
    // A multichannel display alone is not evidence of packed RGB acquisition.
    static boolean rgb(ImagePlus source){
        if(source.getBitDepth()==24)return true;
        FileInfo file=source.getOriginalFileInfo();
        if(file==null)return false;
        int format=file.fileType;
        return format==FileInfo.RGB48||format==FileInfo.RGB48_PLANAR||
            format==FileInfo.RGB||format==FileInfo.RGB_PLANAR||format==FileInfo.ARGB||format==FileInfo.BGR;
    }
    static boolean same(ImagePlus snapshot,ImagePlus view){
        if(snapshot==null||view==null||snapshot.getProcessor()==null||view.getProcessor()==null||
           snapshot.getWidth()!=view.getWidth()||snapshot.getHeight()!=view.getHeight()||
           snapshot.getStackSize()!=1||view.getStackSize()!=1||snapshot.getBitDepth()!=view.getBitDepth())return false;
        return same(snapshot.getProcessor(),view.getProcessor());
    }
    static boolean same(ImageProcessor left,ImageProcessor right){
        if(left==null||right==null||left.getWidth()!=right.getWidth()||left.getHeight()!=right.getHeight())return false;
        Object a=left.getPixels(),b=right.getPixels();
        if(a instanceof byte[]&&b instanceof byte[])return Arrays.equals((byte[])a,(byte[])b);
        if(a instanceof short[]&&b instanceof short[])return Arrays.equals((short[])a,(short[])b);
        if(a instanceof float[]&&b instanceof float[])return Arrays.equals((float[])a,(float[])b);
        return false;
    }
    private static boolean channel(Analysis a,int c,ImageProcessor saved){
        ImagePlus src=a.src;
        if(saved==null||src.getProcessor()==null||src.getZ()!=a.z||src.getT()!=a.t)return false;
        if(src.getBitDepth()==24)return same(Engine.plane(src,c).getProcessor(),saved);
        if(c<1||c>src.getNChannels()||a.z>src.getNSlices()||a.t>src.getNFrames())return false;
        return same(src.getStack().getProcessor(src.getStackIndex(c,a.z,a.t)),saved);
    }
    // The measurement plane is frozen at binding. Attaching another channel
    // must never combine that plane with a later, edited copy of the field.
    static String change(Analysis a){
        try{
            if(a.src.getProcessor()==null)return "原图已关闭";
            if(a.src.getZ()!=a.z||a.src.getT()!=a.t)return "原图的 Z/T 已变化";
            Calibration live=a.src.getCalibration(),stored=a.gray.getCalibration();
            if(Double.compare(live.pixelWidth,stored.pixelWidth)!=0||Double.compare(live.pixelHeight,stored.pixelHeight)!=0||
                !Objects.equals(live.getXUnit(),stored.getXUnit())||!Objects.equals(live.getYUnit(),stored.getYUnit()))return "原图的平面标尺已变化";
            if(a.wb()&&a.src.getBitDepth()==24){
                ImagePlus now=Engine.plane(a.src,a.p.channel);
                if(!same(a.gray,now))return "原始测量通道已变化";
                if(!BlotColor.sameMarks(now,a.gray))return "原图的彩色标记已变化";
            }else if(!channel(a,a.p.channel,a.gray.getProcessor()))return "原始测量通道已变化";
            if(a.cellPlan!=null&&a.cellOutput!=null){
                if(a.cellPlan.nucleus!=a.p.channel&&!channel(a,a.cellPlan.nucleus,a.cellOutput.nuclearImage))return a.cellPlan.membrane?"原图膜通道已变化":"原图核通道已变化";
                if(!a.cellPlan.single&&a.cellPlan.body!=a.p.channel&&!channel(a,a.cellPlan.body,a.cellOutput.bodyImage))return "原图胞质通道已变化";
            }
            if(a.second!=null&&!channel(a,a.second.channel,a.second.image.getProcessor()))return "原图双通道的 B 平面已变化";
            if(a.src.getZ()!=a.z||a.src.getT()!=a.t)return "原图的 Z/T 已变化";
            return "";
        }catch(RuntimeException failure){return "无法复核绑定的原始平面";}
    }
    static void check(Analysis a){
        String reason=change(a);
        if(!reason.isEmpty())throw new IllegalArgumentException(reason+"，请恢复原始平面或重新绑定后再读取通道");
    }
    static ImagePlus read(Analysis a,int channel){
        check(a);
        ImagePlus raw=Engine.plane(a.src,channel);
        check(a);
        return raw;
    }
}
