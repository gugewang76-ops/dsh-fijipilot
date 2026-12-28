package lens;
import java.util.*;
import java.awt.Rectangle;
import ij.ImagePlus;
import ij.process.*;
import lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Geometry, numeric invariants and failure cases independent of training data. */
public final class WholeBlotTrackTest {
    static int checks;
    static void expect(boolean ok,String detail){
        if(!ok)throw new AssertionError(detail);
        checks++;
    }
    static void reject(Runnable r){
        try{r.run();throw new AssertionError("missing rejection");}
        catch(IllegalArgumentException expected){checks++;}
    }
    static Analysis testMask(boolean dark,int slope,boolean doublet,boolean absent){
        int n=9,dx=38;
        ShortProcessor ip=new ShortProcessor(n*dx+20,130);
        int sign=dark?-1:1;
        for(int y=0;y<ip.getHeight();y++)for(int x=0;x<ip.getWidth();x++)ip.set(x,y,20000+2*y+(x*31)%33);
        for(int lane=0;lane<n;lane++){
            if(absent&&lane==6)continue;
            int mid=65+(lane-4)*slope;
            for(int x=14+lane*dx;x<44+lane*dx;x++){
                for(int y=mid-4;y<mid+4;y++)ip.set(x,y,ip.get(x,y)+sign*(5000+200*lane));
                if(doublet&&lane==3)for(int y=mid+22;y<mid+29;y++)ip.set(x,y,ip.get(x,y)+sign*3500);
            }
        }
        return new Analysis(new ImagePlus("test",ip),new Settings(),dark);
    }
    static void slope(boolean dark,int dy,boolean missing){
        Analysis a=testMask(dark,dy,false,missing);
        ShortProcessor ip=(ShortProcessor)a.plane.getProcessor();
        short[] original=((short[])ip.getPixels()).clone();
        Rectangle r=new Rectangle(10,25,342,80);
        WholeBlotGrid grid=new WholeBlotGrid(a,r,9,-1);
        expect(grid.slots[0].tracked==(dy!=0),"trend detection");
        for(int i=0;i<9;i++){
            WholeBlotGrid.Slot q=grid.slots[i];
            expect(r.contains(q.candidate),"outside row");
            if(missing&&i==6){expect(!q.suggested(),"predicted an empty lane");continue;}
            expect(q.suggested(),"missed "+i);
            expect(Math.abs(q.candidate.getCenterY()-(65+(i-4)*dy))<=2,"failed to follow raw band "+dy+" / "+i);
        }
        reject(()->grid.reviewed());
        while(grid.todo()>0)grid.decide(missing&&grid.index==6?null:grid.slots[grid.index].candidate);
        expect(a.rows.isEmpty(),"review mutated data");
        Row row=grid.reviewed();
        a.rows.add(row);
        expect(row.bands.size()==(missing?8:9),"wrong count after exclusion");
        for(int i=0;i<row.bands.size();i++){
            WholeBlotQuant.Item q=WholeBlotQuant.measure(a,0,i);
            Rectangle rect=q.band.rect;long sum=0;
            for(int x=rect.x;x<rect.x+rect.width;x++)for(int y=rect.y;y<rect.y+rect.height;y++)sum+=ip.get(x,y);
            expect(sum==q.raw,"raw sum changed");
            if(dy!=0){
                int j=q.band.gridLane-1;
                double goal=30.*8*(5000+200*j);
                expect(Math.abs(q.profileNet/goal-1)<1e-7&&r.contains(q.profileRect),"gradient profile "+q.profileNet+" vs "+goal);
                expect(Math.abs(q.columnNet/goal-1)<1e-7,"slope net "+q.columnNet+" vs "+goal);
            }
        }
        expect(Arrays.equals(original,(short[])ip.getPixels()),"source changed");
        WholeBlot.find(a.plane,a.settings);
        expect(Arrays.equals(original,(short[])ip.getPixels()),"automatic slope modified source");
    }
    public static void main(String[] args){
        for(boolean dark:new boolean[]{true,false}){
            for(int dy:new int[]{-4,0,4})for(boolean missing:new boolean[]{false,true})slope(dark,dy,missing);
            Analysis a=testMask(dark,2,true,false);
            WholeBlotGrid g=new WholeBlotGrid(a,new Rectangle(10,25,342,80),9,-1);
            expect(g.slots[3].multiple&&g.slots[3].priority(),"doublet not flagged");
            while(g.todo()>0)g.decide(g.slots[g.index].candidate);
            expect(g.reviewed().alerts.toString().contains("不同高度"),"doublet missing from audit");
            a.rows.add(g.reviewed());
            Row row=a.rows.get(0);Band first=row.bands.get(0);
            first.rect.y=row.gridArea.y+1;
            WholeBlotQuant.Item edge=WholeBlotQuant.measure(a,0,0);
            expect(Double.isNaN(edge.localNet)&&edge.notes().contains("空间不足"),"unsafe local estimate");
            expect(edge.notes().contains("常规背景越出"),"outside-row warning");
            first.background=new Rectangle(12,2,14,10);
            WholeBlotQuant.Item hand=WholeBlotQuant.measure(a,0,0);
            expect(Double.isNaN(hand.localNet)&&Double.isNaN(hand.profileNet)&&Double.isFinite(hand.net)&&hand.strips.get(0).equals(first.background),"manual precedence");
        }
        FloatProcessor bad=new FloatProcessor(160,54);
        bad.setf(5,2,1.25f);bad.setf(159,53,Float.NaN);
        Analysis a=new Analysis(new ImagePlus("invalid",bad),new Settings(),true);
        reject(()->new WholeBlotGrid(a,new Rectangle(0,0,160,54),4,-1));
        bad.setf(159,53,Float.POSITIVE_INFINITY);
        reject(()->new WholeBlotGrid(a,new Rectangle(0,0,160,54),4,-1));
        System.out.println("WholeBlotTrackTest PASS "+checks);
    }
}