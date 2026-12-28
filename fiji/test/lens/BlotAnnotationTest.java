package lens;
import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;
public final class BlotAnnotationTest {
    static void run(int depth,boolean dark){
        int w=360,h=180,m=depth==16?257:1,sign=dark?-1:1;
        ImageProcessor ip=depth==8?new ByteProcessor(w,h):depth==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        int bg=(dark?225:30)*m;
        for(int j=0;j<w*h;j++)ip.setf(j,bg+m*(j%3));
        int ink=(dark?4:251)*m;
        for(int y=40;y<108;y++)for(int x=30;x<330;x++){
            if(y>=44&&y<104&&x>=34&&x<326)continue;
            if(y<44||y>=104)ip.setf(x,y,ink);
        }
        require(BlotAnnotation.detect(ip,dark).isEmpty(),"horizontal streak is not a frame");
        for(int y=44;y<104;y++)for(int x=0;x<4;x++)ip.setf(30+x,y,ink);
        require(BlotAnnotation.detect(ip,dark).isEmpty(),"open edge");
        for(int y=44;y<104;y++)for(int x=0;x<4;x++)ip.setf(326+x,y,ink);
        for(int k=0;k<6;k++)for(int y=68;y<76;y++)for(int x=44+k*49;x<73+k*49;x++)ip.setf(x,y,bg+sign*58*m);
        ImagePlus image=new ImagePlus("drawn",ip),copy=image.duplicate();
        require(BlotAnnotation.detect(ip,dark).size()==4&&BlotAnnotation.detect(ip,!dark).isEmpty(),"complete frame");
        Settings s=new Settings();s.polarity=sign;
        Analysis a=WholeBlot.find(image,s);
        require(a.printed&&a.alerts.contains(BlotAnnotation.WARNING),"warning");
        require(PixelGuard.same(image,copy),"source touched");
        int n=0;for(Row row:a.rows)for(Band b:row.bands)if(Math.abs(b.rect.getCenterY()-72)<12)n++;
        require(n==6,"interior was lost "+n);
        require(WholeBlotQuant.measure(a,0,0).notes().contains("印刷"),"QC missing");
        Analysis unit=new Analysis(image,s,dark);
        Row r=unit.manual(new Rectangle(44,68,29,8),1);unit.rows.add(r);
        for(int y=68;y<76;y++)for(int x=44;x<73;x++)ip.setf(x,y,(dark?6:249)*m);
        WholeBlotQuant.Item q=WholeBlotQuant.measure(unit,0,0);
        require(q.clipped==0&&q.notes().contains("平台")==(depth!=32),"near limit");
        require(q.raw==(dark?6:249)*m*29.*8,"modified integral");
    }
    public static void main(String[] args){
        WholeBlotContextTest.checks=0;
        for(int depth:new int[]{8,16,32})for(boolean dark:new boolean[]{true,false})run(depth,dark);
        System.out.println("BlotAnnotationTest OK "+WholeBlotContextTest.checks);
    }
}