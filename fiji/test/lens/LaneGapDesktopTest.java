package lens;

import ij.ImageJ;
import ij.ImagePlus;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.ArrayList;
import static lens.BlotLanesDesktopTest.*;
import static lens.BlotLanes.Role.*;

/** Exercise the actual modal sequence, cancellation, staging, export and undo. */
public final class LaneGapDesktopTest {
    static <T extends Window> T shown(Class<T> type,Window owner)throws Exception{
        final Window[] found={null};
        await(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&type.isInstance(w)&&w.getOwner()==owner){
                found[0]=w;return true;
            }
            return false;
        });
        return type.cast(found[0]);
    }
    static BlotLaneDialog begin(Rectangle region,String command)throws Exception{
        SwingUtilities.invokeLater(()->{
            panel.work.setRoi(region);panel.lanes.setText("12");panel.excluded.setText("11");
            panel.buttons.get(command).doClick(0);
        });
        BlotLaneDialog d=shown(BlotLaneDialog.class,panel);
        SwingUtilities.invokeAndWait(()->{
            need(d.grid.slots.length==12&&d.suggestion!=null&&d.suggestion.position==7&&d.diagnose.isShowing(),"alert");
            need(d.start.isEnabled()&&d.sheet().omit(11),"default");
            d.model.setValueAt("P1",0,2);d.model.setValueAt("P7",6,2);d.model.setValueAt("P12",11,2);
        });
        return d;
    }
    static LaneGapDialog view(BlotLaneDialog parent)throws Exception{
        SwingUtilities.invokeLater(()->parent.diagnose.doClick(0));
        LaneGapDialog d=shown(LaneGapDialog.class,parent);
        SwingUtilities.invokeAndWait(()->{
            need(!d.verified.isSelected()&&!d.empty.isEnabled()&&!d.sample.isEnabled(),"implicit insertion");
            need(d.getWidth()<=d.getGraphicsConfiguration().getBounds().width,"oversize");
        });
        return d;
    }
    static BlotLaneDialog insert(BlotLaneDialog parent,BlotLanes.Role decision)throws Exception{
        LaneGapDialog d=view(parent);
        SwingUtilities.invokeLater(()->{
            d.verified.doClick(0);
            need(d.empty.isEnabled()&&d.sample.isEnabled(),"explicit confirmation");
            (decision==SAMPLE?d.sample:d.empty).doClick(0);
        });
        BlotLaneDialog revised=shown(BlotLaneDialog.class,parent);
        SwingUtilities.invokeAndWait(()->{
            BlotLanes edited=revised.sheet();
            need(revised.applied==parent.suggestion&&revised.suggestion==null&&!revised.diagnose.isShowing(),"recursive insert");
            need(revised.grid.replace==parent.grid.replace&&revised.modes.getSelectedItem()==parent.modes.getSelectedItem(),"anchor");
            need(edited.n==13&&edited.role(7)==decision&&edited.code(7).isEmpty(),"purpose");
            need(edited.code(8).equals("P7")&&edited.code(13).equals("P12")&&edited.omit(12),"labels");
            need(revised.table.getSelectedRow()==6&&revised.start.isEnabled(),"focus");
        });
        return revised;
    }
    static void run(Path root,ImagePlus im,Rectangle area,boolean external)throws Exception{
        SwingUtilities.invokeAndWait(()->{
            source=im;source.show();source.setRoi(4,8,12,18);
            WholeBlotPanel.open(null);
            for(Frame f:Frame.getFrames())if(f instanceof WholeBlotPanel)panel=(WholeBlotPanel)f;
        });
        await(()->panel!=null&&panel.result!=null&&!panel.busy&&panel.work!=null);
        if(!external)SwingUtilities.invokeAndWait(()->{
            // Use explicit anchors on the synthetic plate. The real plate uses the untouched scan.
            panel.direction.setSelectedIndex(1);
            panel.result=new WholeBlot.Analysis(panel.result.plane,panel.read(),true);
            panel.result.rows.add(panel.result.manual(area,12));
            panel.render(0,0);
        });
        int prior=panel.result.rows.size();
        int original=panel.result.rows.get(0).bands.size();
        int logged=panel.events.size();
        need(panel.result.dark&&prior==1,"expected single dark row");
        int outside=BlotTarget.outside(panel.result.rows.get(0),area);
        need(outside==(external?1:0),"outside "+outside);
        BlotLaneDialog same=begin(area,"grid");
        LaneGapDialog canceled=view(same);
        SwingUtilities.invokeAndWait(()->{
            canceled.verified.doClick(0);canceled.verified.doClick(0);
            need(!canceled.sample.isEnabled()&&!canceled.empty.isEnabled(),"unchecked");
            picture(canceled.getRootPane(),root,"lane-gap.png");
            canceled.back.doClick(0);
        });
        SwingUtilities.invokeAndWait(()->{
            need(canceled.choice==null&&same.isShowing()&&same.sheet().code(7).equals("P7"),"return");
            if(external)need(same.message.getText().contains("排框外"),"outside warning");
            same.modes.setSelectedItem(BlotTarget.Mode.FOLLOW);
        });
        BlotLaneDialog alternative=insert(same,SAMPLE);
        SwingUtilities.invokeAndWait(()->{
            alternative.model.setValueAt("Other",0,2);
            alternative.dispose();
        });
        SwingUtilities.invokeAndWait(()->{
            need(same.isShowing()&&same.sheet().code(1).equals("P1")&&same.sheet().n==12,"nested cancel");
            same.modes.setSelectedItem(BlotTarget.Mode.SEARCH);
            same.start.doClick(0);
        });
        await(()->panel.grid!=null);
        SwingUtilities.invokeAndWait(()->{
            need(panel.grid.slots.length==12&&panel.grid.spacingLog.contains("沿用"),"ignore alert");
            panel.buttons.get("stop").doClick(0);
            need(panel.events.size()==logged&&panel.lanes.getText().equals("12")&&panel.excluded.getText().equals("11"),"stop original");
        });
        for(int i=0;i<2;i++){
            BlotLaneDialog first=begin(area,i==0?"grid":"map");
            BlotLaneDialog revised=insert(first,EMPTY);
            SwingUtilities.invokeAndWait(()->{
                picture(revised.getRootPane(),root,"lane-table.png");
                revised.start.doClick(0);
            });
            await(()->panel.grid!=null);
            SwingUtilities.invokeAndWait(()->{
                need(panel.grid.slots.length==13&&panel.grid.todo()==11&&panel.grid.slots[6].excluded&&panel.grid.slots[11].excluded,"staged");
                need(panel.grid.spacingLog.contains("空道")&&panel.lanes.getText().equals("13")&&panel.excluded.getText().equals("7,12"),"mapped fields");
                need(panel.events.size()==logged&&panel.result.rows.get(0).bands.size()==original,"staging leaked");
            });
            if(i==0)SwingUtilities.invokeAndWait(()->{
                panel.buttons.get("stop").doClick(0);
                need(panel.grid==null&&panel.events.size()==logged&&panel.lanes.getText().equals("12")&&panel.excluded.getText().equals("11"),"cancel restored fields");
            });
        }
        SwingUtilities.invokeAndWait(()->{
            for(int k=0;k<11;k++){
                int previous=panel.grid.todo();panel.buttons.get("accept").doClick(0);need(panel.grid.todo()<previous,"accept "+k);
            }
            need(panel.grid.todo()==0&&panel.buttons.get("finish").isEnabled(),"finish");
        });
        SwingUtilities.invokeLater(()->panel.buttons.get("finish").doClick(0));
        await(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof JDialog){
                JOptionPane pane=findPane(w);
                if(pane==null)continue;
                String q=String.valueOf(pane.getMessage());
                need(q.contains("11 / 13")&&q.contains("7, 12")&&q.contains("排框外")==external,"impact "+q);
                pane.setValue(JOptionPane.NO_OPTION);return true;
            }
            return false;
        });
        SwingUtilities.invokeAndWait(()->need(panel.grid!=null&&panel.events.size()==logged,"no"));
        confirm();
        SwingUtilities.invokeAndWait(()->{
            WholeBlot.Row row=panel.result.rows.get(0);
            need(!row.include&&row.gridCount==13&&row.bands.size()==11&&row.excluded.get(7)&&row.sample(8).equals("P7"),"row");
            need(panel.lanes.getText().equals("13")&&panel.excluded.getText().equals("7,12"),"committed fields");
            need(panel.events.stream().filter(s->s.contains("道距核对")&&s.contains("空道")).count()==1,"logged choice");
            need(panel.events.stream().anyMatch(s->s.contains("移出表格的排框外原框数 1"))==external,"logged partial row");
            row.include=true;
            try{
                Path export=WholeBlotStore.export(root,panel.result,"spacing",1,1,new ArrayList<String>(panel.events));
                need(Files.readAllLines(export.resolve("bands.csv")).size()==12,"export measured");
                java.util.List<String> load=Files.readAllLines(export.resolve("lane-map.csv"));
                need(load.size()==14&&load.get(7).contains("empty")&&load.get(8).contains("P7")&&load.get(13).contains("P12"),"export map");
                need(Files.readAllLines(export.resolve("events.txt")).stream().anyMatch(s->s.contains("道距核对")&&s.contains("第 7 位")&&s.contains("最终 13 道")),"export note");
            }catch(Exception failure){throw new AssertionError(failure);}
            panel.buttons.get("undo").doClick(0);
            need(panel.result.rows.get(0).gridCount==0&&panel.result.rows.get(0).bands.size()==original,"undo");
            need(source.getRoi().getBounds().equals(new Rectangle(4,8,12,18))&&PixelGuard.same(panel.result.plane,source),"source unchanged");
            source.changes=false;panel.dispose();source.close();
        });
        System.out.println("LaneGapDesktopTest real="+external+" OK "+checks);
    }
    public static void main(String[] args){
        try{
            new ImageJ(ImageJ.STANDALONE);
            run(Paths.get(args[0]),LaneSpacingTest.strip(true,7),LaneSpacingTest.box(),false);System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }
}
