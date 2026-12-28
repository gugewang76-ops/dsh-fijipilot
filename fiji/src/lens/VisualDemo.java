package lens;
import ij.ImagePlus;
import ij.ImageStack;
import ij.process.ShortProcessor;
import java.util.Random;

/** Non-anatomical synthetic paired channels. Keep the same object identity between planes. */
final class VisualDemo {
    static ImagePlus make(int seed){
        int w=540,h=400;Random rng=new Random(seed);
        ShortProcessor region=new ShortProcessor(w,h),target=new ShortProcessor(w,h);
        double[][] shapes={{123,130,90,76},{287,257,107,86},{407,87,84,59},{97,308,57,42},{468,297,44,61}};
        for(double[] b:shapes){b[0]+=rng.nextDouble()*18-9;b[1]+=rng.nextDouble()*16-8;}
        double[] phase=new double[5];for(int i=0;i<5;i++)phase[i]=rng.nextDouble()*6;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double a=0;
            for(int j=0;j<shapes.length;j++){
                double[] b=shapes[j];double u=(x-b[0])/b[2],v=(y-b[1])/b[3];
                if(Math.abs(u)>1.5||Math.abs(v)>1.5)continue;
                double angle=Math.atan2(v,u),r=Math.hypot(u,v);
                double border=1+.17*Math.sin(angle*3+phase[j])+.09*Math.sin(angle*6+phase[j])+.05*Math.sin(angle*9);
                double include=Math.min(1,Math.max(0,(border-r)*16+.5));
                if((j==1||j==0)&&Math.hypot(u+.19,v-.1)<.23)include=0;
                a=Math.max(a,include);
            }
            double texture=Math.sin(.10*x+.03*y)+Math.cos(.13*y-.04*x)+.7*Math.sin(.21*x+.24*y);
            double debris=(x-266)*(x-266)+(y-60)*(y-60)<520?1:0;
            int i=y*w+x;
            region.set(i,(int)Math.max(0,900+190*rng.nextGaussian()+a*(20700+1850*texture+1400*rng.nextGaussian())+debris*48500));
            target.set(i,(int)Math.max(0,700+150*rng.nextGaussian()+a*(5600+980*texture+660*rng.nextGaussian())));
        }
        for(int j=0;j<420;j++){
            int cx=8+rng.nextInt(w-16),cy=8+rng.nextInt(h-16);
            if(target.get(cx,cy)<2300)continue;
            double peak=6000+rng.nextDouble()*33000,r=2.8+rng.nextDouble()*4;
            for(int dy=-7;dy<=7;dy++)for(int dx=-7;dx<=7;dx++){
                int i=(cy+dy)*w+cx+dx;
                double amp=Math.max(0,1-(dx*dx+dy*dy)/(r*r));
                target.set(i,(int)Math.min(64000,target.get(i)+peak*amp));
            }
        }
        region.resetMinAndMax();target.resetMinAndMax();
        ImageStack st=new ImageStack(w,h);st.addSlice("C1 structure",region);st.addSlice("C2 signal",target);
        ImagePlus src=new ImagePlus("Demo-ROI-"+seed,st);src.setDimensions(2,1,1);src.setOpenAsHyperStack(true);
        src.setPosition(2,1,1);return src;
    }
}
