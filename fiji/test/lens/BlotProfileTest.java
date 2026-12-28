package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.ShortProcessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Self-contained tests. Real figures are evaluated separately by tools/wb/run.sh. */
public final class BlotProfileTest {
    private static int checks;
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        checks++;
    }
    static ImagePlus blurred(int n,int pitch,boolean dark) {
        int w=n*pitch,h=92;
        ShortProcessor ip=new ShortProcessor(w,h);
        Random random=new Random(w);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double delta=Math.abs((x+.5)%pitch-pitch*.5)/pitch;
            double across=1-.79*Math.pow(2*delta,3);
            double dy=(y-44-3*Math.sin((double)x/pitch))/3.5;
            double signal=across*Math.exp(-.5*dy*dy);
            double background=dark?51000:2400;
            ip.set(x,y,(int)(background+500*x/w+(dark?-1:1)*29000*signal+random.nextGaussian()*30));
        }
        return new ImagePlus("touching",ip);
    }
    public static void main(String[] args){
        Params seed=new Params();seed.lanes=4;
        for(int n:new int[]{5,9,13})for(boolean dark:new boolean[]{true,false}){
            int pitch=n==13?120:54;
            ImagePlus image=blurred(n,pitch,dark);
            short[] original=((short[])image.getProcessor().getPixels()).clone();
            List<String> notes=new ArrayList<>();
            Params p=Suggest.wb(image,seed,notes);
            check(p.lanes==n&&p.rows==1&&p.dark==dark,"blurred grid "+n);
            check(notes.stream().anyMatch(t->t.contains("低谷")),"must flag projection");
            check(p.review.equals("all")&&p.boxW<=pitch&&p.boxH>=10,"bounded dimensions");
            List<Roi> boxes=Engine.bands(image,p);
            for(int k=0;k<n;k++)check(boxes.get(k).contains(k*pitch+pitch/2,44),"center "+k);
            check(seed.lanes==4&&seed.mode.equals("IF"),"seed preserved");
            check(Arrays.equals(original,(short[])image.getProcessor().getPixels()),"pixels preserved");
        }
        for(int kind=0;kind<3;kind++){
            int w=400,h=100;
            float[] values=new float[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
                boolean rows=kind==1?(Math.abs(y-20)<4||Math.abs(y-80)<4):Math.abs(y-50)<4;
                boolean occupied=kind==0||x%50>8&&x%50<42&&(kind!=2||x<200);
                if(rows&&occupied)values[y*w+x]=200;
            }
            check(BlotProfile.fit(values,w,h,w,h,1,false,8,seed,new ArrayList<>())==null,
                "must abstain for plateau, doublet or truncated grid "+kind);
        }
        System.out.println("BlotProfileTest passed "+checks+" checks");
    }
}
