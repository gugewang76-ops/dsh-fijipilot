package lens;
import ij.*;
import ij.process.*;
import java.util.*;
import javax.swing.SwingUtilities;

public final class SmallBlotDesktopTest{
    static int count;
    static void need(boolean ok){count++;if(!ok)throw new AssertionError("test "+count);}
    static ImagePlus plane(int w,int h,boolean dark,boolean signal){
        ByteProcessor p=new ByteProcessor(w,h);p.setValue(dark?187:35);p.fill();
        if(signal)for(int i=0;i<4;i++)for(int j=h/2;j<h/2+7;j++)for(int k=0;k<25;k++)
            p.set(18+i*54+k,j,dark?43:236);
        return new ImagePlus("small",p);
    }
    static void run(){
        Desk desk=new Desk();
        try{
            for(boolean dark:new boolean[]{true,false}){
                ImagePlus im=plane(218,63,dark,true);im.show();
                Params first=desk.fresh(true);desk.bindFreshPreview(im,first);
                Analysis a=desk.a;
                need(first.lanes==6&&first.rows==2&&first.boxW==48&&first.boxH==20);
                need(!a.wbPlaceholder()&&a.p.rows==1&&a.p.lanes==4&&a.p.dark==dark&&a.result.rows.size()==4);
                need(!a.p.autoBands&&a.needsReview&&a.result.warnings.get(0).contains("小于默认"));
                im.close();
            }
            ImagePlus im=plane(90,25,true,false);im.show();
            desk.bindFreshPreview(im,desk.fresh(true));Analysis seed=desk.a;
            need(seed.wbPlaceholder()&&seed.result.summary.isEmpty()&&seed.result.rows.isEmpty());
            need(seed.regions.size()==2&&seed.p.lanes==1&&!seed.p.autoBands);
            need(desk.remote(null).contains("\"wbPlaceholder\":true"));
            try{seed.requireReady();throw new AssertionError("ready without verification");}
            catch(IllegalArgumentException expected){need(expected.getMessage().equals(Analysis.WB_PLACEHOLDER));}
            seed.saveUndo();seed.capture(1,seed.regions.get(1));seed.compute();need(seed.wbPlaceholder());seed.undo();
            seed.saveUndo();seed.capture(0,seed.regions.get(0));seed.compute();
            need(!seed.wbPlaceholder()&&seed.result.rows.size()==1);seed.requireReady();seed.undo();
            need(seed.wbPlaceholder()&&seed.result.rows.isEmpty()&&seed.result.summary.isEmpty());
            seed.saveUndo();seed.regions.clear();seed.p.lanes=2;seed.p.boxW=20;seed.detect();seed.compute();seed.requireReady();
            need(!seed.wbPlaceholder()&&seed.result.rows.size()==2);
            seed.undo();need(seed.wbPlaceholder());im.close();
            ImagePlus normal=plane(318,81,true,true);normal.show();
            // A larger white margin must not turn four bands into the old six-pair default.
            desk.bindFreshPreview(normal,desk.fresh(true));
            need(desk.a.p.rows==1&&desk.a.p.lanes==4&&desk.a.p.dark&&desk.a.result.rows.size()==4);
            for(int k=0;k<4;k++){
                java.awt.Rectangle r=desk.a.regions.get(k).getBounds();
                need(r.contains(30+54*k,43)&&r.width<45&&r.width>r.height);
                need(Double.parseDouble(desk.a.result.rows.get(k).get("targetNet"))>0);
            }
            // A deliberately specified fixed template is not reinterpreted as a new interactive preview.
            desk.bind(normal,desk.fresh(true));need(desk.a.p.rows==2&&desk.a.p.lanes==6&&desk.a.p.boxW==48);
            normal.close();desk.shutdown();
        }catch(Exception e){throw new AssertionError(e);}
    }
    public static void main(String[] args){
        try{new ImageJ(ImageJ.STANDALONE);SwingUtilities.invokeAndWait(SmallBlotDesktopTest::run);
            System.out.println("SmallBlotDesktopTest OK "+count);System.exit(0);}
        catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
