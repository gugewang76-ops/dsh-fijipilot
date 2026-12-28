package lens;

import ij.ImagePlus;
import ij.ImageStack;
import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.process.ByteProcessor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CancellationException;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Headless checks for workflow replay, manual barriers and exported stage snapshots. */
public final class WorkflowReplayTest {
    private static int checks;
    private static final int W=96,H=80;
    private interface Attempt { void run() throws Exception; }
    private static void ok(boolean value,String label){
        if(!value)throw new AssertionError(label);
        checks++;
    }
    private static void rejects(Attempt run,String label)throws Exception{
        try{run.run();}
        catch(IllegalArgumentException|IOException expected){checks++;return;}
        throw new AssertionError("invalid operation accepted: "+label);
    }
    private static void close(double actual,double expected,String label){
        ok(Math.abs(actual-expected)<1e-7,label+": "+actual+" != "+expected);
    }
    private static double read(Map<String,String> values,String key){
        return Double.parseDouble(values.get(key));
    }
    private static Workflow flow(String... steps){
        Workflow f=new Workflow("IF",1,8);
        for(String s:steps)f.add(s);
        return f;
    }
    private static ImagePlus scene(int seed){
        Random random=new Random(seed);
        ByteProcessor target=new ByteProcessor(W,H),marker=new ByteProcessor(W,H);
        int shift=seed%4;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            boolean first=x>=13+shift && x<25+shift && y>=14 && y<26;
            boolean second=x>=58 && x<70 && y>=45 && y<57;
            target.set(x,y,(first?150:second?190:20)+random.nextInt(7));
            marker.set(x,y,(first?120:second?225:10)+random.nextInt(7));
        }
        ImageStack stack=new ImageStack(W,H);stack.addSlice(target);stack.addSlice(marker);
        ImagePlus src=new ImagePlus("private-image-"+seed,stack);
        src.setDimensions(2,1,1);
        return src;
    }
    private static void malformed(Path root)throws Exception{
        String header=Workflow.MAGIC+" IF 1 8\n";
        Path file=root.resolve("invalid.fpflow");
        for(String text:new String[]{"",header,header+"UNKNOWN",header+"shrink",header+"MANUAL\nFULL\nfill",
            header+"WB false 6 2 8 5 2 true",header+"THRESH fixed 100 256",header+"THRESH fixed -1 15",
            header+"THRESH fixed 250 220",header+"THRESH fixed NaN 200",header+"THRESH otsu 40 41",
            header+"FILTER 4 yes false true",header+"FILTER -3 false false true",header+"AUTO -1",
            header+"MANUAL ignored",header+"VISION broken",header+"INSIDE "+new VisionRecipe(1,8,50,1,true,new CorrectionModel()).code(),
            header+"VISION "+new VisionRecipe(1,16,50,1,true,new CorrectionModel()).code(),
            header+"FULL\n\nMEASURE",header+"FULL\n"+String.join("\n",java.util.Collections.nCopies(100,"CHECK")),
            "old IF 1 8\nFULL",Workflow.MAGIC+" IF 0 16\nFULL",Workflow.MAGIC+" IF 1 24\nFULL",
            Workflow.MAGIC+" WB 1 16\nCHECK",Workflow.MAGIC+" WB 1 16\nWB false 0 2 42 18 2 true"}){
            Files.write(file,text.getBytes(UTF_8));
            rejects(()->Workflow.load(file),"invalid workflow file "+text.substring(0,Math.min(55,text.length())));
        }
        Files.write(file,new byte[Workflow.MAX+1]);
        rejects(()->Workflow.load(file),"oversized");
        rejects(()->Workflow.load(root),"directory");
        rejects(()->flow().code(),"empty program");
        rejects(()->new Workflow("WB",1,16).add("FULL"),"IF action in WB");
        rejects(()->new Workflow("IF",1,16).copy().add("WB false 1 1 10 6 2 true"),"WB in IF");
        rejects(()->new Workflow("IF",1,16).add("THRESH fixed 10 65536"),"16-bit range");
        rejects(()->flow("FULL").begin(Samples.make(false,7),false),"wrong input bit depth");
        rejects(()->flow("AUTO 3").begin(scene(0),false),"missing structure channel");
        Workflow full=flow("FULL");
        for(int k=1;k<Workflow.LIMIT;k++)full.add("CHECK");
        rejects(()->full.add("MEASURE"),"in-memory step limit");
    }
    private static String[] csv(String line){
        String text=line.replace("\ufeff","");
        return text.substring(1,text.length()-1).split("\",\"",-1);
    }
    private static void export(Path root,Analysis a,String name)throws Exception{
        Path dir=root.resolve(name);
        Store.export(dir,name,a.gray,a.p,a.regions,a.result,a.events);
        Path sample=dir.resolve("Sample-"+name);
        List<String> lines=Files.readAllLines(sample.resolve("workflow.csv"),UTF_8);
        ok(lines.size()==a.stages.size()+1,"stage CSV count");
        List<String> keys=Arrays.asList(csv(lines.get(0)));
        for(int i=0;i<a.stages.size();i++){
            String[] values=csv(lines.get(i+1));
            ok(values.length==keys.size(),"stage CSV alignment");
            for(String key:new String[]{"step","roiPixels","positivePixels","structureChannel","learningRounds"}){
                if(keys.contains(key)){
                    String expected=a.stages.get(i).getOrDefault(key,"");
                    ok(values[keys.indexOf(key)].equals(expected),"CSV value "+key+" row "+i);
                }
            }
        }
        String events=new String(Files.readAllBytes(sample.resolve("events.txt")),UTF_8);
        ok(events.contains("流程读数"),"stage log not exported");
    }

    private static void manual(Path root)throws Exception{
        Workflow f=flow("THRESH fixed 100 255","MANUAL","BG","MEASURE","shrink","MEASURE",
                        "THRESH review","CHECK","FILTER 3 false false true","NOBG","FULL","MEASURE");
        Path path=root.resolve("manual.fpflow");
        f.save(path);
        rejects(()->f.save(path),"overwriting workflow");
        Workflow loaded=Workflow.load(path);
        ok(loaded.code().equals(f.code()),"workflow persistence");
        Files.write(path,f.code().replace("\n","\r\n").getBytes(UTF_8));
        ok(Workflow.load(path).code().equals(f.code()),"CRLF roundtrip");
        ImagePlus src=scene(0);
        Analysis a=loaded.begin(src,false);
        ok(a.position==2 && !a.hold.isEmpty() && a.regions.isEmpty(),"manual target barrier");
        rejects(()->loaded.advance(a,false),"resume without target");
        a.capture(0,new Roi(10,10,25,25));a.remeasure();
        loaded.advance(a,false);
        ok(a.position==3 && a.p.background && !a.hold.isEmpty(),"background barrier");
        rejects(()->loaded.advance(a,false),"resume without background");
        a.capture(1,new Roi(0,0,6,6));a.compute();
        Workflow recorded=Workflow.start(a);
        ok(recorded.code().contains("\nMANUAL\nBG\n") && !recorded.code().contains("private-image"),"manual step recording");
        Analysis trial=recorded.begin(scene(3),false);
        ok(trial.regions.isEmpty() && trial.p.region.equals("manual") && !trial.hold.isEmpty(),"old target leaked into next image");
        loaded.advance(a,false);
        ok(a.position==7 && !a.hold.isEmpty() && a.p.threshold.equals("review"),"threshold review barrier");
        close(a.p.low,Engine.otsu(a.gray,a.regions.get(0)),"Otsu in revised region");
        ok(a.stages.size()==2,"initial stage count");
        close(read(a.stages.get(0),"step"),4,"first stage index");
        close(read(a.stages.get(0),"roiPixels"),625,"first area");
        close(read(a.stages.get(0),"positivePixels"),144,"first foreground");
        close(read(a.stages.get(1),"step"),6,"second stage index");
        close(read(a.stages.get(1),"roiPixels"),529,"eroded area");
        rejects(()->loaded.copy().advance(a,false),"switched workflow");
        a.p.threshold="fixed";a.p.low=175;a.p.high=255;a.remeasure();
        loaded.advance(a,false);
        ok(a.position==8 && !a.hold.isEmpty(),"explicit check barrier");
        Analysis copy=a.fork();loaded.advance(copy,false);
        ok(a.position==8 && a.stages.size()==2 && !a.regions.isEmpty(),"fork isolated from source");
        loaded.advance(a,false);
        ok(a.hold.isEmpty() && a.position==12 && !a.p.background && a.regions.isEmpty(),"full workflow completed");
        ok(a.stages.size()==3 && a.result.stages.size()==3 && a.p.excludeEdge,"stage list and filter");
        close(read(a.stages.get(2),"roiPixels"),W*H,"last area");
        close(read(a.stages.get(2),"positivePixels"),144,"manual threshold lost");
        close(read(a.stages.get(0),"roiPixels"),625,"earlier readout changed");
        ok(a.stages.equals(copy.stages),"resume replay not deterministic");
        loaded.advance(a,false);
        ok(a.stages.size()==3,"duplicate final measurement");
        export(root,a,"manual");
        Workflow one=flow("FULL","THRESH fixed 100 255","MEASURE");
        Analysis step=one.begin(src,true);
        ok(step.position==1 && !step.hold.isEmpty(),"single first step");
        one.advance(step,true);
        ok(step.position==2 && !step.hold.isEmpty(),"single next");
        one.advance(step,true);
        ok(step.position==3 && step.hold.isEmpty() && step.stages.size()==1,"single last step");
    }

    private static void morphology()throws Exception{
        Segments s=new Segments(20,20);
        BitSet square=s.pixels(new Roi(3,3,7,7)),ring=(BitSet)square.clone();
        ring.clear(6*20+6);
        BitSet pair=(BitSet)ring.clone();pair.set(16*20+16);
        ok(s.pixels(s.contour(pair)).equals(pair),"contour holes and islands");
        ok(s.morph(ring,"fill").equals(square),"fill holes");
        ok(s.morph(pair,"largest").equals(ring),"largest component");
        ok(s.morph(square,"shrink").cardinality()==25,"erosion");
        ok(s.morph(square,"expand").cardinality()==77,"dilation");
        ok(s.morph(square,"open").cardinality()==45,"opening");
        ok(s.morph(ring,"close").equals(square),"closing");
        ok(pair.cardinality()==49 && square.cardinality()==49,"morph must preserve original");
        rejects(()->s.morph(pair,"bad"),"unsupported morphology");
        rejects(()->s.contour(new BitSet()),"empty contour");
        rejects(()->s.pixels(new Roi(16,16,7,7)),"outside");
        rejects(()->s.passing(new float[5],40),"score shape");
        float[] score=new float[400];
        for(int i=pair.nextSetBit(0);i>=0;i=pair.nextSetBit(i+1))score[i]=0.5f;
        VisionRecipe rule=new VisionRecipe(1,8,50,2,true,new CorrectionModel());
        ok(s.segment(score,rule,null,null).equals(square),"size, cutoff, fill");
        ok(s.segment(score,rule,ring,null).equals(ring),"fill escaped scope");
        BitSet hit=s.seeds(new PointRoi(16,16));
        VisionRecipe single=new VisionRecipe(1,8,50,1,false,new CorrectionModel());
        ok(s.segment(score,single,null,hit).equals(hit),"point-selected object");
        ok(s.segment(score,single,null,s.seeds(new Roi(3,3,2,2))).equals(ring),"region-selected object");
        Segments tiny=new Segments(3,3);
        BitSet diagonal=new BitSet(9);
        diagonal.set(0);diagonal.set(4);
        ok(tiny.components(diagonal,2,null,false,false).cardinality()==2,"8-connected foreground");
        diagonal.flip(0,9);
        BitSet filled=tiny.morph(diagonal,"fill");
        ok(filled.get(4) && !filled.get(0),"4-connected holes");
        Segments big=new Segments(96,80);BitSet giant=new BitSet(7680);giant.set(0,7680);
        ok(big.morph(giant,"largest").equals(giant),"component queue growth");
        Thread.currentThread().interrupt();
        try{
            s.morph(square,"expand");throw new AssertionError("cancellation ignored");
        }catch(CancellationException expected){checks++;}
        finally{Thread.interrupted();}
    }

    private static void vision(Path root)throws Exception{
        ImagePlus train=scene(0),source=scene(1);
        byte[] original=(byte[])source.getProcessor().getPixelsCopy();
        ImagePlus marker=Engine.plane(train,2);
        CorrectionModel learned=new CorrectionModel().update(marker,VisionRecipe.predict(marker),
                  new Roi(16,16,6,6),new Roi(60,47,6,6));
        VisionRecipe originalRule=new VisionRecipe(2,8,50,4,true,learned);
        Path model=root.resolve("feedback.fpmodel");
        originalRule.save(model);
        rejects(()->originalRule.save(model),"overwrite vision model");
        rejects(()->VisionRecipe.read(model,10),"model size limit");
        VisionRecipe rule=VisionRecipe.decode(VisionRecipe.read(model,1100000));
        ok(rule.fits(2,8) && !rule.fits(1,8) && !rule.fits(2,16),"channel/depth binding");
        ok(rule.code().equals(originalRule.code()) && rule.model.rounds()==1,"model persistence");
        ok(!rule.code().contains("private-image"),"image title in model");
        VisionRecipe initial=new VisionRecipe(1,8,50,1,false,new CorrectionModel());
        ok(VisionRecipe.decode(initial.code()).model.rounds()==0,"base model persistence");
        String prefix=VisionRecipe.VERSION+"|";
        for(String bad:new String[]{null,"",prefix+"0|8|50|4|1|-",prefix+"1|24|50|4|1|-",prefix+"1|8|0|4|1|-",
            prefix+"1|8|100|4|1|-",prefix+"1|8|50|0|1|-",prefix+"1|8|50|4|true|-",
            prefix+"1|8|50|4|1|-|bad",prefix+"1|8|50|4|1|bad",rule.code().substring(0,rule.code().length()-2)}){
            rejects(()->VisionRecipe.decode(bad),"malformed model");
        }
        Analysis one=new Analysis(Engine.plane(source,1),new Params(),null);
        rejects(()->rule.source(one),"vision channel missing");
        Analysis wrong=new Analysis(Samples.make(false,0),new Params(),null);
        rejects(()->rule.source(wrong),"vision bit depth mismatch");
        Workflow all=flow("THRESH fixed 100 255","VISION "+rule.code(),"MEASURE","CHECK","FULL","MEASURE");
        Path file=root.resolve("vision.fpflow");all.save(file);
        Workflow loaded=Workflow.load(file);
        ok(loaded.code().equals(all.code()),"embedded model in workflow");
        Analysis a=loaded.begin(source,false);
        ok(a.position==4 && !a.hold.isEmpty() && a.needsReview && a.vision!=null && !a.visionScoped,"visual checkpoint");
        ok(a.p.channel==1 && a.vision.channel==2 && a.vision.model.rounds()==1,"source and measurement channel");
        ok(a.regions.get(0).contains(18,18),"missing target in vision mask");
        ok(a.stages.size()==1 && "2".equals(a.stages.get(0).get("structureChannel")) &&
           "1".equals(a.stages.get(0).get("learningRounds")),"stage provenance");
        Workflow recorded=Workflow.start(a);
        ok(recorded.code().contains("VISION "+rule.code()) && recorded.code().contains("\nCHECK\n"),"record vision scheme");
        loaded.advance(a,false);
        ok(a.vision==null && a.stages.size()==2 && a.regions.isEmpty(),"clear vision on full");
        ok(!a.stages.get(1).containsKey("learningRounds"),"stale provenance");
        export(root,a,"vision");
        Workflow local=flow("THRESH fixed 100 255","MANUAL","INSIDE "+rule.code(),"CHECK","MEASURE");
        Analysis part=local.begin(source,false);
        Roi box=new Roi(12,12,9,20);
        part.capture(0,box);part.remeasure();local.advance(part,false);
        ok(part.position==4 && part.visionScoped && !part.hold.isEmpty(),"inside checkpoint");
        Segments frame=new Segments(W,H);
        BitSet actual=frame.pixels(part.regions.get(0));
        ok(actual.get(18*W+18),"inside missing expected pixels");
        actual.andNot(frame.pixels(box));ok(actual.isEmpty(),"vision escaped manual region");
        Workflow scoped=Workflow.start(part);
        ok(scoped.code().contains("\nMANUAL\nINSIDE "+rule.code()),"scoped workflow recording");
        Analysis replay=scoped.begin(scene(2),false);
        ok(!replay.hold.isEmpty() && replay.regions.isEmpty(),"scoped region copied to next image");
        local.advance(part,false);
        ok(part.stages.size()==1 && part.hold.isEmpty(),"resume inside measurement");
        Analysis auto=flow("THRESH fixed 100 255","AUTO 2","MEASURE").begin(source,false);
        ok(auto.p.region.equals("auto") && auto.p.structureChannel==2 && !auto.regions.isEmpty(),"structure channel");
        ok(Arrays.equals(original,(byte[])source.getProcessor().getPixels()),"source was modified");
    }

    private static void western(Path root)throws Exception{
        Params p=new Params();p.mode="WB";
        Analysis example=new Analysis(Samples.make(true,1),p,null);
        Workflow initial=Workflow.start(example);
        initial.add("CHECK");initial.add("WB false 6 2 42 18 5 true");initial.add("MEASURE");
        Path file=root.resolve("layout.fpflow");initial.save(file);
        Workflow f=Workflow.load(file);
        Analysis a=f.begin(Samples.make(true,2),false);
        ok(a.wb() && a.position==2 && !a.hold.isEmpty(),"WB checkpoint");
        a.capture(0,a.regions.get(0));a.compute();
        ok(a.locked.contains(0),"WB lock not set");
        f.advance(a,false);
        ok(a.locked.isEmpty() && a.p.boxW==42 && a.p.boxH==18 && a.p.gap==5 && a.regions.size()==24,"WB new layout");
        ok(a.result.rows.size()==6 && a.stages.size()==1 && a.hold.isEmpty(),"WB result");
        export(root,a,"western");
    }

    public static void main(String[] args)throws Exception{
        Path base=args.length>0?Paths.get(args[0]):Paths.get(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(base);
        Path root=Files.createTempDirectory(base,"workflow-replay-");
        malformed(root);morphology();manual(root);vision(root);western(root);
        System.out.println("WorkflowReplayTest OK: "+checks+" checks in "+root);
    }
}
