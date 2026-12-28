package lens;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.Arrays;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Sensitivity check across the explicitly confirmed row height, including shoulders.
 * The original integral and the primary background method always remain separate.
 * Keep the sign. A dark band on bright background has negative polarity. */
final class BlotProfileCheck {
    private BlotProfileCheck(){}
    private static double percentile(double[] sorted,double fraction){
        double u=(sorted.length-1)*fraction;
        int left=(int)u;
        return sorted[left]+(u-left)*(sorted[Math.min(left+1,sorted.length-1)]-sorted[left]);
    }
    static void calculate(Analysis a,Row row,WholeBlotQuant.Item m){
        Rectangle b=m.band.rect,r=row.gridArea;
        if(r==null||m.band.background!=null||!r.contains(b)||r.height<18||r.height>8000)return;
        Rectangle span=new Rectangle(b.x,r.y,b.width,r.height);
        if((long)span.width*span.height>4000000||WholeBlotQuant.clash(a,span,m.band))return;
        ImageProcessor ip=a.plane.getProcessor();
        int h=span.height,w=span.width,sign=a.dark?-1:1;
        double[] p=new double[h];
        double sum=0;
        for(int j=0;j<h;j++){
            if((j&255)==0)Segments.interrupted();
            double total=0;
            for(int i=span.x;i<span.x+w;i++)total+=ip.getf(i,j+span.y);
            if(!Double.isFinite(total)){m.flags.add("排框含非有限像素，轮廓试算留空");return;}
            p[j]=sign*total/w;sum+=total;
        }
        int n=h/3;
        double[] diff=new double[2*(n-1)];
        for(int i=1;i<n;i++){
            diff[i-1]=p[i]-p[i-1];diff[n-2+i]=p[h-i]-p[h-i-1];
        }
        Arrays.sort(diff);
        double slope=percentile(diff,.5);
        for(int j=0;j<diff.length;j++)diff[j]=Math.abs(diff[j]-slope);
        Arrays.sort(diff);
        double noise=1.4826*percentile(diff,.5)/Math.sqrt(2.);
        // A coherent ramp across both margins can be removed exactly with zero
        // change to the integrated raw gray levels. Otherwise use a flat baseline.
        double ramp=Math.abs(slope)*(h-1);
        boolean coherent=Math.abs(slope)>Math.max(1.e-9,2.5*noise);
        if(coherent)for(int j=0;j<h;j++)p[j]-=(j-(h-1)*.5)*slope;
        Arrays.sort(p);
        double baseline=Math.min(percentile(p,.5),percentile(p,.10)+1.25*noise);
        m.profileRect=span;m.profileRaw=sum;m.profileBg=sign*baseline;
        m.profileNet=sign*(sum-m.profileBg*w*h);
        if(p[h-1]-baseline<=Math.max(1.e-8,3*noise))m.flags.add("整排轮廓峰值接近噪声");
        if(coherent&&ramp>.20*(p[h-1]-baseline))m.flags.add("排框存在亮度梯度，请检查背景");
    }
    static void compare(WholeBlotQuant.Item m){
        if(!Double.isFinite(m.profileNet))return;
        double reference=Double.isFinite(m.localNet)?m.localNet:Double.isFinite(m.columnNet)?m.columnNet:m.net;
        if(Double.isFinite(reference)&&Math.abs(reference-m.profileNet)>.20*Math.max(1.e-8,Math.max(Math.abs(reference),Math.abs(m.profileNet))))
            m.flags.add("扩大至排框高度后净积分差异 >20%，核对带宽、拖尾或邻峰");
    }
}