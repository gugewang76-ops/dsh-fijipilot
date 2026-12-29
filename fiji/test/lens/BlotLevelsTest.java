package lens;

import ij.*;
import ij.process.*;
import static lens.ExperimentTest.*;

public final class BlotLevelsTest {
    public static void main(String[] args){
        ShortProcessor ip=new ShortProcessor(256,64);
        ImagePlus im=new ImagePlus("raw",ip);
        for(int i=0;i<ip.getPixelCount();i++)ip.set(i,(i%256)*257-((i%256)>=128?1:0));
        ImagePlus saved=im.duplicate();
        BlotLevels b=BlotLevels.inspect(im);
        check(b.unique==256&&b.step==257&&b.max==65534&&b.min==0,"257 grid rounded");
        check(b.mode==0&&b.modePixels==64&&!b.alert().isEmpty(),"modal");
        check(PixelGuard.same(im,saved),"rewritten");
        ip.invertLut();
        BlotLevels q=BlotLevels.inspect(im);
        check(b.inverted!=q.inverted&&b.mode==q.mode&&b.step==q.step,"LUT changed classification");
        ip.set(1,431);check(BlotLevels.inspect(im).step==0,"off grid");
        for(int i=0;i<ip.getPixelCount();i++)ip.set(i,(i%256)*256);
        check(BlotLevels.inspect(im).step==256,"shifted storage");
        for(int i=0;i<ip.getPixelCount();i++)ip.set(i,i%241);
        b=BlotLevels.inspect(im);
        check(b.step==0&&b.state.equals("few_levels")&&b.alert().isEmpty(),"dim image overclaimed");
        for(int i=0;i<ip.getPixelCount();i++)ip.set(i,i%2==0?0:65535);
        check(BlotLevels.inspect(im).step==0,"binary");
        for(int i=0;i<ip.getPixelCount();i++)ip.set(i,i*3);
        b=BlotLevels.inspect(im);
        check(b.unique==16384&&b.step==0&&b.state.equals("observed"),"normal precision");
        b=BlotLevels.inspect(new ImagePlus("u8",ip.convertToByte(true)));
        check(b.bits==8&&b.step==0,"byte");
        b=BlotLevels.inspect(new ImagePlus("float",ip.convertToFloat()));
        check(b.bits==32&&b.step==0&&b.state.equals("float_ungraded"),"float");
        System.out.println("BlotLevelsTest OK "+tests);
    }
}
