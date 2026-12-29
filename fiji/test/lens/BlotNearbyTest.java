package lens;
import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;
import static lens.WholeBlotGridTest.rejected;

public class BlotNearbyTest {
    static final Rectangle AREA=new Rectangle(0,20,420,108);
    static ImagePlus plane(int bits,boolean dark,int mode){
        int sign=dark?-1:1;
        ImageProcessor p=bits==8?new ByteProcessor(420,148):bits==16?new ShortProcessor(420,148):new FloatProcessor(420,148);
        for(int x=0;x<420;x++)for(int y=0;y<148;y++){
            int lane=x/70;boolean inside=x%70>=5&&x%70<65;
            int u=y-20;
            double v=(inside&&u>=45&&u<=55)?25+lane:0;
            if(mode==1&&(u<17||u>=92)&&inside)v=78;
            if(mode==2&&lane>=2)v=0;
            if(mode==3)v=u>=45&&u<=55?90:0;
            if(mode==4)v=u*.29;
            if(mode==5)v=inside&&u==50?60:0;
            if(mode==6)v=inside&&((u>=36&&u<45)||(u>=66&&u<75))?60:0;
            if(mode==7&&lane==1)v=0;
            p.setf(x,y,(float)((bits==8?1:bits==16?145:.011)*(128+sign*v)));
        }
        return new ImagePlus("sample",p);
    }
    static WholeBlotGrid build(ImagePlus im,boolean dark,int fixed){
        Settings s=new Settings();s.polarity=dark?-1:1;s.height=fixed;
        return new WholeBlotGrid(new Analysis(im,s,dark),AREA,6,-1);
    }
    static void verify(int bits,boolean dark,Path folder)throws Exception{
        ImagePlus im=plane(bits,dark,1),copy=im.duplicate();
        WholeBlotGrid g=build(im,dark,0);
        g.map(BlotLanes.simple(6,""));
        WholeBlotGrid.Slot first=g.slots[0];
        require(first.nearby!=null&&first.extra()&&first.priority(),"expected weak rescue "+bits+" "+dark);
        require(first.confidence().contains("近峰")&&!first.suggested(),"distinguish ordinary");
        g.index=0;
        BlotNearby q=first.nearby;
        WholeBlotQuant.Item base=g.preview(first.candidate),trial=g.preview(q.box,true);
        require(g.todo()==6&&g.owner.rows.isEmpty()&&!first.usedNearby&&trial.net>0&&base.net<0,"trial before commit");
        require(q.box.x==first.candidate.x&&q.box.width==first.candidate.width&&q.box.contains(26,70)&&
            q.above.getMaxY()<q.box.y&&q.below.y>q.box.getMaxY(),"two separated strips");
        ImagePlus proof=im.duplicate();
        int[] marks=new int[proof.getWidth()*proof.getHeight()];
        marks[q.above.y*proof.getWidth()+q.above.x]=0xff0000;
        marks[q.above.y*proof.getWidth()+q.above.x+1]=0xff0000;
        BlotColor.attach(proof,marks);
        WholeBlotGrid marked=build(proof,dark,0);
        marked.index=0;
        require(marked.owner.marks!=null,"visible colour warning");
        rejected(()->marked.preview(q.box,true));rejected(()->marked.decide(q.box,true));
        require(marked.todo()==6,"colour not confirmed");proof.flush();
        Rectangle handmade=new Rectangle(q.box);handmade.translate(0,1);
        rejected(()->g.decide(handmade,true));rejected(()->g.preview(handmade,true));
        require(g.todo()==6,"invalid acceptance");
        Row r=new Row();r.bands.add(new Band(q.above,true));g.owner.rows.add(r);
        rejected(()->g.decide(q.box,true));rejected(()->g.preview(q.box,true));g.owner.rows.clear();
        g.decide(q.box,true);g.index=1;
        Rectangle cross=new Rectangle(q.above.x+q.above.width-3,q.above.y,40,4);
        rejected(()->g.decide(cross));
        g.decide(translate(g.slots[1].nearby.box));
        while(g.todo()>0)g.decide(null);
        int j=g.commit();Row kept=g.owner.rows.get(j);
        require(kept.bands.size()==2&&!kept.include&&kept.bands.get(0).gridLane==1,"explicit commit");
        Band b=g.owner.snapshot().get(j).bands.get(0);
        require(b.background.equals(q.above)&&b.lowerBackground.equals(q.below)&&b.choice==Band.Choice.ACCEPT,"persistent approved pair");
        require(kept.bands.get(1).background==null&&kept.bands.get(1).edited,"hand-drawn has own background");
        WholeBlotQuant.Item accepted=WholeBlotQuant.measure(g.owner,j,0);
        require(accepted.net==trial.net&&accepted.raw==trial.raw&&accepted.notes().contains("已单独核定"),"same trial");
        require(PixelGuard.same(im,copy),"unchanged image");
        if(dark&&bits==8){
            kept.include=true;
            Path basePath=Files.createTempDirectory(folder,"close-measure");
            Path stored=WholeBlotStore.export(basePath,g.owner,"near",1,1,Collections.emptyList());
            String data=Files.readAllLines(stored.resolve("bands.csv")).get(1);
            require(data.contains("reviewed_pair")&&data.contains("已单独核定"),"export pair");
        }
        for(int mode:new int[]{2,3,4,5,6}){
            WholeBlotGrid negative=build(plane(bits,dark,mode),dark,0);
            for(WholeBlotGrid.Slot s:negative.slots)require(s.nearby==null,"guard "+mode+" "+bits+" "+dark);
        }
        WholeBlotGrid fixed=build(im,dark,12);
        for(WholeBlotGrid.Slot s:fixed.slots)require(s.nearby==null,"respect height");
        WholeBlotGrid empty=build(plane(bits,dark,7),dark,0);
        require(empty.slots[0].nearby!=null&&empty.slots[1].nearby==null,"never interpolate missing slot");
        empty.map(BlotLanes.simple(6,"2,3,4,6"));
        for(WholeBlotGrid.Slot s:empty.slots)require(s.nearby==null,"no excluded support");
    }
    static Rectangle translate(Rectangle r){Rectangle b=new Rectangle(r);b.translate(0,1);return b;}
    public static void main(String[] args)throws Exception{
        WholeBlotContextTest.checks=0;
        for(int bits:new int[]{8,16,32})for(boolean dark:new boolean[]{false,true})verify(bits,dark,Paths.get(args[0]));
        System.out.println("BlotNearbyTest OK "+WholeBlotContextTest.checks);
    }
}
