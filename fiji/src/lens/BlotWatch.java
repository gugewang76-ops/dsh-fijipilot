package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Independent local-contrast clues. A preview cannot implicitly change a measurement. */
final class BlotWatch {
    static final int LIMIT=28;
    static final class Spot {
        final Rectangle rect;
        double strength,rank;
        int peers;
        Spot(Rectangle r,double s){rect=r;strength=rank=s;}
    }
    private final int w,h,stride,step;
    private final double[] integral;
    private final double range,noise,orientation;
    private BlotWatch(Analysis a){
        ImageProcessor p=a.plane.getProcessor();
        step=(Math.max(p.getWidth(),p.getHeight())+1023)/1024;
        w=p.getWidth()/step;h=p.getHeight()/step;stride=w+1;
        integral=new double[(h+1)*stride];
        double[] diff=new double[w*h],pixels=new double[w*h];
        int j=0;
        Rectangle panel=a.panel;
        int fill=0;
        if(panel!=null){
            int[] bins=new int[256];
            for(int y=0;y<16;y++)for(int x=0;x<16;x++){
                int u=panel.x+panel.width*(2*x+1)/32,v=panel.y+panel.height*(2*y+1)/32;
                bins[p.get(u,v)]++;
            }
            fill=MosaicMap.quantile(bins,127);
        }
        for(int y=0;y<h;y++){
            if((y&31)==0)Segments.interrupted();
            double row=0;
            for(int x=0;x<w;x++){
                double u=0;
                for(int iy=y*step;iy<(y+1)*step;iy++)for(int ix=x*step;ix<(x+1)*step;ix++)u+=(panel==null||panel.contains(ix,iy)?p.getf(ix,iy):fill);
                u*= (a.dark?-1.:1.)/(step*(double)step);
                pixels[j]=u;diff[j]=x>0?Math.abs(u-pixels[j-1]):0.;j++;
                row+=u;
                integral[(y+1)*stride+x+1]=integral[y*stride+x+1]+row;
            }
        }
        double ax=0,ay=0;
        for(int k=0;k<j;k++){
            if(k%w>=4)ax+=Math.abs(pixels[k]-pixels[k-4]);
            if(k>=4*w)ay+=Math.abs(pixels[k]-pixels[k-4*w]);
        }
        orientation=ay/Math.max(1.e-90,ax);
        Arrays.sort(diff);Arrays.sort(pixels);
        range=j<2?0:pixels[j-1-j/2000]-pixels[j/2000];
        noise=j<2?0:Math.max(diff[4*j/5],.003*(pixels[j-1]-pixels[0]));
    }
    private double avg(int x,int y,int width,int height){
        int a=y*stride+x,b=a+height*stride;
        return ((integral[b+width]-integral[b])-(integral[a+width]-integral[a]))/(width*height);
    }
    // Use the less favourable flank. A monotone edge is not a band.
    private double relief(int x,int y,int width,int height,int offset,int flank){
        return avg(x,y,width,height)-Math.max(avg(x,y-offset-flank,width,flank),avg(x,y+height+offset,width,flank));
    }
    private double dip(int x,int y,int width,int height,int offset,int flank,int side){
        int g=Math.max(1,width/10);
        double least=Double.POSITIVE_INFINITY;
        for(int i=-1;i<=3;i++)least=Math.min(least,relief(x+(side<0?-(i+1):i)*g,y,g,height,offset,flank));
        return least;
    }
    private boolean gap(int x,int y,int width,int height,int side,double cut){
        int g=Math.max(2,width/10);
        for(int i=-1;i<=4;i++){
            int a=x+(side<0?-(i+1):i)*g;
            if(orientation>=4){
                int ext=g/2;
                if(a-ext<0||a+g+ext>w||avg(a-ext,y,g+2*ext,height)>=cut)continue;
            }
            if(avg(a,y,g,height)<cut&&avg(a,y-height/2,g,height)<cut&&avg(a,y+height/2,g,height)<cut)return true;
        }
        return false;
    }
    private void scan(PriorityQueue<Spot> best,int width,int height){
        int quarter=width/4,dx=Math.max(1,width/7),dy=Math.max(1,height/3);
        int flank=Math.max(1,(int)Math.round(height*.36)),offset=Math.max(1,height/5),dist=flank+offset;
        double floor=Math.max(range*.008,noise*(.25+3./Math.sqrt(width*height)));
        int margin=5*Math.max(2,width/10);
        for(int y=dist;y+height+dist<=h;y+=dy)for(int x=margin;x+width+margin<=w;x+=dx){
            double v=relief(x,y,width,height,offset,flank);
            if(v<=floor)continue;
            double min=Double.POSITIVE_INFINITY,max=0;
            for(int k=0;k<4;k++){
                double q=relief(x+k*quarter,y,quarter,height,offset,flank);
                min=Math.min(min,q);max=Math.max(max,q);
            }
            if(min<.22*v||max>1.95*v)continue;
            int strip=Math.max(2,width/14);
            double core=v;
            for(int i=strip;i+2*strip<=width;i+=strip)core=Math.min(core,relief(x+i,y,strip,height,offset,flank));
            if(core<v*.21)continue;
            if(height>=4){
                double t=avg(x,y+height/2-1,width,2);
                if(t<avg(x,y,width,height)-.03*v)continue;
            }
            double a=dip(x,y,width,height,offset,flank,-1),b=dip(x+width,y,width,height,offset,flank,1);
            if(Math.max(a,b)>.65*v)continue;
            double mid=avg(x,y,width,height);
            double upper=mid-avg(x,y-dist,width,flank),lower=mid-avg(x,y+height+offset,width,flank);
            if(Math.max(upper,lower)>4.*v)continue;
            double cut=mid-(orientation>=4?.68:.46)*v;
            if(!gap(x,y,width,height,-1,cut)||!gap(x+width,y,width,height,1,cut))continue;
            double ratio=Math.min(1,1-Math.max(a,b)/v);
            double val=(.7*v+.3*min)*Math.pow(width,.38)*Math.pow(height,.06)*(.77+.23*ratio);
            if(best.size()>=12000&&best.peek().strength>=val)continue;
            Spot s=new Spot(new Rectangle(x*step,y*step,width*step,height*step),val);
            best.add(s);if(best.size()>12000)best.remove();
        }
    }
    private static boolean same(Rectangle r,Rectangle t){
        double dx=Math.abs(r.getCenterX()-t.getCenterX()),dy=Math.abs(r.getCenterY()-t.getCenterY());
        return dx<.64*Math.max(r.width,t.width)&&dy<.70*Math.max(r.height,t.height);
    }
    private List<Spot> peaks(double widthHint){
        PriorityQueue<Spot> best=new PriorityQueue<>(Comparator.comparingDouble(s->s.strength));
        for(int width:new int[]{12,16,20,24,28,32,36,40,48,56,68,80,100,124,152,188}){
            Segments.interrupted();
            if(width>w/4)break;
            if(widthHint>0&&(width*step<.61*widthHint||width*step>1.49*widthHint))continue;
            for(int height:new int[]{2,3,4,5,6,7,8,10,12,15,18,22,28,36,44,56}){
                if(height*2.7>width||height*14<width||height>h/6)continue;
                scan(best,width,height);
            }
        }
        ArrayList<Spot> raw=new ArrayList<>(best),unique=new ArrayList<>();
        raw.sort(Comparator.comparingDouble((Spot s)->-s.strength).thenComparingInt(s->s.rect.y).thenComparingInt(s->s.rect.x));
        outer:for(Spot r:raw){
            for(Spot t:unique)if(same(r.rect,t.rect))continue outer;
            unique.add(r);if(unique.size()==400)break;
        }
        return unique;
    }
    private static boolean paired(Analysis a,Row current,Rectangle t){
        for(Row row:a.rows)if(row!=current)for(Band b:row.bands){
            Rectangle p=b.rect;
            if(Math.abs(t.getCenterX()-p.getCenterX())<=.50*t.width&&
               Math.abs(t.getCenterY()-p.getCenterY())<=1.82*t.height)return true;
        }
        return false;
    }
    private static boolean covered(Analysis a,Rectangle r){
        for(Row row:a.rows)for(Band b:row.bands){
            Rectangle t=b.rect;
            // A small dark part of an existing band is not evidence for
            // replacing its whole footprint. Keep the user's manual editor available.
            if(t.contains(r.getCenterX(),r.getCenterY())&&r.width<.44*t.width&&r.height<.55*t.height)return true;
            if(Math.abs(t.getCenterX()-r.getCenterX())<=.46*r.width&&Math.abs(t.getCenterY()-r.getCenterY())<=.80*r.height
                &&t.width>=.57*r.width&&t.width<=1.62*r.width&&(t.height<=2.18*r.height||paired(a,row,t))&&t.height>=.54*r.height)return true;
        }
        return false;
    }
    private static int peers(List<Spot> u,Spot s){
        int n=0;
        Rectangle r=s.rect;
        for(Spot p:u){
            Rectangle t=p.rect;
            if(t.width<.68*r.width||t.width>1.7*r.width||t.height<.48*r.height||t.height>2.08*r.height)continue;
            double dx=Math.abs(t.getCenterX()-r.getCenterX()),dy=Math.abs(t.getCenterY()-r.getCenterY());
            if(dx>.77*r.width&&dx<5.7*r.width&&dy<=.63*r.height+.045*dx)n++;
        }
        return n;
    }
    private double width(Analysis a){
        List<Spot> ref=peaks(0);
        if(ref.isEmpty())return 0;
        ref=ref.subList(0,Math.min(45,ref.size()));
        int[] detected=a.rows.stream().flatMap(r->r.bands.stream()).mapToInt(b->b.rect.width).sorted().toArray();
        int median=detected.length>0?detected[detected.length/2]:0;
        double best=0,top=0;
        for(Spot r:ref){
            double bw=r.rect.width,s=0;
            for(Spot p:ref){
                double d=Math.log(p.rect.width/bw)/.40;
                s+=Math.max(0,1-d*d)*Math.pow(p.strength/ref.get(0).strength,.20);
            }
            if(s>top){top=s;best=bw;}
        }
        if(median>0&&(ref.size()<9||median>best*.60))return .88*median;
        return top>=2?best:0;
    }
    // Run once, before the editor is populated. Never discard the primary
    // search result, even when isotropic texture resembles noise.
    static Analysis prepare(Analysis a){
        BlotWatch g=new BlotWatch(a);
        if(g.w>=48&&g.h>=20&&g.noise>0&&g.orientation<1.12){
            a.alerts.add("水平条带方向证据不足，已暂停单带提示。请检查旋转、噪声与背景");
            if(g.orientation>=.87&&g.noise>.012*g.range&&!a.rows.isEmpty()){
                for(Row r:a.rows)if(!r.reserve){
                    r.reserve=true;
                    r.alerts.add("纹理各向相近，仅供备查");
                }
            }
        }else a.spots.addAll(g.proposals(a));
        return a;
    }
    static List<Spot> inspect(Analysis a){return new BlotWatch(a).proposals(a);}
    private List<Spot> proposals(Analysis a){
        if(orientation<1.12||noise<=0||!Double.isFinite(noise)||w<48||h<20)return Collections.emptyList();
        double width=width(a);if(width<=0)return Collections.emptyList();
        List<Spot> raw=peaks(width),ou=new ArrayList<>();
        for(Spot s:raw){
            Rectangle r=s.rect;
            if(a.panel!=null&&!a.panel.contains(r)||covered(a,r))continue;
            s.peers=peers(raw,s);
            if(s.peers<2)continue;
            s.rank*=.5+Math.min(4,s.peers);
            ou.add(s);
        }
        ou.sort(Comparator.comparingDouble((Spot s)->-s.rank));
        return new ArrayList<>(ou.subList(0,Math.min(LIMIT,ou.size())));
    }
}
