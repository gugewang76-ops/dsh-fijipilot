package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;
public final class PairTest {
    static void eq(Map<String,String> row,String key,double value){
        String v=row.get("pair"+key);
        check(v!=null&&!v.isEmpty()&&Math.abs(value-Double.parseDouble(v))<1e-8,key+" = "+v+" instead of "+value);
    }
    static ImagePlus fixture(boolean constant,int mult){
        ImageStack stack=new ImageStack(10,10);
        ByteProcessor x=new ByteProcessor(10,10),y=new ByteProcessor(10,10);
        for(int i=0;i<100;i++){x.set(i,2);y.set(i,5);}
        for(int i=0;i<4;i++){x.set(3+i,4,10+i*10);y.set(3+i,4,constant?0:mult*(40-i*10));}
        stack.addSlice(x);stack.addSlice(y);
        ImagePlus im=new ImagePlus("two",stack);im.setDimensions(2,1,1);
        im.getCalibration().setUnit("um");im.getCalibration().pixelWidth=.5;im.getCalibration().pixelHeight=.8;
        return im;
    }
    static Analysis area(boolean constant){
        Params p=new Params();p.physical=true;p.threshold="fixed";p.low=1;p.high=255;p.minArea=0;
        Analysis a=new Analysis(fixture(constant,1),p,null);
        a.capture(0,new Roi(3,4,4,1));a.capture(1,new Roi(0,0,3,3));a.compute();return a;
    }
    static void known(Path root)throws Exception{
        Analysis t=area(false);
        String old=t.result.summary.get("positivePixels");
        PairPlan.set(t,"2 25 25 50",true);
        Result r=t.result;
        check(t.p.channel==1&&r.pairIds==null&&r.rows.size()==1&&"4".equals(old),"ordinary analysis changed");
        Map<String,String> m=r.summary;
        for(Map<String,String> row:Arrays.asList(m,r.rows.get(0))){
            eq(row,"SumB",100);eq(row,"MeanB",25);eq(row,"CTCFB",80);eq(row,"CorrectedMeanB",20);
            eq(row,"Pearson",-1);eq(row,"TM1",.3);eq(row,"TM2",.3);
            eq(row,"APercent",50);eq(row,"BPercent",50);eq(row,"BothPercent",0);
        }
        eq(m,"CountBoth",1);check("AB".equals(r.rows.get(0).get("pairClass")),"object and pixel denominators confused");
        eq(m,"BackgroundB",5);
        check(r.pairMask.getProcessor().get(3,4)==3&&r.pairMask.getProcessor().get(6,4)==2&&r.pairMask.getProcessor().get(0)==0,"class key");
        PairPlan.set(t,"2 20 20 80",true);
        m=t.result.summary;eq(m,"BothArea",.8);eq(m,"BothPercent",50);eq(m,"CountBoth",0);eq(m,"TM1",.6);
        check("neither".equals(t.result.rows.get(0).get("pairClass")),"fraction respected");
        t.undo();check("2 25 25 50".equals(t.p.pair),"undo levels");eq(t.result.summary,"BothPixels",0);
        t.src.getStack().getProcessor(2).set(3,4,1);
        t.compute();eq(t.result.summary,"SumB",100);
        Analysis copy=t.fork();eq(copy.result.summary,"SumB",100);
        Path rules=root.resolve("rules.properties");
        Store.saveTemplate(rules,t.p);check(Store.loadTemplate(rules).pair.equals(t.p.pair),"rules lost");
        Store.export(root.resolve("output"),"two",t.gray,t.p,t.regions,t.result,t.events);
        Path classes;
        try(java.util.stream.Stream<Path> files=Files.walk(root)){
            classes=files.filter(p->p.getFileName().toString().equals("pair-classes.tif")).findFirst().get();
        }
        ImagePlus labels=IJ.openImage(classes.toString());
        check(labels.getProcessor().get(3,4)==3&&labels.getProcessor().get(0)==0,"class TIFF");
        check(Files.readAllLines(root.resolve("output/measurements.csv")).get(0).contains("pairTM1"),"missing columns");
        t.undo();check(t.p.pair.isEmpty()&&t.second==null&&t.result.pairMask==null,"remove plane on undo");
        t.src.getStack().getProcessor(1).set(3,4,17);reject(()->PairPlan.set(t,"2 25 25 50",true));
    }
    static void edge()throws Exception{
        Analysis t=area(true);
        PairPlan.set(t,"2 otsu otsu 5",true);
        check(t.result.pairMask==null&&t.result.warnings.toString().contains("恒定"),"constant warning");
        for(String k:new String[]{"Pearson","LowB","TM1","TM2","CountBoth","BothPercent"})
            check(t.result.summary.get("pair"+k).isEmpty(),"undefined value became zero "+k);
        PairPlan.set(t,"2 2 3 0",true);
        eq(t.result.summary,"BothPercent",0);eq(t.result.summary,"TM1",0);
        check(t.result.summary.get("pairTM2").isEmpty()&&!t.result.rows.get(0).containsKey("pairClass"),"sum zero or accidental classification");
        check(t.result.summary.get("pairCountA").isEmpty(),"cutoff not provided");
        ImagePlus blank=fixture(false,1);
        for(String invalid:new String[]{"2 1 0 0","2 1 1 -4","3 1 1 0","1 1 1 0","2 ??? 1 0","2 1 1 NaN","2 1 1 101","2 2 256 2","2 otsu 1 0 extra"}){
            String before=t.p.pair;Result r=t.result;
            reject(()->PairPlan.set(t,invalid,true));check(before.equals(t.p.pair)&&r==t.result,"failed edit changed data");
        }
        Params p=new Params();p.mode="WB";p.pair="2 1 1 0";reject(p::validate);
        p.mode="IF";p.expectedBits=32;reject(p::validate);
        p.expectedBits=8;
        reject(()->new Analysis(new ImagePlus("no second",blank.getProcessor()),p,null));
        reject(()->new Workflow("IF",1,8).add("PAIR 1 10 1 0"));
        reject(()->new Workflow("WB",1,16).add("PAIR 2 10 1 0"));
    }
    static void cells(Path root)throws Exception{
        Workflow flow=new Workflow("IF",3,16);
        flow.add("CELLS 1 2 true 0");flow.add("PAIR 1 51 100 10");flow.add("CHECK");flow.add("MEASURE");
        Analysis a=flow.begin(pair(),false);
        check(a.result.rows.size()==2&&a.position==3,"paired cell pause");
        long total=0;
        for(Map<String,String> row:a.result.rows){
            int id=Integer.parseInt(row.get("id")),inside=0,outside=0;long rawCore=0,rawRest=0;
            for(int j=0;j<a.gray.getProcessor().getPixelCount();j++)if(a.result.instances.getProcessor().getf(j)==id){
                int value=a.src.getStack().getProcessor(1).get(j);
                if(a.cellOutput.nuclearCore.get(j)){inside++;rawCore+=value;}else{outside++;rawRest+=value;}
            }
            eq(row,"CorePixels",inside);eq(row,"CoreMeanB",rawCore/(double)inside);eq(row,"RestMeanB",rawRest/(double)outside);
            check(inside>0&&outside>0&&rawCore/(double)inside>rawRest/(double)outside,"core support");
            total+=Long.parseLong(row.get("pairSumB"));
        }
        a.fixCount(false,new PointRoi(new int[]{48,88},new int[]{48,48},2));
        eq(a.result.rows.get(0),"SumB",total);
        a.undo();
        a.fixCount(true,new Line(48,8,48,85));
        long again=0;
        for(Map<String,String> row:a.result.rows)again+=Long.parseLong(row.get("pairSumB"));
        check(a.result.rows.size()==3&&again==total,"split lost secondary intensity");
        a.undo();flow.advance(a,false);
        check(a.stages.get(0).get("pairTM2").equals(a.result.summary.get("pairTM2")),"workflow summary");
        Workflow f=Workflow.start(a);f.add("MEASURE");
        Path file=root.resolve("associated.fpflow");f.save(file);
        Analysis b=Workflow.load(file).begin(pair(),false);
        check(b.p.pair.equals(a.p.pair)&&a.result.rows.equals(b.result.rows),"workflow replay differs");
        Analysis c=CellReviewTest.scene();
        PairPlan.set(c,"2 12 60 10",true);
        CellCheck.edit(c,c.cellOutput.checks.get(1),1,null);
        check(c.result.rows.size()==2&&c.result.rows.get(1).containsKey("pairSumB"),"missing recovered cell");
        c.undo();check(c.result.rows.size()==1&&c.result.rows.get(0).containsKey("pairSumB"),"stale recovery");
    }
    static void adaptive(){
        Analysis a=area(false);
        a.p.background=false;a.p.region="full";a.regions.clear();a.locked.clear();a.compute();
        PairPlan.set(a,"2 triangle otsu 0",true);
        Workflow f=Workflow.start(a);f.add("MEASURE");
        Analysis b=f.begin(fixture(false,4),false);
        check(!a.result.summary.get("pairLowB").equals(b.result.summary.get("pairLowB")),"did not re-estimate threshold");
        PairPlan.set(b,"",true);
        check(!b.result.summary.containsKey("pairMeanB")&&b.result.pairMask==null,"stale secondary summary");
    }
    public static void main(String[] args)throws Exception{
        tests=0;Path root=Files.createTempDirectory(Paths.get(args[0]),"pair-");
        known(root);edge();cells(root);adaptive();
        System.out.println("PairTest PASS "+tests);
    }
}
