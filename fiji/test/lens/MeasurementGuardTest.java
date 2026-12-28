package lens;
import ij.*;
import ij.gui.*;
import ij.process.*;
import java.util.*;
import static lens.ExperimentTest.*;
public final class MeasurementGuardTest {
    static Result wb(boolean bright,int slope,int signal,boolean edge,boolean reverse){
        int h=140,w=110,n=2;
        ShortProcessor ip=new ShortProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)ip.set(x,y,30000+(bright?1:-1)*(y*slope+x*5));
        ArrayList<Roi> rois=new ArrayList<>();
        for(int row=0;row<2;row++)for(int i=0;i<n;i++){
            int start=edge&&i==0?0:15+50*(reverse&&row==1?1-i:i),mid=24+row*70;
            rois.add(new Roi(start,mid,20,10));
            for(int y=mid;y<mid+10;y++)for(int x=start;x<start+20;x++)
                ip.set(x,y,ip.get(x,y)+(bright?1:-1)*signal*(row+1));
        }
        Params p=new Params();p.mode="WB";p.dark=!bright;p.lanes=n;p.rows=2;p.gap=3;
        return Engine.analyze(new ImagePlus("raw",ip),p,rois);
    }
    static void checkWb(boolean positive){
        Result stable=wb(positive,0,2000,false,false);
        for(Map<String,String> z:stable.rows){
            check("0.5".equals(z.get("ratio")),"stable ratio "+z);
            check("400000".equals(z.get("targetNet"))&&"400000".equals(z.get("targetCheckNet")),"flat field");
            check("200".equals(z.get("targetBackgroundPixels"))&&z.containsKey("targetRawSum"),"background audit");
        }
        Result blank=wb(positive,23,0,false,false);
        for(Map<String,String> z:blank.rows){
            check(Double.parseDouble(z.get("targetNet"))>0&&"0".equals(z.get("targetCheckNet")),"false gradient example");
            check(z.get("status").contains("双侧")&&z.get("ratio").isEmpty(),"false gradient ratio");
        }
        Result signal=wb(positive,23,2000,false,false);
        for(Map<String,String> z:signal.rows){
            check("400000".equals(z.get("targetCheckNet"))&&"800000".equals(z.get("referenceCheckNet")),"gradient correction");
            check("459800".equals(z.get("targetNet")),"native reading retained");
        }
        check(wb(positive,0,2000,true,false).rows.get(0).get("ratio").isEmpty(),"hidden truncation");
        for(Map<String,String> z:wb(positive,0,2000,false,true).rows)
            check(z.get("ratio").isEmpty()&&z.get("status").contains("错位"),"swapped reference");
    }
    public static void main(String[] args)throws Exception{
        tests=0;checkWb(false);checkWb(true);
        Params p=new Params();p.low=2;p.high=255;p.threshold="fixed";
        ByteProcessor ip=new ByteProcessor(50,50);ImagePlus im=new ImagePlus("test",ip);
        check(Engine.analyze(im,p,new ArrayList<Roi>()).warnings.toString().contains("没有像素"),"blank");
        ip.set(12,13,45);p.minArea=12;
        check(Engine.analyze(im,p,new ArrayList<Roi>()).warnings.toString().contains("未保留"),"filter");
        p.background=true;
        Result r=Engine.analyze(im,p,Arrays.asList(new Roi(1,1,10,10),new Roi(7,7,10,10)));
        check("16".equals(r.summary.get("backgroundOverlapPixels")),"overlap");
        r=Engine.analyze(im,p,Arrays.asList(new OvalRoi(0,0,20,20),new Roi(0,0,2,2)));
        check("0".equals(r.summary.get("backgroundOverlapPixels")),"corner is not inside ellipse");
        System.out.println("MeasurementGuardTest PASS "+tests);
    }
}
