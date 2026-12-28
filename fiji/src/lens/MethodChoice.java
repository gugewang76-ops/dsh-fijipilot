package lens;
import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Explicit target, learned per-field routing. Table rows are feature summaries of training fields.
 * No location, path, test annotation or measurement channel enters the selection. */
final class MethodChoice {
    static final String[] IDS={"FP-BrightNet-1","FP-Nuclear-1","FP-Cell-1","FP-AutoN-1","FP-AutoC-1","FP-WeakC-1","FP-GuardC-1"};
    static final String[] NAMES={"通用亮区","实图核区","整细胞","自动 · 核区","自动 · 整细胞","弱信号 · 胞质","弱边复核 · 胞质"};
    static final String[] HELP={"用于亮结构，按实际用途检查范围。","用于亮核。组织切片请与 Otsu 对照。","适用于胞质连续的荧光。膜和点状标记需逐图复核。","每张图对比核区网络、Otsu 和融合结果，按相似训练图选择。","每张图对比整细胞网络、Otsu 和融合结果。请核对暗弱胞质与背景。","在自动整细胞基础上补回弱边，推荐下限 50%，请核对背景误选。","在弱边附近根据局部形态与背景证据复核误选及漏选。推荐下限 50%，最小区域 6，关闭填孔。"};
    static int mode(String id){
        int k=Arrays.asList(IDS).indexOf(id);
        Segments.check(k>=0,"无法识别分割模型版本");return k;
    }
    static final class Pick {
        final float[] base;
        final BitSet disputed;
        final String actual,reason;
        Pick(float[] b,BitSet m,String a,String r){base=b;disputed=m;actual=a;reason=r;}
    }
    static final class Compare {
        final float[] model,otsu;
        final double[] feature;
        final BitSet disputed;
        final double cut;
        Compare(ImagePlus im,float[] network){
            ImageProcessor ip=im.getProcessor();
            int n=ip.getPixelCount(),w=ip.getWidth(),size=Math.min(n,65536);
            model=network;otsu=new float[n];disputed=new BitSet(n);
            float[] q=new float[size];
            for(int i=0;i<size;i++)q[i]=ip.getf((int)((long)i*n/size));
            Arrays.sort(q);
            double lo=q[size/100],hi=q[size-1-size/100],span=hi-lo;
            if(span<=0)span=Math.max(1e-12,(double)q[size-1]-q[0]);
            cut=Suggest.threshold(im,null,"otsu");
            double edge=0,texture=0,mt=0,ot=0,undecided=0;
            for(int i=0;i<n;i++){
                if((i&65535)==0)Segments.interrupted();
                double raw=ip.getf(i);
                boolean a=model[i]>=.5f,b=raw>=cut;
                if(a)mt++;if(b)ot++;if(a!=b)disputed.set(i);
                if(Math.abs(model[i]-.5f)<.1)undecided++;
                float v=(float)Math.max(0,Math.min(1,.5+(raw-cut)/span));
                otsu[i]=b?Math.max(.5f,v):Math.min(Math.nextDown(.5f),v);
                if(i%w!=0){
                    if((model[i-1]>=.5f)!=a)edge++;
                    texture+=Math.min(1,Math.abs(raw-ip.getf(i-1))/span);
                }
            }
            feature=new double[]{(q[size/2]-lo)/span,(q[size*3/4]-lo)/span,
                mt/n,ot/n,disputed.cardinality()/(double)n,undecided/n,edge/n,texture/n};
        }
        float[] scores(int code){
            if(code==0)return model;if(code==1)return otsu;
            float[] mean=new float[model.length];
            for(int i=0;i<mean.length;i++)mean[i]=(model[i]+otsu[i])*.5f;
            return mean;
        }
    }
    /** Standardized, regularized 7-neighbour regression of field IoU for each candidate. */
    static final class Table {
        final double[][] rows;
        final double[] scale=new double[8];
        Table(int target){
            List<double[]> parsed=new ArrayList<>();
            InputStream stream=MethodChoice.class.getResourceAsStream(target==1?"/route-n.tsv":"/route-c.tsv");
            if(stream==null)throw new IllegalStateException("缺少自动选择参数，请检查安装");
            try(BufferedReader f=new BufferedReader(new InputStreamReader(stream,StandardCharsets.US_ASCII))){
                String line;
                while((line=f.readLine())!=null){
                    String[] t=line.split("\t");if(t.length!=11||parsed.size()>=128)throw new IOException();
                    double[] d=new double[11];
                    for(int i=0;i<11;i++){d[i]=Double.parseDouble(t[i]);if(!Double.isFinite(d[i]))throw new IOException();}
                    parsed.add(d);
                }
            }catch(IOException|NumberFormatException e){throw new IllegalStateException("自动选择参数异常",e);}
            if(parsed.size()<7)throw new IllegalStateException("自动选择参数不完整");
            rows=parsed.toArray(new double[0][]);
            for(int i=0;i<8;i++){
                double sum=0,sq=0;for(double[] r:rows){sum+=r[i];sq+=r[i]*r[i];}
                scale[i]=Math.max(.008,Math.sqrt(Math.max(0,sq/rows.length-Math.pow(sum/rows.length,2))));
            }
        }
        int select(double[] feature){
            double[] dist=new double[rows.length];Integer[] idx=new Integer[rows.length];
            for(int i=0;i<rows.length;i++){
                idx[i]=i;for(int f=0;f<8;f++)dist[i]+=Math.pow((feature[f]-rows[i][f])/scale[f],2);
            }
            Arrays.sort(idx,Comparator.comparingDouble(i->dist[i]));
            double[] sum=new double[3];
            for(int i=0;i<7;i++){
                int j=idx[i];for(int k=0;k<3;k++)sum[k]+=rows[j][8+k]/(1+dist[j]);
            }
            int best=0;for(int j=1;j<3;j++)if(sum[j]>sum[best])best=j;return best;
        }
    }
    static Pick choose(ImagePlus im,int mode,float[] p){
        int specialist=mode>=3?mode-2:mode;
        if(mode<3)return new Pick(p,null,NAMES[mode],"手动指定");
        ij.process.ImageStatistics stats=im.getRawStatistics();
        if(stats.min==stats.max)return new Pick(p,null,NAMES[specialist],"灰度单一，请手工复核");
        Compare c=new Compare(im,p);
        int best=new Table(specialist).select(c.feature);
        String actual=best==0?NAMES[specialist]:best==1?"Otsu":NAMES[specialist]+" + Otsu";
        String reason=String.format(Locale.ROOT,"近邻选法 · 网络前景 %.1f%%，Otsu %.1f%%，分歧 %.1f%%",100*c.feature[2],100*c.feature[3],100*c.feature[4]);
        return new Pick(c.scores(best),c.disputed,actual,reason);
    }
}
