package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.awt.Rectangle;
import java.util.*;
import java.nio.file.*;
import static lens.WholeBlot.*;

/** Guard both the simple paired WB and manual whole-blot workflows. */
public final class BlotColorTest {
    static int n;
    static void ok(boolean p){if(!p)throw new AssertionError("colour "+(n+1));n++;}
    static int grey(int v){return v*0x010101;}
    static void run(Path dest,int channel)throws Exception{
        ColorProcessor data=new ColorProcessor(240,240);
        Arrays.fill((int[])data.getPixels(),grey(200));
        for(int lane=0;lane<4;lane++)for(int row=0;row<2;row++)
            for(int y=34;y<42;y++)for(int x=26;x<46;x++)
                data.set(x+lane*32,y+row*100,grey(row==0?100:150));
        ImagePlus src=new ImagePlus("rgb",data);
        ImagePlus plain=Engine.plane(src,channel);
        ok(BlotColor.read(plain)==null);
        data.set(30,37,0xff0000);data.set(31,37,0xff0000);data.set(61,28,0x00ff00);
        data.set(174,182,0x0000ff);
        ImagePlus view=Engine.plane(src,channel);
        BlotColor marks=BlotColor.read(view);ok(marks!=null&&marks.size()==4);
        ok(!BlotColor.sameMarks(plain,view)&&BlotColor.sameSource(view,Engine.plane(src,channel)));
        ok(marks.count(new Rectangle(30,37,1,1))==1&&marks.count(new Rectangle(0,0,30,38))==0);
        Overlay o=new Overlay();marks.overlay(o);ok(o.size()==3);
        WholeBlot.Analysis a=new WholeBlot.Analysis(view,new Settings(),true);
        Row first=BlotReferenceTest.row(a,10,4,0,0),second=BlotReferenceTest.row(a,110,4,0,0);
        WholeBlotQuant.Item b=WholeBlotQuant.measure(a,0,0),bg=WholeBlotQuant.measure(a,0,1);
        ok(b.marked==2&&b.backgroundMarked==0&&b.notes().contains("彩色标记"));
        ok(b.raw==15800+(channel==1?510:0));
        ok(bg.marked==0&&bg.backgroundMarked==1&&bg.notes().contains("背景 1 px"));
        BlotReference ratios=BlotReferenceTest.pairs(a);
        ok(ratios.valid==2&&!Double.isFinite(ratios.lines.get(0).ratio)&&!Double.isFinite(ratios.lines.get(1).ratio));
        ok(ratios.lines.get(2).ratio==2&&ratios.lines.get(3).ratio==2);
        Path out=WholeBlotStore.export(dest,a,"rgb",1,1,Collections.emptyList(),2);
        List<String> list=Files.readAllLines(out.resolve("signal-limits.csv"));
        ok(list.size()==9&&list.get(1).endsWith("\"2\",\"0\"")&&list.get(2).endsWith("\"0\",\"1\""));
        Params p=new Params();p.mode="WB";p.channel=channel;p.rows=2;p.lanes=4;p.gap=4;p.dark=true;
        List<Roi> rois=new ArrayList<>();
        for(Row r:a.rows)for(Band band:r.bands)rois.add(new Roi(band.rect));
        for(Row r:a.rows)for(Band band:r.bands)rois.add(new Roi(band.rect.x,band.rect.y-12,20,8));
        Result q=Engine.analyze(view,p,rois);
        ok("4".equals(q.summary.get("rgbMarkPixels"))&&q.rows.get(0).get("status").contains("彩色"));
        ok(q.rows.get(1).get("status").contains("背景 1 px"));
        ok(!q.rows.get(2).get("status").contains("彩色"));
        // Modifying an unchosen RGB component may alter the clipping marker
        // even when the chosen channel is numerically identical.
        int clear=channel==1?255:0;
        data.set(30,37,grey(clear));
        ImagePlus live=Engine.plane(src,channel);
        ok(PixelGuard.same(live,view)&&!BlotColor.sameSource(view,live));
        ok(BlotColor.read(live).size()==3&&marks.size()==4);
        // Genuine colour channels with extensive signal are not treated as annotations.
        for(int i=0;i<500;i++)data.set(i,0xfc1004);
        ok(BlotColor.read(Engine.plane(src,channel))==null);
    }
    public static void main(String[] args)throws Exception{
        Path dest=Files.createTempDirectory("rgb-wb");
        for(int ch=1;ch<=3;ch++)run(dest,ch);
        System.out.println("BlotColorTest OK "+n);
    }
}
