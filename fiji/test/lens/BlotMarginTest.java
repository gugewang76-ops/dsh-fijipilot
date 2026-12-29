package lens;
import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.util.Arrays;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static lens.WholeBlotContextTest.require;

public class BlotMarginTest {
    static void reject(){
        for(int scenario=0;scenario<7;scenario++){
            int w=512,h=200;
            float[] f=new float[w*h];
            for(int x=0;x<w;x++){
                for(int y=0;y<h;y++){
                    boolean top=y<22,bottom=y>=181;
                    if(scenario==0)bottom=false;
                    if(scenario==1&&x>395)top=false;
                    if(scenario==2&&y<2)top=false;
                    if(scenario==3)top=y<42;
                    if(scenario==4)top=y<10+x/23;
                    if(scenario==5){top=y<8;bottom=y>=192;}
                    if(scenario==6&&y>=22&&y<29)f[y*w+x]=37;
                    if(top||bottom)f[y*w+x]=100;
                }
            }
            float[] before=f.clone();
            require(BlotMargin.mask(f,w,h,100)==null&&Arrays.equals(f,before),"ambiguous edge "+scenario);
        }
        require(BlotMargin.mask(new float[80*250],80,250,20)==null,"small plane");
    }
    static void film(boolean dark,int bits,int scale){
        int w=720*scale,h=220*scale,sign=dark?-1:1;
        ImageProcessor p=bits==8?new ByteProcessor(w,h):bits==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int xx=x/scale,yy=y/scale;
            boolean frame=yy<20+xx/180||yy>=220-21+xx/240;
            boolean band=xx>=60&&xx<660&&xx%60>=8&&xx%60<52;
            int value=frame?120:band&&yy>=103&&yy<113?79:band&&yy>=31&&yy<37?43:0;
            p.setf(x,y,(bits==16?255:1)*(128+sign*value));
        }
        ImagePlus im=new ImagePlus("frame",p),copy=im.duplicate();
        Settings s=new Settings();s.polarity=sign;
        Grid g=new Grid(im,s);
        require(g.margin!=null&&g.margin.changed>g.w*30,"slope "+bits+" "+scale);
        require(g.margin.note(g.step).contains("原图"),"inform operator");
        Row rim=new Row(),valid=new Row();
        for(int i=0;i<6;i++){
            int x=90+i*60;
            rim.bands.add(new Band(new Rectangle((x-15)*scale,(20+x/180-2)*scale,30*scale,4*scale),false));
            valid.bands.add(new Band(new Rectangle((x-15)*scale,31*scale,30*scale,6*scale),false));
        }
        require(g.margin.followsEdge(g,rim)&&!g.margin.followsEdge(g,valid),"rim vs adjacent");
        Analysis a=WholeBlot.find(im,s);
        int middle=0,near=0;
        for(Row r:a.rows){
            require(!r.include,"automatic inclusion");
            for(Band b:r.bands){
                double cy=b.rect.getCenterY()/scale;
                if(Math.abs(cy-108)<5)middle++;
                if(Math.abs(cy-34)<5)near++;
            }
        }
        require(middle==10&&near==10,"adjacent strip "+middle+" "+near);
        require(PixelGuard.same(im,copy),"raw pixels");
    }
    static void sparse(boolean dark,boolean flipped){
        int w=480,h=100,sign=dark?-1:1;
        ByteProcessor p=new ByteProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int lane=x/60,cy=lane==2?26:lane==5?71:28;
            int v=lane==2||lane==5?65:lane==7?1:0;
            boolean signal=Math.abs(y-cy)<=4&&x%60>=7&&x%60<53;
            p.setf(x,flipped?h-1-y:y,128+sign*(signal?v:0));
        }
        ImagePlus im=new ImagePlus("sparse",p),copy=im.duplicate();
        Analysis a=new Analysis(im,new Settings(),dark);
        WholeBlotGrid grid=new WholeBlotGrid(a,new Rectangle(0,0,w,h),8,-1);
        for(int i=0;i<8;i++){
            WholeBlotGrid.Slot s=grid.slots[i];
            if(i==2||i==5){
                double c=i==2?26.5:71.5;
                require(s.signal&&s.edge&&s.priority()&&!s.tracked,"edge alert "+i);
                require(Math.abs(s.candidate.getCenterY()-(flipped?h-c:c))<2,"local peak "+i);
            }else require(!s.edge&&!s.signal,"noise or empty lane "+i);
            require(s.decision==0&&s.chosen==null,"implicit choice");
        }
        require(grid.todo()==8&&a.rows.isEmpty()&&PixelGuard.same(im,copy),"manual review");
    }
    static void seam(boolean dark){
        int w=740,h=220;
        ImageProcessor p=new ByteProcessor(w,h);
        int sign=dark?-1:1;
        Row regular=new Row(),marker=new Row();
        for(int i=0;i<9;i++)regular.bands.add(new Band(new Rectangle(25+i*78,100,64,12),false));
        for(int c:new int[]{22,52,660,710})marker.bands.add(new Band(new Rectangle(c-15,100,30,12),false));
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)p.setf(x,y,126+sign*(y>=104&&y<108&&x%50!=0?92:0));
        require(BlotSeam.review(p,dark,regular)!=null,"split seam");
        require(BlotSeam.review(p,dark,marker).contains("Marker"),"two end groups");
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            boolean sample=x>=25&&x<725&&(x-25)%78<64;
            p.setf(x,y,126+sign*(y>=104&&y<108&&sample?92:0));
        }
        require(BlotSeam.review(p,dark,regular)==null,"thin regular specimen");
        for(int y=100;y<112;y++)for(int x=0;x<w;x++)p.setf(x,y,126+sign*(x%50!=0?82:0));
        require(BlotSeam.review(p,dark,regular)==null,"wide fused specimen");
    }
    public static void main(String[] args){
        WholeBlotContextTest.checks=0;reject();
        for(boolean d:new boolean[]{false,true}){
            for(int bits:new int[]{8,16,32})for(int scale:new int[]{1,3})film(d,bits,scale);
            sparse(d,false);sparse(d,true);seam(d);
        }
        System.out.println("BlotMarginTest OK "+WholeBlotContextTest.checks);
    }
}
