package lens;

import java.util.Arrays;

/** Thick film enclosure on the downsampled, column-centred localization copy.
 * Qualify opposite edges separately, then follow the contiguous outer run
 * column by column. Never touch a detached stripe or the measurement plane. */
final class BlotMargin {
    static final class Side {
        final int[] depth;
        final int median,limit;
        Side(int[] d,int middle,int end){depth=d;median=middle;limit=end;}
    }
    final int top,bottom;
    final int changed;
    final Side upper,lower;
    private BlotMargin(Side t,Side b,int n){upper=t;lower=b;top=t.median;bottom=b.median;changed=n;}
    boolean followsEdge(WholeBlot.Grid g,WholeBlot.Row row){
        // Compression and dust can leave small discontinuous segments at the
        // film step. Only fold away a row when most boxes follow this step.
        int matches=0;
        for(WholeBlot.Band b:row.bands){
            int x=Math.min(g.w-1,(int)(b.rect.getCenterX()/g.step));
            double y=b.rect.getCenterY()/g.step;
            int t=upper.depth[x],u=lower.depth[x];
            double gap=Math.max(2,Math.min(g.h*.012,.6*b.rect.height/g.step));
            if(t>=3&&t<upper.limit&&Math.abs(y-t)<=gap||u>=3&&u<lower.limit&&Math.abs(g.h-y-u)<=gap)matches++;
        }
        return matches>=2&&matches>=row.bands.size()*.75;
    }
    private static Side edge(float[] z,int w,int h,double peak,boolean bottom){
        int n=h/5,base=bottom?(h-1)*w:0,sign=bottom?-w:w;
        int[] run=new int[w];
        for(int x=0;x<w;x++){
            int d=0;
            while(d<n&&z[base+sign*d+x]>=peak*.62)d++;
            run[x]=d;
        }
        int[] central=Arrays.copyOfRange(run,w/10,w-w/10);
        Arrays.sort(central);int len=central.length;
        int q05=central[len/20],q95=central[len*19/20],mid=central[len/2];
        // A broad, nearly continuous step with an interior return to background
        // is required on BOTH sides, so that a touching specimen stays visible.
        if(q05<3||q95>=n||q95-q05>Math.max(5,h/22))return null;
        int dark=0,clear=0;
        for(int x=w/10;x<w-w/10;x++){
            int d=run[x];if(d<3||d>=n)continue;
            if(z[base+sign*(d/2)+x]>=.81*peak)dark++;
            if(z[base+sign*(d+2)+x]<=.25*peak)clear++;
        }
        if(dark<.87*len||clear<.84*len)return null;
        return new Side(run,mid,Math.min(n,q95+Math.max(2,h/80)));
    }
    static BlotMargin mask(float[] z,int w,int h,double peak){
        if(w<120||h<80||!(peak>0)||!Double.isFinite(peak))return null;
        Side top=edge(z,w,h,peak,false);if(top==null)return null;
        Side bottom=edge(z,w,h,peak,true);
        if(bottom==null||Math.max(top.median,bottom.median)<=h*.060)return null;
        int changed=0;
        for(int i=0;i<2;i++){
            Side side=i==0?top:bottom;
            int base=i==0?0:(h-1)*w,sign=i==0?w:-w;
            for(int x=0;x<w;x++){
                int d=Math.min(side.depth[x],side.limit);
                if(d==0)continue;
                if(d<side.limit&&z[base+sign*d+x]>.12*peak)d++;
                for(int y=0;y<d;y++)z[base+sign*y+x]=0;
                changed+=d;
            }
        }
        return new BlotMargin(top,bottom,changed);
    }
    String note(int scale){
        return "定位已忽略连接上下边缘的宽外框，约 "+top*scale+" 和 "+bottom*scale+" px。定量使用原图，请核对靠边的信号";
    }
}
