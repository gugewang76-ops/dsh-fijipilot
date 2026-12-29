package lens;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import static lens.Segments.check;

/**
 * Coordinates remain identical. Only segmentation and model features are allowed to see
 * the temporary integer plane. Measurement, source guards and review crops
 * retain the original 32-bit planes regardless of the detector mapping.
 */
final class NuclearInput {
    static final class Range {
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        boolean integral=true;
        Range(ImageProcessor raw,String label){
            check(raw!=null&&raw.getBitDepth()==32,"需要 32 位灰度平面");
            for(int p=0;p<raw.getPixelCount();p++){
                if((p&65535)==0)Segments.interrupted();
                float v=raw.getf(p);
                if(!Float.isFinite(v))throw new IllegalArgumentException(label+"在 ("+(p%raw.getWidth())+","+(p/raw.getWidth())+") 含非有限像素。请核对原始数据");
                if(v<low)low=v;if(v>high)high=v;
                if(integral&&(v<0||v>65535||v!=(int)v))integral=false;
            }
        }
    }
    final ImageProcessor detector;
    final Range nucleus;
    final String mapping;
    NuclearInput(ImageProcessor raw){this(raw,"核通道",false);}
    NuclearInput(ImageProcessor raw,String label,boolean paired){
        if(raw.getBitDepth()!=32){detector=raw;nucleus=null;mapping=null;return;}
        check(raw.getPixelCount()<=16777216,"分割最多支持 16777216 个像素");
        nucleus=new Range(raw,label);
        check(nucleus.high>nucleus.low,label+"灰度单一，未运行分割，请检查采集和通道");
        // Retain the fixed scale of normalized paired microscopy data. Tiny
        // spans would collapse to a handful of levels, so stretch those.
        boolean unit=paired&&!nucleus.integral&&nucleus.low>=0&&nucleus.high<=1&&nucleus.high-nucleus.low>=1./256;
        mapping=nucleus.integral?"exact_uint16":unit?"unit_uint16":"linear_uint16";
        ShortProcessor tmp=new ShortProcessor(raw.getWidth(),raw.getHeight());
        for(int p=0;p<raw.getPixelCount();p++){
            if((p&65535)==0)Segments.interrupted();
            float v=raw.getf(p);
            tmp.set(p,nucleus.integral?(int)v:unit?(int)Math.rint(v*65535f):
                (int)Math.rint((v-nucleus.low)/(nucleus.high-nucleus.low)*65535.));
        }
        detector=tmp;
    }
    private void describePlane(SeedCells.Output x,String name){
        x.summary.put(name+"Input",mapping);
        x.summary.put(name+"LevelsUnit","detector_uint16");
        Engine.put(x.summary,name+"RawMin",nucleus.low);
        Engine.put(x.summary,name+"RawMax",nucleus.high);
    }
    String how(){
        return "unit_uint16".equals(mapping)?"按 0–1 映射":"linear_uint16".equals(mapping)?"按本图最小、最大值映射":"等值整数";
    }
    static boolean validPlane(java.util.Map<String,String> fields,String name){
        String how=fields.get(name+"Input");
        if(!"detector_uint16".equals(fields.get(name+"LevelsUnit"))||
            !("exact_uint16".equals(how)||"unit_uint16".equals(how)||"linear_uint16".equals(how)))return false;
        try{
            double low=Double.parseDouble(fields.get(name+"RawMin")),high=Double.parseDouble(fields.get(name+"RawMax"));
            return Double.isFinite(low)&&Double.isFinite(high)&&low<high&&
                (!"unit_uint16".equals(how)||(low>=0&&high<=1&&high-low>=1./256))&&
                (!"exact_uint16".equals(how)||(low>=0&&high<=65535&&low==(int)low&&high==(int)high));
        }catch(RuntimeException ignored){return false;}
    }
    static boolean raw(java.util.Map<String,String> fields,boolean compact){
        if(MembraneCells.NAME.equals(fields.get("seedAlgorithm")))return !compact&&validPlane(fields,"membrane")&&
            "raw_float32".equals(fields.get("intensitySource"))&&!fields.containsKey("bodyInput")&&!fields.containsKey("nuclearInput");
        return "raw_float32".equals(fields.get("intensitySource"))&&validPlane(fields,"nuclear")&&
            (compact?!"unit_uint16".equals(fields.get("nuclearInput"))&&!fields.containsKey("bodyInput"):validPlane(fields,"body"));
    }
    void describeMembrane(SeedCells.Output x,Range measured){
        describePlane(x,"membrane");
        x.summary.put("intensitySource","raw_float32");
        Engine.put(x.summary,"measuredRawMin",measured.low);
        Engine.put(x.summary,"measuredRawMax",measured.high);
        x.warnings.add("膜定位用 16 位副本，"+how()+"。请核对极端亮点与断膜。强度保留原始 32 位数值，含负值和小数");
        if(measured.low==measured.high)x.warnings.add("测量通道所有像素相同，请核对原图和通道选择");
    }
    void describe(SeedCells.Output x,Range measured,NuclearInput paired){
        if(nucleus==null)return;
        describePlane(x,"nuclear");
        if(paired!=null)paired.describePlane(x,"body");
        x.summary.put("intensitySource","raw_float32");
        Engine.put(x.summary,"measuredRawMin",measured.low);
        Engine.put(x.summary,"measuredRawMax",measured.high);
        if(paired!=null)x.warnings.add("整细胞定位使用 16 位副本。核"+how()+"，胞质或标记"+paired.how()+
            "。极端值可能影响弱信号，请核对轮廓。荧光定量保留原始 32 位数值，含负值和小数");
        else x.warnings.add((nucleus.integral?"核定位用等值整数副本":"仅核定位按本图最小、最大值映射至 16 位，极端亮点可能影响弱核")+
                "。荧光定量保留原始 32 位数值，含负值和小数");
        if(measured.low==measured.high)x.warnings.add("测量通道所有像素相同，请核对原图和通道选择");
    }
}
