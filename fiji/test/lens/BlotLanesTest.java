package lens;

import ij.ImagePlus;
import ij.process.ByteProcessor;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.BlotLanes.Role.*;
import static lens.WholeBlotContextTest.require;
import static lens.WholeBlotContextTest.reject;

/** A role is a local decision, never a search rule or an image feature. */
public final class BlotLanesTest {
    public static void main(String[] args)throws Exception{
        Path tmp=Paths.get(args[0]);
        BlotLanes.Role[] r={SAMPLE,MARKER,SAMPLE,EMPTY,DISPLAY,QUALITY,EXCLUDED,SAMPLE};
        String[] codes={"组A-01","","R_3","","","","","最后一项"};
        BlotLanes m=new BlotLanes(r,codes);
        r[0]=EMPTY;codes[0]="changed";
        require(m.n==8&&m.role(1)==SAMPLE&&m.code(1).equals("组A-01")&&m.numbers().equals("2,4,5,6,7"),"defensive copy");
        require(!m.template().contains("组A")&&!m.template().contains("R_3"),"names in template");
        Path sheet=tmp.resolve("上样 8道.tsv");m.write(sheet);
        try{m.write(sheet);throw new AssertionError("overwrite");}catch(FileAlreadyExistsException ok){}
        BlotLanes read=BlotLanes.read(sheet,8);
        require(read.template().equals(m.template())&&read.code(1).isEmpty(),"round trip");
        String ts=m.template();
        require(BlotLanes.parse("\ufeff"+ts.replace("\n","\r\n"),8).template().equals(ts),"BOM");
        reject(()->BlotLanes.parse(ts,7));
        reject(()->BlotLanes.parse(ts.replace("marker","sample\tABC"),8));
        reject(()->BlotLanes.parse(ts.replace("marker","=1"),8));
        reject(()->BlotLanes.parse(ts.replace("2\t","1\t"),8));
        reject(()->BlotLanes.parse(ts.replace("sample","quality"),8));
        reject(()->BlotLanes.simple(3,"2,1,3"));
        reject(()->BlotLanes.reconcile(m,7,"2"));
        reject(()->BlotLanes.reconcile(m,8,"1"));
        for(String bad:new String[]{"=1"," -1","@a","1\t2","A\"A","\n","a,b","-1","+1","A/1","B:1"})
            reject(()->new BlotLanes(new BlotLanes.Role[]{SAMPLE,SAMPLE},new String[]{"",bad}));
        require(BlotLanes.reconcile(m,8,"2,5,6,7").role(2)==MARKER,"preserve cause");
        require(BlotLanes.reconcile(m,8,"2,5,6,7").role(4)==SAMPLE,"clear");
        require(BlotLanes.simple(4,"2，3").role(2)==EXCLUDED,"legacy entry");
        ByteProcessor p=new ByteProcessor(280,210);p.setValue(120);p.fill();
        Analysis a=new Analysis(new ImagePlus("strip",p),new Settings(),true);
        WholeBlotGrid g=new WholeBlotGrid(a,new Rectangle(10,20,256,56),8,-1);
        g.map(m);
        require(g.todo()==3&&g.index==0,"begin on sample");
        for(int i=0;i<8;i++)if(m.omit(i+1)){
            g.index=i;reject(()->g.decide(g.slots[g.index].candidate));reject(()->g.decide(null));
        }
        g.index=0;g.decide(g.slots[0].candidate);
        reject(()->g.map(read));
        g.decide(null);g.decide(g.slots[g.index].candidate);
        Row row=g.reviewed();row.include=true;a.rows.add(row);
        require(row.bands.size()==2&&row.bands.get(1).gridLane==8&&row.excluded.cardinality()==5,"physical lanes");
        require(row.copy().sample(8).equals("最后一项")&&row.copy().laneMap.role(6)==QUALITY,"undo copy");
        BlotAudit audit=BlotAudit.inspect(a);
        require(audit.excluded==5&&audit.omitted==1&&audit.boxes==2,"omitted versus excluded");
        Path dir=WholeBlotStore.export(tmp,a,"strip",1,1,Collections.emptyList());
        List<String> lines=Files.readAllLines(dir.resolve("lane-map.csv"));
        require(lines.size()==9&&lines.get(3).contains("unmeasured")&&lines.get(5).contains("display")&&lines.get(6).contains("quality")&&lines.get(8).contains("最后一项"),"ledger");
        require(Files.readAllLines(dir.resolve("bands.csv")).size()==3,"missing is not zero");
        row.excluded.clear(2);reject(()->BlotAudit.inspect(a));
        a.rows.clear();
        Row b=BlotReferenceTest.row(a,10,4,0,0),c=BlotReferenceTest.row(a,100,4,0,0);
        for(Row v:a.rows)for(Band band:v.bands){p.setRoi(band.rect);p.setValue(v==b?100:110);p.fill();}
        p.resetRoi();
        BlotLanes.Role[] all={SAMPLE,SAMPLE,SAMPLE,SAMPLE};
        b.laneMap=new BlotLanes(all,new String[]{"A","B","","D"});
        c.laneMap=new BlotLanes(all,new String[]{"A","C","C2",""});
        BlotReference ratios=BlotReferenceTest.pairs(a);
        require(ratios.valid==1&&ratios.lines.get(0).ratio==2,"reference by physical lane and code");
        for(int i=1;i<4;i++)require(!Double.isFinite(ratios.lines.get(i).ratio)&&ratios.lines.get(i).reason.contains("代号"),"different maps");
        System.out.println("BlotLanesTest OK "+WholeBlotContextTest.checks);
    }
}
