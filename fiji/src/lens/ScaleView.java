package lens;

import ij.process.ImageProcessor;
import static lens.Segments.check;

/** Transient view of an analysis plane. The interpolated intensities are never
 * measured. Project each original pixel centre to one prediction only. */
final class ScaleView {
    final int[] projected;
    final int percent;
    final int w,h;
    static boolean nuclei(Analysis a){
        return a!=null&&a.cellPlan!=null&&a.cellOutput!=null&&"scales0".equals(a.cellPlan.method)
            &&ScaleCells.SCALES.equals(a.cellOutput.summary.get("seedAlgorithm"));
    }
    static boolean paired(Analysis a){
        return a!=null&&a.cellPlan!=null&&a.cellOutput!=null&&ScaleCells.LARGE.equals(a.cellPlan.method)
            &&ScaleCells.U2OS.equals(a.cellOutput.summary.get("seedAlgorithm"));
    }
    static int side(int length,int percent){
        return (int)((length*(long)percent+50)/100);
    }
    static int index(int i,int start,int target){
        return (int)((2L*i+1)*target/(2L*start));
    }
    static ImageProcessor resized(ImageProcessor image,int w,int h){
        ImageProcessor copy=image.duplicate();
        copy.resetRoi();
        copy.setInterpolationMethod(ImageProcessor.BILINEAR);
        return copy.resize(w,h,true);
    }
    static boolean fits(int w,int h,boolean paired,int percent){
        int x=side(w,percent),y=side(h,percent);
        return x>=(paired?128:64)&&y>=(paired?128:64)&&(long)x*y<=8388608L;
    }
    ScaleView(Analysis a,int ratio){
        boolean cells=paired(a);
        check(cells?ratio==80||ratio==125:nuclei(a)&&(ratio==67||ratio==150),"此方法不适用尺度对照");
        percent=ratio;
        ImageProcessor nuc=CellPlan.locator(a,true);
        w=nuc.getWidth();h=nuc.getHeight();
        check(fits(w,h,cells,percent),"尺度对照后的图幅超出模型范围。可裁出局部视野，或手动复核");
        int x1=side(w,percent),y1=side(h,percent);
        long n=(long)x1*y1;
        check(Segments.room(124L*n+24L*w*h+120L*1024*1024+1),
            "内存不足以完成尺度对照。请裁小视野或用手动复核");
        // A user area floor is in original pixel units. Recheck the native
        // result again when offering a partition to avoid rounding it away.
        int floor=a.cellPlan.min==0?0:(int)Math.max(1,Math.min(1000000,Math.ceil((double)a.cellPlan.min*n/(w*h))));
        ImageProcessor dna=resized(nuc,x1,y1);
        ImageProcessor stain=cells?resized(CellPlan.locator(a,false),x1,y1):null;
        int[] mask=new ScaleCells(dna,stain,floor,0).run().labels;
        projected=new int[w*h];
        int[] xx=new int[w];for(int x=0;x<w;x++)xx[x]=index(x,w,x1);
        for(int y=0;y<h;y++){
            if((y&127)==0)Segments.interrupted();
            int row=index(y,h,y1)*x1;
            for(int x=0;x<w;x++)projected[y*w+x]=mask[row+xx[x]];
        }
    }
}
