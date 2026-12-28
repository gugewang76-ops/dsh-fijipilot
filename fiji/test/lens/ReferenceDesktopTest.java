package lens;
import ij.ImageJ;
import ij.gui.Roi;
import java.nio.file.Paths;
import static lens.VisionDesktopTest.*;
public class ReferenceDesktopTest {
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(()->{d=new Desk();d.setVisible(true);d.tabs.setSelectedComponent(d.vision.page);click("tissue");
                d.vision.modelBox.setSelectedIndex(1);click("vAll");});
            idle();
            ui(()->{
                VisionPanel v=d.vision;
                ok(v.draft!=null&&v.draft.recipe.nuclear,"nuclear panel");
                initial=v.draft.size();
                d.work.setRoi(new Roi(256,48,12,10));click("vTarget");
                ok(v.draft.edit.target.cardinality()==120,"target reference");
                d.work.setRoi(new Roi(17,16,11,14));click("vBackground");
                ok(v.draft.size()==initial,"references do not force selection");
                click("vUndo");ok(v.draft.edit.background.isEmpty(),"reference undo");
                d.work.setRoi(new Roi(17,16,11,14));click("vBackground");
                d.work.setRoi(new Roi(20,32,9,19));click("vMinus");
                click("vLearn");
            });idle();shot("reference");
            ui(()->{
                VisionPanel v=d.vision;
                ok(v.rounds()==1&&v.trained.nuclear&&v.trained.model.positives()==120&&v.trained.model.negatives()==128,"only references learned");
                CorrectionModel expected=new CorrectionModel().update(v.draft.plane,v.draft.base,new Roi(256,48,12,10),new Roi(17,16,11,14));
                ok(expected.encode().equals(v.trained.model.encode()),"manual exclusion not used as reference");
                ok(VisionRecipe.decode(v.trained.code()).nuclear,"save learned model");
                v.modelBox.setSelectedIndex(0);
                boolean rejected=false;try{v.settings();}catch(IllegalArgumentException ex){rejected=true;}
                ok(rejected,"do not mix models");
                v.modelBox.setSelectedIndex(1);click("vApply");
                ok(d.a.vision.nuclear,"manual approval");
                d.splitTouching.doClick();ok(d.watershed.isSelected(),"auto enable");
                click("capture");ok(d.a.p.splitTouching&&d.a.result.instances!=null,"instances preview");
                d.watershed.doClick();ok(!d.splitTouching.isSelected(),"disable");
            });
            System.out.println("PASS ReferenceDesktopTest "+count);System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
