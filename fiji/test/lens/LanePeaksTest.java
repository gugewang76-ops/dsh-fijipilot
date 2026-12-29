package lens;

import ij.ImagePlus;
import ij.process.*;
import ij.gui.Roi;
import ij.io.RoiDecoder;
import java.awt.Rectangle;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import lens.LanePeaks.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

public final class LanePeaksTest {
    static int checks;
    interface Action {void run()throws Exception;}
    static void need(boolean ok,String s){checks++;if(!ok)throw new AssertionError(s);}
    static void reject(Action f)throws Exception{
        try{f.run();throw new AssertionError("expected rejection");}
        catch(IllegalArgumentException expected){checks++;}
    }
    static final Rectangle area=new Rectangle(3,6,160,100);
    static Analysis sample(boolean dark){
        ShortProcessor p=new ShortProcessor(173,120);
        for(int x=0;x<p.getWidth();x++)for(int y=0;y<p.getHeight();y++){
            int lane=(x-3)/40+1,j=y-6;
            int v=30000+y*2,delta=(j>=14&&j<20?660:j>=38&&j<45?1000:j>=69&&j<77?-220:0);
            p.set(x,y,v+(dark?-lane:lane)*delta);
        }
        Settings settings=new Settings();settings.polarity=dark?-1:1;
        return new Analysis(new ImagePlus("profile",p),settings,dark);
    }
    static LanePeaks book(boolean dark){
        BlotLanes map=new BlotLanes(new BlotLanes.Role[]{BlotLanes.Role.SAMPLE,BlotLanes.Role.SAMPLE,
            BlotLanes.Role.MARKER,BlotLanes.Role.SAMPLE},new String[]{"A12","B.1","","C"});
        return new LanePeaks(sample(dark),area,map,80);
    }
    static void exercise(boolean dark,Path parent)throws Exception{
        LanePeaks b=book(dark);Trace t=b.lanes[0],d=b.lanes[1],e=b.lanes[2],s=b.lanes[3];
        need(b.pending()==3&&b.accepted()==0&&b.next(-1)==0&&b.next(1)==3,"start");
        need(t.span.equals(new Rectangle(7,6,32,100))&&t.sign==(dark?-1:1),"geometry");
        need(e.state==State.EXCLUDED&&e.hints.isEmpty(),"marker");reject(e::skip);
        reject(e::reopen);reject(()->e.edit(-1,1,4,false));reject(()->d.copyIntervals(t));
        reject(()->t.edit(-1,0,1,false));reject(()->t.edit(-1,7,10,true));reject(t::confirm);
        reject(()->t.edit(-1,0,100,false));reject(()->t.shift(5));need(b.log.isEmpty(),"rejected history");
        t.shift(-4);need(t.span.x==3,"left");t.undo();need(t.span.x==7,"undo shift");
        t.shift(4);need(t.span.x==11,"right");
        int k=t.edit(-1,32,53,false);need(k==0&&t.items.get(k).area==7000,"first integral");
        k=t.edit(-1,8,28,false);Peak v=t.items.get(k);
        need(k==0&&v.area==3960&&v.net==3960*32&&v.base0==30028&&v.base1==30068,"exact area");
        need(v.raw==32*(30048*21+t.sign*3960),"raw");
        need(t.total(true)==(3960+7000)*32&&t.total(false)==10960,"sum");
        reject(()->t.edit(-1,28,31,false));reject(()->t.edit(1,12,45,false));
        reject(()->t.shift(-2));reject(t::skip);reject(()->t.remove(-1));
        int log=b.revision;reject(()->d.copyIntervals(t));need(b.revision==log&&b.log.size()==log,"double log");
        t.confirm();reject(()->t.edit(-1,63,86,false));
        reject(()->d.copyIntervals(book(dark).lanes[0]));
        d.copyIntervals(t);
        need(d.state==State.PENDING&&d.items.size()==2&&d.total(true)==2*t.total(true)&&d.offset==0,"copy recalculated");
        need(d.items.get(0).fromLane==1&&!d.items.get(1).proposed,"copy origin");
        reject(()->d.copyIntervals(t));d.undo();need(d.items.isEmpty(),"undo copy");
        d.copyIntervals(t);d.remove(0);d.undo();d.edit(1,33,50,false);
        need(d.items.get(1).fromLane==0&&d.items.get(0).fromLane==1,"change origin");
        d.edit(-1,64,82,false);
        Peak negative=d.items.get(2);need(negative.area==-3520&&negative.warning().contains("非正"),"preserve negative");
        d.confirm();d.reopen();need(d.state==State.PENDING,"reopen");d.undo();need(d.state==State.CONFIRMED,"undo reopen");
        reject(()->PeakStore.write(parent,b,"x",1,1,()->{}));
        s.skip();need(s.state==State.SKIPPED&&Double.isNaN(s.total(true))&&b.next(0)==-1,"skipped");
        s.reopen();need(!s.hints.isEmpty(),"synthetic candidate");
        Peak p=s.hints.get(0);s.edit(-1,p.first,p.last,true);s.confirm();
        need(s.items.get(0).proposed,"unchanged proposal");s.undo();s.undo();s.skip();
        b.verify();
        ImageProcessor px=b.source.plane.getProcessor();int val=px.get(t.span.x,7);
        px.set(t.span.x,7,val+1);reject(b::verify);px.set(t.span.x,7,val);b.verify();
        Path out=PeakStore.write(parent,b,"=CMD()",2,3,()->{});
        List<String> summary=Files.readAllLines(out.resolve("lanes.csv")),peaks=Files.readAllLines(out.resolve("peaks.csv"));
        need(!Files.exists(out.resolve("INCOMPLETE"))&&summary.size()==5&&peaks.size()==6,"counts");
        need(summary.get(1).startsWith("\"'=CMD()\",")&&summary.get(1).contains("\"A12\""),"CSV safety");
        need(summary.get(3).contains("\"marker\"")&&summary.get(3).contains("\"excluded\"")&&summary.get(4).contains("\"skipped\""),"states");
        need(summary.get(3).endsWith(",\"\",\"\",\"\",\"\"")&&summary.get(4).endsWith(",\"\",\"\",\"\",\"\""),"no zero fill");
        need(peaks.get(3).contains("\"copied\",\"1\"")&&peaks.get(5).contains("非正"),"origin QC");
        need(Files.readAllLines(out.resolve("profiles.csv")).size()==201&&b.log.size()==b.revision,"audit");
        try(ZipFile zip=new ZipFile(out.resolve("peaks.zip").toFile())){
            need(zip.size()==5,"zip size");
            ZipEntry entry=zip.getEntry("L001-P01.roi");byte[] buf=new byte[(int)entry.getSize()];
            try(DataInputStream in=new DataInputStream(zip.getInputStream(entry))){in.readFully(buf);}
            Roi r=new RoiDecoder(buf,entry.getName()).getRoi();
            need(r.getBounds().equals(new Rectangle(t.span.x,14,32,21))&&r.getZPosition()==2&&r.getTPosition()==3,"roi geometry");
        }
        Path broken=Files.createTempDirectory(parent,"guard-");int[] calls={0};
        reject(()->PeakStore.write(broken,b,"x",1,1,()->{if(++calls[0]>1)throw new IllegalArgumentException("drift");}));
        try(java.util.stream.Stream<Path> dirs=Files.list(broken)){need(Files.exists(dirs.findFirst().get().resolve("INCOMPLETE")),"partial marker");}
    }
    public static void main(String[] args)throws Exception{
        Path root=Paths.get(args[0]);
        exercise(true,root);exercise(false,root);
        Analysis a=sample(true);BlotLanes m=BlotLanes.simple(4,"");
        reject(()->new LanePeaks(a,area,m,39));reject(()->new LanePeaks(a,area,m,101));
        reject(()->new LanePeaks(a,new Rectangle(2,2,31,80),m,80));
        for(int n=2;n<=18;n++)for(int pct:new int[]{40,65,80,99,100}){
            LanePeaks v=new LanePeaks(a,new Rectangle(1,10,153,20),BlotLanes.simple(n,""),pct);
            int right=1;
            for(Trace q:v.lanes){
                need(q.span.x+q.minOffset>=right&&q.span.x+q.maxOffset+q.span.width<=154,"physical bound");
                right=q.span.x+q.maxOffset+q.span.width;
                need(q.span.width==v.lanes[0].span.width,"equal width");
            }
        }
        FloatProcessor f=new FloatProcessor(80,60);f.setValue(1.5);f.fill();f.setf(0,4,Float.NaN);
        Analysis floating=new Analysis(new ImagePlus("float",f),new Settings(),false);
        LanePeaks b=new LanePeaks(floating,new Rectangle(0,0,80,60),BlotLanes.simple(2,""),80);
        Trace t=b.lanes[0];reject(()->t.shift(t.minOffset));
        need(t.offset==0&&t.hints.isEmpty()&&t.span.x==4&&b.revision==0,"failed shift");
        reject(()->new LanePeaks(floating,new Rectangle(0,0,80,60),BlotLanes.simple(2,""),100));
        LanePeaks omit=new LanePeaks(floating,new Rectangle(0,0,80,60),BlotLanes.simple(2,"1"),100);
        Trace v=omit.lanes[1];v.edit(-1,0,59,false);v.confirm();
        need(v.items.get(0).edge&&v.total(true)==0,"flat");omit.verify();
        Path file=PeakStore.write(root,omit,"float",1,1,()->{});
        need(Files.readAllLines(file.resolve("profiles.csv")).get(1).contains("\"1.5\",\"\",\"\",\"1\""),"float QC blank");
        for(int i=0;i<55;i++)t.shift((i%2==0)?1:0);
        for(int i=0;i<40;i++)t.undo();reject(t::undo);
        System.out.println("LanePeaksTest OK "+checks);
    }
}
