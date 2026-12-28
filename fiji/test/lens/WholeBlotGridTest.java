package lens;
import ij.ImagePlus;
import ij.process.ShortProcessor;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** The detector proposes locations only. The reference is deliberately independent of its boxes. */
public class WholeBlotGridTest {
    static void checkThat(boolean ok){if(!ok)throw new AssertionError();}
    static void rejected(Runnable job){
        try{job.run();throw new AssertionError("invalid edit accepted");}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        double baseline=0,column=0;int measured=0;
        for(boolean dark:new boolean[]{true,false})for(int value:new int[]{100,200,400,800}){
            int dir=dark?-1:1;
            ShortProcessor p=new ShortProcessor(240,120);
            for(int x=0;x<240;x++)for(int y=0;y<120;y++){
                // Asymmetric, vertically correlated shading over 25% of each ROI + linear vertical drift.
                int b=20000+y+(x%60<15?dir*100:0);
                p.set(x,y,b+(y>=50&&y<70&&x>=60&&x<180?dir*value:0));
            }
            ImagePlus im=new ImagePlus("test",p);
            Analysis a=new Analysis(im,new Settings(),dark);
            Row row=new Row();a.rows.add(row);
            for(int i=0;i<4;i++)row.bands.add(new Band(new Rectangle(60*i,50,60,20),false));
            for(int i=0;i<4;i++){
                WholeBlotQuant.Item m=WholeBlotQuant.measure(a,0,i);
                double target=i==1||i==2?1200.*value:0;
                if(target>0){
                    baseline+=Math.abs(m.net-target)/target;
                    column+=Math.abs(m.columnNet-target)/target;
                    measured++;
                }
                checkThat(Math.abs(m.columnNet-target)<1e-8);
                if(i==0)checkThat(m.net!=0);
            }
            row.bands.get(0).background=new Rectangle(0,5,60,20);
            checkThat(Double.isNaN(WholeBlotQuant.measure(a,0,0).columnNet));
            row.bands.get(0).background=null;
            a.rows.clear();
            WholeBlotGrid g=new WholeBlotGrid(a,new Rectangle(0,0,240,120),4,-1);
            checkThat(!g.slots[0].signal&&g.slots[1].signal&&g.slots[2].signal&&!g.slots[3].signal);
            checkThat(g.index==1&&g.todo()==4);rejected(()->g.reviewed());
            rejected(()->g.decide(new Rectangle(127,44,3,5)));
            Rectangle box=new Rectangle(g.slots[1].candidate);box.translate(1,0);
            g.decide(box);checkThat(g.index==2);
            rejected(()->g.decide(new Rectangle(110,44,50,8)));
            g.decide(g.slots[2].candidate);g.decide(null);g.decide(null);
            Row accepted=g.reviewed();checkThat(a.rows.isEmpty());
            checkThat(accepted.gridCount==4&&accepted.bands.size()==2&&accepted.bands.get(0).gridLane==2);
            Band edited=accepted.copy().bands.get(0);
            checkThat(edited.edited&&edited.detected.equals(g.slots[1].candidate)&&edited.rect.equals(box));
            a.rows.add(accepted);checkThat(a.snapshot().get(0).bands.get(1).gridLane==3);
            WholeBlotLearning.Counts learned=new WholeBlotLearning(a,null).learn(a,0);
            checkThat(learned.changed==1);
            if(dark&&value==100){
                accepted.include=true;
                Path base=Files.createTempDirectory(Paths.get(args.length==0?System.getProperty("user.home"):args[0]),"wb-grid-");
                Path root=WholeBlotStore.export(base,a,"test",1,1,Collections.singletonList("review"));
                List<String> csv=Files.readAllLines(root.resolve("bands.csv"));
                checkThat(csv.size()==3&&csv.get(0).contains("loadedLaneCount")&&csv.get(0).contains("columnNet"));
            }
        }
        checkThat(baseline>0&&column==0);
        System.out.printf(Locale.ROOT,"WholeBlotGridTest OK. known %d MAPE %.6f -> %.6f%n",measured,baseline/measured,column/measured);
    }
}
