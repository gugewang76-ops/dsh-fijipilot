package lens;
import ij.ImageJ;
import javax.swing.*;
import java.nio.file.*;
import static lens.PeakDesktopTest.*;
import static lens.BlotLanesDesktopTest.picture;
import static lens.BlotLanesDesktopTest.await;

/** Inspect actual slope controls and undo in ImageJ, including a skipped intermediate lane. */
public final class InterpolationDesktopTest {
    static void mark(int lo,int hi){
        d.start.setValue(lo);d.end.setValue(hi);click("add");click("confirm");
    }
    static void pickLane(int n){d.table.setRowSelectionInterval(n-1,n-1);}
    static void exercise(Path directory,boolean useStudy){
        int low=useStudy?730:13,hi=useStudy?754:31;
        int endA=useStudy?750:19,endB=useStudy?774:37;
        need(!d.slopes.isEnabled(),"no slope");
        mark(low,hi);
        pickLane(4);mark(endA,endB);
        pickLane(2);
        need(d.slopes.isEnabled()&&d.slopes.getItemCount()==2,"anchors");
        int revision=d.book.revision;
        d.slopes.setSelectedIndex(1);
        need(d.draft!=null&&d.draft.guide!=null&&d.book.revision==revision&&d.trace.items.isEmpty(),"preview");
        need(d.draft.first+d.trace.span.y==(useStudy?737:15),"estimated rows");
        need(!d.buttons.get("confirm").isEnabled()&&!d.buttons.get("copy").isEnabled()&&d.buttons.get("add").isEnabled(),"guards");
        picture(d,directory,useStudy?"slope-study.png":"slope-preview.png");
        click("reset");need(d.draft==null&&d.guide==null&&d.book.revision==revision,"reset");
        d.slopes.setSelectedIndex(1);
        int proposed=(Integer)d.start.getValue();
        d.start.setValue(proposed+1);
        need(d.draft.guide!=null&&d.draft.origin().equals("interpolated-edited"),"trace edit");
        click("add");click("undo");
        need(d.trace.items.isEmpty(),"undo sample");
        d.slopes.setSelectedIndex(1);click("add");click("confirm");
        if(useStudy){
            pickLane(3);
            need(d.options.list.get(0).left.lane==1,"no chain");
            d.slopes.setSelectedIndex(1);click("add");click("confirm");
        }
        need(d.book.pending()==0,"confirmed");
        pickLane(4);click("reopen");
        need(PeakInterpolation.stale(d.book)>0&&d.flagged.get(LanePeaks.MAX),"stale source");
        click("undo");need(PeakInterpolation.stale(d.book)==0,"restore source");
        d.save(directory);
    }
    public static void main(String[] args){
        try{
            new ImageJ(ImageJ.STANDALONE);
            start(args);
            Path directory=Paths.get(args[0]);
            SwingUtilities.invokeAndWait(()->exercise(directory,args.length>1));await(()->!d.busy);
            SwingUtilities.invokeAndWait(()->{
                need(d.saved!=null&&Files.exists(d.saved.resolve("interpolation.csv")),"audit exported");
                click("close");
            });
            await(()->!panel.busy);
            SwingUtilities.invokeAndWait(()->{panel.dispose();desk.shutdown();orig.changes=false;orig.close();});
            System.out.println("InterpolationDesktopTest OK "+checks+" "+d.saved);System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
