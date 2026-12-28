package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import static lens.ExperimentTest.*;

public final class CellReviewTest{
    static Analysis scene()throws Exception{
        ImagePlus image=pair();
        Params params=new Params();params.channel=3;params.low=0;params.high=65535;params.threshold="fixed";
        Analysis a=new Analysis(image,params,null);
        new CellPlan(1,2,true,0,"auto-tissue").run(a);
        SeedCells.Output o=new SeedCells.Output(144*100);
        o.nuclearImage=a.cellOutput.nuclearImage;o.bodyImage=a.cellOutput.bodyImage;
        ArrayList<Integer> missed=new ArrayList<>();
        for(int y=0;y<100;y++)for(int x=0;x<144;x++){
            double l=Math.hypot(x-38,y-48),r=Math.hypot(x-85,y-48);
            if(l<12)o.labels[y*144+x]=1;
            if(r<10)missed.add(y*144+x);
        }
        o.summary.put("seedAlgorithm","FP-Tissue-2");o.summary.put("seedNuclei","2");o.summary.put("seedSupported","1");
        double[] raw=new double[17];raw[0]=.51;raw[1]=420;
        o.checks.add(new CellCheck(38,48,raw,.43,1,null,true,"已计入"));
        raw[0]=.95;raw[1]=300;
        o.checks.add(new CellCheck(85,48,raw,.32,0,missed.stream().mapToInt(k->k).toArray(),true,"可能漏检"));
        a.attach(a.cellPlan,o,null,"");a.compute();return a;
    }
    static void verify(Analysis a){
        ImageProcessor raw=a.gray.getProcessor(),ids=a.result.instances.getProcessor();
        int n=a.result.rows.size();long[] area=new long[n+1],sum=new long[n+1];
        for(int i=0;i<raw.getPixelCount();i++){
            int j=(int)ids.getf(i);area[j]++;sum[j]+=raw.get(i);
        }
        for(int j=1;j<=n;j++){
            Map<String,String> row=a.result.rows.get(j-1);
            check(sum[j]==Long.parseLong(row.get("rawSum"))&&area[j]==Long.parseLong(row.get("pixels")),"source remeasure");
        }
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        Analysis a=scene();
        check(a.result.rows.size()==1&&a.result.suspects.size()==2,"preflight");
        CellCheck left=a.cellOutput.checks.get(0),right=a.cellOutput.checks.get(1);
        ObjectVotes states=new ObjectVotes();
        CellCheck mirror=new CellCheck(38,48,new double[17],.31,0,new int[]{0},true,"未计入");
        CellCheck similar=new CellCheck(39,48,new double[17],.42,1,null,true,"已计入");
        states.add(new CellCheck.Edit(similar,1,null));
        check(states.adjustment(similar)<0&&states.adjustment(mirror)==0,"confirmation transferred to omitted");
        states.add(new CellCheck.Edit(mirror,1,mirror.missed));
        check(states.bank.size()==2&&states.adjustment(mirror)>0&&states.adjustment(similar)<0,"state collision");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        states.write(new DataOutputStream(bytes));
        ObjectVotes roundtrip=new ObjectVotes();
        roundtrip.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(roundtrip.adjustment(similar)==states.adjustment(similar)&&roundtrip.adjustment(mirror)==states.adjustment(mirror),"states lost");
        byte[] legacy=bytes.toByteArray();legacy[4]=legacy[4+77]=1;
        ObjectVotes ignored=new ObjectVotes();
        ignored.read(new DataInputStream(new ByteArrayInputStream(legacy)));
        check(!ignored.active()&&ignored.adjustment(mirror)==0&&ignored.summary().contains("不参与"),"legacy guessed");
        legacy[4]=12;
        reject(()->new ObjectVotes().read(new DataInputStream(new ByteArrayInputStream(legacy))));
        List<CellCheck> picks=CellCheck.interleave(Arrays.asList(left,left,mirror,left,left,right,left,left));
        check(picks.size()==8&&picks.get(2)==mirror&&picks.get(6)==right,"omitted items lost");
        check(CellCheck.point(a,new PointRoi(84,51))==right,"selected omitted footprint");
        int[] initial=a.cellOutput.labels.clone();
        CellCheck.edit(a,right,1,null);
        check(a.result.rows.size()==2&&a.result.suspects.size()==1,"recover missed");
        verify(a);
        check("user_included".equals(a.result.rows.get(1).get("cellReview")),"source label");
        check(CellCheck.lookup(a,0)==left,"next");
        reject(()->CellCheck.edit(a,right,0,null));
        reject(()->CellCheck.edit(a,left,2,new Roi(24,28,85,44)));
        reject(()->CellCheck.edit(a,left,2,new Roi(1,2,8,5)));
        check(a.result.rows.size()==2&&a.history.size()==1,"atomic reject");
        CellCheck.edit(a,left,2,new PolygonRoi(new int[]{26,36,54,44},new int[]{50,36,49,61},4,Roi.POLYGON));
        check(a.result.rows.size()==2&&a.result.suspects.isEmpty(),"redraw");
        verify(a);
        check(Arrays.equals(a.cellOutput.labels,initial),"immutable automatic labels");
        byte[] p=InstanceLearner.feedback(null,a);
        check(InstanceLearner.describe(p).contains("纳入 1，改画 1，排除 0"),"save choices");
        check(Arrays.equals(p,InstanceLearner.feedback(p,a)),"no double learning");
        reject(()->InstanceLearner.describe(Arrays.copyOf(p,p.length-1)));
        Analysis b=scene();new ShapeModel(ShapeModel.key(a),UUID.randomUUID().toString(),p).run(b);
        check(b.result.rows.size()==1&&"personal".equals(b.result.summary.get("cellPriority")),"ranking only");
        check(InstanceLearner.forField(p,b).objects.adjustment(right)>0,"positive missed");
        check(InstanceLearner.forField(p,b).objects.adjustment(left)>0,"redraw priority");
        check(b.result.rows.get(0).containsKey("cellReview"),"review column through preview");
        Analysis ordered=scene();
        ShapeModel order=new ShapeModel(ShapeModel.key(ordered),UUID.randomUUID().toString(),p,true);
        String rawSum=ordered.result.rows.get(0).get("rawSum");
        order.run(ordered);
        check(ordered.result.rows.size()==1&&"personal".equals(ordered.result.summary.get("cellPriority")),"rank-only");
        check(rawSum.equals(ordered.result.rows.get(0).get("rawSum")),"rank changed intensity");
        check(!ordered.result.summary.containsKey("learnedSplits")&&ordered.result.summary.containsKey("reviewVersion"),"rank became edits");
        check(!new ReviewGate(ordered,2,3,false).message.contains("次分开"),"incorrect preview state");
        CellCheck.edit(ordered,ordered.cellOutput.checks.get(1),1,null);
        check(ordered.result.rows.size()==2,"edit after rank-only");
        ordered.undo();check(ordered.instanceModel.ordering&&ordered.result.rows.size()==1,"undo restored order");
        Workflow frozen=Workflow.start(ordered);
        check(frozen.code().contains("\nRANK ")&&!frozen.code().contains("SHAPE"),"frozen ordering");
        frozen.steps.remove(frozen.steps.size()-1);
        reject(frozen::validate);
        frozen.add("TRIAGE");frozen.add("MEASURE");frozen.validate();
        Workflow.Step barrier=frozen.steps.get(frozen.steps.size()-2);
        Workflow.execute(ordered,barrier);check(ordered.advisory!=null&&ordered.result.rows.size()==1,"reused rank-only");
        frozen.add("TRIAGE");reject(frozen::validate);
        a.undo();check(a.result.rows.size()==2&&a.result.suspects.size()==1,"redraw undo");
        a.undo();check(a.result.rows.size()==1&&a.cellEdits.isEmpty()&&!a.hasFeedback(),"inclusion undo");
        CellCheck.edit(a,left,0,null);check(a.result.rows.isEmpty(),"exclude");
        CellCheck.edit(a,right,0,null);
        check(a.result.suspects.isEmpty()&&a.result.rows.isEmpty(),"exclude uncounted");
        byte[] reject=InstanceLearner.feedback(p,a);
        check(InstanceLearner.describe(reject).contains("排除 2"),"override");
        check(InstanceLearner.forField(reject,a).objects.adjustment(right)<0,"rejected omitted candidate deprioritized");
        check(InstanceLearner.forField(reject,a).objects.adjustment(left)>0,"rejected included candidate flagged");
        a.resetCounts();
        check(a.result.rows.size()==1&&!a.hasFeedback(),"reset");
        CellCheck.edit(a,null,3,new OvalRoi(110,17,14,17));verify(a);
        check(a.result.rows.size()==2,"manual add");
        reject(()->InstanceLearner.feedback(null,a));
        reject(()->CellCheck.edit(a,null,3,new Roi(107,14,30,25)));
        reject(()->CellCheck.edit(a,null,3,new ShapeRoi(new Roi(1,1,3,5)).or(new ShapeRoi(new Roi(119,80,8,5)))));
        check(a.fork().result.rows.size()==2,"fork");
        Analysis c=scene();CellCheck.resume(c,a.cellEdits);c.compute();verify(c);
        check(c.result.rows.size()==2,"resume");
        Workflow w=new Workflow("IF",3,16);w.add("CELLS 1 2 true 0 auto-tissue");w.add("CHECK");w.add("MEASURE");
        check(w.begin(pair(),false).cellPlan.smart,"workflow");
        check(!w.code().contains("85 48"),"no pixels or locations");
        reject(()->new CellPlan(1,2,false,0,"auto"));
        reject(()->new CellPlan(1,2,true,0,"auto fake"));
        Analysis cover=scene();
        CellCheck alt=cover.cellOutput.checks.get(1);
        CellCheck.edit(cover,null,3,new OvalRoi(75,38,21,21));
        check(cover.result.rows.size()==2&&cover.result.suspects.size()==1&&"0".equals(cover.result.summary.get("possibleMisses")),"deduplicate hand drawn missed object");
        reject(()->CellCheck.edit(cover,alt,0,null));
        reject(()->InstanceLearner.feedback(null,cover));
        cover.undo();
        check(cover.result.suspects.size()==2&&"1".equals(cover.result.summary.get("possibleMisses")),"undo restores missed object");
        CellCheck.edit(cover,null,3,new Roi(76,47,4,5));
        check(cover.result.suspects.size()==2,"partial overlap still available for redrawing");
        reject(()->CellCheck.edit(cover,alt,1,null));
        verify(cover);
        System.out.println("CellReviewTest PASS "+tests);
    }
}
