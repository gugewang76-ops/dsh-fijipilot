package lens;

import ij.ImagePlus;
import ij.ImageStack;
import ij.gui.OvalRoi;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import ij.process.ColorProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import java.util.*;

public class EngineTest {
    private static int checks;
    private static void test(boolean truth, String what) {
        checks++;
        if(!truth) throw new AssertionError(what);
    }
    private static void eq(double value, double expected) {
        test(Math.abs(value-expected)<1e-6,"got "+value+", expected "+expected);
    }
    private static void eq(Map<String,String> m,String k,double v) {eq(Double.parseDouble(m.get(k)),v);}
    private static void rejects(Runnable r) {
        try{r.run();throw new AssertionError("accepted invalid input");}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void box(ImageProcessor ip,int x,int y,int w,int h,int color) {
        for(int j=y;j<y+h;j++) for(int i=x;i<x+w;i++) ip.set(i,j,color);
    }

    static void planes() {
        ColorProcessor color=new ColorProcessor(3,2);
        color.set(1,1,0x5612d1);
        ImagePlus src=new ImagePlus("rgb",color);
        int[] expect={86,18,209};
        for(int i=0;i<3;i++) {
            ImageProcessor derived=Engine.plane(src,i+1).getProcessor();
            eq(derived.get(1,1),expect[i]);
            derived.set(1,1,0);
        }
        eq(color.get(1,1)&0xffffff,0x5612d1);
        rejects(()->Engine.plane(src,4));
        rejects(()->Engine.plane(src,0));

        ImageStack stack=new ImageStack(3,2);
        for(int i=0;i<12;i++) {
            ShortProcessor ip=new ShortProcessor(3,2);ip.set(0,0,i+1000);stack.addSlice(ip);
        }
        ImagePlus scan=new ImagePlus("stack",stack);
        scan.setDimensions(2,3,2);scan.setPosition(2,2,2);
        scan.getCalibration().setUnit("µm"); scan.getCalibration().pixelWidth=0.243;
        scan.setRoi(new Roi(0,0,1,1));
        ImagePlus single=Engine.plane(scan,1);
        eq(single.getProcessor().get(0,0),1008);
        eq(single.getCalibration().pixelWidth,0.243);
        eq(scan.getC(),2);eq(scan.getZ(),2);eq(scan.getT(),2);
        eq(single.getBitDepth(),16);eq(single.getStackSize(),1);
        test(single.getRoi()==null && scan.getRoi()!=null,"no source ROI changes");
        single.getProcessor().set(0,0,100);
        eq(stack.getProcessor(9).get(0,0),1008);
    }

    static void thresholds() {
        ShortProcessor ip=new ShortProcessor(8,8);
        box(ip,0,0,8,8,46001);box(ip,2,2,3,2,46002);box(ip,5,5,3,3,65000);
        ImagePlus im=new ImagePlus("Otsu",ip);
        eq(Engine.otsu(im,new Roi(0,0,5,5)),46002);
        rejects(()->Engine.otsu(im,new Roi(0,0,2,2)));
        rejects(()->Engine.otsu(im,new Roi(0,0,9,8)));
        FloatProcessor fp=new FloatProcessor(8,8);
        for(int i=0;i<64;i++) fp.setf(i,i<40?-0.5f:0.5f);
        double threshold=Engine.otsu(new ImagePlus("float",fp),null);
        test(threshold>-0.5 && threshold<=0.5,"float threshold");
        fp.setf(0,Float.NaN);
        rejects(()->Engine.otsu(new ImagePlus("NaN",fp),null));
    }

    static void fluorescence() {
        Params p=new Params();
        p.physical=true; p.minArea=.25; p.low=20; p.high=40; p.excludeEdge=true;
        ByteProcessor ip=new ByteProcessor(10,10);
        ImagePlus im=new ImagePlus("IF",ip);
        box(ip,0,0,10,10,5);
        ip.set(3,3,20);ip.set(4,3,30);ip.set(3,4,40);ip.set(3,5,35);
        ip.set(1,1,20);ip.set(1,2,20);
        ip.set(7,7,20);ip.set(9,9,35);ip.set(6,6,80);
        List<Roi> regions=Arrays.asList(new Roi(1,1,8,8),new Roi(0,0,1,4));
        rejects(()->Engine.analyze(im,p,regions));
        im.getCalibration().setUnit("nm");im.getCalibration().pixelWidth=250;im.getCalibration().pixelHeight=500;
        byte[] original=((byte[])ip.getPixels()).clone();
        Result r=Engine.analyze(im,p,regions);
        Map<String,String> m=r.summary;
        eq(m,"count",1); eq(m,"removedEdge",1); eq(m,"removedSmall",1);
        eq(m,"roiPixels",64); eq(m,"roiArea",8);eq(m,"rawSum",545);
        eq(m,"backgroundMean",5);eq(m,"ctcf",225);eq(m,"mean",545./64);
        eq(m,"positivePixels",4);eq(m,"positiveArea",.5);eq(m,"positivePercent",6.25);
        eq(m,"thresholdPixels",7);eq(m,"thresholdArea",.875);eq(m,"thresholdPercent",700./64);
        eq(m,"positiveMean",31.25);eq(r.rows.get(0),"ctcf",105);eq(r.rows.get(0),"correctedMean",26.25);
        eq(r.mask.getProcessor().getHistogram()[255],4);
        eq(r.outlines.size(),1);
        test(r.outlines.get(0).contains(3,3) && !r.outlines.get(0).contains(4,5),"L-shaped outline");
        test(Arrays.equals(original,(byte[])ip.getPixels()),"IF source pixels preserved");
        p.excludeEdge=false; eq(Engine.analyze(im,p,regions).summary,"count",2);
        p.minArea=0; eq(Engine.analyze(im,p,regions).summary,"count",3);
        p.low=100;p.high=255;
        Result empty=Engine.analyze(im,p,regions);
        eq(empty.summary,"count",0); eq(empty.summary,"positivePercent",0);
        test(empty.summary.get("positiveMean").isEmpty(),"empty mean undefined");
        p.physical=false;p.low=20;p.high=40;
        Roi oval=new OvalRoi(1,1,7,7);
        int pixels=0;
        for(int y=0;y<10;y++) for(int x=0;x<10;x++) if(oval.contains(x,y)) pixels++;
        eq(Engine.analyze(im,p,Collections.singletonList(oval)).summary,"roiPixels",pixels);
        rejects(()->Engine.analyze(im,p,Collections.singletonList(new Roi(-1,2,3,3))));
        p.low=41;
        rejects(()->Engine.analyze(im,p,regions));
    }

    static void watershed() {
        ByteProcessor ip=new ByteProcessor(64,48);
        for(int y=0;y<48;y++) for(int x=0;x<64;x++)
            if(Math.min((x-23)*(x-23),(x-41)*(x-41))+(y-24)*(y-24)<121) ip.set(x,y,128);
        ImagePlus two=new ImagePlus("Touching",ip);
        Params p=new Params();p.low=128;p.high=128;
        List<Roi> none=new ArrayList<>();
        eq(Engine.analyze(two,p,none).summary,"count",1);
        p.watershed=true;
        eq(Engine.analyze(two,p,none).summary,"count",2);
    }

    static void western() {
        ByteProcessor ip=new ByteProcessor(160,100);
        box(ip,0,0,160,100,220);
        box(ip,13,20,14,4,120);
        // Lane two is empty in the target row. Three is clipped, four lacks a reference.
        box(ip,93,20,14,4,0);box(ip,133,20,14,4,170);
        for(int i=0;i<3;i++) box(ip,40*i+13,70,14,4,170);
        Params p=new Params();p.mode="WB";p.lanes=4;p.boxW=22;p.boxH=8;p.gap=3;
        ImagePlus im=new ImagePlus("dark",ip);
        byte[] original=((byte[])ip.getPixels()).clone();
        List<Roi> boxes=Engine.bands(im,p);
        eq(boxes.size(),8);
        for(int j=0;j<boxes.size();j++) {
            Roi roi=boxes.get(j);
            test(roi.getName().equals((j<4?"T":"R")+(j%4+1)),"preserve slot name");
            eq(roi.getBounds().x,9+40*(j%4));eq(roi.getBounds().y,j<4?18:68);
        }
        Result r=Engine.analyze(im,p,boxes);
        eq(r.outlines.size(),8);eq(r.rows.size(),4);
        Map<String,String> lane=r.rows.get(0);
        eq(lane,"targetPixels",176);eq(lane,"targetBackground",220);
        eq(lane,"targetNet",5600);eq(lane,"referenceNet",2800);eq(lane,"ratio",2);
        eq(r.rows.get(1),"targetNet",0);
        for (int i=1;i<4;i++) test(r.rows.get(i).get("ratio").isEmpty(),"no ratio for unreliable measurements");
        test(!r.warnings.isEmpty(),"bad lanes flagged");
        test(Arrays.equals(original,(byte[])ip.getPixels()),"WB source pixels preserved");
        List<Roi> explicit=new ArrayList<>(boxes);explicit.addAll(r.outlines);
        explicit.set(8,boxes.get(0));
        Result overlap=Engine.analyze(im,p,explicit);
        test(overlap.rows.get(0).get("targetNet").isEmpty(),"overlap not quantified");
        explicit.set(8,new Roi(9,0,22,8));
        box(ip,9,0,22,8,210);
        eq(Engine.analyze(im,p,explicit).rows.get(0),"targetNet",5600-1760);
        p.rows=1;p.dark=false;
        box(ip,0,0,160,100,10);
        for(int i=0;i<4;i++)box(ip,i*40+13,40,14,4,140);
        Result bright=Engine.analyze(im,p,Engine.bands(im,p));
        eq(bright.rows.get(0),"targetNet",7280);
        test(bright.rows.get(0).get("ratio").isEmpty(),"single row no reference ratio");
        p.boxW=42;
        rejects(()->Engine.bands(im,p));
    }

    static void demo() {
        for(int i=0;i<5;i++) {
            Params p=new Params(); p.mode="WB";
            ImagePlus wb=Samples.make(true,i);
            Result r=Engine.analyze(wb,p,Engine.bands(wb,p));
            test(r.warnings.isEmpty(),"WB unexpected QC "+r.warnings);
            for (int j=0;j<p.lanes;j++) {
                double ratio=Double.parseDouble(r.rows.get(j).get("ratio"));
                test(Math.abs(ratio-(13000+4000*j)/29000.)<0.05,"WB ratio "+ratio);
            }
            p.mode="IF";
            ImagePlus image=Samples.make(false,i);
            p.low=Engine.otsu(image,null);
            Result f=Engine.analyze(image,p,Collections.<Roi>emptyList());
            test(f.rows.size()>30 && f.rows.size()<=98,"IF count "+f.rows.size());
        }
    }

    public static void main(String[] args) {
        try {
            planes();thresholds();fluorescence();watershed();western();demo();
            System.out.println("EngineTest: "+checks+" checks passed");
        } catch(Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
