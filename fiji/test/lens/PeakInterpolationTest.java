package lens;
import java.nio.file.*;
import java.util.*;
import lens.LanePeaks.*;
import static lens.LanePeaksTest.*;

public final class PeakInterpolationTest {
    static PeakInterpolation.Options options(LanePeaks b,int i){return new PeakInterpolation.Options(b,b.lanes[i-1]);}
    static void run(Path root,boolean dark)throws Exception{
        LanePeaks b=book(dark);
        Trace a=b.lanes[0],m=b.lanes[1],e=b.lanes[2],z=b.lanes[3];
        need(options(b,2).list.isEmpty(),"no anchors");
        a.edit(-1,7,25,false);a.edit(-1,33,50,false);a.confirm();
        need(options(b,2).list.isEmpty(),"no extrapolation");
        z.edit(-1,13,31,false);z.confirm();
        need(options(b,2).list.isEmpty()&&options(b,2).tip.contains("峰数不同"),"different count");
        z.reopen();z.edit(-1,38,59,false);z.confirm();
        need(options(b,3).list.isEmpty()&&options(b,4).list.isEmpty(),"marker or done");
        PeakInterpolation p=options(b,2).list.get(0),q=options(b,2).list.get(1);
        need(q.start==35&&q.end==53&&p.start==9&&p.end==27,"geometry includes excluded lane pitch");
        need(m.items.isEmpty()&&b.pending()==1&&p.current()&&p.valid(m),"no acceptance");
        int rev=b.revision;
        reject(()->m.edit(-1,p.start,p.end,true,p));
        reject(()->new Peak(book(dark).lanes[1],p.start,p.end,false,0,p));
        reject(()->e.edit(-1,p.start,p.end,false,p));
        need(b.revision==rev,"no log on invalid");
        m.shift(4);reject(()->m.edit(-1,p.start,p.end,false,p));m.undo();
        m.edit(-1,p.start,p.end,false,p);m.edit(-1,q.start+1,q.end,false,q);
        need(m.items.get(0).origin().equals("interpolated")&&m.items.get(1).origin().equals("interpolated-edited"),"origins");
        need(m.items.get(0).net==new Peak(m,9,27,false).net&&m.items.get(0).raw!=a.items.get(0).raw,"read target");
        reject(()->m.edit(-1,p.start,p.end,false,p));
        m.confirm();b.verify();
        need(!PeakInterpolation.direct(m)&&PeakInterpolation.stale(b)==0,"no cascade");
        Path clean=PeakStore.write(root,b,"test",1,1,()->{});
        List<String> rec=Files.readAllLines(clean.resolve("interpolation.csv"));
        need(rec.size()==3&&rec.get(1).endsWith("\"false\",\"true\"")&&rec.get(2).endsWith("\"true\",\"true\""),"audit");
        double keep=m.total(true);
        z.reopen();z.edit(0,14,29,false);z.confirm();
        need(!p.current()&&q.current()&&PeakInterpolation.stale(b)==1,"affected only");
        need(m.total(true)==keep&&m.items.get(0).warning().contains("参照已改"),"frozen measurement");
        Path altered=PeakStore.write(root,b,"test",1,1,()->{});
        need(Files.readAllLines(altered.resolve("interpolation.csv")).get(1).endsWith("\"false\",\"false\""),"changed anchors");
        m.reopen();reject(()->m.edit(0,p.start,p.end,false,p));m.undo();
        z.undo();z.undo();z.undo();need(p.current()&&PeakInterpolation.stale(b)==0,"undo source");
        m.undo();m.undo();m.undo();need(m.items.isEmpty()&&m.state==State.PENDING,"undo slope");
        m.copyIntervals(a);m.confirm();
        need(!PeakInterpolation.direct(m),"copied can't relay");
        need(!Files.exists(PeakStore.write(root,b,"test",1,1,()->{}).resolve("interpolation.csv")),"ordinary schema");
    }
    public static void main(String[] args)throws Exception{
        Path dest=Paths.get(args[0]);
        for(boolean dark:new boolean[]{true,false})run(dest,dark);
        LanePeaks b=book(true);Trace left=b.lanes[0],right=b.lanes[3],t=b.lanes[1];
        left.edit(-1,70,75,false);right.edit(-1,4,6,false);
        reject(()->left.shift(0));left.confirm();right.confirm();
        t.shift(4);
        PeakInterpolation p=options(b,2).list.get(0);
        need(p.start==46&&p.end==50,"descending slope with offset");
        System.out.println("PeakInterpolationTest OK "+checks);
    }
}
