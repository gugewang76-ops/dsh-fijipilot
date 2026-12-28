package lens;
import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;
import static lens.WholeBlotContextTest.reject;

public class BlotAuditTest {
    static void audit(Path root,int bits,boolean dark)throws Exception{
        ImageProcessor p=bits==32?new FloatProcessor(160,72):bits==16?new ShortProcessor(160,72):new ByteProcessor(160,72);
        int max=bits==16?65535:255;
        p.setValue(80);p.fill();
        for(int y=33;y<39;y++)for(int x=45;x<75;x++)p.setf(x,y,dark?0:max);
        Analysis a=new Analysis(new ImagePlus("input",p),new Settings(),dark);
        ImagePlus view=a.plane.duplicate();view.getProcessor().setThreshold(30,120,ImageProcessor.RED_LUT);
        require(PixelGuard.same(a.plane,view),"display threshold affected raw pixels");
        view.getProcessor().setf(4,50);
        require(!PixelGuard.same(a.plane,view)&&!view.changes,"untracked write");
        Row row=new Row();row.gridArea=new Rectangle(0,5,160,60);row.gridCount=4;row.include=true;row.excluded.set(3);
        a.rows.add(row);
        Band b=new Band(new Rectangle(45,33,30,6),true);b.gridLane=2;row.bands.add(b);
        Band z=new Band(new Rectangle(122,33,30,6),false);z.gridLane=4;row.bands.add(z);
        BlotAudit stats=BlotAudit.inspect(a);
        require(stats.slots.size()==4&&stats.omitted==1&&stats.boxes==2&&stats.excluded==1&&stats.negative==1,"slot totals");
        require(stats.clipped==(bits==32?0:1)&&stats.values.get(0).get(0).net==180*(dark?80:max-80),"limits");
        Path d=WholeBlotStore.export(root,a,"sample",1,1,Collections.emptyList());
        List<String> report=Files.readAllLines(d.resolve("lane-review.csv"));
        require(report.size()==5&&report.get(1).contains("unmeasured")&&report.get(3).contains("excluded")&&report.get(4).contains("measured"),"ledger omissions");
        require(Files.readAllLines(d.resolve("bands.csv")).size()==3,"measurements created for skipped slots");
        WholeBlotQuant.Item q=stats.values.get(0).get(0);q.net+=2;
        reject(()->BlotAudit.verify(a,0,0,q));
        z.gridLane=2;reject(()->BlotAudit.inspect(a));
        z.gridLane=3;reject(()->BlotAudit.inspect(a));
        z.gridLane=4;z.rect.x=17;reject(()->BlotAudit.inspect(a));z.rect.x=122;
        b.background=b.rect;
        require(BlotAudit.inspect(a).slots.get(1).state().equals("raw_only"),"unavailable background");
        z.gridLane=b.gridLane=row.gridCount=0;row.excluded.clear();row.gridArea=null;
        require(BlotAudit.inspect(a).unmapped==1&&BlotAudit.inspect(a).slots.get(0).loaded==0,"unmapped lane invented");
    }
    static void floating(){
        FloatProcessor p=new FloatProcessor(80,60);
        Analysis a=new Analysis(new ImagePlus("cancellation",p),new Settings(),false);
        Row row=a.manual(new Rectangle(12,22,6,2),1);row.include=true;a.rows.add(row);
        p.setf(12,22,1e24f);p.setf(13,22,1);p.setf(14,22,-1e24f);
        WholeBlotQuant.Item q=BlotAudit.inspect(a).values.get(0).get(0);
        require(q.raw==1&&q.net==1,"summation");
        p.setf(13,22,Float.NaN);reject(()->BlotAudit.inspect(a));
    }
    public static void main(String[] args)throws Exception{
        WholeBlotContextTest.checks=0;
        Path root=Files.createTempDirectory(Paths.get(args[0]),"ledger-");
        for(boolean dark:new boolean[]{true,false})for(int depth:new int[]{8,16,32})audit(root,depth,dark);
        floating();
        System.out.println("BlotAuditTest OK "+WholeBlotContextTest.checks);
    }
}
