package lens;

import ij.*;
import ij.gui.*;
import ij.process.*;
import java.nio.file.*;
import java.math.BigDecimal;
import java.util.*;
import static lens.ExperimentTest.*;
import static lens.PairTest.eq;

/** Fixed/automatic thresholds on raw pixels, independent of the LUT and detector. */
public final class FloatPairTest {
    static ImagePlus field(float[] a,float[] b){
        FloatProcessor x=new FloatProcessor(10,10),y=new FloatProcessor(10,10);
        Arrays.fill((float[])x.getPixels(),-2.5f);Arrays.fill((float[])y.getPixels(),.25f);
        for(int i=0;i<4;i++){x.setf(3+i,4,a[i]);y.setf(3+i,4,b[i]);}
        x.setf(0,Float.MAX_VALUE);x.setf(1,.25f);x.setf(2,-Float.MAX_VALUE);
        y.setf(0,-Float.MAX_VALUE);y.setf(1,-.5f);y.setf(2,Float.MAX_VALUE);
        x.setMinAndMax(20,40);y.setMinAndMax(1000,4000);
        ImageStack stack=new ImageStack(10,10);stack.addSlice(x);stack.addSlice(y);
        ImagePlus im=new ImagePlus("raw pair",stack);im.setDimensions(2,1,1);return im;
    }
    static Analysis area(float[] a,float[] b){
        Params p=new Params();p.threshold="fixed";p.low=-5;p.high=5;p.minArea=0;
        Analysis t=new Analysis(field(a,b),p,null);
        t.capture(0,new Roi(3,4,4,1));t.capture(1,new Roi(0,0,3,1));t.compute();return t;
    }
    static void original(Path root)throws Exception{
        float[] a={-1f,-.5f,0,.5f},b={2,1.5f,1,.5f};
        Analysis t=area(a,b);PairPlan.set(t,"2 -5e-1 1.25 50",true);
        check(t.p.expectedBits==32&&t.second.image.getBitDepth()==32&&t.result.rows.size()==1,"raw regions");
        Map<String,String> m=t.result.summary;
        for(Map<String,String> row:Arrays.asList(m,t.result.rows.get(0))){
            eq(row,"SumB",5);eq(row,"MeanB",1.25);eq(row,"CTCFB",5+2./3);
            eq(row,"CorrectedMeanB",1.25+1./6);
            eq(row,"Pearson",-1);eq(row,"TM2",.6);
            eq(row,"APercent",75);eq(row,"BPercent",50);eq(row,"BothPercent",25);
            eq(row,"BothPixels",1);eq(row,"MinimumB",.5);eq(row,"PeakB",2);
            check(row.get("pairClippedB").isEmpty()&&row.get("pairTM1").isEmpty(),"negative and unknown saturation");
        }
        eq(m,"LowA",-.5);eq(m,"LowB",1.25);eq(m,"BackgroundB",-1./6);eq(m,"CountBoth",1);
        check(m.get("pairCeilingObjectsB").isEmpty()&&m.get("pairIntensitySource").equals("raw_float32")&&
            Double.parseDouble(m.get("backgroundMean"))==.25/3,"background compensation");
        ImageProcessor mask=t.result.pairMask.getProcessor();
        check(mask.get(3,4)==3&&mask.get(4,4)==4&&mask.get(5,4)==2&&mask.get(0)==0,"actual classes");
        check(t.result.rows.get(0).get("pairClass").equals("AB"),"object denominator");
        Path properties=root.resolve("fp-pair.properties");
        Store.saveTemplate(properties,t.p);check(Store.loadTemplate(properties).pair.equals(t.p.pair),"fixed template");
        Store.export(root.resolve("paired"),"sample",t.gray,t.p,t.regions,t.result,t.events);
        for(String algorithm:new String[]{"otsu","li","triangle"}){
            PairPlan.set(t,"2 "+algorithm+" "+algorithm+" 20",true);
            check(t.result.pairMask!=null&&t.result.rows.size()==1,"auto "+algorithm);
            double lo=Double.parseDouble(t.result.summary.get("pairLowA"));
            check(lo>-1&&lo<=.5,"raw scale");
            t.undo();check(t.p.pair.equals("2 -5e-1 1.25 50"),"undo");
        }
        for(String invalid:new String[]{"-Infinity","1e-300","4E38","-5e-90","NaN","1,0","0xFF","2+2","..","-","++1"}){
            Result prior=t.result;reject(()->PairPlan.set(t,"2 "+invalid+" 0 15",true));
            check(t.result==prior,"invalid value accepted");
        }
        reject(()->new Workflow("IF",1,8).add("PAIR 2 .5 0 5"));
        reject(()->new Workflow("IF",1,16).add("PAIR 2 -1 5 5"));
        Analysis v=area(b,new float[]{0,.7f,.5f,1});
        PairPlan.set(v,"2 1.0 .7 0",false);
        eq(v.result.summary,"BPercent",50);
        check(Double.parseDouble(v.result.summary.get("pairLowB"))==(double).7f,"float boundary");
        Analysis signed=area(b,new float[]{4,-.5f,.25f,.25f});
        PairPlan.set(signed,"2 1 0 10",false);
        eq(signed.result.summary,"TM1",.7);
        check(signed.result.summary.get("pairTM2").isEmpty(),"positive sum with negative sample");
        Analysis flat=area(a,new float[]{-3,-3,-3,-3});
        PairPlan.set(flat,"2 li otsu 50",false);check(flat.result.pairMask==null,"undefined levels");
        eq(flat.result.summary,"PeakB",-3);
        PairPlan.set(flat,"2 -1 -3 25",false);eq(flat.result.summary,"BPercent",100);
        check(flat.result.summary.get("pairPearson").isEmpty(),"no false correlation");
        Analysis bad=area(a,new float[]{1,Float.NaN,0,1});reject(()->PairPlan.set(bad,"2 0 1 0",true));
        check(bad.second==null&&bad.p.pair.isEmpty(),"no leaking invalid preview");
        Analysis missing=area(a,b);missing.src.getStack().getProcessor(2).setf(1,Float.POSITIVE_INFINITY);
        reject(()->PairPlan.set(missing,"2 0 1 0",true));
    }
    static void cells(Path root)throws Exception{
        Analysis t=FloatCellsTest.run(FloatCellsTest.adapt(pair(),true),3,"classic");
        PairPlan.set(t,"1 0 .02 5",true);
        ImageProcessor labels=t.result.instances.getProcessor();
        for(int j=1;j<=t.result.rows.size();j++){
            Map<String,String> row=t.result.rows.get(j-1);int n=0,m=0;
            BigDecimal[] sums=new BigDecimal[4];Arrays.fill(sums,BigDecimal.ZERO);
            for(int k=0;k<labels.getPixelCount();k++)if(labels.getf(k)==j){
                boolean core=t.cellOutput.nuclearCore.get(k);int ix=core?0:2;
                sums[ix]=sums[ix].add(new BigDecimal((double)t.gray.getProcessor().getf(k)));
                sums[ix+1]=sums[ix+1].add(new BigDecimal((double)t.second.image.getProcessor().getf(k)));
                if(core)n++;else m++;
            }
            check(n>0&&m>0,"fixture core and rest");
            for(int r=0;r<4;r++){
                String key="pair"+(r<2?"Core":"Rest")+"Mean"+(r%2==0?"A":"B");
                check(sums[r].doubleValue()/(r<2?n:m)==Double.parseDouble(row.get(key)),key);
            }
        }
        FloatCellsTest.audit(t);
        Workflow flow=Workflow.start(t);flow.add("MEASURE");flow.validate();
        Path file=root.resolve("paired-levels.fpflow");flow.save(file);
        Analysis replay=Workflow.load(file).begin(FloatCellsTest.adapt(pair(),true),false);
        check(t.result.rows.equals(replay.result.rows)&&replay.needsReview,"paired flow");
        ImagePlus bad=FloatCellsTest.adapt(pair(),true);
        bad.getStack().getProcessor(2).setf(11,11,Float.NaN);
        reject(()->Workflow.load(file).begin(bad,false));
    }
    public static void main(String[] args)throws Exception{
        tests=0;Path root=Files.createTempDirectory(Paths.get(args[0]),"twofloat-");
        original(root);cells(root);
        System.out.println("FloatPairTest OK "+tests);
    }
}
