package lens;
import ij.*;
import ij.process.*;
import java.util.*;
import java.nio.file.*;
import static lens.ExperimentTest.*;

/** Synthetic cutoffs and optional L4 field for round-trip interaction. */
public final class ShoreCellsTest {
    static ShoreRegions.Part part(int x,int y,int w,double confidence){
        int[] pixels=new int[144];
        for(int j=0;j<144;j++)pixels[143-j]=(y+j/12)*w+(x+j%12);
        double[] f=new double[53];f[9]=.7;f[13]=20;
        return new ShoreRegions.Part(pixels,1,1,pixels[74],f,confidence);
    }
    static CellCheck mark(int j,boolean inside,int group,boolean kept){
        double[] f=new double[17];f[0]=.01+j*.0005;f[1]=300+j;f[4]=20;
        f[7]=1;f[11]=1.5;f[14]=.6;
        if(inside)switch(group){
            case 0:f[6]=1;break;
            case 1:f[14]=.21;break;
            case 2:f[4]=0;break;
            case 3:f[11]=1.0;break;
            case 4:f[7]=2;break;
            case 5:f[7]=0;break;
        }
        double priority=inside?.22:.26;
        return new CellCheck(j,2,f,kept?1-priority:priority,kept?1:0,kept?null:new int[]{j},true,"test");
    }
    static ObjectVotes study(int group,boolean kept,boolean contradictory)throws Exception{
        ObjectVotes v=new ObjectVotes();v.shore(true);
        for(int r=0;r<7;r++){
            List<CellCheck.Edit> edits=new ArrayList<>();
            for(int j=0;j<4;j++){
                boolean inside=j<2,change=inside!=(contradictory&&r%2==0);
                CellCheck q=mark(10*r+j,inside,group,kept);
                edits.add(new CellCheck.Edit(q,kept!=change?1:0,null));
            }
            v.record(edits);v.record(edits);
            check(v.bank.size()==4*(r+1),"no duplicates");
            if(r<=3)check(!v.canTransfer(kept),"not enough independent rounds");
        }
        return v;
    }
    static void streams(){
        for(int nc=0;nc<=10;nc++)for(int nm=0;nm<=10;nm++){
            List<CellCheck> base=new ArrayList<>();
            Map<CellCheck,Double> primary=new HashMap<>(),adjusted=new HashMap<>();
            Set<CellCheck> first=new HashSet<>();BitSet empty=new BitSet();
            for(int k=0;k<nc+nm;k++){
                double rank=.13+.07*(k%5);
                boolean counted=k<nc;
                CellCheck q=new CellCheck(k,0,null,counted?1-rank:rank,counted?k+1:0,null,true,"");
                base.add(q);double s=counted?1-q.reviewRank:q.rank;
                primary.put(q,s);adjusted.put(q,counted&&k%3==1?s+.28:s);
                if(s>=.30)first.add(q);
            }
            List<CellCheck> old=CellCheck.byStream(base,primary,empty,first);
            for(CellCheck q:base)if(adjusted.get(q)>=.30)first.add(q);
            CellCheck extra=new CellCheck(18,3,null,.95,50,null,false,"");
            base.add(extra);adjusted.put(extra,.61);first.add(extra);
            List<CellCheck> after=CellCheck.byStream(base,adjusted,empty,first);
            check(new HashSet<>(after).size()==base.size()&&after.containsAll(base),"permutation");
            for(int k=0;k<old.size();k++)if(old.get(k).id==0)check(old.get(k)==after.get(k),"reserved omission");
        }
    }
    static void policy()throws Exception{
        streams();
        for(boolean kept:new boolean[]{true,false})for(int g=0;g<6;g++){
            ObjectVotes v=study(g,kept,false);
            check(v.order(kept).rule!=null&&v.order(kept).trial.helpful==7&&v.order(kept).trial.harmful==0,"evidence");
            check(v.order(kept).lines().contains("优先查看")&&v.order(kept).lines().contains("逐轮留出 7"),"report");
            check(v.adjustment(mark(179,true,g,kept))>.09&&v.adjustment(mark(179,false,g,kept))==0,"bounded lift");
            check(!v.canTransfer(!kept)&&v.adjustment(mark(179,true,g,!kept))==0,"isolation");
            v.shore(false);check(v.order(kept).rule==null,"method separation");
            ObjectVotes neither=study(g,kept,true);
            check(!neither.canTransfer(kept)&&neither.order(kept).rule==null,"conflict");
        }
    }
    static void basic()throws Exception{
        policy();
        reject(()->new CellPlan(1,1,true,0,"prospc2"));
        reject(()->new CellPlan(1,2,false,0,"prospc2"));
        reject(()->new CellPlan(1,2,true,0,"prospc20"));
        CellPlan plan=new CellPlan(1,2,true,0,"prospc2");
        check(plan.smart&&!plan.compact&&plan.label().contains("非商业")&&plan.code().equals("CELLS 1 2 true 0 prospc2"),"plan");
        Workflow f=new Workflow("IF",2,16);f.add(plan.code());f.add("CHECK");f.add("MEASURE");f.validate();
        check(f.steps.get(0).cells.method.equals("prospc2"),"method lost");
        int w=165,h=101,n=w*h;
        ShortProcessor nu=new ShortProcessor(w,h),m=new ShortProcessor(w,h);
        for(int i=0;i<n;i++){nu.set(i,i%641+7);m.set(i,i%11*300);}
        reject(()->new ShoreMap(nu,new ByteProcessor(w,h)));
        reject(()->new ShoreMap(nu,new ShortProcessor(w,h)));
        reject(()->new ShoreMap(nu,m,65));
        ImageStack st=new ImageStack(w,h);st.addSlice(nu);st.addSlice(nu.duplicate());
        ImagePlus twin=new ImagePlus("same",st);twin.setDimensions(2,1,1);
        reject(()->MethodTrialTest.run(twin,"prospc2"));
        ShoreMap full=new ShoreMap(nu,m),sliced=new ShoreMap(nu,m,96);
        check(Arrays.deepEquals(full.prob,sliced.prob),"tiles");
        Arrays.fill(full.prob[0],0);
        check(new ShoreRegions(full,new int[n]).parts().isEmpty(),"all background");
        reject(()->new ShoreRegions(full,new int[n-1]));
        List<ShoreRegions.Part> parts=Arrays.asList(part(2,8,w,.09999),part(24,8,w,.10),part(46,8,w,.44999),part(68,8,w,.45),part(90,8,w,.96),part(112,8,w,.99));
        float[] intensity=new float[n];Arrays.fill(intensity,90);
        SeedCells.Output out=new SeedCells.Output(n);Arrays.fill(out.labels,8);
        for(int i:parts.get(5).pixels)out.nuclearCore.set(i);
        ShoreCells.collect(out,full,intensity,50,12,parts,0,300);
        check(out.checks.size()==5&&out.labels[parts.get(5).position]==3,"keep threshold");
        check(out.contact==null&&!new InterfaceReview(out).active()&&"3".equals(out.summary.get("seedSupported")),"model separation");
        check("2".equals(out.summary.get("seedWithoutCore"))&&"2".equals(out.summary.get("seedUnassigned")),"no-core vs omitted");
        for(CellCheck c:out.checks){
            check(out.labels[c.x+w*c.y]==c.id&&c.features.length==17,"anchor");
            if(c.id==0)check(c.pending&&Arrays.binarySearch(c.missed,c.x+w*c.y)>=0,"pending shape");
            if(c.id==2)check(c.pending,"high support without nucleus");
            if(c.id==3)check(!c.pending,"supported");
        }
        SeedCells.Output manual=new SeedCells.Output(n);manual.nuclearCore.or(out.nuclearCore);
        ShoreCells.collect(manual,full,intensity,50,12,parts,1,300);
        check(manual.checks.size()==1&&"4".equals(manual.summary.get("proSpcFiltered")),"minimum");
    }
    static ImagePlus source(Path p,String key){
        ImagePlus x=IJ.openImage(p.resolve(key+"-DAPI.tif").toString());
        ImagePlus y=IJ.openImage(p.resolve(key+"-proSPC.tif").toString());
        ImageStack stack=new ImageStack(x.getWidth(),x.getHeight());
        stack.addSlice(x.getProcessor());stack.addSlice(y.getProcessor());
        ImagePlus pair=new ImagePlus("paired",stack);pair.setDimensions(2,1,1);return pair;
    }
    static void real(Path dir,Path root)throws Exception{
        ImagePlus im=source(dir,"Image51_L4");
        Analysis a=MethodTrialTest.run(im,"prospc2");Result base=a.result;
        check(base.rows.size()==27&&a.needsReview&&ShapeModel.key(a).contains("prospc2-n")&&PointContour.supported(a),"method");
        check(CellPlan.explain(a.cellOutput).contains("proSPC 2"),"explanation");
        CellCheck q=null;for(CellCheck j:a.cellOutput.checks)if(j.id==0){q=j;break;}
        check(q!=null&&CellCheck.point(a,new ij.gui.PointRoi(q.x,q.y))==q,"omitted anchor");
        CellCheck.edit(a,q,1,null);check(a.result.rows.size()==28,"include");
        long total=0;for(int i:q.missed)total+=a.gray.getProcessor().get(i);
        int assigned=(int)a.result.instances.getProcessor().getf(q.x,q.y);
        check(assigned>0,"missing label");
        for(int i:q.missed)if(assigned!=a.result.instances.getProcessor().getf(i))throw new AssertionError("fragmented");
        Map<String,String> row=a.result.rows.get(assigned-1);
        check(q.missed.length==Integer.parseInt(row.get("pixels"))&&total==Double.parseDouble(row.get("rawSum")),
            "added integral "+total+" vs "+row.get("rawSum")+" at "+assigned);
        byte[] vote=InstanceLearner.feedback(null,a);a.undo();
        check(InstanceLearner.describe(vote).contains("纳入 1")&&!a.hasFeedback(),"vote");
        CellCheck.edit(a,q,0,null);check(a.result.rows.size()==27,"reject");
        check(InstanceLearner.describe(InstanceLearner.feedback(null,a)).contains("排除 1"),"exclude vote");
        byte[] single=InstanceLearner.feedback(null,a);String k=ShapeModel.key(a);
        String report=InstanceLearner.report(single,k);check(report.contains("尚未计入")&&report.contains("证据不足"),"single");
        a.undo();a.saveUndo();new ShapeModel(k,UUID.randomUUID().toString(),single,true).run(a);
        check(ReviewPins.difference(a.result,a.result).contains("顺序未变")&&PixelGuard.same(base.instances,a.result.instances),"evidence only");
        a.undo();
        // The first field has no eligible two-centre disagreement after contact checks.
        check(BoundaryAdvisor.review(a,null).isEmpty(),"obsolete geometry hint");
        ImagePlus nearby=source(dir,"Image30_L2");
        Analysis b=MethodTrialTest.run(nearby,"prospc2");Result start=b.result;
        List<BoundaryAdvisor.Hint> items=BoundaryAdvisor.review(b,null);
        check(items.size()==1,"split count");BoundaryAdvisor.Hint hint=items.get(0);
        check(hint.split&&hint.deferred&&hint.limitedEvidence&&hint.orderOnly&&hint.explicitPreview()&&hint.stillFits(b.result),"guard");
        b.keep(hint);check(b.result.boundaryReview.get(0).contains("tissue_review"),"audit origin");
        byte[] no=InstanceLearner.feedback(null,b);b.undo();
        check(InstanceLearner.describe(no).contains("拒绝 1"),"refusal");
        reject(()->hint.accept(b));check(!b.hasFeedback(),"direct edit");
        PointSplit drawing=PointSplit.prepare(b,MosaicPairsTest.points(hint.first[hint.first.length/2],hint.second[hint.second.length/2],nearby.getWidth()),hint,null);
        drawing.commit(b,null);NuclearPairsTest.sameSupport(start,b.result,1);
        byte[] yes=InstanceLearner.feedback(null,b);
        String stats=InstanceLearner.describe(yes);
        check(stats.startsWith("分开 0 例，合并 0 例")&&stats.contains("改画 1"),"unsafe training "+stats);
        check(Arrays.equals(yes,InstanceLearner.feedback(yes,b)),"duplicate");b.undo();
        MethodTrial t=new MethodTrial(a);
        check(ReferenceOutline.available(t)&&MethodTrial.algorithm(t.other).equals("FP-Tissue-2")&&t.changed>0,"compare");
        MethodTrial from=new MethodTrial(t.other,true,true);
        check(PixelGuard.same(from.other.result.instances,base.instances),"round trip");
        Workflow flow=Workflow.start(a);flow.add("MEASURE");flow.validate();
        Path target=root.resolve("paired-"+UUID.randomUUID()+".fpflow");flow.save(target);
        Analysis trial=Workflow.load(target).begin(im,false);
        check(trial.needsReview&&!trial.hasFeedback()&&PixelGuard.same(trial.result.instances,base.instances),"unattended");
        check(PixelGuard.same(base.instances,a.result.instances)&&!a.hasFeedback(),"undo");
    }
    public static void main(String[] args)throws Exception{
        tests=0;basic();if(args.length>1)real(Paths.get(args[1]),Paths.get(args[0]));
        System.out.println("ShoreCellsTest OK "+tests);
    }
}
