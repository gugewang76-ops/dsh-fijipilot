package lens;
import ij.IJ;
import ij.ImagePlus;
import ij.gui.Line;
import ij.process.ImageProcessor;
import ij.process.FloatProcessor;
import java.awt.Point;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public final class ObjectChecksTest {
    private static void selectMap()throws Exception{
        Analysis a=FieldSurveyTest.field(400,325);
        FieldSurvey s=a.survey=new FieldSurvey(a);
        ObjectChecks c=s.checks;Result r=a.result;int n=r.rows.size();
        check(n>=4&&c.count()==0,"empty");
        for(int id=1;id<=n;id++){
            Point p=c.next(r,id-1);check(p!=null&&c.at(r,p)==id,"inside "+id);
            c.toggle(r,id);
        }
        check(c.next(r,n)==null&&c.count()==n&&s.remaining()==s.total,"separate flags");
        c.toggle(r,2);check(c.at(r,c.next(r,n))==2,"wrap");
        check(c.at(r,new Point(-1,0))==0&&c.at(r,null)==0,"outside");
        reject(()->c.toggle(r,0));reject(()->c.toggle(r,n+1));
        Analysis fork=a.fork();check(fork.survey.checks.count()==n-1,"fork");
        fork.survey.checks.toggle(fork.result,1);check(c.contains(1),"leaked edits");
        FieldSurvey.Progress p=FieldSurvey.save(a);
        Analysis fresh=FieldSurveyTest.field(400,325);FieldSurvey.restore(fresh,p);
        check(fresh.survey.checks.count()==n-1&&!fresh.survey.checks.contains(2),"resume");
        Result shuffled=new Result();shuffled.rows.addAll(r.rows);
        shuffled.instances=new ImagePlus("labels",new FloatProcessor(s.width,s.height));
        ImageProcessor src=r.instances.getProcessor(),dst=shuffled.instances.getProcessor();
        for(int i=0;i<src.getPixelCount();i++)dst.setf(i,src.getf(i)==0?0:n+1-src.getf(i));
        c.synchronize(r,shuffled);
        check(c.count()==n-1&&!c.contains(n-1),"relabel");
        c.synchronize(shuffled,r);check(!c.contains(2)&&c.contains(1),"roundtrip");
        a.fixCount(true,new Line(55,24,55,88));s.synchronize(a);
        check(c.count()==n-2&&c.at(a.result,new Point(48,50))>0&&!c.contains(c.at(a.result,new Point(48,50))),"split invalidation");
        a.undo();s.synchronize(a);check(c.count()==n-2&&!c.contains(1),"stale restoration on undo");
        Result merged=new Result();merged.rows.addAll(r.rows);
        merged.instances=r.instances.duplicate();dst=merged.instances.getProcessor();
        for(int i=0;i<dst.getPixelCount();i++)if(dst.getf(i)==2)dst.setf(i,3);
        c.synchronize(a.result,merged);check(!c.contains(3)&&c.count()==n-3,"grown label retained check");
        check(!a.hasFeedback(),"unexpected teaching");
    }
    static void export(Path root)throws Exception{
        Analysis a=FieldSurveyTest.field(336,278);
        FieldSurvey s=a.survey=new FieldSurvey(a);ObjectChecks c=s.checks;
        int n=a.result.rows.size();
        s.mark(true);check(c.count()==0&&s.started(),"tile check must not check objects");
        c.toggle(a.result,1);c.toggle(a.result,4);
        ReviewGate gate=new ReviewGate(a,0,0,false);check(gate.message.contains("单独核定 2"),"missing count");gate.record(a);
        Path dir=Files.createTempDirectory(root,"check-");CellAuditTest.save(dir,a);
        Path sample=dir.resolve("Sample-QC");
        List<String> chosen=Files.readAllLines(sample.resolve("checked-objects.csv"));
        List<String> all=Files.readAllLines(sample.resolve("measurements.csv"));
        check(chosen.size()==3&&all.size()==n+1&&all.get(0).contains("checkedByUser"),"CSV rows");
        check(chosen.get(1).equals(all.get(1))&&chosen.get(2).equals(all.get(4)),"sparse IDs");
        check(all.get(2).endsWith("\"no\"")&&all.get(4).endsWith("\"yes\""),"unchecked vs checked");
        ImageProcessor small=IJ.openImage(sample.resolve("checked-instances.tif").toString()).getProcessor();
        ImageProcessor original=a.result.instances.getProcessor();int visited=0;
        for(int i=0;i<small.getPixelCount();i++){
            float id=original.getf(i);if(small.getf(i)>0)visited++;
            if(small.getf(i)!=(id==1||id==4?id:0))throw new AssertionError("selection mask");
        }
        check(visited>0&&Files.exists(sample.resolve("核定子集.txt")),"subset notes");
        c.toggle(a.result,1);c.toggle(a.result,4);s.record(a);
        Path blank=Files.createTempDirectory(root,"blank-");CellAuditTest.save(blank,a);
        check(!Files.exists(blank.resolve("Sample-QC/checked-instances.tif"))&&a.result.checked.isEmpty(),"stale selection");
        a.result.checked.set(1);
        a.result.rows.get(0).put("pixels","1");
        reject(()->new ObjectChecks.Selection(a.gray,a.result));
    }
    public static void main(String[] args)throws Exception{
        tests=0;selectMap();export(Paths.get(args[0]));System.out.println("ObjectChecksTest OK "+tests);
    }
}
