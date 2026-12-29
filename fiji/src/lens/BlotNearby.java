package lens;

import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlotGrid.Slot;

/** Additional, bounded inspection of a row the operator has drawn. The draft
 * is based on local relief, not on a comparison of the resulting integrals.
 * Two shoulder strips share the band width. Neither is a fitted background. */
final class BlotNearby {
    final Rectangle box,above,below;
    final int apex;
    final double coverage;
    BlotNearby(Rectangle b,Rectangle u,Rectangle d,int peak,double supported){
        box=b;above=u;below=d;apex=peak;coverage=supported;
    }
    static void inspect(ImageProcessor ip,Rectangle r,int direction,double floor,Slot[] slots){
        final int count=slots.length;
        double pitch=r.width/(double)count;
        if(count<3||pitch<14||r.height<28)return;
        BlotNearby[] options=new BlotNearby[count];
        for(int i=0;i<count;i++){
            Segments.interrupted();
            options[i]=find(ip,r,pitch,i,direction,floor,slots[i].candidate);
        }
        for(int i=0;i<count;i++)slots[i].localPeak=options[i];
        refresh(slots,r.height);
    }
    static void refresh(Slot[] slots,int height){
        int count=slots.length,found=0,valid=0;
        BlotNearby[] options=new BlotNearby[count];
        for(int i=0;i<count;i++){
            Slot s=slots[i];s.nearby=null;
            if(s.excluded||s.guided||s.unpaired)continue;
            valid++;
            if(s.localPeak!=null){options[i]=s.localPeak;found++;}
        }
        if(found<3||found*2<valid)return;
        // One anomalous lane is not enough for a new prompt. Do not infer a
        // peak from a neighbouring lane or extrapolate through an empty slot.
        for(int i=0;i<count;i++)if(options[i]!=null){
            int peers=0;
            for(int j=0;j<count;j++)if(j!=i&&options[j]!=null&&Math.abs(options[j].apex-options[i].apex)<=.18*height)peers++;
            if(peers>=2)slots[i].nearby=options[i];
        }
    }
    private static double median(double[] v){
        Arrays.sort(v);return (v[v.length/2]+v[(v.length-1)/2])*.5;
    }
    private static double sample(ImageProcessor ip,int left,int right,int cy,int radius,int sign){
        double sum=0;
        for(int x=left;x<right;x++)for(int y=cy-radius;y<=cy+radius;y++)sum+=ip.getf(x,y);
        return sign*sum/((double)(right-left)*(2*radius+1));
    }
    private static int[] minima(double[] v,int length){
        int h=v.length;int[] low=new int[h],deque=new int[h];int head=0,tail=0;
        for(int i=0;i<h;i++){
            while(head<tail&&deque[head]<=i-length)head++;
            while(tail>head&&v[i]<v[deque[tail-1]])tail--;
            deque[tail++]=i;low[i]=deque[head];
        }
        return low;
    }
    private static BlotNearby find(ImageProcessor ip,Rectangle r,double pitch,int lane,int sign,double floor,Rectangle current){
        int h=r.height,left=r.x+(int)Math.round((lane+.14)*pitch),right=r.x+(int)Math.round((lane+.86)*pitch);
        int radius=Math.max(1,Math.min(h/40,(int)(pitch/35))),span=1+2*radius;
        int step=1+(right-left-1)/96;
        int samples=1+(right-left-1)/step;
        double[] mean=new double[h],p=new double[h],d=new double[h-1];
        double sum=0;
        for(int y=0;y<h;y++){
            for(int x=left;x<right;x+=step)mean[y]+=ip.getf(x,r.y+y);
            mean[y]*=sign/(double)samples;
            if(y>0)d[y-1]=mean[y]-mean[y-1];
            sum+=mean[y];
            if(y>=span)sum-=mean[y-span];
            if(y>=span-1)p[y-radius]=sum/span;
        }
        for(int i=0;i<radius;i++){p[i]=Double.POSITIVE_INFINITY;p[h-i-1]=Double.POSITIVE_INFINITY;}
        double slope=median(d);
        for(int i=0;i<d.length;i++)d[i]=Math.abs(d[i]-slope);
        double noise=Math.max(floor,median(d)*1.4826);
        int middle=(int)Math.round(current.getCenterY()-r.y);
        int start=Math.max(h/4,(int)(middle-h*.20)),end=Math.min((int)(h*.76),(int)(middle+h*.20));
        int gap=Math.max(3,(int)Math.round(h*.085)),wide=(int)Math.round(h*.30);
        int[] low=minima(p,wide-gap+1);
        ArrayList<Integer> peaks=new ArrayList<>();
        double[] scores=new double[h];
        for(int y=start;y<end;y++){
            if(p[y]<p[y-1]||p[y]<=p[y+1])continue;
            int a=low[y-gap],b=low[Math.min(h-1,y+wide)];
            if(b<y+gap)continue;
            double u=p[y]-p[a],l=p[y]-p[b],amp=Math.min(u,l);
            if(amp<4.2*noise||amp<.33*Math.max(u,l))continue;
            scores[y]=amp*(1-1.8*Math.abs(y-middle)/h);
            peaks.add(y);
        }
        peaks.sort((a,b)->Double.compare(scores[b],scores[a]));
        // Multiple strong central peaks are a reason to leave the row alone.
        if(peaks.isEmpty()||peaks.size()>48)return null;
        BlotNearby chosen=null;
        double best=0;
        for(int y:peaks){
            if(scores[y]<=.65*best)break;
            int a=low[y-gap],b=low[Math.min(h-1,y+wide)];
            double u=p[y]-p[a],l=p[y]-p[b],amp=Math.min(u,l);
            int i=y,k=y;
            while(i>a&&p[i-1]>=p[y]-.84*u)i--;
            while(k<b&&p[k+1]>=p[y]-.84*l)k++;
            if(k-i+1<Math.max(3,span)||k-i+1>.40*h)continue;
            // A single bad scan line spreads over an entire smoothing window.
            // Require adjacent native rows above half of the unsmoothed excursion.
            double baseline=Math.max(p[a],p[b]),rawTop=baseline;
            for(int yy=i;yy<=k;yy++)rawTop=Math.max(rawTop,mean[yy]);
            boolean sustained=false;
            for(int yy=i;yy<k;yy++)if(Math.min(mean[yy],mean[yy+1])>.5*(rawTop+baseline)){sustained=true;break;}
            if(!sustained)continue;
            // Require room for both physical strips and a clear pixel of separation.
            int wing=Math.min(i-a,b-k);
            int allowed=Math.max(3,(k-i+2)/2);
            int rad=Math.min(Math.min(radius,(allowed-1)/2),wing-2);
            if(rad<1||(long)(1+2*rad)*current.width>1000000)continue;
            // Stay within both shoulders and use the same gap on either
            // side. The full export audit must accept the geometry too.
            a=i-wing;b=k+wing;
            int support=0;
            for(int x=left;x<right;x+=step){
                double centre=sample(ip,x,x+1,r.y+y,radius,sign);
                double bg=Math.max(sample(ip,x,x+1,r.y+a,radius,sign),sample(ip,x,x+1,r.y+b,radius,sign));
                if(centre-bg>Math.max(.20*amp,1.67*floor))support++;
            }
            if(support<.65*samples)continue;
            double gutter=Double.POSITIVE_INFINITY;
            for(int side=lane;side<=lane+1;side++){
                int x0=r.x+Math.max(0,(int)Math.round((side-.07)*pitch));
                int x1=r.x+Math.min(r.width,(int)Math.round((side+.07)*pitch));
                if(x1<=x0)continue;
                double centre=sample(ip,x0,x1,r.y+y,radius,sign);
                double bg=Math.max(sample(ip,x0,x1,r.y+a,radius,sign),sample(ip,x0,x1,r.y+b,radius,sign));
                gutter=Math.min(gutter,centre-bg);
            }
            if(gutter>.78*amp)continue;
            if(chosen!=null){
                if(Math.abs(r.y+i-chosen.box.y)>.20*h)return null;
                continue;
            }
            best=scores[y];
            chosen=new BlotNearby(new Rectangle(current.x,r.y+i,current.width,k-i+1),
                    new Rectangle(current.x,r.y+a-rad,current.width,1+2*rad),
                    new Rectangle(current.x,r.y+b-rad,current.width,1+2*rad),r.y+y,support/(double)samples);
        }
        return chosen;
    }
}
