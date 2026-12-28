package lens;
import ij.ImagePlus;
import ij.process.ShortProcessor;
import java.awt.Rectangle;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
public final class BlotDirectionTest{
    static int tests;
    static void ok(boolean b,String why){tests++;if(!b)throw new AssertionError(why);}
    static ImagePlus image(boolean dark,boolean rim){
        int w=900,h=212,dir=dark?-1:1;
        ShortProcessor p=new ShortProcessor(w,h);
        for(int x=0;x<w;x++)for(int y=0;y<h;y++){
            int j=x/90;
            int spot=j>0&&j<9&&Math.abs(x%90-45)<29&&Math.abs(y-101-(j/3))<8?(j==3?360:4900):0;
            int mark=rim&&x<54&&Math.abs(y-49)<20?-7600:0;
            p.set(x,y,32000+dir*(spot+mark));
        }
        return new ImagePlus("test",p);
    }
    public static void main(String[] args){
        for(boolean dark:new boolean[]{true,false}){
            ImagePlus im=image(dark,true);Settings s=new Settings();
            Analysis a=find(im,s);
            ok(a.dark==dark,"peripheral opposite marker won");
            ok(a.confirmDirection,"direction conflict not surfaced");
            s.polarity=dark?1:-1;
            Analysis locked=find(im,s);
            ok(locked.dark!=dark&&!locked.confirmDirection,"manual override lost");
            s.polarity=0;Analysis normal=find(image(dark,false),s);
            ok(normal.dark==dark&&!normal.confirmDirection,"normal polarity");
            WholeBlotGrid g=new WholeBlotGrid(new Analysis(im,s,dark),new Rectangle(90,67,720,72),8,-1);
            ok(g.slots[2].signal&&g.slots[2].faint&&g.slots[2].priority(),"strong SNR, extremely weak amplitude");
            ok(g.slots[2].confidence().contains("残影")&&!g.slots[3].faint,"warning");
            for(int i=0;i<8;i++)g.decide(g.slots[g.index].candidate);
            Row row=g.reviewed();ok(row.bands.get(2).weakProposal,"flag disappeared during acceptance");
            for(Row r:a.rows)ok(!r.include,"unconfirmed direction auto included");
        }
        System.out.println("BlotDirectionTest PASS "+tests);
    }
}