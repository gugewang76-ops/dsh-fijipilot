package lens;

import java.awt.Rectangle;
import ij.ImagePlus;
import ij.process.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;

public class BlotFrameTest {
    static void exercise(boolean dark,boolean top,int bits){
        int w=480,h=80;
        ImageProcessor p=bits==8?new ByteProcessor(w,h):bits==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        int factor=bits==16?80:1;
        int sign=dark?-1:1;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int lane=x/40;
            int signal=y>=36&&y<44&&x%40>=4&&x%40<36?(lane==5?0:lane<4?86:9):0;
            p.setf(x,y,factor*(125+x%3+sign*signal));
        }
        Rectangle all=new Rectangle(0,0,w,h);
        require(BlotFrame.interior(p,all,dark,0).equals(all),"unprinted");
        int first=top?0:h-7;
        for(int y=first;y<first+7;y++)for(int x=0;x<w-40;x++)p.setf(x,y,factor*(125+sign*43));
        require(BlotFrame.interior(p,all,dark,0).equals(all),"partial strip");
        for(int y=first;y<first+7;y++)for(int x=w-40;x<w;x++)p.setf(x,y,factor*(125+sign*43));
        Rectangle inner=BlotFrame.interior(p,all,dark,0);
        require(inner.equals(new Rectangle(0,top?7:0,w,h-7)),"trim exact straight edge");
        require(BlotFrame.interior(p,all,dark,h).equals(all),"user specified full height");
        ImagePlus im=new ImagePlus("panel",p),copy=im.duplicate();
        Analysis a=new Analysis(im,new Settings(),dark);
        WholeBlotGrid grid=new WholeBlotGrid(a,all,12,-1);
        for(int k=0;k<12;k++){
            WholeBlotGrid.Slot s=grid.slots[grid.index];
            require(s.suggested()==(grid.index!=5),"false or missing band "+grid.index);
            grid.decide(grid.index==5?null:s.candidate);
        }
        Row result=grid.reviewed();a.rows.add(result);result.include=true;
        require(result.frameRisk&&a.snapshot().get(0).frameRisk&&result.gridArea.equals(all),"scope or notice");
        BlotAudit audit=BlotAudit.inspect(a);
        for(WholeBlotQuant.Item item:audit.values.get(0)){
            Rectangle b=item.band.rect;double sum=0;
            for(int x=b.x;x<b.x+b.width;x++)for(int y=b.y;y<b.y+b.height;y++)sum+=copy.getProcessor().getf(x,y);
            require(item.raw==sum&&item.notes().contains("横线"),"raw changed");
        }
        require(PixelGuard.same(im,copy),"source changed");
    }
    public static void main(String[] args){
        WholeBlotContextTest.checks=0;
        for(int depth:new int[]{8,16,32})for(boolean d:new boolean[]{false,true})for(boolean top:new boolean[]{true,false})exercise(d,top,depth);
        System.out.println("BlotFrameTest OK "+WholeBlotContextTest.checks);
    }
}
