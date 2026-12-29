package lens;

import ij.*;
import ij.io.FileSaver;
import ij.process.*;
import ij.gui.PointRoi;
import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

/** Optional paired floating-point real-data replay. No data embedded or fetched. */
public final class FloatFieldsTest {
    static ImagePlus open(Path src,Path alt,String key,String suffix){
        String file=key+"_"+suffix+".tif";
        Path path=Files.isRegularFile(src.resolve(file))?src.resolve(file):alt.resolve(file);
        ImagePlus im=IJ.openImage(path.toString());
        check(im!=null&&im.getBitDepth()==32&&im.getStackSize()==1,"not a single floating point image: "+file);
        return im;
    }
    static ImagePlus paired(Path src,Path alt,String key){
        ImagePlus n=open(src,alt,key,"DAPI"),b=open(src,alt,key,"proSPC");
        ImageStack stack=new ImageStack(n.getWidth(),n.getHeight());
        stack.addSlice(n.getProcessor());stack.addSlice(b.getProcessor());
        ImagePlus im=new ImagePlus("native",stack);im.setDimensions(2,1,1);return im;
    }
    static void verifyCheck(Analysis a,CellCheck c)throws Exception{
        Result r=a.result;ImageProcessor raw=a.gray.getProcessor();
        int n=r.rows.size();BigDecimal total=BigDecimal.ZERO;
        for(int p:c.missed)total=total.add(new BigDecimal((double)raw.getf(p)));
        ContourBrush brush=new ContourBrush(a,null,new PointRoi(c.x,c.y));
        check(brush.oldSum==total.doubleValue()&&brush.oldArea==c.missed.length,"candidate measurement");
        CellCheck.edit(a,c,1,null);
        check(a.result.rows.size()==n+1,"addition");
        int id=(int)a.result.instances.getProcessor().getf(c.x,c.y);
        Map<String,String> row=a.result.rows.get(id-1);
        check(Double.parseDouble(row.get("rawSum"))==total.doubleValue()&&
            Integer.parseInt(row.get("pixels"))==c.missed.length,"edited measurement");
        CellAudit.verify(a.gray,a.result);
        check(InstanceLearner.describe(InstanceLearner.feedback(null,a)).contains("纳入 1"),"feedback");
        a.undo();CellAudit.verify(a.gray,a.result);
        check(a.result.rows.equals(r.rows)&&!a.hasFeedback(),"undo");
        CellCheck.edit(a,c,0,null);
        check(InstanceLearner.describe(InstanceLearner.feedback(null,a)).contains("排除 1")&&
              a.result.rows.size()==n,"refusal");
        a.undo();check(a.result.rows.equals(r.rows)&&!a.hasFeedback(),"undo refusal");
    }
    static void extra(Analysis a,ImagePlus im,Path out,String key)throws Exception{
        Result before=a.result;
        List<BoundaryAdvisor.Hint> items=BoundaryAdvisor.review(a,null);
        for(BoundaryAdvisor.Hint h:items)new BoundaryReadout(a,h);
        if(key.equals("Image51_L4")){
            check(items.size()==1,"changed suggestions");
            BoundaryAdvisor.Hint hint=items.get(0);
            check(hint.split&&hint.deferred&&hint.explicitPreview(),"review required");
            reject(()->hint.accept(a));
            PointSplit split=PointSplit.prepare(a,MosaicPairsTest.points(hint.first[hint.first.length/2],hint.second[hint.second.length/2],im.getWidth()),hint,null);
            split.commit(a,null);CellAudit.verify(a.gray,a.result);
            check(a.result.rows.size()==before.rows.size()+1,"split");
            check(InstanceLearner.describe(InstanceLearner.feedback(null,a)).contains("改画 1"),"split feedback");a.undo();
        }
        Workflow flow=Workflow.start(a);flow.add("MEASURE");Path target=out.resolve(key+".fpflow");flow.save(target);
        Analysis replay=Workflow.load(target).begin(im,false);
        check(replay.needsReview&&replay.result.rows.equals(before.rows)&&
            PixelGuard.same(replay.result.instances,before.instances)&&!replay.hasFeedback(),"replay measurements");
        Analysis other=new MethodTrial(a).other;
        CellAudit.verify(other.gray,other.result);
        check(PixelGuard.same(before.instances,new MethodTrial(other,true,true).other.result.instances),"switch back");
        PointContour.network(a);
    }
    static void both(Analysis a,Path out,String key)throws Exception{
        Result original=a.result;
        PairPlan.set(a,"1 otsu li 25",true);
        CellAudit.verify(a.gray,a.result);
        check(PixelGuard.same(original.instances,a.result.instances)&&a.result.pairMask!=null,"pair must not change support");
        try(PrintWriter table=new PrintWriter(Files.newBufferedWriter(out.resolve(key+"-both.tsv")))){
            String[] columns={"pairSumB","pairMeanB","pairPearson","pairLowA","pairLowB","pairBothPixels","pairAPercent",
                "pairBPercent","pairTM1","pairTM2","pairCorePixels","pairCoreMeanA","pairCoreMeanB","pairRestMeanA",
                "pairRestMeanB","pairClass","pairCountBoth"};
            table.println("id\t"+String.join("\t",columns));
            for(int i=0;i<=a.result.rows.size();i++){
                Map<String,String> m=i==0?a.result.summary:a.result.rows.get(i-1);
                table.print(i);
                for(String column:columns)table.print("\t"+m.getOrDefault(column,""));
                table.println();
            }
            if(table.checkError())throw new IOException("pair table");
        }
        int n=a.gray.getProcessor().getPixelCount();
        byte[] core=new byte[n];
        for(int i=a.cellOutput.nuclearCore.nextSetBit(0);i>=0;i=a.cellOutput.nuclearCore.nextSetBit(i+1))core[i]=1;
        Files.write(out.resolve(key+"-core.raw"),core);
        Files.write(out.resolve(key+"-classes.raw"),(byte[])a.result.pairMask.getProcessor().getPixels());
        a.undo();
        check(a.second==null&&a.p.pair.isEmpty()&&a.result.rows.equals(original.rows),"pair undo");
    }
    static void field(Path src,Path alt,Path out,String name,PrintWriter rows,PrintWriter logs)throws Exception{
        String key=name.substring(0,name.length()-9);
        check(key.matches("Image[0-9]+_L[0-9]+"),"field key "+key);
        ImagePlus im=paired(src,alt,key);int w=im.getWidth(),h=im.getHeight();
        Analysis a=FloatCellsTest.run(im,2,"prospc2");
        Result r=a.result;
        CellAudit.verify(a.gray,r);
        ImagePlus ref=ShoreCellsTest.source(src,key);
        check(PixelGuard.same(CellPlan.locator(a,true),ref.getStack().getProcessor(1))&&
              PixelGuard.same(CellPlan.locator(a,false),ref.getStack().getProcessor(2)),"mapping "+key);
        Analysis old=MethodTrialTest.run(ref,"prospc2");
        check(PixelGuard.same(old.result.instances,r.instances),"same support "+key);
        check(old.cellOutput.checks.size()==a.cellOutput.checks.size(),"same candidate count "+key);
        int missing=0;CellCheck first=null;
        for(int i=0;i<a.cellOutput.checks.size();i++){
            CellCheck x=a.cellOutput.checks.get(i),y=old.cellOutput.checks.get(i);
            check(x.x==y.x&&x.y==y.y&&x.rank==y.rank&&x.id==y.id&&Arrays.equals(x.missed,y.missed),"candidate mismatch");
            if(x.id==0){missing++;if(first==null)first=x;}
        }
        check(new FileSaver(r.instances).saveAsTiff(out.resolve(key+"-labels.tif").toString()),"labels");
        int id=0;
        for(Map<String,String> item:r.rows)rows.println(key+"\t"+(++id)+"\t"+item.get("pixels")+"\t"+item.get("rawSum")+"\t"+item.get("mean"));
        both(a,out,key);
        if(first!=null)verifyCheck(a,first);
        if(key.equals("Image51_L4")||key.equals("Image27_L2")||key.equals("Image57_L4"))extra(a,im,out,key);
        logs.println(String.join("\t",key,""+w,""+h,""+id,r.summary.get("positivePixels"),r.summary.get("positiveMean"),
            r.summary.get("rawSum"),""+missing,r.summary.get("nuclearInput"),r.summary.get("bodyInput")));
        logs.flush();rows.flush();
        System.out.println(key+" instances "+id+" candidates "+missing+" "+r.summary.get("positivePixels")+" px");
    }
    public static void main(String[] args)throws Exception{
        tests=0;Path src=Paths.get(args[0]),alt=Paths.get(args[1]),out=Files.createDirectory(Paths.get(args[2]));
        List<String> names=new ArrayList<>();
        try(DirectoryStream<Path> paths=Files.newDirectoryStream(src,"*-DAPI.tif")){
            for(Path path:paths)names.add(path.getFileName().toString());
        }
        Collections.sort(names);if(args.length>3)names.removeIf(x->!x.matches(args[3]+"-DAPI.tif"));
        check(!names.isEmpty(),"no inputs");
        try(PrintWriter rows=new PrintWriter(Files.newBufferedWriter(out.resolve("objects.tsv")));
            PrintWriter logs=new PrintWriter(Files.newBufferedWriter(out.resolve("fields.tsv")))){
            rows.println("field\tid\tpixels\tsum\tmean");
            logs.println("field\tw\th\tcount\tpixels\tmean\tsum\tmissing\tnuclear\tbody");
            for(String name:names)field(src,alt,out,name,rows,logs);
            if(logs.checkError()||rows.checkError())throw new IOException("output");
        }
        System.out.println("FloatFieldsTest OK "+names.size()+" fields "+tests+" checks");
    }
}
