package lens;
import ij.ImagePlus;
import ij.process.ShortProcessor;
import java.awt.Rectangle;
import static lens.WholeBlot.*;
/** The wide interpretation can only resolve filled, aligned doublets. */
public final class BlotWideTest {
    static int count;
    static void ok(boolean b){if(!b)throw new AssertionError("wide "+(count+1));count++;}
    static Row row(int w,int... cx){
        Row r=new Row();for(int x:cx)r.bands.add(new Band(new Rectangle(x-w/2,65,w,30),false));
        return r;
    }
    static void run(boolean dark,double bridge,boolean yes){
        ShortProcessor p=new ShortProcessor(540,160);
        int bg=dark?61440:4096;
        p.setValue(bg);p.fill();
        for(int k=0;k<3;k++)for(int x=-43;x<=43;x++)for(int y=-12;y<=12;y++){
            double rate=1;
            if(k==0&&Math.abs(x)<9)rate=bridge;
            if(k==2)rate=.30;
            rate*=Math.exp(-.5*y*y/48.);
            p.set(160+k*100+x,80+y,bg+(int)Math.round((dark?-1:1)*36000*rate));
        }
        Settings s=new Settings();s.polarity=dark?-1:1;
        Grid g=new Grid(new ImagePlus("wb",p),s);
        Row coarse=row(94,160,260,360),fine=row(43,138,182,260,360);
        ok(BlotPlateau.prefersWide(g,s,coarse,fine)==yes);
        ok(fine.bands.size()==4&&coarse.bands.size()==3);
        // Fine centres incompatible with the broad solution. A real separated
        // extra peak must not be discarded.
        ok(!BlotPlateau.prefersWide(g,s,coarse,row(43,138,182,260,360,450)));
        ok(BlotPlateau.prefersWide(g,s,coarse,row(43,138,182,241,284,360))==yes);
        ok(!BlotPlateau.prefersWide(g,s,coarse,row(43,138,182,216,260,360)));
        ok(!BlotPlateau.prefersWide(g,s,row(94,160,260,438),fine));
        ok(!BlotPlateau.prefersWide(g,s,row(43,160,260,360),fine));
        ok(!BlotPlateau.prefersWide(g,s,row(94,160,260),fine));
        s.width=94;ok(!BlotPlateau.prefersWide(g,s,coarse,fine));
        s.width=0;s.height=30;ok(!BlotPlateau.prefersWide(g,s,coarse,fine));
        s.height=0;fine.bands.get(1).rect.y+=14;ok(!BlotPlateau.prefersWide(g,s,coarse,fine));
        if(bridge==0.){
            WholeBlot.Analysis a=WholeBlot.find(new ImagePlus("adjacent",p),s);
            boolean two=false;for(Row r:a.rows){
                boolean left=false,right=false;
                for(Band b:r.bands){
                    double x=b.rect.getCenterX();
                    left|=x>=118&&x<155;right|=x>165&&x<=202;
                }
                if(left&&right)two=true;
            }
            ok(two);
        }
    }
    public static void main(String[] args){
        for(boolean dark:new boolean[]{true,false}){
            run(dark,.90,true);run(dark,.74,true);run(dark,.47,false);run(dark,.12,false);run(dark,0.,false);
        }
        System.out.println("BlotWideTest OK "+count);
    }
}
