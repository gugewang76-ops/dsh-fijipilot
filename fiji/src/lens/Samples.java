package lens;
import ij.ImagePlus;
import ij.process.*;
import java.util.Random;
import java.awt.Color;
import ij.measure.Calibration;

/** Generated measurements have no experimental origin. */
public final class Samples {
    /** Preserve the historical C1 test field. C2 adds diffuse and partially
     * overlapping synthetic signal for practising registration and thresholds. */
    static ImagePlus paired(int seed){
        ImagePlus im=make(false,seed);
        int w=im.getWidth(),h=im.getHeight();
        ImageProcessor x=im.getProcessor(),blur=x.duplicate();
        new ij.plugin.filter.GaussianBlur().blurGaussian(blur,4.,4.,.002);
        ImageProcessor other=make(false,31+seed).getProcessor();
        ShortProcessor target=new ShortProcessor(w,h);
        for(int i=0;i<w*h;i++){
            double local=(i%w<w*.65?.90:.17)*blur.get(i);
            target.set(i,Math.min(65535,120+(int)(local+.37*other.get(i))));
        }
        target.resetMinAndMax();
        ij.ImageStack stack=new ij.ImageStack(w,h);
        stack.addSlice("A - Synthetic",x);stack.addSlice("B - Synthetic",target);
        ImagePlus image=new ImagePlus(im.getTitle(),stack);
        image.setDimensions(2,1,1);image.setOpenAsHyperStack(true);
        Engine.copyScale(im,image);return image;
    }
    public static ImagePlus make(boolean wb, int seed){
        int w=540,h=wb?242:400; Random r=new Random(seed);
        ShortProcessor ip=new ShortProcessor(w,h);
        for(int i=0;i<w*h;i++)ip.set(i,(wb?53000:230)+(int)(r.nextGaussian()*(wb?280:30)));
        if(wb){
            for(int row=0;row<2;row++)for(int c=0;c<6;c++){
                int cx=45+c*90+r.nextInt(7)-3,cy=(row==0?62:181)+r.nextInt(7)-3;
                for(int y=-8;y<=8;y++)for(int x=-22;x<=22;x++){
                    double v=Math.exp(-y*y/20.0-Math.pow(x/18.0,8))*(row==0?13000+4000*c:29000);
                    ip.set(cx+x,cy+y,Math.max(0,(int)(ip.get(cx+x,cy+y)-v)));
                }
            }
        }else{
            for(int i=0;i<98;i++){
                int x0=8+r.nextInt(w-16),y0=8+r.nextInt(h-16),radius=2+r.nextInt(10),v=5000+r.nextInt(48500);
                for(int y=-radius;y<=radius;y++)for(int x=-radius;x<=radius;x++){
                    double t=1.0-(x*x+y*y)/(1.0*radius*radius);
                    if(t>0&&x0+x>=0&&x0+x<w&&y0+y>=0&&y0+y<h)
                        ip.set(x0+x,y0+y,Math.max(ip.get(x0+x,y0+y),(int)(v*t)));
                }
            }
        }
        ImagePlus im=new ImagePlus("Demo-"+(wb?"WB":"IF")+"-"+seed,ip);
        if(!wb){Calibration c=im.getCalibration();c.setUnit("um");c.pixelWidth=c.pixelHeight=.25;}
        ip.resetMinAndMax();return im;
    }
}
