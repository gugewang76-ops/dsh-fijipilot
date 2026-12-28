package lens;

import ij.ImagePlus;
import ij.gui.Line;
import ij.gui.OvalRoi;
import ij.gui.Roi;
import ij.gui.ShapeRoi;
import ij.process.ByteProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Random;
import java.util.zip.CRC32;

/** Runs with ij.jar alone. --brightnet also checks the installed inference weights. */
public final class CorrectionTest {
    private static int checks;
    private static void ok(boolean value,String message){
        if(!value)throw new AssertionError(message);
        checks++;
    }
    private static void rejects(Runnable action,String label){
        try{action.run();}
        catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("accepted invalid input: "+label);
    }
    private static void valid(float[] scores){
        for(float p:scores)if(!(p>=0 && p<=1))throw new AssertionError("invalid score "+p);
        checks++;
    }

    // The synthetic task selects weak and medium objects. The strongest object
    // is an intentional distractor. Test images change locations, noise, gain,
    // black level, radii and pixel type. No test labels are supplied to update.
    static final class Scene {
        final int w=144,h=112;
        final Roi weak,distractor;
        final boolean[] truth=new boolean[w*h];
        final float[] simple=new float[w*h];
        final ImagePlus image;
        Scene(int seed,int bits){
            Random random=new Random(seed);
            int x=17+random.nextInt(18),y=10+random.nextInt(13),d=28+random.nextInt(7);
            int a=83+random.nextInt(18),b=21+random.nextInt(23),e=28+random.nextInt(7);
            weak=new OvalRoi(x,y,d,d);
            distractor=new OvalRoi(a,b,e,e);
            Roi medium=new OvalRoi(27+random.nextInt(24),69+random.nextInt(7),35,28);
            ImageProcessor ip=bits==8?new ByteProcessor(w,h):bits==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
            float scale=bits==8?1:bits==16?230:0.061f;
            float offset=bits==8?0:bits==16?1789:-6.7f;
            for(int j=0;j<h;j++)for(int i=0;i<w;i++){
                int index=j*w+i;
                truth[index]=weak.contains(i,j)||medium.contains(i,j);
                int value=(weak.contains(i,j)?59:medium.contains(i,j)?122:
                           distractor.contains(i,j)?205:21)+random.nextInt(11)-5;
                ip.setf(index,scale*value+offset);
                simple[index]=Math.max(0.01f,Math.min(0.99f,(value-20)/170f));
            }
            image=new ImagePlus("private-file-"+seed,ip);
        }
        float[] base(boolean net)throws Exception{
            if(!net)return simple;
            return (float[])Class.forName("lens.BrightNet").getMethod("predict",ImagePlus.class).invoke(null,image);
        }
        double iou(float[] scores){
            int intersection=0,union=0;
            for(int i=0;i<truth.length;i++){
                boolean keep=scores[i]>=0.5f;
                if(keep||truth[i])union++;
                if(keep&&truth[i])intersection++;
            }
            return intersection/(double)union;
        }
    }

    static void transfer(boolean net)throws Exception{
        Scene train=new Scene(197,8);
        CorrectionModel empty=new CorrectionModel();
        float[] raw=train.base(net),copy=raw.clone();
        byte[] pixels=(byte[])train.image.getProcessor().getPixelsCopy();
        float[] original=empty.predict(train.image,raw);
        ok(original!=raw && Arrays.equals(raw,original),"empty model must return a copy");
        CorrectionModel yes=empty.update(train.image,raw,train.weak,null);
        CorrectionModel no=empty.update(train.image,raw,null,train.distractor);
        CorrectionModel both=yes.update(train.image,raw,null,train.distractor);
        ok(empty.rounds()==0 && empty.positives()==0 && empty.negatives()==0,"empty model mutated");
        ok(yes.rounds()==1 && yes.positives()==128 && yes.negatives()==0,"positive pool");
        ok(no.rounds()==1 && no.positives()==0 && no.negatives()==128,"negative pool");
        ok(both.rounds()==2 && both.positives()==128 && both.negatives()==128,"incremental counts");
        ok(Arrays.equals(raw,copy) && Arrays.equals(pixels,(byte[])train.image.getProcessor().getPixels()),"training side effect");
        CorrectionModel restored=CorrectionModel.decode(both.encode());
        ok(restored.encode().equals(both.encode()),"canonical serialization");
        double before=0,after=0,plus=0,minus=0;
        int count=9;
        for(int t=0;t<count;t++){
            Scene test=new Scene(30403+37*t,new int[]{8,16,32}[t%3]);
            float[] base=test.base(net),backup=base.clone();
            float[] predicted=both.predict(test.image,base);
            float[] up=yes.predict(test.image,base),down=no.predict(test.image,base);
            ok(Arrays.equals(predicted,restored.predict(test.image,base)),"restored predictions");
            ok(Arrays.equals(backup,base),"base changed during inference");
            valid(predicted);
            for(int i=0;i<base.length;i++){
                if(up[i]<base[i] || down[i]>base[i])throw new AssertionError("single-class direction");
            }
            before+=test.iou(base);after+=test.iou(predicted);
            plus+=test.iou(up);minus+=test.iou(down);
        }
        System.out.printf(Locale.ROOT,"%s  n=%d  mean IoU  raw %.4f  include %.4f  exclude %.4f  both %.4f%n",
                          net?"BrightNet":"linear",count,before/count,plus/count,minus/count,after/count);
        ok(after/count>before/count+0.15,"insufficient cross-image improvement");
        if(!net){
            ok(plus>before && minus>before,"single-class transfer");
            ok(after/count>0.83,"two-class transfer");
        }
    }

