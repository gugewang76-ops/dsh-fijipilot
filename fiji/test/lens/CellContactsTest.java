package lens;
import ij.*;
import ij.gui.*;
import java.util.*;
import static lens.ExperimentTest.*;
import static lens.BoundaryAdvisor.Hint;
import static lens.ScaleCellsTest.refusal;

public final class CellContactsTest{
    // A controlled disagreement avoids coupling the safety tests to the network.
    static void fixture(Analysis a,boolean membrane){
        SeedCells.Output x=a.cellOutput;int w=a.gray.getWidth();
        if(!membrane){
            a.cellPlan=new CellPlan(1,2,true,0,ShoreCells.METHOD);
            x.summary.put("seedAlgorithm",ShoreCells.NAME);x.bodyImage=a.gray.getProcessor();
        }
        x.summary.put("cellCentreCheck","local_disagreement");
        x.checks.clear();Arrays.fill(x.labels,0);
        x.fineLabels=new int[x.labels.length];x.coarseLabels=new int[x.labels.length];
        for(int y=49;y<73;y++)for(int u=21;u<117;u++){
            int j=y*w+u;
            if(u<69){x.labels[j]=1;x.fineLabels[j]=u<45?1:2;x.coarseLabels[j]=1;}
            if(u>=93){x.labels[j]=u<105?2:3;x.fineLabels[j]=x.labels[j]+1;x.coarseLabels[j]=2;}
        }
        for(int k=1;k<=3;k++)x.checks.add(new CellCheck(k==1?32:k==2?99:111,58,new double[17],.70+.05*k,k,null,k==2,"contact"));
        a.compute();
    }
    static Hint one(List<Hint> items,boolean split){
        for(Hint h:items)if(h.split==split)return h;
        throw new AssertionError("missing "+split+" count "+items.size());
    }
    static List<Hint> scan(Analysis a,byte[] data)throws Exception{
        InstanceLearner model=InstanceLearner.forField(data,a);
        List<Hint> all=CellContacts.positions(a,model,DenseEdit.copy(a.gray,a.p,a.result));
        VisitOrder.attach(all,model.reviews.compare(a.cellPlan.membrane?VisitPreference.MEMBRANE:VisitPreference.PROSPC));
        return all;
    }
    static void test(boolean membrane)throws Exception{
        Analysis a=MembraneTest.run(MembraneTest.scene(8,24,false),0);fixture(a,membrane);
        ImagePlus prior=a.result.instances.duplicate();
        List<Hint> items=scan(a,null);
        int type=membrane?VisitPreference.MEMBRANE:VisitPreference.PROSPC;
        check(items.size()==2,"two positions");
        for(Hint h:items){
            check(h.stillFits(a.result)&&h.deferred&&h.locationOnly()&&h.explicitPreview()&&h.guardAvailable&&!h.contrast,"preview guard");
            check(h.sample.group==type&&h.place!=null,"local history");
            refusal(()->h.accept(a));
            check(PixelGuard.same(prior,a.result.instances)&&!a.hasFeedback(),"no change");
        }
        if(membrane){
            PromptContact probe=new PromptContact(new ScalePrompt(a));
            for(Hint h:items){
                double[] z=probe.features(h);
                System.out.println("support "+h.split+" "+z[2]+" "+z[4]+" "+z[12]+" "+z[16]);
            }
            check(BoundaryAdvisor.review(a,null).size()==2,"local checks passed");
        }
        for(Hint h:BoundaryAdvisor.suggest(a,null))check(h.locationOnly(),"old workflow guard");
        Hint split=one(items,true),merge=one(items,false);
        a.keep(split);check(scan(a,null).size()==1,"keep locks");
        byte[] vote=InstanceLearner.feedback(null,a);
        check(Arrays.equals(vote,InstanceLearner.feedback(vote,a)),"deduplication");
        a.undo();
        List<Hint> next=scan(a,vote);
        check(next.size()==1&&!next.get(0).split,"keep is not a split");
        check(InstanceLearner.forField(vote,a).reviews.family()==type,"group persisted");
        a.adjust(merge,new PointRoi(new int[]{99,111},new int[]{58,58},2));
        check(a.result.rows.size()==2&&a.instanceEdits.size()==1,"confirmed merge");
        CellAudit.verify(a.gray,a.result);
        check(scan(a,null).size()==1,"do not alter manually merged cells");
        byte[] learned=InstanceLearner.feedback(vote,a);
        a.undo();
        check(PixelGuard.same(prior,a.result.instances),"merge undo");
        next=scan(a,learned);
        check(next.size()==1&&next.get(0).repeat&&next.get(0).locationOnly(),"repeated edit still manual");
        a.adjust(split,new Line(45,39,45,80));
        check(a.result.rows.size()==4,"confirmed split");
        CellAudit.verify(a.gray,a.result);
        next=scan(a,null);
        check(next.size()==1&&!next.get(0).split&&next.get(0).stillFits(a.result),"remap after split");
        byte[] after=InstanceLearner.feedback(learned,a);
        a.undo();check(PixelGuard.same(prior,a.result.instances),"split undo");
        check(InstanceLearner.forField(after,a).reviews.family()==type,"cohort");
        CellCheck.edit(a,a.cellOutput.checks.get(0),0,null);
        next=scan(a,null);
        check(next.size()==1&&!next.get(0).split&&next.get(0).a==1&&next.get(0).b==2,"renumber after removal");
        a.undo();
        CellCheck.edit(a,a.cellOutput.checks.get(2),1,null);
        next=scan(a,null);check(next.size()==1&&next.get(0).split,"manual accept protects pair");
        a.undo();
        a.cellOutput.fineLabels=null;check(scan(a,null).isEmpty(),"absent optional evidence");
    }
    public static void main(String[] args)throws Exception{
        double[] z=new double[28];z[2]=1;z[4]=.86;z[16]=.80;
        check(!CellContacts.agrees(true,true,z)&&!CellContacts.agrees(false,true,z),"suppress crossed split");
        check(CellContacts.agrees(true,false,z)&&CellContacts.agrees(false,false,z),"retain mutual overlap");
        z[4]=0;z[16]=.02;z[12]=.82;
        check(CellContacts.agrees(true,true,z)&&!CellContacts.agrees(false,false,z),"keep split only");
        test(true);test(false);System.out.println("CellContactsTest PASS "+tests);
    }
}
