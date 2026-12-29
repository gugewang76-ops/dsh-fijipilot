package lens;

import ij.ImagePlus;
import ij.process.ImageProcessor;

/** Descriptive evidence about the entire stored WB plane. Nothing is stretched,
 * re-encoded, reclassified as saturated, or inferred about acquisition hardware. */
final class BlotLevels {
    final int bits,pixels,unique,min,max,mode,modePixels,step;
    final boolean inverted;
    final String state;
    private BlotLevels(int bits,boolean inverted,int count,int[] hist){
        this.bits=bits;this.inverted=inverted;pixels=count;
        int first=-1,last=-1,n=0,peak=0;
        boolean grid257=true,grid256=true;
        if(hist!=null)for(int i=0;i<hist.length;i++)if(hist[i]!=0){
            if(first<0)first=i;
            last=i;n++;
            if(hist[i]>hist[peak])peak=i;
            int d=i%257;if(d>1&&d<256)grid257=false;
            if(i%256!=0)grid256=false;
        }
        unique=n;min=first;max=last;mode=hist==null?-1:peak;modePixels=hist==null?0:hist[peak];
        boolean enough=bits==16&&pixels>=4096&&n>=16&&n<=256&&max-min>=4095;
        step=enough&&grid257?257:enough&&grid256?256:0;
        state=bits==32?"float_ungraded":step!=0?"coarse_grid":bits==16&&n<=256?"few_levels":"observed";
    }
    static BlotLevels inspect(ImagePlus im){
        int bits=im.getBitDepth();ImageProcessor ip=im.getProcessor();
        Segments.check(bits==8||bits==16||bits==32,"请核对测量平面位深");
        int n=ip.getPixelCount();
        int[] hist=bits==32?null:new int[1<<bits];
        if(hist!=null)for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            hist[ip.get(i)]++;
        }
        return new BlotLevels(bits,im.isInvertedLut(),n,hist);
    }
    String alert(){
        return step>0?"16 位图仅 "+unique+" 个灰度级，符合约 "+step+" 的等间隔，请核对原始导出。仍按原值测量":"";
    }
    String describe(){
        if(bits==32)return "浮点通道不判定整数步长";
        if(step>0)return alert();
        return bits+" 位图实际 "+unique+" 个灰度级。仅描述本图，无法判断采集精度";
    }
}