    static void boundaries(){
        Random random=new Random(10);
        for(int w:new int[]{1,2,4,12,29})for(int h:new int[]{1,3,6,14}){
            ImagePlus im=new ImagePlus("edge",new ByteProcessor(w,h));
            float[] scores=new float[w*h];
            for(int i=0;i<w*h;i++){im.getProcessor().set(i,random.nextInt(256));scores[i]=random.nextFloat();}
            for(int i:new int[]{0,w-1,w*h-1,w*h-w,w*h/2}){
                Roi one=new Roi(i%w,i/w,1,1);
                CorrectionModel label=new CorrectionModel().update(im,scores,one,null);
                float out=label.predict(im,scores)[i];
                ok(Math.abs(out-(scores[i]+0.95f*(1-scores[i])))<1e-6,"training/inference feature mismatch");
                CorrectionModel conflict=label.update(im,scores,null,one);
                ok(Arrays.equals(scores,conflict.predict(im,scores)),"ambiguous labels should cancel");
            }
        }
    }

    static void labels(){
        ImagePlus gray=new ImagePlus("patient-name",new ByteProcessor(32,32));
        float[] scores=new float[32*32];Arrays.fill(scores,0.2f);
        Roi mark=new Roi(0,0,8,8),hole=new Roi(2,2,4,4);
        ShapeRoi ring=new ShapeRoi(mark).not(new ShapeRoi(hole));
        CorrectionModel empty=new CorrectionModel();
        CorrectionModel ringModel=empty.update(gray,scores,ring,hole);
        ok(ringModel.positives()==48 && ringModel.negatives()==16,"hole or explicit labels lost");
        gray.setTitle("different-title");gray.setRoi(0,0,2,2);
        gray.getProcessor().setMinAndMax(10,30);
        ok(empty.update(gray,scores,ring,hole).encode().equals(ringModel.encode()),"display settings affected model");
        rejects(()->empty.update(gray,scores,mark,ring),"contradictory labels");
        rejects(()->empty.update(gray,scores,null,null),"no supervision");
        rejects(()->empty.update(gray,scores,new Line(0,0,4,4),null),"line");
        rejects(()->empty.update(gray,scores,null,new Roi(31,30,3,3)),"outside");
        rejects(()->empty.predict(gray,null),"null scores");
        rejects(()->empty.predict(gray,new float[32]),"wrong length");
        rejects(()->empty.predict(null,scores),"null image");
        for(float value:new float[]{-0.01f,1.01f,Float.NaN,Float.POSITIVE_INFINITY}){
            scores[0]=value;rejects(()->empty.predict(gray,scores),"invalid probability");
        }
        scores[0]=0.2f;
        ImagePlus bad=new ImagePlus("nan",new FloatProcessor(32,32));
        bad.getProcessor().setf(19,Float.NaN);
        rejects(()->empty.update(bad,scores,mark,null),"NaN in source");
        Roi many=new Roi(0,0,32,32);
        CorrectionModel history=ringModel;
        for(int j=0;j<12;j++)history=history.update(gray,scores,many,null);
        ok(history.positives()==1024 && history.negatives()==16,"positive updates erased negative samples");
        for(int j=0;j<12;j++)history=history.update(gray,scores,null,many);
        ok(history.positives()==1024 && history.negatives()==1024 && history.rounds()==25,"history cap");
        ok(history.encode().length()<17000 && !history.encode().contains("\n"),"persistence size");
        CorrectionModel loaded=CorrectionModel.decode(history.encode());
        ok(history.update(gray,scores,ring,hole).encode().equals(loaded.update(gray,scores,ring,hole).encode()),
           "continued training diverged after load");
    }

    static String replace(String encoded,int offset,int value,boolean fix){
        byte[] data=Base64.getUrlDecoder().decode(encoded.substring(5));
        ByteBuffer.wrap(data).putInt(offset,value);
        if(fix){
            CRC32 crc=new CRC32();crc.update(data,0,data.length-4);
            ByteBuffer.wrap(data).putInt(data.length-4,(int)crc.getValue());
        }
        return encoded.substring(0,5)+Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }
    static void malformed(){
        String zero=new CorrectionModel().encode();
        ok(CorrectionModel.decode(zero).rounds()==0,"empty roundtrip");
        Scene scene=new Scene(7,8);
        String good=new CorrectionModel().update(scene.image,scene.simple,scene.weak,scene.distractor).encode();
        for(String text:new String[]{null,"","FPC1.","FPC1."+good.substring(5),"FPC3."+good.substring(5),good+"=",good+"\n",
                 "FPC1."+new String(new char[524289]),good.substring(0,good.length()-1),good.substring(0,14)+"?",
                 replace(good,0,0,true),replace(good,4,-1,true),replace(good,4,0,true),
                 replace(good,8,-1,true),replace(good,8,0,true),replace(good,12,0,false),
                 replace(zero,4,1,true)}){
            rejects(()->CorrectionModel.decode(text),"invalid correction payload");
        }
    }
    public static void main(String[] args)throws Exception{
        transfer(false);boundaries();labels();malformed();
        if(Arrays.asList(args).contains("--brightnet") || CorrectionTest.class.getResource("/brightnet.bin")!=null &&
           CorrectionTest.class.getResource("/lens/BrightNet.class")!=null)transfer(true);
        System.out.println("CorrectionTest OK: "+checks+" checks");
    }
}
