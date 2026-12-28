package lens;
import ij.ImagePlus;
import ij.io.FileInfo;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import java.nio.file.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class TeacherTest {
    static int n;
    static Path root;
    static void ok(boolean pass,String name){n++;if(!pass)throw new AssertionError(name);}
    static void invalid(Runnable call,String name){
        try{call.run();throw new AssertionError(name);}catch(IllegalArgumentException expected){n++;}
    }
    static Analysis demo(int id,boolean wb){
        Params p=new Params();p.mode=wb?"WB":"IF";
        return new Analysis(Samples.make(wb,id),p,null);
    }
    static FileInfo file(){
        FileInfo f=new FileInfo();f.directory="/private/folder/";f.fileName="private-title.tif";return f;
    }
    static void checkCore()throws Exception{
        Teacher t=new Teacher();ok(t.size()==0,"empty");invalid(()->new Teacher.Plan(t.samples),"none included");
        Analysis a=demo(4,false);a.src.setTitle("PRIVATE-TITLE");a.p.channelLabel="private-note";
        a.src.setFileInfo(file());a.events.add("菜单（仅记录） private-path");a.saveUndo();a.p.threshold="fixed";a.p.low=12345;
        a.p.physical=true;a.p.minArea=4.5;t.add(a);
        Teacher.Plan one=new Teacher.Plan(t.samples);
        ok(one.p.threshold.equals("review")&&one.p.review.equals("all"),"one manual not generalized");
        ok(one.p.channelLabel.equals(""),"no sample identity");
        ok(one.uncertain,"uncertainty");
        ok(one.evidence(one.p).contains("切换"),"retains algorithm change");
        ok(one.p.physical&&one.p.minArea==4.5,"physical size");
        a.p.low=14000;ok(one.p.low==12345,"not aliased to image");
        t.add(a);ok(t.size()==1&&t.samples.get(0).edits==1&&t.samples.get(0).p.low==14000,"last value for repeated sample");
        Analysis copy=demo(5,false);copy.src.setFileInfo(file());copy.p.threshold="fixed";copy.p.low=13500;t.add(copy);
        ok(t.size()==1&&t.samples.get(0).edits==2&&t.samples.get(0).p.low==13500,"reopened file does not double count");
        Analysis b=demo(6,false);b.p.threshold="fixed";b.p.low=13500;t.add(b);
        Teacher.Plan fixed=new Teacher.Plan(t.samples);
        ok(fixed.p.threshold.equals("fixed")&&fixed.p.low==13500,"same explicit threshold");
        b.p.low=13501;t.add(b);
        ok(new Teacher.Plan(t.samples).p.threshold.equals("review"),"two different manual values");
        b.p.region="fixed";t.add(b);
        Teacher.Plan heterogeneous=new Teacher.Plan(t.samples);
        ok(heterogeneous.p.region.equals("manual"),"never replay local coordinates");
        b.p.channel=2;t.add(b);
        invalid(()->new Teacher.Plan(t.samples),"inconsistent channels");t.clear();
        t.add(copy);
        ByteProcessor bp=new ByteProcessor(10,10);bp.set(55,255);
        t.add(new Analysis(new ImagePlus("unsigned8",bp),new Params(),null));
        invalid(()->new Teacher.Plan(t.samples),"bit depth");
        t.add(demo(7,true));invalid(()->new Teacher.Plan(t.samples),"mode");t.clear();
        for(String method:new String[]{"otsu","li","triangle"}){
            Analysis f=demo(6,false),g=demo(7,false);f.p.threshold=method;g.p.threshold=method;f.p.low=100;g.p.low=800;
            t.add(f);t.add(g);
            Teacher.Plan dynamic=new Teacher.Plan(t.samples);
            ok(dynamic.p.threshold.equals(method),"retain "+method);
            Params approved=new Teacher.Editor(dynamic).approved();
            Path out=root.resolve("policy-"+method+".properties");
            Teacher.save(out,dynamic,approved,true);
            Analysis fresh=new Analysis(Samples.make(false,10),Store.loadTemplate(out),null);
            ok(fresh.p.low!=800&&fresh.p.low==Suggest.threshold(fresh.gray,null,method),"replay "+method);
            ok(Files.isRegularFile(Teacher.notesFor(out)),"notes written");
            t.clear();
        }
        Analysis second=demo(8,false),third=demo(9,false);
        second.p.region="auto";second.p.structureChannel=1;t.add(second);
        third.p.region="auto";third.p.structureChannel=2;t.add(third);
        Teacher.Plan varied=new Teacher.Plan(t.samples);
        ok(varied.uncertain&&varied.p.structureChannel==2&&varied.facts.stream().anyMatch(x->x.contains("来源通道有差异")),"foreground disagreement");
        Teacher.Editor source=new Teacher.Editor(varied);
        ok(source.text.get("结构通道").isEnabled(),"editable reference channel");
        source.text.get("结构通道").setText("3");
        Path reference=root.resolve("structure.properties");Teacher.save(reference,varied,source.approved(),true);
        Params loaded=Store.loadTemplate(reference);
        ok(loaded.structureChannel==3&&loaded.channel==1&&loaded.region.equals("auto"),"separate channel persistence");
        ok(new String(Files.readAllBytes(Teacher.notesFor(reference)),UTF_8).contains("结构通道 C3"),"final channel evidence");
        source.regionBox.setSelectedIndex(2);
        ok(!source.text.get("结构通道").isEnabled()&&source.approved().structureChannel==0,"manual source disabled");
        t.clear();
        Analysis w=demo(8,true),v=demo(9,true);
        w.capture(0,new Roi(11,13,w.p.boxW,w.p.boxH));t.add(w);t.add(v);
        Teacher.Plan wb=new Teacher.Plan(t.samples);
        ok(!wb.p.autoBands&&wb.p.review.equals("all"),"common WB geometry");
        ok(new Analysis(Samples.make(true,1),wb.p,null).locked.isEmpty(),"WB locks do not carry");
        v.p.lanes=4;t.add(v);ok(new Teacher.Plan(t.samples).p.autoBands,"WB adaptive");
        Teacher.Choices c=new Teacher.Choices(t.samples);c.setValueAt(false,1,0);
        Teacher.Plan excluded=new Teacher.Plan(c.included());
        ok(!excluded.p.autoBands&&excluded.p.lanes==6,"exclude single-image exception");
        t.clear();t.add(a);Teacher.Plan policy=new Teacher.Plan(t.samples);
        Path out=root.resolve("privacy.properties");
        Teacher.save(out,policy,policy.p,true);
        for(Path f:new Path[]{out,Teacher.notesFor(out)}){
            String raw=new String(Files.readAllBytes(f),UTF_8).toLowerCase(Locale.ROOT);
            ok(!raw.contains("private")&&!raw.contains("folder"),"no titles / paths");
        }
        try{Teacher.save(out,policy,policy.p,true);throw new AssertionError("overwrote previously saved rule");}
        catch(FileAlreadyExistsException expected){n++;}
        out=root.resolve("omit-notes.properties");Teacher.save(out,policy,policy.p,false);
        ok(!Files.exists(Teacher.notesFor(out)),"optional notes");
    }
    static void ui(){
        Teacher t=new Teacher();
        Analysis a=demo(1,false);a.p.threshold="fixed";a.p.low=1450;a.p.high=65535;a.p.minArea=5;
        t.add(a);
        Analysis b=demo(2,false);b.p.threshold="fixed";b.p.low=1540;b.p.high=65535;b.p.minArea=5;t.add(b);
        Teacher.Plan p=new Teacher.Plan(t.samples);
        Teacher.Editor e=new Teacher.Editor(p);
        ok(!e.text.get("下限").isEnabled(),"no conflation of measured threshold and policy");
        e.rule.setSelectedIndex(3);ok(e.text.get("下限").isEnabled(),"numeric inputs");
        e.text.get("下限").setText("1280");e.regionBox.setSelectedIndex(1);e.edge.setSelected(true);
        Params confirm=e.approved();ok(confirm.threshold.equals("fixed")&&confirm.low==1280&&confirm.region.equals("auto")&&confirm.excludeEdge,"user overrides");
        ok(p.p.threshold.equals("review")&&p.p.low==1540&&!p.p.excludeEdge,"proposal preserved");
        e.text.get("下限").setText("1e8");invalid(e::approved,"bad fixed range");e.text.get("下限").setText("1450");
        e.text.get("最小面积").setText("NaN");invalid(e::approved,"bad min size");e.text.get("最小面积").setText("5");
        if(!GraphicsEnvironment.isHeadless()){
            e.rule.setSelectedIndex(4);e.regionBox.setSelectedIndex(1);e.edge.setSelected(false);
            try{
                JOptionPane panel=new JOptionPane(Teacher.fit(e,650,Math.min(550,e.getPreferredSize().height+24)),JOptionPane.PLAIN_MESSAGE,JOptionPane.DEFAULT_OPTION,null,
                       new String[]{"保存新模板…","返回选图","取消"},"保存新模板…");
                JDialog dialog=panel.createDialog(null,"像析 FijiPilot · 示范学习");dialog.setModal(false);dialog.setVisible(true);
                Dimension size=Toolkit.getDefaultToolkit().getScreenSize();
                ok(dialog.getWidth()<=size.width&&dialog.getHeight()<=size.height,"screen bounds");
                BufferedImage pic=new BufferedImage(dialog.getWidth(),dialog.getHeight(),BufferedImage.TYPE_INT_RGB);
                Graphics2D g=pic.createGraphics();dialog.paint(g);g.dispose();dialog.dispose();
                ImageIO.write(pic,"png",root.resolve("Teacher.png").toFile());
            }catch(Exception ex){throw new AssertionError(ex);}
        }
    }
    public static void main(String[] args)throws Exception{
        root=args.length>0?Files.createTempDirectory(Paths.get(args[0]),"teacher-"):Files.createTempDirectory("teacher-");
        checkCore();SwingUtilities.invokeAndWait(TeacherTest::ui);
        System.out.println("TeacherTest "+n+" checks passed | "+root);
    }
}
