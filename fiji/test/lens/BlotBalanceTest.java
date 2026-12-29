package lens;
import ij.*;
import ij.process.*;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;
import static lens.WholeBlotContextTest.reject;

public final class BlotBalanceTest {
    static Analysis prepared(int bits,boolean dark){
        ImageProcessor p=bits==8?new ByteProcessor(180,120):bits==16?new ShortProcessor(180,120):new FloatProcessor(180,120);
        int sign=dark?-1:1;
        p.setValue(125);p.fill();
        Analysis a=new Analysis(new ImagePlus("balance",p),new Settings(),dark);
        for(int row=0;row<3;row++){
            Row r=new Row();a.rows.add(r);
            r.include=row==1;
            if(r.include){r.gridCount=2;r.gridArea=new Rectangle(10,44,140,28);}
            for(int j=0;j<2;j++){
                int y=row==0?30:row==1?50:67;
                Rectangle b=new Rectangle(20+70*j,y,43,row==1?10:14);
                Band v=new Band(b,false);if(row==1)v.gridLane=j+1;r.bands.add(v);
                p.setValue(120+(row==1?20:40)*sign);p.setRoi(b);p.fill();
                if(row==1){
                    p.setValue(112);p.setRoi(b.x,44,b.width,6);p.fill();
                    p.setValue(128);p.setRoi(b.x,60,b.width,7);p.fill();
                }
            }
        }
        p.resetRoi();return a;
    }
    static Analysis contrast(int bits,boolean dark){
        Analysis a=prepared(bits,dark);
        a.rows.remove(2);a.rows.remove(0);
        a.rows.get(0).gridArea=new Rectangle(10,38,140,40);
        ImageProcessor ip=a.plane.getProcessor();
        ip.setRoi(20,41,43,5);ip.setValue(dark?95:145);ip.fill();
        ip.setRoi(20,64,43,5);ip.setValue(dark?125:115);ip.fill();ip.resetRoi();
        return a;
    }
    static void contrastTest(int bits,boolean dark,Path out)throws Exception{
        Analysis a=contrast(bits,dark);Row row=a.rows.get(0);Band b=row.bands.get(0);
        BlotBalance c=new BlotBalance(a,0,0,null);
        require(c.upper.available()&&c.lower.available()&&c.automatic.available(),"both options");
        require(c.upper.value.net==-2150&&c.lower.value.net==10750&&c.automatic.value.net==4300,"side nets");
        require(c.current.value.upperNet==c.upper.value.net&&c.current.value.lowerNet==c.lower.value.net,"preview net");
        Path initial=WholeBlotStore.export(out,a,"paired",1,1,Collections.emptyList());
        String view=Files.readAllLines(initial.resolve("background-check.csv")).get(1);
        require(view.contains("-2150.0")&&view.contains("10750.0")&&view.contains("true"),"signed comparison");
        row.frameRisk=true;require(!new BlotBalance(a,0,0,null).upper.available(),"rule");row.frameRisk=false;
        row.gridArea.y=43;require(!new BlotBalance(a,0,0,null).upper.available(),"outside");row.gridArea.y=38;
        ImageProcessor ip=a.plane.getProcessor();
        ip.setRoi(20,41,43,5);ip.setValue(70);ip.fill();ip.resetRoi();
        BlotBalance staleContrast=c;reject(()->staleContrast.apply(staleContrast.lower));
        ip.setRoi(20,41,43,5);ip.setValue(dark?95:145);ip.fill();ip.resetRoi();
        c=new BlotBalance(a,0,0,null);
        c.apply(c.lower);
        require(!row.include&&b.reviewedSide==1&&b.background.equals(c.lower.above)&&b.lowerBackground==null,"apply");
        require(b.copy().reviewedSide==1&&b.adjust(b.rect).reviewedSide==0,"snapshot and redraw");
        row.include=true;
        BlotAudit audit=BlotAudit.inspect(a);
        require(audit.values.get(0).get(0).net==10750&&!BlotReference.problem(audit.slots.get(0)).isEmpty(),"ratio withheld");
        Path dir=WholeBlotStore.export(out,a,"side",1,1,Collections.emptyList());
        require(Files.readAllLines(dir.resolve("bands.csv")).get(1).contains("reviewed_lower"),"side source");
        b.background.x++;reject(()->BlotAudit.inspect(a));b.background.x--;
        BlotBalance x=new BlotBalance(a,0,0,null);
        require(x.current.value.notes().contains("下侧背景"),"history");
        x.apply(x.upper);require(b.reviewedSide==-1&&b.method().equals("reviewed_upper"),"negative allowed");
        b.setBackground(b.background,null);require(b.reviewedSide==0&&b.method().equals("manual"),"reset label");
        a.settings.gap=0;
        require(!new BlotBalance(a,0,0,null).lower.available(),"adjacent");
    }
    static void run(int bits,boolean dark,Path out)throws Exception{
        contrastTest(bits,dark,out);
        Analysis a=prepared(bits,dark);
        Row row=a.rows.get(1);Band first=row.bands.get(0);
        BlotBalance trial=new BlotBalance(a,1,0,new Rectangle(2,41,12,10));
        require(trial.up==6&&trial.down==7&&trial.current.value.strips.isEmpty()&&Double.isNaN(trial.current.value.net),"overlap");
        require(trial.manual.available()&&trial.manual.value.bg==125,"hand");
        reject(()->trial.pair(0));reject(()->trial.pair(50001));
        require(!trial.pair(4).available()&&trial.pair(3).above.height==3,"narrow");
        BlotBalance.Trial t=trial.pair(2);
        require(t.available()&&t.above.equals(new Rectangle(20,44,43,4))&&t.below.equals(new Rectangle(20,62,43,4)),"pair");
        require(t.value.bg==120&&t.value.net==8600&&t.value.columnNet==8600,"median and sign");
        require(first.background==null&&first.lowerBackground==null&&row.include,"read-only");
        reject(()->trial.apply(trial.current));
        trial.apply(t);reject(()->trial.apply(t));
        require(!row.include&&first.hitsBackground(t.below)&&first.hitsBackground(t.above),"state");
        require(!WholeBlotLayout.clear(a,t.below,null),"lower reserved");
        row.include=true;
        require(BlotAudit.inspect(a).blocked==1,"other lane no bg");
        Path dir=WholeBlotStore.export(out,a,"balance",1,1,Collections.emptyList());
        String s=Files.readAllLines(dir.resolve("bands.csv")).get(1);
        require(s.contains("reviewed_pair")&&s.contains("20 44 43 4 | 20 62 43 4")&&s.contains("8600.0"),"ledger");
        require(first.adjust(first.rect).lowerBackground==null,"redraw resets background");
        Band copy=row.copy().bands.get(0);
        require(copy.lowerBackground!=first.lowerBackground&&copy.lowerBackground.equals(first.lowerBackground),"history alias");
        first.lowerBackground.x++;reject(()->BlotAudit.inspect(a));first.lowerBackground.x--;
        Band neighbor=a.rows.get(2).bands.get(0);
        neighbor.rect.y=65;
        require(WholeBlotQuant.measure(a,1,0).strips.isEmpty()&&BlotAudit.inspect(a).blocked==2,"both sides fail closed");
        neighbor.rect.y=67;
        BlotBalance stale=new BlotBalance(a,1,0,null);
        BlotBalance.Trial left=stale.pair(3);neighbor.rect.y=65;
        reject(()->stale.apply(left));neighbor.rect.y=67;
        BlotBalance manual=new BlotBalance(a,1,0,new Rectangle(2,41,12,10));manual.apply(manual.manual);
        require(first.background!=null&&first.lowerBackground==null,"manual replaces both");
        require(!new BlotBalance(a,1,0,first.rect).manual.available(),"foreground as background");
        require(!new BlotBalance(a,1,0,new Rectangle(1,2,2,3)).manual.available(),"tiny");
        require(!new BlotBalance(a,0,0,null).pair(2).available(),"unmapped");
        row.frameRisk=true;require(!new BlotBalance(a,1,0,null).pair(2).available(),"frame hazard");row.frameRisk=false;
        row.gridArea=new Rectangle(22,42,120,32);
        require(!new BlotBalance(a,1,0,null).pair(2).available(),"outside row");
        row.gridArea=new Rectangle(10,44,140,28);
        BlotBalance changed=new BlotBalance(a,1,0,null);
        BlotBalance.Trial before=changed.pair(2);
        a.plane.getProcessor().setf(20,50,30);reject(()->changed.apply(before));
    }
    public static void main(String[] args)throws Exception{
        for(int bits:new int[]{8,16,32})for(boolean dark:new boolean[]{true,false})run(bits,dark,Paths.get(args[0]));
        System.out.println("BlotBalanceTest OK "+WholeBlotContextTest.checks);
    }
}
