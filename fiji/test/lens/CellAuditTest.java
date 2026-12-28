package lens;

import ij.ImagePlus;
import ij.IJ;
import ij.gui.*;
import ij.process.ImageProcessor;
import java.nio.file.*;
import java.util.*;
import java.io.IOException;
import static lens.ExperimentTest.*;

public final class CellAuditTest {
    static void save(Path root,Analysis a)throws IOException{
        Store.export(root,"QC",a.gray,a.p,a.regions,a.result,a.events);
    }
    static void groups(Analysis a,int single,int parts,int auto)throws Exception{
        CellAudit.Output x=CellAudit.verify(a.gray,a.result);
        Map<String,String> m=a.result.summary;
        check((""+single).equals(m.get("cellChosen"))&&(""+parts).equals(m.get("cellReshaped"))&&(""+auto).equals(m.get("cellAutomatic")),"review count");
        check(a.result.rows.size()==single+parts+auto,"double counted");
        int sum=0;long raw=0;
        for(Map<String,String> row:x.groups){
            int n=Integer.parseInt(row.get("pixels"));
            long integral=Long.parseLong(row.get("rawSum"));
            sum+=n;raw+=integral;
            check(n==0?row.get("pixelMean").isEmpty():Double.parseDouble(row.get("pixelMean"))==(double)integral/n,"weighted mean");
        }
        ImageProcessor mask=a.result.mask.getProcessor(),p=a.gray.getProcessor();
        for(int i=0;i<p.getPixelCount();i++)if(mask.get(i)>0){sum--;raw-=p.get(i);}
        check(sum==0&&raw==0,"group totals");
    }
    public static void main(String[] args)throws Exception{
        tests=0;Path root=Files.createTempDirectory(Paths.get(args[0]),"audit-");
        Analysis a=PointContourTest.scene();groups(a,0,0,1);
        a.result.rows.get(0).remove("cellReview");CellAudit.describe(a.result);
        check("ungraded".equals(a.result.rows.get(0).get("cellReview")),"initial auto source for classic");
        a.fixCount(true,new Line(38,21,38,78));groups(a,0,2,0);a.undo();groups(a,0,0,1);
        CellCheck.edit(a,a.cellOutput.checks.get(0),1,null);groups(a,1,0,0);
        PointContour q=PointContour.prepare(a,new PointRoi(85,48),null);
        q.commit(a,new OvalRoi(73,36,24,24));groups(a,2,0,0);
        save(root,a);
        Path sample=root.resolve("Sample-QC");
        ImagePlus map=IJ.openImage(sample.resolve("cell-review.tif").toString());
        check(map!=null&&map.getBitDepth()==8&&map.getProcessor().get(38,48)==5&&map.getProcessor().get(85,48)==7&&map.getProcessor().get(0)==0,"wrong saved map codes");
        List<String> csv=Files.readAllLines(sample.resolve("cell-review.csv"));
        check(csv.size()==9&&String.join("\n",csv).contains("point_assisted")&&csv.get(0).contains("pixelMean"),"missing group file");
        a.fixCount(true,new Line(38,21,38,78));groups(a,1,2,0);
        a.undo();groups(a,2,0,0);
        a.undo();a.undo();groups(a,0,0,1);
        String raw=a.result.rows.get(0).put("rawSum","7");
        reject(()->save(root,a));a.result.rows.get(0).put("rawSum",raw);
        check(!Files.exists(root.resolve("Sample-QC-2")),"incomplete sample visible");
        check(csv.equals(Files.readAllLines(sample.resolve("cell-review.csv"))),"earlier result changed");
        String count=a.result.summary.put("cellAutomatic","0");
        reject(()->save(root,a));a.result.summary.put("cellAutomatic",count);
        a.result.mask.getProcessor().set(0,255);
        reject(()->save(root,a));a.result.mask.getProcessor().set(0,0);
        a.result.instances.getProcessor().set(38,48,2);
        reject(()->save(root,a));a.result.instances.getProcessor().set(38,48,1);
        ImageProcessor p=a.gray.getProcessor();int val=p.get(36,48);p.set(36,48,val+1);
        reject(()->save(root,a));p.set(36,48,val);
        a.result.rows.get(0).put("mean","0.112");
        reject(()->save(root,a));a.compute();
        groups(a,0,0,1);
        CellCheck.edit(a,a.cellOutput.checks.get(0),0,null);groups(a,0,0,0);
        save(root,a);
        check(Files.exists(root.resolve("Sample-QC-2/cell-review.csv")),"empty summary");
        System.out.println("CellAuditTest OK "+tests);
    }
}
