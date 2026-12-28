package lens;
import ij.ImageJ;
import java.awt.event.*;
import java.nio.file.Paths;
import java.util.*;
import static lens.VisionDesktopTest.*;
public final class PairDesktopTest {
    static void open(){
        d=new Desk();d.setVisible(true);d.demo(false);
        ok(d.a.result.rows.size()==72&&d.a.src.getNChannels()==2,"synthetic");
        Map<String,String> query=new LinkedHashMap<>();
        query.put("action","showPair");query.put("revision",String.valueOf(d.revision));
        try{
            String status=d.remote(query);
            ok(status.contains("\"pairAvailable\":true"),"side panel status");
        }catch(Exception e){throw new RuntimeException(e);}
        PairPanel p=d.pairs;
        ok(d.tabs.getSelectedComponent()==p.page&&p.owner==d.a&&!p.dirty,"pair page");
        d.flow.start(false);
        d.tabs.setSelectedComponent(p.page);p.cut.setText("25");
        ok(p.dirty,"edited");
        click("pairApply");
        ok(!p.dirty&&d.a.result.pairMask!=null&&d.a.result.rows.size()==72,"preview");
        ok(p.graph.data!=null&&d.a.result.summary.containsKey("pairTM1")&&p.thumb.getIcon()!=null,"graph");
        ok(d.flow.plan.code().contains("PAIR 2 otsu otsu 25"),"recorded");
        d.flow.stop();d.tabs.setSelectedComponent(p.page);
    }
    static void edit(){
        PairPanel p=d.pairs;
        String original=d.a.p.pair;
        p.graph.dispatchEvent(new MouseEvent(p.graph,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,
            p.graph.left()+p.graph.sizeX()/2,8+p.graph.sizeY()/2,1,false));
        ok(p.dirty&&p.a.getSelectedIndex()==3&&p.b.getSelectedIndex()==3&&d.a.p.pair.equals(original),"plot must not apply");
        click("save");ok(d.a.p.pair.equals(original)&&p.dirty,"saved pending draft");
        click("pairReset");ok(!p.dirty&&p.a.getSelectedIndex()==0,"reset");
        p.channel.setText("3");click("pairApply");
        ok(d.a.p.pair.equals(original)&&p.dirty,"invalid channel changed data");
        p.channel.setText("2");p.level(p.a,p.lowA,"10000");p.level(p.b,p.lowB,"5000");click("pairApply");
        ok("2 10000 5000 25".equals(d.a.p.pair)&&!p.dirty,"fixed preview");
        click("pairUndo");
        ok(d.a.p.pair.equals(original)&&!p.dirty,"undo paired");
        click("pairClear");
        ok(d.a.p.pair.isEmpty()&&d.a.result.pairMask==null&&p.graph.data==null,"clear");
        d.demo(true);ok(!d.buttons.get("pairApply").isEnabled()&&p.owner==d.a,"wrong mode");
        d.shutdown();
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(PairDesktopTest::open);
            shot("pair");
            ui(PairDesktopTest::edit);
            System.out.println("PairDesktopTest PASS "+count);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}
