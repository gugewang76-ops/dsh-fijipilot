package lens;

import ij.ImagePlus;
import ij.gui.*;
import ij.process.*;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

public class FieldSurveyTest {
    static Analysis field(int w,int h){
        ByteProcessor p=new ByteProcessor(w,h);p.setValue(200);
        for(int y=55;y<h-10;y+=98)for(int x=55;x<w-10;x+=82)p.fillOval(x-20,y-20,40,40);
        Analysis a=new Analysis(new ImagePlus("Synthetic",p),AutoReviewTest.rules(),null);
        a.compute();return a;
    }
    static FieldSurvey cover(Analysis a){
        FieldSurvey s=new FieldSurvey(a);
        int w=s.width,h=s.height;long seen=0;
        for(int k=0;k<s.total;k++){
            Rectangle r=s.core(k);
            check(s.crop(k).contains(r)&&r.width<=224&&r.height<=224&&r.width>0&&r.height>0,"bad patch");
            seen+=r.width*r.height;
            for(int y=r.y;y<r.y+r.height;y++)for(int x=r.x;x<r.x+r.width;x++)
                if(s.at(x,y)!=k)throw new AssertionError("block overlap");
            check(s.position==k,"out of order");
            s.mark(true);check(s.advance(true)==(k+1==s.total?-1:k+1),"next pending");
        }
        check(seen==(long)w*h&&s.at(w,h-1)==-1&&s.at(0,-1)==-1&&s.remaining()==0,"coverage");
        check(s.advance(false)==0,"wrap");
        return s;
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        for(int[] dims:new int[][]{{113,197},{224,224},{225,225},{913,88},{98,803},{569,457}})
            cover(field(dims[0],dims[1]));
        Analysis a=field(557,347);FieldSurvey s=cover(a);a.survey=s;
        s.position=1;s.view=1;
        FieldSurvey.Progress progress=FieldSurvey.save(a);
        Analysis copy=a.fork();check(copy.survey!=null&&copy.survey.position==1&&copy.survey.view==1&&copy.survey.remaining()==0,"workflow lost coverage");
        copy.survey.mark(false);check(s.remaining()==0,"shared flags");
        Analysis fresh=field(557,347);FieldSurvey.restore(fresh,progress);
        check(fresh.survey!=null&&fresh.survey.reviewed()==s.total,"resumed coverage");
        Analysis foreign=field(557,347);foreign.gray.getProcessor().set(1,1);
        FieldSurvey.restore(foreign,progress);check(foreign.survey==null,"marks on other field");
        Analysis altered=field(557,347);altered.fixCount(true,new Line(55,24,55,88));
        FieldSurvey.restore(altered,progress);
        check(altered.survey.remaining()==s.total&&altered.survey.status[0]==2,"restored stale coverage");
        s.position=0;s.view=0;
        Result base=a.result;ImageProcessor p=base.instances.getProcessor();
        int w=s.width,n=a.result.rows.size();
        a.result=new Result();a.result.instances=new ImagePlus("reverse",new FloatProcessor(w,s.height));
        ImageProcessor v=a.result.instances.getProcessor();
        for(int i=0;i<w*s.height;i++)v.setf(i,p.getf(i)==0?0:n+1-p.getf(i));
        s.synchronize(a);check(s.remaining()==0,"renumbering unmarked a block");
        a.result=base;s.synchronize(a);
        a.fixCount(true,new Line(55,24,55,88));
        check(a.result.rows.size()==n+1,"split");
        s.synchronize(a);check(s.remaining()==1&&s.status[0]==FieldSurvey.CHANGED,"split not local");
        a.undo();s.synchronize(a);check(s.remaining()==1,"undo should require recheck");
        s.mark(true);
        a.result=new Result();a.result.instances=base.instances.duplicate();
        int x=s.core(1).x;
        a.result.instances.getProcessor().setf(x,60,91);
        s.synchronize(a);check(s.remaining()==2&&s.status[0]==2&&s.status[1]==2,"halo invalidation");
        a=PointContourTest.scene();a.survey=new FieldSurvey(a);s=a.survey;
        check(s.total==1&&s.missed[0]==1&&s.alerts[0]==2,"misses");
        s.mark(true);CellCheck.edit(a,a.cellOutput.checks.get(1),1,null);s.synchronize(a);
        check(s.status[0]==2&&s.missed[0]==0,"manual inclusion");
        ReviewGate g=new ReviewGate(a,0,0,false);
        check(g.message.contains("仍有 1 块待核"),"missing disclosure");
        g.record(a);
        Path out=Files.createTempDirectory(Paths.get(args[0]),"survey-");CellAuditTest.save(out,a);
        List<String> lines=Files.readAllLines(out.resolve("Sample-QC/field-review.csv"));
        check(lines.size()==2&&lines.get(1).equals("1,1,1,0,0,144,100,changed,1,0"),"wrong file "+lines);
        s.mark(true);s.record(a);
        check(a.result.survey.size()==2&&a.result.summary.get("surveyPixels").equals("14400"),"export");
        s.mark(false);s.record(a);check(a.result.summary.get("surveyPixels").equals("0"),"unset");
        CellReviewTest.verify(a);
        System.out.println("FieldSurveyTest OK "+tests);
    }
}
