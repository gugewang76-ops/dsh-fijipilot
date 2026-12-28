package lens;
import ij.gui.Roi;
import java.awt.Rectangle;
import java.nio.file.*;

/** Package only genuine plans inferred from two synthetic images, replay on a third. */
public final class DemoRules {
    public static void main(String[] args)throws Exception{
        Path out=Paths.get(args[0],"示例模板");
        Files.createDirectory(out);
        ij.ImagePlus im=Engine.plane(VisualDemo.make(22),1);
        float[] score=VisionRecipe.predict(im);
        CorrectionModel learned=new CorrectionModel().update(im,score,null,new ij.gui.OvalRoi(242,36,48,48));
        VisionRecipe v=new VisionRecipe(1,16,50,6,false,learned);
        v.save(out.resolve("Demo-C1.fpmodel"));
        Workflow flow=new Workflow("IF",2,16);
        flow.add("VISION "+v.code());flow.add("CHECK");flow.add("close");flow.add("THRESH otsu");
        flow.add("FILTER 3 false false false");flow.add("MEASURE");flow.add("FILTER 25 false false false");flow.add("MEASURE");
        flow.save(out.resolve("Demo-C1-C2.fpflow"));
        Workflow reload=Workflow.load(out.resolve("Demo-C1-C2.fpflow"));
        Analysis held=reload.begin(VisualDemo.make(23),false);
        if(held.position!=2||held.regions.get(0).contains(266,60))throw new AssertionError("Visual model transfer");
        reload.advance(held,false);
        if(held.stages.size()!=2||held.position!=8)throw new AssertionError("Workflow steps");
        System.out.println("PASS corrected demo flow: "+held.stages.get(0).get("count")+" then "+held.stages.get(1).get("count"));
        Workflow nuclear=new Workflow("IF",1,8);
        nuclear.add("VISION "+new VisionRecipe(1,8,50,6,false,new CorrectionModel(),true).code());
        nuclear.add("THRESH fixed 0 255");nuclear.add("FILTER 6 false false false");nuclear.add("CHECK");nuclear.add("MEASURE");
        nuclear.save(out.resolve("IF-实图核区.fpflow"));
        Workflow touching=new Workflow("IF",1,16);
        touching.add("FULL");touching.add("THRESH li");touching.add("FILTER 40 false true false true");touching.add("CHECK");touching.add("MEASURE");
        touching.save(out.resolve("IF-粘连核-16bit.fpflow"));
        for(int mode:new int[]{3,4}){
            Workflow smart=new Workflow("IF",1,8);
            smart.add("VISION "+new VisionRecipe(1,8,50,6,false,new CorrectionModel(),mode).code());
            smart.add("THRESH fixed 0 255");smart.add("FILTER 6 false false false");smart.add("CHECK");smart.add("MEASURE");
            smart.save(out.resolve(mode==3?"IF-自动核区.fpflow":"IF-自动整细胞.fpflow"));
        }
        Workflow dense=new Workflow("IF",1,16);
        dense.add("FULL");dense.add("THRESH otsu");dense.add("FILTER 40 false true false true true");dense.add("CHECK");dense.add("MEASURE");
        dense.save(out.resolve("IF-密集核-Otsu.fpflow"));
        Workflow wbFlow=new Workflow("WB",1,16);
        wbFlow.add("WB false 6 2 48 20 3 true");wbFlow.add("CHECK");wbFlow.add("MEASURE");
        wbFlow.save(out.resolve("Demo-WB.fpflow"));
        for(boolean wb:new boolean[]{false,true}){
            Params start=new Params();start.review="all";start.mode=wb?"WB":"IF";
            if(!wb)start.minArea=120;
            Teacher teacher=new Teacher();
            for(int seed:new int[]{8,10}){
                Analysis demo=new Analysis(Samples.make(wb,seed),start,null);
                if(wb&&seed==8){
                    Roi r=(Roi)demo.regions.get(0).clone();Rectangle b=r.getBounds();
                    r.setLocation(b.x+1,b.y);demo.capture(0,r);demo.compute();
                }
                demo.requireReady();teacher.add(demo);
            }
            Teacher.Plan plan=new Teacher.Plan(teacher.samples);
            Path file=out.resolve(wb?"WB-6-lanes.properties":"IF-Otsu-120px2.properties");
            Teacher.save(file,plan,plan.p,true);
            Analysis replay=new Analysis(Samples.make(wb,7),Store.loadTemplate(file),null);
            replay.requireReady();
            if(replay.result.rows.size()!=(wb?6:21)||!replay.locked.isEmpty()||!replay.p.review.equals("all"))
                throw new AssertionError("replay "+file);
            if(!wb&&(replay.p.low!=13122||!replay.p.threshold.equals("otsu")))throw new AssertionError("dynamic IF");
            System.out.println("PASS learned "+file.getFileName()+" | "+replay.result.rows.size()+" rows on held-out example");
        }
    }
}
