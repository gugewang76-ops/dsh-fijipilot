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

public final class BlotReferenceTest {
    static Row row(Analysis a,int top,int n,int empty,int excluded){
        Row r=new Row();r.gridArea=new Rectangle(20,top,n*32,56);r.gridCount=n;r.include=true;
        if(excluded>0)r.excluded.set(excluded);
        for(int i=1;i<=n;i++)if(i!=empty&&i!=excluded){
            Band b=new Band(new Rectangle(26+32*(i-1),top+24,20,8),true);b.gridLane=i;r.bands.add(b);
        }
        a.rows.add(r);return r;
    }
    static BlotReference pairs(Analysis a){return new BlotReference(a,BlotAudit.inspect(a),2);}
    static void run(Path root,int bits,boolean dark)throws Exception{
        ImageProcessor p=bits==8?new ByteProcessor(270,260):bits==16?new ShortProcessor(270,260):new FloatProcessor(270,260);
        p.setValue(120);p.fill();
        Analysis a=new Analysis(new ImagePlus("one",p),new Settings(),dark);
        Row x=row(a,10,6,2,4),base=row(a,110,6,5,0);
        int sign=dark?-1:1;
        for(Row r:a.rows)for(Band b:r.bands){
            p.setRoi(b.rect);p.setValue(120+sign*(r==x?10:5)*b.gridLane);p.fill();
        }
        p.resetRoi();
        BlotReference v=pairs(a);
        require(v.lines.size()==6&&v.valid==3,"usable lanes "+v.summary());
        for(int i:new int[]{1,3,6})require(v.lines.get(i-1).ratio==2&&v.lines.get(i-1).lane==i,"shifted by another missing band");
        require(v.lines.get(1).reason.contains("目标排未测量"),"target missing");
        require(v.lines.get(3).reason.contains("排除"),"excluded");
        require(v.lines.get(4).reason.contains("内参排未测量"),"missing reference");
        Path d=WholeBlotStore.export(root,a,"test",1,1,Collections.emptyList(),2);
        List<String> lines=Files.readAllLines(d.resolve("reference-ratios.csv"));
        require(lines.size()==7&&lines.get(6).endsWith("\"2.0\",\"\"")&&lines.get(5).endsWith("\"\",\"内参排未测量\""),"CSV values");
        require(!Files.exists(WholeBlotStore.export(root,a,"test",1,1,Collections.emptyList()).resolve("reference-ratios.csv")),"unrequested normalization");
        x.include=false;reject(()->pairs(a));x.include=true;
        base.include=false;reject(()->pairs(a));base.include=true;
        Rectangle ref=base.bands.get(0).rect;
        p.setRoi(ref);p.setValue(120);p.fill();p.resetRoi();
        require(pairs(a).valid==2&&pairs(a).lines.get(0).reason.contains("非正"),"zero denominator");
        if(bits!=32){
            p.setf(ref.x,ref.y,dark?0:bits==8?255:65535);
            require(pairs(a).lines.get(0).reason.contains("位深"),"masked limit");
        }
        base.gridArea.x+=8;
        require(pairs(a).valid==0&&pairs(a).lines.get(5).reason.contains("错位")&&pairs(a).lines.get(5).base==null,"unaligned row");
        base.gridArea.x-=8;
        base.bands.get(2).background=new Rectangle(1,1,12,8);
        require(pairs(a).lines.get(2).reason.contains("背景取法"),"mismatched background");
        base.bands.get(2).background=null;
        x.bands.get(1).rect.x+=8;
        require(pairs(a).lines.get(2).reason.contains("偏移"),"single lane offset");
        x.bands.get(1).rect.x-=8;
        Row extra=row(a,188,5,0,0);
        require(pairs(a).lines.get(6).reason.contains("总数"),"different lane count");
        extra.gridCount=0;extra.gridArea=null;for(Band b:extra.bands)b.gridLane=0;
        require(pairs(a).ignored==1,"detector lanes paired");
        extra.include=false;
        x.gridArea.height=110;
        require(pairs(a).lines.get(5).reason.contains("重叠"),"row overlap");
    }
    public static void main(String[] args)throws Exception{
        WholeBlotContextTest.checks=0;
        Path root=Files.createTempDirectory(Paths.get(args[0]),"paired-");
        for(boolean dark:new boolean[]{true,false})for(int bit:new int[]{8,16,32})run(root,bit,dark);
        System.out.println("BlotReferenceTest OK "+WholeBlotContextTest.checks);
    }
}