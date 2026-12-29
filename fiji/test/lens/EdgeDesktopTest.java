package lens;

import ij.*;
import java.awt.*;
import java.nio.file.*;
import javax.swing.*;
import static lens.VisionDesktopTest.*;

public final class EdgeDesktopTest {
    static EdgeDialog dialog;
    static int chosen;
    static void show()throws Exception{
        dialog=null;SwingUtilities.invokeLater(()->click("qcEdges"));
        for(int k=0;k<150;k++){
            Thread.sleep(40);
            ui(()->{for(Window w:d.getOwnedWindows())if(w instanceof EdgeDialog&&w.isShowing())dialog=(EdgeDialog)w;});
            if(dialog!=null)return;
        }
        throw new AssertionError("edge navigator did not open "+d.phase.getText());
    }
    public static void main(String[] args){
        try{
            root=Paths.get(args[0]);new ImageJ(ImageJ.STANDALONE);
            ui(()->{
                d=new Desk();d.setVisible(true);
                ImagePlus im=MosaicNucleiTest.paired(15,16,false);im.show();d.bind(im,d.fresh(false));
                click("labHome");d.personal.route.setSelectedIndex(9);d.personal.rim.setSelectedIndex(0);
                click("labRun");
            });
            CompactDesktopTest.ready();
            ui(()->{
                ok(d.a.cellPlan.method.equals("mosaic0"),"wrong route");
                click("countQC");
                ok(d.buttons.get("qcEdges").isEnabled(),"missing edge control");
            });
            Result original=d.a.result;int rev=d.revision;
            show();
            ui(()->{
                ok(dialog.kind.getItemCount()==6&&dialog.rows.size()>1,"wrong flags");
                dialog.kind.setSelectedIndex(0);
                dialog.location.setSelectedIndex(1);
                ok(dialog.visible.size()>0,"no cautions on edge");
                for(FieldEdges.Entry e:dialog.visible)ok(e.mask>0,"lost edge filter");
                dialog.location.setSelectedIndex(2);
                for(FieldEdges.Entry e:dialog.visible)ok(e.mask==0,"interior filter");
                dialog.kind.setSelectedIndex(1);
                for(FieldEdges.Entry e:dialog.visible)ok(e.id==0,"omitted filter");
                dialog.kind.setSelectedIndex(3);
                for(FieldEdges.Entry e:dialog.visible)ok(e.first,"first look filter");
                dialog.kind.setSelectedIndex(4);
                for(FieldEdges.Entry e:dialog.visible)ok(e.inspect&&e.id>0,"counted first");
                dialog.kind.setSelectedIndex(5);
                for(FieldEdges.Entry e:dialog.visible)ok(e.inspect||e.first,"combined focus");
                dialog.dispose();
            });
            ui(()->ok(original==d.a.result&&rev==d.revision&&d.inspector.focus<0,"cancel"));
            show();ui(()->{
                dialog.kind.setSelectedIndex(0);
                dialog.table.getRowSorter().toggleSortOrder(0);
                dialog.table.getRowSorter().toggleSortOrder(0);
                dialog.table.setRowSelectionInterval(0,0);
                chosen=dialog.visible.get(dialog.visible.size()-1).index;
                ok(dialog.current().index==chosen,"selected wrong model row");
                dialog.visit.doClick(1);
            });
            ui(()->{
                ok(d.inspector.focus==chosen&&d.inspector.mark.isSelected()&&!d.hidden,"did not locate pin");
                ok(original==d.a.result&&rev==d.revision&&d.a.cellEdits.isEmpty()&&d.a.instanceEdits.isEmpty()
                    &&d.a.survey==null&&d.a.kept.isEmpty(),"navigation edited image");
            });
            System.out.println("EdgeDesktopTest OK "+count);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}
