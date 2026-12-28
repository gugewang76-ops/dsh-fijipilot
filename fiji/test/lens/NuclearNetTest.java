package lens;
import ij.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
public final class NuclearNetTest {
    static int count;
    static void check(boolean b,String msg){count++;if(!b)throw new AssertionError(msg);}
    static void reject(Runnable f){
        try{f.run();throw new AssertionError("Expected rejection");}catch(IllegalArgumentException expected){count++;}
    }
    public static void main(String[] args)throws Exception{
        float[] v=new float[26];float[] w=NuclearNet.weights();
        for(int i=0;i<=1;i++){
            Arrays.fill(v,i);
            float score=NuclearNet.score(w,v,new float[16],new float[8]);
            check(Math.abs(score-(i==0?6.204843e-05:.9968731))<1e-6,"NumPy reference");
        }
        ImagePlus flat=new ImagePlus("flat",new FloatProcessor(9,17));
        check(Arrays.equals(NuclearNet.predict(flat),new float[9*17]),"flat");
        flat.getProcessor().setf(122,Float.NaN);reject(()->NuclearNet.predict(flat));
        reject(()->NuclearNet.predict(new ImagePlus("rgb",new ColorProcessor(8,3))));
        VisionRecipe generic=VisionRecipe.decode("FP-BrightNet-1|1|16|50|6|0|-");
        check(!generic.nuclear&&generic.modelId().equals(VisionRecipe.VERSION),"historic model id");
        VisionRecipe m=new VisionRecipe(1,16,50,6,false,new CorrectionModel(),true);
        check(VisionRecipe.decode(m.code()).nuclear,"nuclear recipe");
        reject(()->VisionRecipe.decode(m.code().replace("FP-Nuclear-1","FP-Unknown")));
        reject(()->new Workflow.Step("FILTER 6 false false false true"));
        check(!new Workflow.Step("FILTER 6 false true false").p.splitTouching,"historic workflow");
        Params p=new Params();p.splitTouching=true;p.watershed=true;
        check(new Workflow.Step(Workflow.filter(p)).p.splitTouching,"new workflow");
        Path root=Paths.get(args[0]),file=root.resolve("new.properties"),old=root.resolve("old.properties");
        Store.saveTemplate(file,p);
        check(Store.loadTemplate(file).splitTouching,"template switch");
        List<String> lines=Files.readAllLines(file);lines.removeIf(s->s.startsWith("splitTouching="));
        Files.write(old,lines);check(!Store.loadTemplate(old).splitTouching,"historic rules");
        Workflow f=new Workflow("IF",1,16);f.add("VISION "+m.code());f.add("THRESH fixed 0 65535");
        f.add("FILTER 6 false true false true");f.add("MEASURE");
        ImagePlus im=Samples.make(false,7);
        Analysis a=f.begin(im,false);
        check(a.vision.nuclear&&m.modelId().equals(a.result.summary.get("visionSource")),"model provenance");
        check(a.result.instances!=null&&!a.result.rows.isEmpty(),"instance labels");
        Path batch=root.resolve("instance-export");
        Store.export(batch,"check",a.gray,a.p,a.regions,a.result,a.events);
        ImagePlus labels=IJ.openImage(batch.resolve("Sample-check/instances.tif").toString());
        check(labels!=null&&labels.getBitDepth()==16,"label raster");
        int[] seen=new int[a.result.rows.size()+1];boolean same=true;
        for(int i=0;i<labels.getProcessor().getPixelCount();i++){
            int id=labels.getProcessor().get(i);seen[id]++;
            same&=(id>0)==(a.result.mask.getProcessor().get(i)!=0);
        }
        check(same,"binary consistency");
        for(Map<String,String> row:a.result.rows)check(seen[Integer.parseInt(row.get("id"))]==Integer.parseInt(row.get("pixels")),"ID matches table");
        System.out.println("PASS NuclearNetTest "+count);
    }
}
