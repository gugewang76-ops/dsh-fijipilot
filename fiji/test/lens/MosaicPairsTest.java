package lens;

import ij.*;
import ij.gui.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class MosaicPairsTest {
    static void components(){
        BitSet left=new BitSet(),right=new BitSet();
        left.set(1);right.set(5);
        InstanceLearner.closeExcluded(new int[]{0,1,2,2,3,3,4,4,5,6},6,new int[]{0,4,4,3,3,2,2,1,6,5},6,left,right);
        check(left.cardinality()==5&&right.cardinality()==5&&left.get(6)&&!left.get(5)&&right.get(4)&&!right.get(6),"exclusion closure");
    }
    static void replay(Analysis a,byte[] payload,Path root)throws Exception{
        Workflow f=Workflow.start(a);
        while(f.steps.get(f.steps.size()-1).key.equals("CHECK"))f.steps.remove(f.steps.size()-1);
        if(payload==null)f.add("NUCDIFF");
        else f.add("NUCDIFF "+ShapeModel.key(a)+" "+UUID.randomUUID()+" "+Base64.getEncoder().encodeToString(payload));
        f.add("MEASURE");f.validate();Path plan=root.resolve("mosaic-"+UUID.randomUUID()+".fpflow");
        f.save(plan);Analysis b=Workflow.load(plan).begin(a.src,false);
        check(b.nuclearDisagreement&&b.advisory!=null&&b.needsReview&&!b.hold.isEmpty()&&!b.hasFeedback(),"unattended comparison");
        check(PixelGuard.same(a.result.instances,b.result.instances),"auto edit");
        if(payload!=null)check(b.advisory.isEmpty(),"rejection lost");
    }
    static PointRoi points(int a,int b,int w){
        return new PointRoi(new int[]{a%w,b%w},new int[]{a/w,b/w},2);
    }
    static void real(Path root,Path sample,boolean split)throws Exception{
        ImagePlus n=IJ.openImage(sample.toString());int w=n.getWidth(),h=n.getHeight();
        ImageStack stack=new ImageStack(w,h);stack.addSlice(n.getProcessor());stack.addSlice(new ByteProcessor(w,h));
        ImagePlus im=new ImagePlus("exercise",stack);im.setDimensions(2,1,1);
        Analysis a=MosaicNucleiTest.run(im,0);
        List<BoundaryAdvisor.Hint> rows=NuclearPairs.review(a,null);
        check(rows.size()==1,"development queue "+rows.size());
        BoundaryAdvisor.Hint q=rows.get(0);
        check(q.contrast&&q.orderOnly&&q.deferred&&q.explicitPreview()&&q.limitedEvidence&&q.split==split,"unsafe selection");
        check(q.stillFits(a.result)&&!a.hasFeedback()&&q.reason.contains("同一模型"),"source");
        a.survey=new FieldSurvey(a);a.survey.checks.toggle(a.result,q.a);
        check(NuclearPairs.review(a,null).isEmpty(),"checked object offered again");a.survey=null;
        a.keep(q);
        byte[] no=InstanceLearner.feedback(null,a);a.undo();
        check(InstanceLearner.describe(no).contains("拒绝 1")&&NuclearPairs.review(a,no).isEmpty(),"veto");
        replay(a,no,root);
        Result original=a.result;q.accept(a);NuclearPairsTest.sameSupport(original,a.result,split?1:-1);
        FieldEdgesTest.verify(a);
        check(a.result.boundaryReview.get(0).contains("nuclear_sensitivity"),"origin");
        byte[] yes=InstanceLearner.feedback(null,a);
        String stats=InstanceLearner.describe(yes);
        check(stats.startsWith("分开 0 例，合并 0 例")&&stats.contains("采纳 1"),"review-only leaked "+stats);
        check(Arrays.equals(yes,InstanceLearner.feedback(yes,a)),"double vote");
        int[] ids=DenseEdit.copy(a.gray,a.p,a.result);
        BitSet locked=NuclearPairs.protect(a,ids);int i=0;
        for(int y=1;y<h&&i==0;y++)for(int x=1;x<w;x++){
            int j=y*w+x;
            if(ids[j]>0&&ids[j-1]>0&&ids[j]!=ids[j-1]&&!locked.get(ids[j])&&!locked.get(ids[j-1])){
                a.fixCount(false,points(j,j-1,w));i=j;break;
            }
        }
        check(i>0,"no independent pair");
        byte[] both=InstanceLearner.feedback(null,a);
        String mixed=InstanceLearner.describe(both);
        check(mixed.startsWith("分开 0 例，合并 1 例")&&mixed.contains("采纳 1"),"mixed learning "+mixed);
        a.undo();a.undo();
        check(PixelGuard.same(original.instances,a.result.instances)&&!a.hasFeedback(),"undo");
        if(!split){
            a.adjust(q,points(q.first[0],q.second[0],w));
            String redrawn=InstanceLearner.describe(InstanceLearner.feedback(null,a));
            check(redrawn.startsWith("分开 0 例，合并 0 例")&&redrawn.contains("改画 1"),"adjust "+redrawn);
            a.undo();
        }
        List<BoundaryAdvisor.Hint> again=NuclearPairs.review(a,yes);
        check(again.size()==1&&again.get(0).repeat&&again.get(0).deferred&&again.get(0).explicitPreview(),"repeat");
        CellAuditTest.save(Files.createTempDirectory(root,"accepted-"),a);
        System.out.println(sample.getFileName()+" OK "+q.title()+" "+mixed);
    }
    public static void main(String[] args)throws Exception{
        tests=0;Path root=Paths.get(args[0]);components();
        ImagePlus im=MosaicNucleiTest.paired(0,8,false);
        Analysis a=MosaicNucleiTest.run(im,0);
        check(NuclearPairs.supported(a)&&!NuclearPairs.supported(MosaicNucleiTest.run(im,2)),"rim");
        replay(a,null,root);
        if(args.length>1){
            real(root,Paths.get(args[1],"T088-DAPI.tif"),true);
            real(root,Paths.get(args[1],"T146-DAPI.tif"),false);
        }
        System.out.println("MosaicPairsTest OK "+tests);
    }
}
