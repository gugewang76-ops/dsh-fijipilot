package lens;
import java.util.*;
import ij.ImagePlus;
import ij.gui.Roi;
import ij.gui.OvalRoi;
import ij.process.*;

public final class SuggestTest {
    private static int n;
    private static void check(boolean ok,String message){
        n++; if(!ok)throw new AssertionError(message);
    }
    private static void reject(Runnable fn,String what){
        try{fn.run();throw new AssertionError(what+" accepted");}
        catch(IllegalArgumentException ok){check(!ok.getMessage().isEmpty(),what);}
    }
    private static ImagePlus blot(int rows,int lanes,boolean dark,int missing){
        int pitch=54,w=pitch*lanes,h=rows*64;
        ShortProcessor sp=new ShortProcessor(w,h);Random r=new Random(w+rows);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double base=(dark?52000:700)+2000.0*x/w+r.nextGaussian()*65;
            int lane=x/pitch;
            if(lane!=missing&&Math.abs(x%pitch-pitch/2-(lane%3-1))<14&&Math.abs(y%64-32-lane%3)<5){
                base+=(dark?-1:1)*(lane==0?5500:20500);
            }
            sp.set(x,y,(int)base);
        }
        sp.set(1,1,dark?0:65535);
        return new ImagePlus("mock",sp);
    }
    private static void wb(){
        Params seed=new Params();
        for(int i=0;i<12;i++){
            ImagePlus sample=Samples.make(true,i);
            List<String> warnings=new ArrayList<>();
            Params p=Suggest.wb(sample,seed,warnings);
            check(p.lanes==6&&p.rows==2&&p.dark,"sample "+i);
            check(Engine.bands(sample,p).size()==12,"sample geometry");
        }
        for(int rows=1;rows<=2;rows++)for(int lanes:new int[]{3,6,8,12})for(boolean dark:new boolean[]{true,false}){
            ImagePlus b=blot(rows,lanes,dark,-1);
            short[] original=((short[])b.getProcessor().getPixels()).clone();
            List<String> warnings=new ArrayList<>();
            Params p=Suggest.wb(b,seed,warnings);
            check(p!=seed&&p.rows==rows&&p.lanes==lanes&&p.dark==dark,"inferred layout");
            check(p.boxW>=27&&p.boxH>=9,"boxes cover test bands");
            List<Roi> boxes=Engine.bands(b,p);
            for(int j=0;j<boxes.size();j++){
                check(boxes.get(j).contains(54*(j%lanes)+27,64*(j/lanes)+32),"localized band "+j);
            }
            check(Arrays.equals(original,(short[])b.getProcessor().getPixels()),"source unchanged");
        }
        check(seed.mode.equals("IF")&&seed.lanes==6&&seed.boxW==48&&seed.rows==2,"seed unchanged");
        List<String> warn=new ArrayList<>();
        Params p=Suggest.wb(blot(2,8,true,3),seed,warn);
        check(p.lanes==8&&warn.stream().anyMatch(m->m.contains("空位")),"gap retained");
        reject(()->Suggest.wb(new ImagePlus("blank",new ByteProcessor(380,120)),seed,warn),"blank WB");
        reject(()->Suggest.wb(blot(3,8,true,-1),seed,warn),"unsupported row count");
    }
    private static void foreground() throws Exception {
        ImagePlus ifDemo=Samples.make(false,7);
        Roi demo=Suggest.foreground(ifDemo);
        check(demo!=null&&demo.isArea(),"demo area");
        byte[] saved=ij.io.RoiEncoder.saveAsByteArray(demo);
        Roi restored=new ij.io.RoiDecoder(saved,"Foreground.roi").getRoi();
        Roi clone=(Roi)demo.clone();
        clone.setLocation(demo.getBounds().x+2,demo.getBounds().y+1);
        int mismatch=0;
        Engine.RegionMask index=new Engine.RegionMask(demo,demo.getBounds());
        Engine.RegionMask translated=new Engine.RegionMask(clone,clone.getBounds());
        for(int y=0;y<ifDemo.getHeight();y++)for(int x=0;x<ifDemo.getWidth();x++){
            boolean original=restored.contains(x,y);
            if(original!=index.contains(x,y)||original!=translated.contains(x+2,y+1))mismatch++;
        }
        check(mismatch==0,"ROI save/restore, translation or clone changed foreground "+mismatch);
        check(restored.getBounds().equals(demo.getBounds()),"ROI bounds retained");
        ij.gui.ShapeRoi holes=new ij.gui.ShapeRoi(new Roi(16,23,52,48));
        holes.not(new ij.gui.ShapeRoi(new Roi(25,33,8,12)));
        ij.gui.ShapeRoi curve=new ij.gui.ShapeRoi(new OvalRoi(12,21,54,37));
        ij.gui.ShapeRoi diagonals=new ij.gui.ShapeRoi(new java.awt.Polygon(new int[]{14,53,36},new int[]{23,32,51},3));
        for(Roi other:new Roi[]{holes,curve,diagonals}){
            Engine.RegionMask indexed=new Engine.RegionMask(other,other.getBounds());
            int diff=0;
            for(int y=0;y<100;y++)for(int x=0;x<100;x++)if(indexed.contains(x,y)!=other.contains(x,y))diff++;
            check(diff==0,"ROI mask parity "+diff);
        }
        for(int w:new int[]{210,1600}){
            ShortProcessor sp=new ShortProcessor(w,200);
            Random r=new Random(33);
            for(int y=0;y<200;y++)for(int x=0;x<w;x++){
                double v=525+r.nextGaussian()*12;
                if(y>=50&&y<140&&x>=20&&x<80)v+=650;
                if(y>=70&&y<160&&x>=126&&x<180)v+=4000;
                sp.set(x,y,(int)v);
            }
            sp.set(183,6,65535);
            short[] initial=((short[])sp.getPixels()).clone();
            ImagePlus im=new ImagePlus("IF",sp);
            Roi roi=Suggest.foreground(im);
            check(roi.contains(42,100)&&roi.contains(156,122),"keeps faint + bright objects, width "+w);
            check(!roi.contains(183,6)&&!roi.contains(95,120),"isolated bright pixel and gap rejected");
            check(Arrays.equals(initial,(short[])sp.getPixels())&&im.getRoi()==null,"untouched");
        }
        reject(()->Suggest.foreground(new ImagePlus("blank",new ByteProcessor(190,120))),"blank IF");
        ByteProcessor a=new ByteProcessor(100,100);a.set(20,20,255);
        reject(()->Suggest.foreground(new ImagePlus("isolated",a)),"single-pixel IF");
        Random random=new Random(44);
        for(int i=0;i<10000;i++)a.set(i,(int)(45+random.nextGaussian()*4));
        reject(()->Suggest.foreground(new ImagePlus("noise",a)),"random noise");
    }
    private static void thresholds(){
        for(String key:Arrays.asList("otsu","li","triangle")){
            ShortProcessor sp=new ShortProcessor(810,680);
            for(int y=0;y<680;y++)for(int x=0;x<810;x++)sp.set(x,y,x<415?18000:51000);
            ImagePlus im=new ImagePlus("16",sp);
            double low=Suggest.threshold(im,null,key);
            check(low>18000&&low<=51000,key+" two populations");
            for(int i=0;i<sp.getPixelCount();i+=7)sp.set(i,sp.get(i)+20);
            low=Suggest.threshold(im,null,key);
            check(low>18000&&low<=51020,key+" large histogram "+low);
            if(key.equals("li"))check(low>18020&&low<51000,"Li 16-bit overflow protection "+low);
            ByteProcessor b=new ByteProcessor(36,21);
            for(int y=0;y<21;y++)for(int x=0;x<36;x++)b.set(x,y,x<8?4:x<16?7:250);
            ImagePlus small=new ImagePlus("8",b);
            low=Suggest.threshold(small,new OvalRoi(0,0,16,19),key);
            check(low>4&&low<=7,key+" oval excludes outliers");
            reject(()->Suggest.threshold(small,new Roi(0,0,5,5),key),"flat ROI");
            reject(()->Suggest.threshold(small,new Roi(1,1,120,200),key),"out-of-range");
            FloatProcessor fp=new FloatProcessor(20,20);
            for(int x=0;x<400;x++)fp.setf(x,x<200?-53.1f:1031.7f);
            ImagePlus raw=new ImagePlus("float",fp);low=Suggest.threshold(raw,null,key);
            check(low>fp.getf(0)&&low<=fp.getf(399),key+" float");
            fp.setf(0,Float.NaN);reject(()->Suggest.threshold(raw,null,key),"NaN");
        }
    }
    public static void main(String[] args) throws Exception {
        wb();foreground();thresholds();System.out.println("SuggestTest: "+n+" checks passed");
    }
}
