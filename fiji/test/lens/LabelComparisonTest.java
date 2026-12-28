package lens;

import ij.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class LabelComparisonTest {
    static ImagePlus ids(int bit,int...v){
        int w=v.length;
        ImageProcessor p=bit==8?new ByteProcessor(w,1):bit==16?new ShortProcessor(w,1):new FloatProcessor(w,1);
        for(int i=0;i<w;i++)p.setf(i,v[i]);
        return new ImagePlus("ids",p);
    }
    static void exact(Path parent,int bit)throws Exception{
        int key=bit==8?244:bit==16?63000:888000;
        ImagePlus a=ids(16,0,1,1,1,2,2,3,3,4,4,4,4,5,5,0,0);
        ImagePlus b=ids(bit,0,key,key,0,9,9,9,9,30,30,5,5,0,0,6,6);
        ImagePlus raw=a.duplicate(),annotations=b.duplicate();
        LabelComparison r=new LabelComparison(a,b,false);
        check(PixelGuard.same(raw,a)&&PixelGuard.same(annotations,b),"modified image");
        check(r.tp==1&&r.fn==4&&r.fp==4&&r.merged==1&&r.split==1,"one-to-many at 0.5 should not match");
        check(r.f1==.2&&r.precision==.2&&r.recall==.2&&r.dice==.8&&r.maskIoU==2./3.,"metric error");
        check(r.matchedIoU==2./3.&&r.predicted.get(0).matched==key,"sparse ID");
        check(r.predicted.get(3).other==5&&r.predicted.get(3).matched==0,"tie not deterministic");
        Path d=r.save(parent,"current","labels","demo");
        List<String> csv=Files.readAllLines(d.resolve("comparison.csv"));
        check(csv.size()==2&&csv.get(0).split(",",-1).length==csv.get(1).split(",",-1).length,"CSV length");
        check(Files.readAllLines(d.resolve("comparison-objects.csv")).size()==11,"missing object data");
        check(!Files.exists(d.resolve("INCOMPLETE")),"incomplete marker");
        ImagePlus map=IJ.openImage(d.resolve("difference.tif").toString());
        check(map!=null&&map.getBitDepth()==8&&map.getProcessor().get(0)==0&&map.getProcessor().get(1)==1&&
            map.getProcessor().get(4)==2&&map.getProcessor().get(12)==3&&map.getProcessor().get(15)==4,"difference image");
        check(map.getProcessor().getColorModel().getRGB(4)==r.difference.getProcessor().getColorModel().getRGB(4),"LUT mismatch");
    }
    public static void main(String[] args)throws Exception{
        Path parent=Files.createTempDirectory(Paths.get(args[0]),"check-");
        tests=0;for(int bit:new int[]{8,16,32})exact(parent,bit);
        ImagePlus a=ids(8,0,1,1,0,2),b=ids(8,0,255,255,0,255),empty=ids(8,0,0,0,0,0);
        reject(()->new LabelComparison(a,b,false));
        LabelComparison m=new LabelComparison(a,b,true);
        check(m.areaOnly&&m.maskIoU==1&&Double.isNaN(m.f1)&&m.dice==1,"binary invented labels");
        Path result=m.save(parent,"a","b","test");
        check(!Files.exists(result.resolve("comparison-objects.csv")),"binary objects");
        String[] fields=Files.readAllLines(result.resolve("comparison.csv")).get(1).split(",",-1);
        check(fields.length==15&&fields[1].isEmpty()&&fields[9].isEmpty()&&fields[10].equals("3"),"mask csv columns");
        reject(()->new LabelComparison(a,a,true));
        reject(()->new LabelComparison(a,ids(8,0,1),false));
        ImagePlus bad=ids(32,1,0,0,0,0);
        for(float v:new float[]{-1,Float.NaN,Float.POSITIVE_INFINITY,.2f,1400000f}){
            bad.getProcessor().setf(2,v);reject(()->new LabelComparison(a,bad,false));
        }
        LabelComparison none=new LabelComparison(empty,empty,false);
        check(Double.isNaN(none.f1)&&Double.isNaN(none.maskIoU)&&Double.isNaN(none.precision),"empty denominator");
        LabelComparison missed=new LabelComparison(empty,a,false);
        check(missed.fn==2&&missed.f1==0&&Double.isNaN(missed.precision)&&missed.recall==0,"only missed labels");
        LabelComparison extra=new LabelComparison(a,empty,false);
        check(extra.fp==2&&extra.f1==0&&Double.isNaN(extra.recall)&&extra.precision==0,"only extra instances");
        int n=6000;int[] full=new int[n];Arrays.fill(full,1);
        check(new LabelComparison(ids(16,full),ids(16,full),false).tp==1,"one large reference object");
        System.out.println("LabelComparisonTest OK "+tests);
    }
}
