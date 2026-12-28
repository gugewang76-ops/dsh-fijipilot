package lens;
import ij.ImagePlus;
import ij.process.ByteProcessor;
import ij.process.ShortProcessor;
import java.util.*;

public final class IrregularCellsTest {
    private static void check(boolean yes,String name){if(!yes)throw new AssertionError(name);}
    public static void main(String[] args){
        int w=213,h=143;
        ByteProcessor n=new ByteProcessor(w,h);
        ShortProcessor b=new ShortProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double r=Math.min(Math.hypot(x-65,y-72),Math.hypot(x-130,y-68));
            n.set(x,y,r<=11?208:4);
            b.set(x,y,r<=20?(r<=11?4300:28000):r<22?3000:55);
        }
        ImagePlus nu=new ImagePlus("a",n),cy=new ImagePlus("b",b);
        byte[] a0=((byte[])n.getPixels()).clone();
        short[] b0=((short[])b.getPixels()).clone();
        SeedCells.Output legacy=SeedCells.run(nu,cy,true,0);
        check(Arrays.equals(legacy.labels,SeedCells.run(nu,cy,true,0,false).labels),"old API");
        SeedCells.Output x=SeedCells.run(nu,cy,true,0,true);
        check("FP-Irregular-1".equals(x.summary.get("seedAlgorithm")),"mode");
        check(x.summary.containsKey("seedBrightSupportPixels"),"unexpected fallback");
        check("2".equals(x.summary.get("seedSupported")),"two separated cells");
        check(x.nuclearCore.equals(legacy.nuclearCore),"nuclear support");
        check(Arrays.equals(x.labels,SeedCells.run(nu,cy,false,0,true).labels),"repeat");
        check(Arrays.equals(a0,(byte[])n.getPixels())&&Arrays.equals(b0,(short[])b.getPixels()),"raw planes");
        check(Arrays.stream(x.labels).max().getAsInt()==Integer.parseInt(x.summary.get("seedSupported")),"counts");
        ImagePlus blank=new ImagePlus("blank",new ByteProcessor(w,h));
        check(Arrays.stream(SeedCells.run(blank,cy,true,0,true).labels).allMatch(v->v==0),"blank nuclei");
        check(Arrays.stream(SeedCells.run(nu,blank,true,0,true).labels).allMatch(v->v==0),"blank cytoplasm");
        check(Arrays.stream(SeedCells.run(nu,cy,true,5000,true).labels).allMatch(v->v==0),"large minimum");
        ByteProcessor lone=(ByteProcessor)n.duplicate();
        for(int y=0;y<h;y++)for(int xx=w/2;xx<w;xx++)lone.set(xx,y,4);
        ImagePlus single=new ImagePlus("single",lone);
        SeedCells.Output loose=SeedCells.run(single,cy,true,0,true);
        check("1".equals(loose.summary.get("seedWithoutCore")),"missing nuclear warning");
        check(loose.labels[68*w+130]>0&&loose.suspects.stream().anyMatch(p->
            p.getBounds().x>w/2&&p.getName().contains("未见核")),"unmarked slice");
        SeedCells.Output strict=SeedCells.run(single,cy,true,100,true);
        check(strict.labels[68*w+130]==0&&strict.labels[72*w+65]>0,"enforce nuclear overlap");
        for(int y=0;y<h;y++)for(int x1=0;x1<w/2;x1++)b.set(x1,y,45000);
        SeedCells.Output fallback=SeedCells.run(nu,cy,true,0,true);
        check("FP-Seed-1".equals(fallback.summary.get("seedFallback")),"dense fallback");
        check(Arrays.equals(fallback.labels,SeedCells.run(nu,cy,true,0).labels),"fallback changed");
        System.out.println("IrregularCellsTest OK "+x.summary);
    }
}
