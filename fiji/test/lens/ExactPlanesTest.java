package lens;
import ij.*;
import ij.gui.Roi;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class ExactPlanesTest {
    static ImagePlus stack(){
        ImagePlus grid=CompactNucleiTest.grid(0,false);
        ImageStack s=new ImageStack(grid.getWidth(),grid.getHeight());
        for(int t=1;t<=2;t++)for(int z=1;z<=3;z++)for(int c=1;c<=2;c++){
            FloatProcessor p=grid.getStack().getProcessor(c).convertToFloatProcessor();
            p.setf(0,0);p.setf(1,65535);p.setf(2,32768);p.setf(3,100*t+10*z+c);
            s.addSlice("channel-"+c+"-z"+z+"-t"+t,p);
        }
        ImagePlus im=new ImagePlus("32-bit demo",s);im.setDimensions(2,3,2);
        im.setOpenAsHyperStack(true);im.setPosition(2,2,1);
        im.getCalibration().pixelWidth=.192;im.getCalibration().pixelHeight=.462;
        im.getCalibration().setUnit("micron");
        im.setRoi(new Roi(2,3,19,18));im.getProcessor().setMinAndMax(10000,21000);
        im.getProcessor().setThreshold(400,800,ImageProcessor.RED_LUT);return im;
    }
    public static void main(String[] args)throws Exception{
        tests=0;ImagePlus im=stack();ExactPlanes x=new ExactPlanes(im);
        ImagePlus cp=x.create(im);
        check(im.getC()==2&&im.getZ()==2&&im.getT()==1&&im.getRoi()!=null&&im.getProcessor().getMinThreshold()==400,"source metadata");
        check(im.getBitDepth()==32&&im.getProcessor().getMin()==10000&&im.getProcessor().getMax()==21000&&!im.isLocked(),"display changed");
        check(cp.getNChannels()==2&&cp.getNSlices()==1&&cp.getNFrames()==1&&cp.getBitDepth()==16&&cp.getC()==2,"copy shape");
        check(cp.getProcessor().get(3)==122&&!cp.getProcessor().isThreshold()&&cp.getRoi()==null,"projection or roi");
        check(cp.getStack().getSliceLabel(1).equals("channel-1-z2-t1")&&cp.getCalibration().pixelWidth==.192&&cp.getCalibration().pixelHeight==.462,"scale/labels");
        for(int ch=1;ch<=2;ch++){
            ImageProcessor a=cp.getStack().getProcessor(ch),b=im.getStack().getProcessor(im.getStackIndex(ch,2,1));
            for(int i=0;i<a.getPixelCount();i++)if(a.get(i)!=b.getf(i))throw new AssertionError("precision loss");
        }
        Analysis a=CompactNucleiTest.run(cp,0);CompactNucleiTest.verify(a);
        check("2".equals(a.result.summary.get("originalZ"))&&"32".equals(a.result.summary.get("originalBits"))&&
            "1".equals(a.result.summary.get("originalT"))&&a.events.stream().anyMatch(v->v.contains("核对原值")),"missing copy trace");
        CellAuditTest.save(Paths.get(args[0]),a);
        ImageProcessor p=im.getStack().getProcessor(im.getStackIndex(1,2,1));float old=p.getf(21);
        for(float bad:new float[]{.5f,-.5f,-1f,65535.5f,65536,Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}){
            p.setf(21,bad);reject(()->new ExactPlanes(im).create(im));
            check(!im.isLocked()&&cp.getStack().getProcessor(1).get(21)==old,"failure changed copy or locked original");
        }
        p.setf(21,old);im.setPosition(2,3,1);reject(()->x.create(im));
        im.setPosition(2,2,2);reject(()->x.create(im));
        reject(()->new ExactPlanes(cp));reject(()->new ExactPlanes(null));
        im.setPosition(2,2,1);im.lockSilently();
        try{reject(()->x.create(im));check(im.isLocked(),"foreign lock lost");}finally{im.unlock();}
        ImagePlus flat=new ImagePlus("mono",new FloatProcessor(38,54));
        flat.getProcessor().setf(0,65535);
        ImagePlus out=new ExactPlanes(flat).create(flat);check(out.getBitDepth()==16&&out.getProcessor().get(0)==65535,"single channel");
        System.out.println("ExactPlanesTest OK "+tests);
    }
}
