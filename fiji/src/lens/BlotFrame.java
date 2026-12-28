package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;

/** Printed annotations in publication panels can occupy half of a background
 * strip. Detect only a nearly constant, straight bar near the edge with an
 * abrupt, same-polarity transition across virtually the full row. This narrows
 * the search window only. No inpainting or correction of measured values. */
final class BlotFrame {
    static final String CAUTION="排框边缘有贯穿横线，定位避开横线。积分仍按原图，请检查背景与排框";
    private static int remove(ImageProcessor ip,Rectangle r,boolean dark,boolean top){
        int h=r.height,limit=Math.min(42,h/5);
        int y=top?r.y:r.y+h-1,step=top?1:-1;
        int stride=1+(r.width-1)/256;
        int width=1+(r.width-1)/stride;
        double floor=ip.getBitDepth()==8?5:ip.getBitDepth()==16?10:1e-10;
        for(int j=1;j<limit;j++){
            int at=y+j*step;
            double constant=ip.getf(r.x+r.width/2,at);
            if(!Double.isFinite(constant))continue;
            int flat=0,jump=0;
            for(int k=0;k<width;k++){
                int x=r.x+k*stride;
                if(ip.getf(x,at)!=constant||ip.getf(x,at-step)!=constant)continue;
                flat++;
                if((ip.getf(x,at+step)-constant)*(dark?1:-1)>floor)jump++;
            }
            if(flat>=.985*width&&jump>=.94*width)return j+1;
        }
        return 0;
    }
    static Rectangle interior(ImageProcessor ip,Rectangle original,boolean dark,int fixedHeight){
        if(original.width<64||original.height<25)return original;
        int top=remove(ip,original,dark,true),bottom=remove(ip,original,dark,false);
        int height=original.height-top-bottom;
        if(top+bottom==0||height<Math.max(18,fixedHeight))return original;
        return new Rectangle(original.x,original.y+top,original.width,height);
    }
}
