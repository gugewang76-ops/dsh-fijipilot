package lens;
import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.util.Arrays;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;

public final class BlotEvidenceTest {
    static void plateau(int shallow,boolean fixed,boolean uneven) {
        Settings s=new Settings();s.width=fixed?20:0;s.polarity=-1;
        Grid g=new Grid(new ImagePlus("empty",new ByteProcessor(240,100)),s);
        Arrays.fill(g.values,0);
        Row row=new Row();
        for(int i=0;i<4;i++){
            int left=22+i*50;
            row.bands.add(new Band(new Rectangle(left-10,45,20,10),false));
            row.bands.add(new Band(new Rectangle(left+12,45+(uneven?6:0),20,10),false));
            for(int y=47;y<=53;y++)for(int x=left-5;x<=left+27;x++)
                g.values[y*240+x]=x>left+4&&x<left+18?(i<shallow?70:10):100;
        }
        BlotPlateau.review(g,s,row,g.w);
        boolean join=shallow==4&&!fixed&&!uneven;
        require(row.bands.size()==(join?4:8),"incorrect lane count");
        require(row.alerts.isEmpty()!=join,"missing notice");
        for(int i=0;i<row.bands.size();i++){
            Rectangle r=row.bands.get(i).rect;
            require(r.width==(join?42:20),"unexpected width");
            require(r.getCenterX()==(join?33+i*50:22+(i/2)*50+(i%2)*22),"unexpected centre");
            if(i>0)require(!r.intersects(row.bands.get(i-1).rect),"overlap");
        }
    }
    static void risk(int depth,boolean dark) {
        int w=240,h=100,scale=depth==16?100:1;
        ImageProcessor ip=depth==8?new ByteProcessor(w,h):depth==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        int d=dark?-1:1,bg=dark?170:80;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int delta=2*((x+y)%5-2);
            if(y>=48&&y<=51&&x>=5&&x<55)delta+=d*32;
            if(y>=44&&y<56&&x>=65&&x<115)delta+=d*68;
            ip.setf(x,y,(bg+delta)*scale);
        }
        Settings s=new Settings();s.height=24;s.gap=2;
        ImagePlus im=new ImagePlus("lanes",ip),original=im.duplicate();
        Analysis a=new Analysis(im,s,dark);
        WholeBlotGrid g=new WholeBlotGrid(a,new Rectangle(0,10,w,80),4,-1);
        WholeBlotGrid.Slot thin=g.slots[0],full=g.slots[1];
        require(thin.signal&&thin.conflict&&thin.suggested()&&thin.priority(),"thin high peak");
        require(thin.confidence().contains("整框不符"),"ambiguous signal status");
        require(full.signal&&!full.conflict&&!full.noBackground,"ordinary lane");
        require(!g.slots[2].conflict&&!g.slots[2].suggested(),"background proposed");
        require(a.rows.isEmpty()&&g.todo()==4&&PixelGuard.same(im,original),"preview mutation");
        g.exclude("1");require(!thin.suggested()&&!thin.priority(),"excluded lane remained");
        s.gap=100;
        WholeBlotGrid missing=new WholeBlotGrid(new Analysis(im,s,dark),new Rectangle(0,10,w,80),4,-1);
        require(missing.slots[1].noBackground&&missing.slots[1].confidence().contains("背景不足"),"no background");
    }
    public static void main(String[] args){
        WholeBlotContextTest.checks=0;
        plateau(4,false,false);plateau(4,true,false);plateau(1,false,false);plateau(0,false,false);plateau(4,false,true);
        for(boolean dark:new boolean[]{false,true})for(int depth:new int[]{8,16,32})risk(depth,dark);
        System.out.println("BlotEvidenceTest "+WholeBlotContextTest.checks+" checks");
    }
}
