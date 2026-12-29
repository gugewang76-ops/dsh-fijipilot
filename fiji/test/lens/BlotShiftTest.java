package lens;
import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.util.*;
import java.nio.file.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;

public final class BlotShiftTest {
    static void example(int bits,boolean dark,Path parent)throws Exception{
        ImageProcessor ip=bits==8?new ByteProcessor(260,120):bits==16?new ShortProcessor(260,120):new FloatProcessor(260,120);
        ip.setValue(120);ip.fill();
        Analysis a=new Analysis(new ImagePlus("wb",ip),new Settings(),dark);
        Row r=new Row();a.rows.add(r);r.include=true;
        for(int i=0;i<3;i++){
            Band b=new Band(new Rectangle(35+60*i,43,40,12),i==0);r.bands.add(b);
            if(i==2)continue;
            int dx=i==1?4:0;
            for(int y=43+dx;y<55-dx;y++)for(int x=b.rect.x+dx;x<b.rect.x+40-dx;x++)ip.setf(x,y,dark?50:190);
        }
        Rectangle bg=new Rectangle(20,92,30,10);r.bands.get(0).background=bg;
        ImagePlus saved=a.plane.duplicate();
        BlotShift q=BlotShift.inspect(a,0);
        require(q.lanes[0].valid==4&&q.lanes[0].sensitive()&&q.lanes[0].state().equals("sensitive"),"tight frame");
        require(q.lanes[0].net[0]==38*12*70&&q.lanes[0].net[3]==40*10*70&&q.lanes[0].max==1./6,"exact shift");
        require(q.lanes[1].max==0&&!q.lanes[1].sensitive()&&q.lanes[1].state().equals("within_limit"),"adequate margins");
        require(q.lanes[2].valid==0&&q.lanes[2].state().equals("no_baseline")&&Double.isNaN(q.lanes[2].max),"zero not stable");
        require(q.next(-1)==0&&q.next(0)==2&&q.next(2)==0,"cycle");
        require(r.include&&r.bands.get(0).background==bg&&r.bands.get(0).rect.equals(new Rectangle(35,43,40,12))&&
            bg.equals(new Rectangle(20,92,30,10))&&PixelGuard.same(saved,a.plane),"did not mutate images or boxes");
        BlotAudit v=BlotAudit.inspect(a);
        require(v.sensitive==1&&v.partial==1&&v.trials.get(1).lanes[0].max==q.lanes[0].max,"same as preview");
        Path out=WholeBlotStore.export(parent,a,"test",1,1,Collections.emptyList());
        List<String> csv=Files.readAllLines(out.resolve("box-sensitivity.csv"));
        require(csv.size()==4&&csv.get(1).contains("fixed_manual")&&csv.get(1).contains("sensitive")&&
            csv.get(2).contains("moving_strips")&&csv.get(3).contains("no_baseline")&&!csv.get(3).contains("NaN"),"export");
        r.bands.get(0).background=new Rectangle(76,44,14,6);
        BlotShift.Trial collision=BlotShift.inspect(a,0).lanes[0];
        require(collision.valid==3&&!Double.isFinite(collision.net[0])&&collision.state().equals("sensitive_partial"),"manual BG collision");
        if(bits==32){
            ip.setf(94,48,Float.NaN);
            BlotShift.Trial partial=BlotShift.inspect(a,0).lanes[1];
            require(partial.valid==3&&!partial.sensitive()&&partial.notes().contains("左"),"invalid float only in probe");
            ip.setf(94,48,120);
        }
        Row other=a.manual(new Rectangle(100,30,25,2),1);a.rows.add(other);
        require(BlotShift.inspect(a,0).lanes[1].valid<4,"changed availability of adjacent background");
        a.rows.remove(1);
        r.bands.get(0).rect=new Rectangle(0,43,40,12);r.bands.get(0).background=null;
        require(BlotShift.inspect(a,0).lanes[0].notes().contains("左越界"),"clip rejected");
    }
    public static void main(String[] args)throws Exception{
        for(int b:new int[]{8,16,32})for(boolean dark:new boolean[]{true,false})example(b,dark,Paths.get(args[0]));
        System.out.println("BlotShiftTest OK");
    }
}
