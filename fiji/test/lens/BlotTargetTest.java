package lens;

import ij.ImagePlus;
import ij.process.ByteProcessor;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;
import static lens.WholeBlotContextTest.reject;

public final class BlotTargetTest {
    static Analysis setup(){
        ByteProcessor ip=new ByteProcessor(340,230);ip.setValue(210);ip.fill();
        Analysis a=new Analysis(new ImagePlus("rows",ip),new Settings(),true);
        for(int k=0;k<3;k++){
            Row r=new Row();r.include=true;r.reserve=k==0;a.rows.add(r);
            for(int j=0;j<6;j++){
                Band b=new Band(new Rectangle(22+j*48,35+k*36+j*2,32,12),false);
                r.bands.add(b);ip.setRoi(b.rect);ip.setValue(195-k*40);ip.fill();
            }
        }
        ip.resetRoi();return a;
    }
    static WholeBlotGrid newGrid(Analysis a,int row){
        return new WholeBlotGrid(a,new Rectangle(14,15,288,92),6,row);
    }
    static void finish(WholeBlotGrid g){
        int attempts=0;
        while(g.todo()>0&&attempts++<20){
            WholeBlotGrid.Slot s=g.slots[g.index];
            g.decide(s.unpaired?null:s.candidate);
        }
        require(g.todo()==0,"stuck");
    }
    public static void main(String[] args)throws Exception{
        Path tmp=Paths.get(args[0]);Analysis a=setup();
        WholeBlotGrid single=newGrid(a,0);single.aim(BlotTarget.Mode.FOLLOW);
        require(single.target.first==0&&!single.target.pair()&&a.rows.size()==3,"preview changed source");
        for(int j=0;j<6;j++)require(single.slots[j].guided&&single.slots[j].candidate.y==35+2*j,"wrong peak");
        reject(()->single.exclude("2"));reject(()->single.aim(BlotTarget.Mode.DOUBLET));
        finish(single);Row accepted=single.reviewed();
        require(accepted.bands.size()==6&&Double.isNaN(accepted.bands.get(0).gridScore),"unrelated SNR");
        require(a.rows.get(0).reserve&&a.rows.get(1).include,"staged");
        for(int first:new int[]{0,1}){
            Analysis v=setup();List<Row> snapshot=v.snapshot();
            WholeBlotGrid pair=newGrid(v,first);pair.exclude("3");pair.aim(BlotTarget.Mode.DOUBLET);
            WholeBlotGrid.Slot s=pair.slots[pair.index];
            require(s.guided&&pair.target.pair()&&s.candidate.height==48,"joined bounds");
            require(pair.preview(s.candidate).raw==210*45*48-32*12*70,"raw includes valley");
            reject(()->pair.decide(new Rectangle(22,35,32,12)));
            require(pair.todo()==5,"failed edit changed state");
            Rectangle draw=new Rectangle(s.candidate);draw.y-=1;draw.height+=2;
            int edited=pair.index;pair.decide(draw);finish(pair);
            Row r=pair.reviewed();require(r.doublet()&&r.excluded.get(3)&&r.bands.size()==5,"lane numbers");
            require(pair.commit()==0&&v.rows.size()==2&&!v.rows.get(1).include,"row order");
            reject(()->pair.commit());
            Row result=v.rows.get(0);result.include=true;
            require(result.bands.get(edited).edited,"manual adjustment");
            WholeBlotLearning lib=new WholeBlotLearning(v,null);
            reject(()->lib.learn(v,0));reject(()->lib.preview(v,0));
            require(BlotAudit.inspect(v).boxes==5,"ledger");
            Path dir=WholeBlotStore.export(tmp,v,"two",1,1,Collections.emptyList());
            require(Files.readAllLines(dir.resolve("lane-map.csv")).get(1).contains("doublet"),"anchor audit");
            require(Files.readAllLines(dir.resolve("bands.csv")).size()==6,"boxes");
            require(v.snapshot().get(0).doublet(),"lost mode");
            result.bands.get(0).rect.height=14;reject(()->BlotAudit.inspect(v));
            v.rows.clear();v.rows.addAll(snapshot);require(v.rows.size()==3&&v.rows.get(0).reserve&&v.rows.get(0).include,"undo");
        }
        Analysis partial=setup();partial.rows.get(0).bands.remove(1);
        partial.rows.get(0).bands.add(partial.rows.get(0).bands.get(2).copy());
        WholeBlotGrid missing=newGrid(partial,1);missing.aim(BlotTarget.Mode.DOUBLET);
        for(int i:new int[]{1,3}){
            WholeBlotGrid.Slot s=missing.slots[i];
            require(s.unpaired&&!s.suggested()&&s.priority(),"ambiguous");
            missing.index=i;reject(()->missing.decide(s.candidate));missing.decide(null);
        }
        finish(missing);require(missing.reviewed().bands.size()==4,"no imputation");
        partial.rows.get(1).bands.get(0).rect.y++;reject(()->missing.commit());
        require(partial.rows.size()==3,"stale commit");
        reject(()->newGrid(a,-1).aim(BlotTarget.Mode.DOUBLET));
        reject(()->newGrid(a,2).aim(BlotTarget.Mode.FOLLOW));
        reject(()->new WholeBlotGrid(a,new Rectangle(14,15,288,128),6,1).aim(BlotTarget.Mode.DOUBLET));
        reject(()->new WholeBlotGrid(a,new Rectangle(14,15,288,42),6,0).aim(BlotTarget.Mode.DOUBLET));
        a.rows.get(1).bands.get(1).background=new Rectangle(50,11,16,10);
        reject(()->newGrid(a,0).aim(BlotTarget.Mode.DOUBLET));
        System.out.println("BlotTargetTest OK "+WholeBlotContextTest.checks);
    }
}
