package lens;
import ij.*;
import ij.process.*;
import java.util.*;
import java.nio.file.*;
import static lens.ExperimentTest.*;

/** Pixel-centre projection at a true image edge, cancellation and model scope. */
public final class ScaleViewTest {
    static void coordinates(){
        for(int n:new int[]{64,65,256,337,511,512,1023,100000})for(int z:new int[]{67,80,125,150}){
            int out=ScaleView.side(n,z),last=-1;
            for(int i=0;i<n;i++){
                int x=ScaleView.index(i,n,out);
                if(x<last||x>=out||x!=(int)Math.floor((i+.5)*out/n))throw new AssertionError("pixel centre");
                last=x;
            }
            check(last==out-1,"last pixel");
        }
        check(!ScaleView.fits(64,91,false,67)&&!ScaleView.fits(128,512,true,80)
            &&!ScaleView.fits(4096,2048,false,150)&&ScaleView.fits(512,512,false,150),"limits");
    }
    static void project()throws Exception{
        for(boolean cells:new boolean[]{false,true}){
            String mode=cells?"u2os":"scales0";
            Analysis low=ScaleCellsTest.run(ScaleCellsTest.scene(8,0,false),mode,0);
            Analysis high=ScaleCellsTest.run(ScaleCellsTest.scene(32,0,false),mode,0);
            PixelGuard.check(low);PixelGuard.check(high);
            Result r=high.result;
            for(int ratio:cells?new int[]{80,125}:new int[]{67,150}){
                ScaleView a=new ScaleView(low,ratio),b=new ScaleView(high,ratio);
                check(a.percent==ratio&&a.w==337&&a.h==265&&a.projected.length==337*265,"view");
                check(Arrays.equals(a.projected,b.projected),"projection mixed measurement channel or depth");
                check(Arrays.stream(a.projected).max().getAsInt()>0,"empty view");
            }
            PixelGuard.check(low);PixelGuard.check(high);
            check(!high.hasFeedback()&&high.result==r,"changed measurements");
            reject(()->new ScaleView(high,100));reject(()->new ScaleView(high,cells?150:125));
        }
        Analysis rim=ScaleCellsTest.run(ScaleCellsTest.scene(8,0,false),"scales2",0);
        reject(()->new ScaleView(rim,67));
    }
    public static void main(String[] args)throws Exception{
        tests=0;coordinates();project();
        System.out.println("ScaleViewTest OK "+tests);
    }
}
