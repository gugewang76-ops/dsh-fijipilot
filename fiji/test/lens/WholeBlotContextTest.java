package lens;
import ij.ImagePlus;
import ij.process.ByteProcessor;
import java.awt.Rectangle;
import java.util.*;
import java.nio.file.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
public class WholeBlotContextTest {
    static int checks;
    static void require(boolean ok,String msg){if(!ok)throw new AssertionError(msg);checks++;}
    static void reject(Runnable action){
        try{action.run();throw new AssertionError("expected refusal");}
        catch(IllegalArgumentException expected){checks++;}
    }
    public static void main(String[] args)throws Exception{
        for(boolean dark:new boolean[]{false,true}){
            ByteProcessor ip=new ByteProcessor(150,29);
            int[] strengths={0,35,2,42,0};
            for(int x=0;x<150;x++)for(int y=0;y<29;y++){
                int v=(y>=12&&y<17)?strengths[x/30]:0;
                ip.set(x,y,120+(dark?-v:v));
            }
            Analysis owner=new Analysis(new ImagePlus("row",ip),new Settings(),dark);
            Rectangle whole=new Rectangle(0,0,150,29);
            WholeBlotGrid g=new WholeBlotGrid(owner,whole,5,-1);
            require(g.slots[2].weak&&!g.slots[2].signal,"uncertain proposal separated");
            ImagePlus cast=new ImagePlus("as-float",ip.convertToFloatProcessor());
            WholeBlotGrid copy=new WholeBlotGrid(new Analysis(cast,new Settings(),dark),whole,5,-1);
            for(int k=0;k<5;k++)require(copy.slots[k].snr==g.slots[k].snr,"integer float transfer");
            cast.getProcessor().multiply(.001);
            WholeBlotGrid continuous=new WholeBlotGrid(new Analysis(cast,new Settings(),dark),whole,5,-1);
            require(continuous.slots[2].signal,"preserve sub-unit continuous contrast");
            require(!g.slots[0].suggested()&&!g.slots[4].suggested(),"empty edges");
            reject(()->g.exclude("0"));reject(()->g.exclude("2,6"));reject(()->g.exclude("2-x"));
            reject(()->g.exclude("1,2,3,4,5"));
            require(g.todo()==5,"invalid exclusion should be atomic");
            g.exclude("1， 5");
            require(g.todo()==3&&g.index==1,"explicit mask");
            g.priorityNext();require(g.index==2,"next uncertainty");
            Rectangle proposed=g.slots[2].candidate;
            WholeBlotQuant.Item m=g.preview(proposed);
            require(Double.isNaN(m.net)&&m.localNet==2*5*proposed.width,"known narrow-row area");
            require(m.localStrips.size()==2&&m.localStrips.stream().allMatch(whole::contains),"bounded strips");
            require(owner.rows.size()==0&&g.todo()==3,"trial is read-only");
            g.decide(proposed);
            g.decide(g.slots[g.index].candidate);
            g.decide(g.slots[g.index].candidate);
            require(g.todo()==0&&g.kept()==3,"excluded lanes skipped");
            g.index=0;reject(()->g.decide(g.slots[0].candidate));
            Row row=g.reviewed();owner.rows.add(row);row.include=true;
            require(row.excluded.get(1)&&row.excluded.get(5)&&row.bands.get(1).weakProposal,"review lineage");
            require(owner.snapshot().get(0).excluded.cardinality()==2&&owner.snapshot().get(0).bands.get(1).weakProposal,"undo lineage");
            for(int i=0;i<3;i++){
                WholeBlotQuant.Item q=WholeBlotQuant.measure(owner,0,i);
                require(q.localNet==5*strengths[i+1]*q.band.rect.width,"quantified original");
            }
            Path parent=Files.createTempDirectory(Paths.get(args.length==0?System.getProperty("user.home"):args[0]),"context-");
            Path root=WholeBlotStore.export(parent,owner,"test",1,1,Collections.singletonList("context"));
            List<String> csv=Files.readAllLines(root.resolve("bands.csv"));
            require(csv.size()==4&&csv.get(0).contains("localNet")&&csv.get(2).contains("同行弱峰"),"export");
            row.bands.get(1).background=new Rectangle(0,0,14,5);
            require(Double.isNaN(WholeBlotQuant.measure(owner,0,1).localNet),"respect manual background");
            row.bands.get(1).background=null;
            row.bands.add(new Band(new Rectangle(proposed),false));
            require(Double.isNaN(WholeBlotQuant.measure(owner,0,1).localNet),"reject overlaps");
            require(ip.get(63,13)==120+(dark?-2:2),"pixels unchanged");
        }
        System.out.println("WholeBlotContextTest passed "+checks+" checks");
    }
}
