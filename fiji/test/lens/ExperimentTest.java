package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;
public final class ExperimentTest {
    static int tests;
    static void check(boolean ok,String msg){tests++;if(!ok)throw new AssertionError(msg);}
    interface Call{void run()throws Exception;}
    static void reject(Call r)throws Exception{try{r.run();throw new AssertionError("expected refusal");}catch(IllegalArgumentException|IOException good){tests++;}}
    static ImagePlus pair(){
        int w=144,h=100;ImageStack s=new ImageStack(w,h);
        ShortProcessor nuc=new ShortProcessor(w,h),body=new ShortProcessor(w,h),marker=new ShortProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double d=Math.min(Math.hypot(x-48,y-48),Math.hypot(x-88,y-48));
            nuc.set(x,y,d<=10?1900:6);body.set(x,y,d<=24?9000:d<=30?2020:60);marker.set(x,y,7+x);
        }
        s.addSlice(nuc);s.addSlice(body);s.addSlice(marker);
        ImagePlus img=new ImagePlus("pair",s);img.setDimensions(3,1,1);return img;
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory(Paths.get(args[0]),"exp-");
        PersonalLibrary lib=new PersonalLibrary(root);
        reject(()->lib.read("x"));lib.select("HeLa · 40×");
        String key="wb-box1-c1-b8-dark";
        reject(()->lib.save("../a",null,new byte[]{1},"bad"));
        lib.save(key,null,new byte[]{1},"1");
        reject(()->lib.save(key,null,new byte[]{2},"stale"));
        lib.save(key,lib.read(key),new byte[]{2},"2");check(lib.read(key)[0]==2,"save");
        String head=lib.current(key).version;
        lib.select("HT29");check(lib.read(key)==null&&lib.entries().isEmpty(),"experimental isolation");
        lib.select("HeLa · 40×");lib.rollback(key,head);
        check(lib.read(key)[0]==1&&lib.entries().size()==1,"rollback");reject(()->lib.rollback(key,head));
        lib.rollback(key);check(lib.read(key)==null,"first rollback");
        check(new PersonalLibrary(root).names().size()==2,"reopen");
        ImagePlus image=pair();
        Workflow flow=new Workflow("IF",3,16);
        flow.add("CELLS 1 2 true 0");reject(flow::validate);
        flow.add("CHECK");flow.add("MEASURE");
        Analysis a=flow.begin(image,false);
        check(a.result.rows.size()==2&&a.position==2,"two cells, pause");
        for(Map<String,String> row:a.result.rows)check(Math.abs(6.5+Double.parseDouble(row.get("x"))-Double.parseDouble(row.get("mean")))<1e-6,"third channel raw intensity");
        String area=a.result.summary.get("positivePixels");
        a.fixCount(false,new PointRoi(new int[]{48,88},new int[]{48,48},2));
        check(a.result.rows.size()==1&&"cells".equals(a.result.summary.get("instanceSeparation")),"merge two cells");
        byte[] bytes=InstanceLearner.learn(null,a.gray,a.p,a.regions,a.instanceStart,a.instanceEdits);
        String kind=ShapeModel.key(a);lib.save(kind,null,bytes,InstanceLearner.describe(bytes));
        check(!kind.equals(ShapeModel.key(InstanceLearnerTest.scene(45,true))),"different banks");
        Analysis b=a.fork();flow.advance(b,false);
        check(b.result.rows.size()==1&&b.stages.size()==1&&area.equals(b.result.summary.get("positivePixels")),"replay and preserve");
        a.undo();check(a.result.rows.size()==2&&a.instanceEdits.isEmpty(),"undo manual merge");
        a.fixCount(true,new Line(48,8,48,85));
        check(a.result.rows.size()==3&&area.equals(a.result.summary.get("positivePixels")),"split cell");
        check(InstanceLearner.describe(InstanceLearner.learn(null,a.gray,a.p,a.regions,a.instanceStart,a.instanceEdits)).contains("分开 1"),"learn split");
        a.undo();PersonalLibrary.Entry m=lib.current(kind);
        ShapeModel model=new ShapeModel(kind,m.version,m.data);
        model.run(a);
        Workflow saved=Workflow.start(a);saved.add("MEASURE");
        saved.save(root.resolve("demo.fpflow"));lib.rollback(kind);
        Workflow copy=Workflow.load(root.resolve("demo.fpflow"));Analysis replay=copy.begin(image,false);
        check(replay.result.rows.size()==a.result.rows.size()&&replay.instanceModel!=null&&replay.cellPlan!=null,"detached model");
        check(!saved.code().contains("HeLa")&&saved.code().contains("SHAPE "),"no experiment name");
        check(replay.result.summary.get("instanceVersion").equals(m.version),"version");
        reject(()->new CellPlan(1,1,false,0));reject(()->flow.begin(AutoReviewTest.blob(),false));
        System.out.println("ExperimentTest PASS "+tests+" · cells 2→1 / 2→3 · detached model "+a.result.rows.size());
    }
}