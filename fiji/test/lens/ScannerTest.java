package lens;
import ij.ImagePlus;
import ij.process.*;
import java.util.*;
import java.awt.Rectangle;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
public final class ScannerTest {
    static final int W=1140,H=410;
    static int centre(int x){return 241+80*x+(x>3?48:0);}
    static ImagePlus sample(int kind,int seed,boolean dark){
        Random rand=new Random(seed);
        ShortProcessor im=new ShortProcessor(W,H);
        int polarity=dark?-1:1;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            double a=1.1*y+1.3*x;
            if(kind==1)a+=2000*Math.sin(y/52.)+600*Math.cos(x/130.);
            if(kind==2)a+=(x%117==29?5400:0)+(Math.abs(y-170)<=1?4900:0);
            if(kind==3)a+=rand.nextDouble()<.0015?12000:0;
            if(kind==4)a+=3500*Math.sin(y/155.+x/110.);
            if(kind==5)a+=Math.abs(x-490)<290&&Math.abs(y-208)<12?13000:0;
            if(kind==6)a+=Math.abs(x-500)<280&&Math.abs(y-190)<10&&x%60!=5?13000:0;
            if(kind>=10){
                int dh=(int)Math.round((x-W/2)*((seed%3)-1)*.038);
                for(int j=0;j<8;j++){
                    if(kind==12&&j==3)continue;
                    int dx=Math.abs(x-centre(j));
                    if(dx>46)continue;
                    int dy=y-206-dh;
                    double strength=19600+133*(j+seed)%13000;
                    if(kind==11&&j==2)strength*=.4;
                    double shoulder=kind==13?1.45:2.55;
                    a+=strength/(1+Math.exp((dx-37.8)/shoulder))/(1+Math.exp((Math.abs(dy)-10.)/1.8));
                }
            }
            double v=(dark?48500:16100)+polarity*a+rand.nextGaussian()*(kind==0?940:130);
            im.set(x,y,(int)Math.round(Math.max(0,Math.min(65535,v))));
        }
        return new ImagePlus("scanner",im);
    }
    public static void main(String[] args){
        for(int kind:new int[]{0,1,2,3,4,5,6,10,11,12,13}){
            int total=0,primary=0,unique=0,miss=0,extra=0,impulses=0,untrusted=0;
            for(boolean dark:new boolean[]{true,false})for(int seed=0;seed<5;seed++){
                ImagePlus im=sample(kind,seed,dark);
                Settings s=new Settings();s.polarity=dark?-1:1;
                Analysis a=find(im,s);
                BitSet detected=new BitSet();impulses+=a.leads.size();
                for(Row r:a.rows){
                    if(r.include)throw new AssertionError("selected");
                    for(Band b:r.bands){
                        total++;if(!r.reserve)primary++;
                        Rectangle rect=b.rect;
                        int j;
                        for(j=0;j<8;j++)if(Math.abs(centre(j)-rect.getCenterX())<35&&Math.abs(206-rect.getCenterY())<30)break;
                        if(kind<10||j==8||kind==12&&j==3||detected.get(j)){
                            extra++;if(!r.reserve)untrusted++;
                        }else detected.set(j);
                    }
                }
                unique+=detected.cardinality();
                if(kind>=10)miss+=(kind==12?7:8)-detected.cardinality();
            }
            if(extra>0||miss>0||impulses>0||primary!=total||total!=(kind<10?0:kind==12?70:80))throw new AssertionError("scanner "+kind+" missed "+miss+" extra "+extra);
            System.out.printf("kind%d all%d first%d correct%d miss%d extra%d extraFirst%d leads%d%n",kind,total,primary,unique,miss,extra,untrusted,impulses);
        }
    }
}