package lens;

import ij.*;
import ij.gui.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;
import static lens.ScaleCellsTest.refusal;

public final class MembraneTest {
    static ImagePlus scene(int bits,int pitch,boolean noise){
        int w=219,h=189;
        ImageProcessor rim=bits==32?new FloatProcessor(w,h):bits==16?new ShortProcessor(w,h):new ByteProcessor(w,h);
        ImageProcessor read=rim.createProcessor(w,h);
        Random rand=new Random(3417);
        List<double[]> centres=new ArrayList<>();
        for(int v=-2;v<=2+h/pitch;v++)for(int u=-2;u<=2+w/pitch;u++)
            centres.add(new double[]{(u+(v&1)*.5+.36)*pitch+rand.nextGaussian(),(v+.55)*pitch+rand.nextGaussian()});
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double first=1e9,second=1e9;
            for(double[] c:centres){
                double dx=x-c[0],dy=y-c[1],d=dx*dx+dy*dy;
                if(d<first){second=first;first=d;}else if(d<second)second=d;
            }
            double sep=Math.sqrt(second)-Math.sqrt(first);
            int b=noise?rand.nextInt(254):(int)(12+rand.nextInt(7)+(145+rand.nextInt(40))*Math.exp(-sep*sep/(pitch*.18)));
            rim.setf(x,y,b*(bits==16?257:1));
            read.setf(x,y,bits==32?(float)(.372*(x-y)-2.19):((x*5+y)%248)*(bits==16?257:1));
        }
        ImageStack stack=new ImageStack(w,h);stack.addSlice("membrane",rim);stack.addSlice("measurement",read);
        ImagePlus im=new ImagePlus("rim",stack);im.setDimensions(2,1,1);return im;
    }
    static Analysis run(ImagePlus im,int minimum){
        Params p=new Params();p.channel=2;p.threshold="fixed";p.low=0;p.high=im.getBitDepth()==8?255:65535;
        Analysis a=new Analysis(im,p,null);new CellPlan(1,1,true,minimum,"membrane").run(a);return a;
    }
    static PointRoi firstDraft(Analysis a){
        ScalePrompt ctx=new ScalePrompt(a);
        for(CellCheck q:a.cellOutput.checks){
            if(q.id==0||q.x<22||q.y<22||q.x>=ctx.w-22||q.y>=ctx.h-22)continue;
            PointRoi roi=new PointRoi(q.x,q.y);
            try{PointContour p=PointContour.prepare(a,roi,null,null,ctx);
                if(p.target==q&&p.roi.contains(q.x,q.y))return roi;
            }catch(IllegalArgumentException skip){}
        }
        return null;
    }
    static void checkDepth(int bits,int pitch)throws Exception{
        Analysis a=run(scene(bits,pitch,false),0);
        int n=a.result.rows.size();
        System.out.println("membrane "+bits+" pitch "+pitch+" count "+n+" scale "+a.result.summary.get("membraneDetectorScale"));
        check(a.cellPlan.membrane&&a.cellPlan.single&&!a.cellPlan.compact&&a.needsReview,"review");
        check(n>0&&a.cellOutput.nuclearCore.isEmpty()&&a.result.summary.get("nucleusChannel")==null,"no invented nucleus");
        check(ScalePrompt.supported(a)&&PointContour.supported(a)&&!NuclearPairs.supported(a),"point scope");
        check("1".equals(a.result.summary.get("membraneChannel"))&&ShapeModel.key(a).startsWith("if-membrane1-m1-b1-c2-"),"bank");
        check(CellContacts.active(a)&&a.cellOutput.fineLabels!=null&&a.cellOutput.coarseLabels!=null,"auxiliary maps");
        CellAudit.verify(a.gray,a.result);
        if(bits==32)FloatCellsTest.audit(a);
        ImagePlus before=a.result.instances.duplicate();
        PointRoi p=firstDraft(a);
        check(p!=null&&PixelGuard.same(before,a.result.instances)&&!a.hasFeedback(),"point draft is inert");
        CellCheck q=CellCheck.point(a,p);
        CellCheck.edit(a,q,1,null);
        check(NuclearPairs.protect(a,DenseEdit.copy(a.gray,a.p,a.result)).get((int)a.result.instances.getProcessor().getf(q.x,q.y)),"explicit lock");
        byte[] bytes=InstanceLearner.feedback(null,a);
        a.undo();check(PixelGuard.same(before,a.result.instances)&&!a.hasFeedback(),"undo");
        ShapeModel bank=new ShapeModel(ShapeModel.key(a),UUID.randomUUID().toString(),bytes,true);
        bank.run(a);check(PixelGuard.same(before,a.result.instances),"ordering");
        for(BoundaryAdvisor.Hint h:BoundaryAdvisor.review(a,bytes))
            check(h.deferred&&h.locationOnly()&&h.limitedEvidence&&h.sample.group==VisitPreference.MEMBRANE,"manual only");
        check(PixelGuard.same(before,a.result.instances)&&a.needsReview,"unchanged");
    }
    static void auditBlank(Path root)throws Exception{
        Workflow f=new Workflow("IF",2,16);f.add("CELLS 1 1 true 0 membrane");f.add("CHECK");f.add("MEASURE");f.validate();
        Analysis a=f.begin(scene(16,24,true),false);
        check(a.needsReview&&a.position==2&&a.stages.isEmpty(),"automatic write");f.advance(a,false);
        check(CellAudit.undecided(a.result.summary)&&"0".equals(a.result.summary.get("count")),"empty labels");
        CellAudit.verify(a.gray,a.result);
        Map<String,String> stage=a.stages.get(0);
        check("".equals(stage.get("count"))&&"".equals(stage.get("cellArea"))&&"".equals(stage.get("positivePercent"))
            &&!stage.get("mean").isEmpty()&&"unresolved".equals(stage.get("membraneCountStatus")),"unsafe stage");
        Path batch=Files.createTempDirectory(root,"rim-");
        Store.export(batch,"noise",a.gray,a.p,a.regions,a.result,a.events);
        Analysis b=run(scene(16,24,false),0);
        Store.export(batch,"cells",b.gray,b.p,b.regions,b.result,b.events);
        try(java.io.BufferedReader csv=Files.newBufferedReader(batch.resolve("summary.csv"))){
            List<String> columns=Store.readLine(csv),one=Store.readLine(csv),two=Store.readLine(csv);
            for(String key:new String[]{"count","positivePixels","positivePercent","cellMean","cellArea","imageEdgeCount"}){
                int col=columns.indexOf(key);
                check(one.get(col).isEmpty()&&two.get(col).equals(b.result.summary.get(key)),"blank export "+key);
            }
            check(one.get(columns.indexOf("mean")).equals(a.result.summary.get("mean")),"measured value");
        }
        check(Files.size(batch.resolve("FijiPilot.xlsx"))>500,"workbook");
        try(java.io.BufferedReader csv=Files.newBufferedReader(batch.resolve("Sample-noise/workflow.csv"))){
            List<String> cols=Store.readLine(csv);
            check(Store.readLine(csv).get(cols.indexOf("count")).isEmpty(),"workflow csv");
        }
        Map<String,String> m=new LinkedHashMap<>(a.result.summary);
        m.put("count","1");m.put("cellMean","0");check("0".equals(CellAudit.report(m).get("cellMean")),"real zero");
        m.put("count","0");m.put("seedAlgorithm","FP-Mosaic-1");check(!CellAudit.undecided(m),"foreign model");
    }
    static void field(Path root)throws Exception{
        auditBlank(root);
        refusal(()->new CellPlan(1,2,true,0,"membrane"));
        refusal(()->new CellPlan(1,1,false,0,"membrane"));
        refusal(()->new CellPlan(1,1,true,-1,"membrane"));
        refusal(()->new CellPlan(1,1,true,0,"membrane1"));
        for(int type:new int[]{ij.io.FileInfo.RGB48,ij.io.FileInfo.RGB48_PLANAR}){
            ImagePlus source=scene(16,24,false);
            ij.io.FileInfo original=new ij.io.FileInfo();original.fileType=type;
            source.setFileInfo(original);check(PixelGuard.rgb(source),"RGB metadata");
            refusal(()->run(source,0));
        }
        Analysis noise=run(scene(16,24,true),0);
        check(noise.result.rows.isEmpty()&&"abstained".equals(noise.cellOutput.summary.get("membraneStructureCheck"))&&!ScalePrompt.supported(noise),"noise");
        Analysis limited=run(scene(8,24,false),1000000);
        check(limited.result.rows.isEmpty()&&CellAudit.undecided(limited.result.summary),"area bound");
        for(int bits:new int[]{8,16,32})checkDepth(bits,24);
        checkDepth(8,13);
        Workflow f=new Workflow("IF",2,8);f.add("CELLS 1 1 true 0 membrane");f.add("TRIAGE");f.add("MEASURE");
        Path path=root.resolve("membrane.fpflow");f.save(path);
        Analysis replay=Workflow.load(path).begin(scene(8,24,false),false);
        check(replay.needsReview&&replay.position==2&&replay.advisory!=null&&replay.cellPlan.membrane,"barrier");
        replay.src.getStack().getProcessor(1).set(120,244);
        refusal(()->PixelGuard.check(replay));
    }
    public static void main(String[] args)throws Exception{
        field(Paths.get(args[0]));
        System.out.println("MembraneTest PASS "+tests);
    }
}
