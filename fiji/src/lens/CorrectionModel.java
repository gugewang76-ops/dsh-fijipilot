package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;
import java.util.zip.CRC32;

/**
 * Immutable supervised residual classifier for a single grayscale plane.
 * Only explicitly marked pixels enter the two independent training pools.
 * The unmodified network score is a feature and a fallback, never a label.
 */
public final class CorrectionModel {
    private static final int DIM=6, PER_ROUND=128, LIMIT=1024, CENTERS=12;
    private static final float[] WIDTH={35,42,62,52,64,95};
    private final int rounds;
    private final boolean legacy;
    private final byte[] positive,negative;
    private final float[][] yes,no;

    public CorrectionModel(){this(false,0,new byte[0],new byte[0]);}

    private CorrectionModel(boolean legacy,int rounds,byte[] positive,byte[] negative){
        this.legacy=legacy;
        this.rounds=rounds;
        this.positive=positive;
        this.negative=negative;
        yes=cluster(positive);
        no=cluster(negative);
    }

    public int rounds(){return rounds;}
    /** Current numbers of retained, labeled feature vectors. */
    public int positives(){return positive.length/DIM;}
    public int negatives(){return negative.length/DIM;}

    private static void check(boolean condition,String message){
        if(!condition)throw new IllegalArgumentException(message);
    }

    private static void interrupted(){
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
    }

    private static ImageProcessor validate(ImagePlus gray,float[] base){
        check(gray!=null && gray.getStackSize()==1 && gray.getBitDepth()!=24 &&
              gray.getProcessor()!=null,"纠错学习需要单个灰度平面");
        ImageProcessor ip=gray.getProcessor();
        check(base!=null && base.length>0 && (long)ip.getWidth()*ip.getHeight()==base.length,
              "原始模型分数与图像尺寸不一致");
        for(int i=0;i<base.length;i++){
            if((i&65535)==0)interrupted();
            check(base[i]>=0 && base[i]<=1,"原始模型分数应为 0 到 1 的有限数值");
            check(Float.isFinite(ip.getf(i)),"纠错学习不支持非有限灰度值");
        }
        return ip;
    }

    // Use ImageJ's raster mask (including holes), not the bounding rectangle.
    private static final class Mark {
        final Rectangle b;
        final ImageProcessor mask;
        final Roi roi;
        Mark(Roi r,int width,int height){
            roi=r;b=r.getBounds();
            check(r.isArea() && !b.isEmpty() && new Rectangle(width,height).contains(b),
                  "请在图内绘制完整的纠错面积选区");
            mask=r.getMask();
            check(mask==null || mask.getWidth()==b.width && mask.getHeight()==b.height,
                  "纠错选区的掩膜尺寸不一致");
        }
        boolean contains(int x,int y){
            if(!b.contains(x,y))return false;
            return mask==null?roi.contains(x,y):mask.get(x-b.x,y-b.y)!=0;
        }
        // Uniform sample without replacement. Check overlap BEFORE subsampling.
        int[] sample(int width,Mark opposite,Random random){
            int[] ids=new int[PER_ROUND];int n=0;
            for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++){
                if(x==b.x && (y&63)==0)interrupted();
                if(!contains(x,y))continue;
                check(opposite==null || !opposite.contains(x,y),"纳入和排除区域有重叠，请分开标注");
                int slot=n<PER_ROUND?n:random.nextInt(n+1);
                if(slot<PER_ROUND)ids[slot]=y*width+x;
                n++;
            }
            check(n>0,"纠错选区没有覆盖有效像素");
            int count=Math.min(n,PER_ROUND);
            shuffle(ids,count,random);
            return Arrays.copyOf(ids,count);
        }
    }

    private static void shuffle(int[] ids,int length,Random random){
        for(int i=length-1;i>0;i--){
            int j=random.nextInt(i+1),v=ids[j];ids[j]=ids[i];ids[i]=v;
        }
    }

    public CorrectionModel update(ImagePlus gray,float[] base,Roi include,Roi exclude){
        check(include!=null || exclude!=null,"请先标注要纳入或排除的区域");
        check(rounds<Integer.MAX_VALUE,"纠错次数超出支持范围");
        ImageProcessor ip=validate(gray,base);
        int w=ip.getWidth(),h=ip.getHeight();
        Mark pos=include==null?null:new Mark(include,w,h);
        Mark neg=exclude==null?null:new Mark(exclude,w,h);
        Random random=new Random(0x675A5EEDL+rounds);
        int[] pi=pos==null?null:pos.sample(w,neg,random);
        int[] ni=neg==null?null:neg.sample(w,null,random);
        byte[] image=normalized(ip);
        return new CorrectionModel(legacy,rounds+1,
            append(positive,pi,image,w,h,base,random),append(negative,ni,image,w,h,base,random));
    }

    // Always keep the new sample. Only evict within that same class.
    private static byte[] append(byte[] old,int[] ids,byte[] image,int w,int h,float[] base,Random random){
        if(ids==null)return old;
        int count=old.length/DIM,keep=Math.min(count,LIMIT-ids.length);
        byte[] out=new byte[(keep+ids.length)*DIM];
        if(keep==count)System.arraycopy(old,0,out,0,old.length);
        else{
            int[] order=new int[count];
            for(int i=0;i<count;i++)order[i]=i;
            shuffle(order,count,random);
            for(int i=0;i<keep;i++)System.arraycopy(old,order[i]*DIM,out,i*DIM,DIM);
        }
        for(int id:ids){
            int x=id%w,y=id/w;
            int a=0,aa=0,n=0,b=0,bb=0,m=0;
            for(int j=Math.max(0,y-5);j<=Math.min(h-1,y+5);j++)
                for(int i=Math.max(0,x-5);i<=Math.min(w-1,x+5);i++){
                    int v=image[j*w+i]&255;
                    b+=v;bb+=v*v;m++;
                    if(Math.abs(i-x)<=1 && Math.abs(j-y)<=1){a+=v;aa+=v*v;n++;}
                }
            describe(out,keep++*DIM,image[id],base[id],a,aa,n,b,bb,m);
        }
        return out;
    }

    /** Per-plane robust scale. Ignore display range, LUT and active Fiji ROI. */
    private static byte[] normalized(ImageProcessor ip){
        int n=ip.getPixelCount(),k=Math.min(65536,n);
        float[] sample=new float[k];
        Random random=new Random(13337);
        for(int j=0;j<k;j++){
            int left=(int)((long)n*j/k),right=(int)((long)n*(j+1)/k);
            sample[j]=ip.getf(k==n?j:left+random.nextInt(right-left));
        }
        Arrays.sort(sample);
        int trim=(k-1)/200;
        double lo=sample[trim],hi=sample[k-1-trim];
        if(hi==lo){
            // Sparse foreground can fall completely outside the trimmed sample.
            for(int i=0;i<n;i++){
                double v=ip.getf(i);
                lo=Math.min(lo,v);hi=Math.max(hi,v);
            }
        }
        byte[] image=new byte[n];
        if(hi==lo){Arrays.fill(image,(byte)128);return image;}
        double factor=255/(hi-lo);
        for(int i=0;i<n;i++){
            if((i&65535)==0)interrupted();
            image[i]=(byte)Math.round(Math.max(0,Math.min(255,(ip.getf(i)-lo)*factor)));
        }
        return image;
    }

    private static byte texture(int sum,int squares,int n){
        // Twice the population standard deviation, rounded to a byte.
        return (byte)Math.round(2*Math.sqrt((double)n*squares-(double)sum*sum)/n);
    }
    private static void describe(byte[] out,int offset,byte value,float score,
                                 int a,int aa,int n,int b,int bb,int m){
        out[offset]=value;
        out[offset+1]=(byte)((a+n/2)/n);
        out[offset+2]=(byte)((b+m/2)/m);
        out[offset+3]=texture(a,aa,n);
        out[offset+4]=texture(b,bb,m);
        out[offset+5]=(byte)Math.round(255*score);
    }

    private static void scale(byte[] data,int offset,float[] vector){
        for(int j=0;j<DIM;j++)vector[j]=(data[offset+j]&255)/WIDTH[j];
    }
    private static float distance(float[] x,float[] y){
        float a=x[0]-y[0],b=x[1]-y[1],c=x[2]-y[2];
        float d=x[3]-y[3],e=x[4]-y[4],f=x[5]-y[5];
        return a*a+b*b+c*c+d*d+e*e+f*f;
    }

    /** Deterministic farthest-first seeding and Lloyd updates, one fit per class. */
    private static float[][] cluster(byte[] pool){
        int n=pool.length/DIM;
        if(n==0)return new float[0][];
        float[][] points=new float[n][DIM],means=new float[Math.min(n,CENTERS)][];
        for(int i=0;i<n;i++)scale(pool,i*DIM,points[i]);
        float[] nearest=new float[n];Arrays.fill(nearest,Float.MAX_VALUE);
        int size=0,next=0;
        while(size<means.length){
            float[] center=points[next].clone();means[size++]=center;
            float far=0;
            for(int i=0;i<n;i++){
                nearest[i]=Math.min(nearest[i],distance(points[i],center));
                if(nearest[i]>far){far=nearest[i];next=i;}
            }
            if(far<0.1f)break;
        }
        means=Arrays.copyOf(means,size);
        for(int step=0;step<6;step++){
            float[][] totals=new float[size][DIM];int[] counts=new int[size];
            for(float[] x:points){
                float best=Float.MAX_VALUE;int id=0;
                for(int j=0;j<size;j++){
                    float d=distance(x,means[j]);
                    if(d<best){best=d;id=j;}
                }
                counts[id]++;
                for(int j=0;j<DIM;j++)totals[id][j]+=x[j];
            }
            for(int i=0;i<size;i++)if(counts[i]>0)
                for(int j=0;j<DIM;j++)means[i][j]=totals[i][j]/counts[i];
        }
        return means;
    }

    // A compact kernel leaves unsupported pixels unchanged. Opposite evidence
    // cancels instead of forcing a binary winner when both labels are nearby.
    private static float support(float[] x,float[][] centers){
        float closest=9;
        for(float[] center:centers)closest=Math.min(closest,distance(x,center));
        float v=1-closest/9;
        return v*v;
    }

    /** Sliding sums for a clipped, square window. Scratch memory is O(width). */
    private static final class Window {
        final int r,w,h;
        final byte[] image;
        final int[] column,square;
        int sum,squares,rows,cols;
        Window(byte[] image,int w,int h,int radius){
            this.image=image;this.w=w;this.h=h;r=radius;
            column=new int[w];square=new int[w];
            for(int j=0;j<Math.min(r,h);j++)row(j,1);
        }
        private void row(int y,int sign){
            rows+=sign;
            for(int x=0,offset=y*w;x<w;x++){
                int v=image[offset+x]&255;
                column[x]+=sign*v;square[x]+=sign*v*v;
            }
        }
        void start(int y){
            if(y>r)row(y-r-1,-1);
            if(y+r<h)row(y+r,1);
            sum=0;squares=0;cols=Math.min(w,r);
            for(int i=0;i<cols;i++){sum+=column[i];squares+=square[i];}
        }
        void step(int x){
            if(x>r){cols--;sum-=column[x-r-1];squares-=square[x-r-1];}
            if(x+r<w){cols++;sum+=column[x+r];squares+=square[x+r];}
        }
    }

    public float[] predict(ImagePlus gray,float[] base){return predict(gray,base,50);}

    /** Use the same percentage cutoff as the candidate segmentation. */
    public float[] predict(ImagePlus gray,float[] base,int cutoff){return scorePlane(gray,base,cutoff,false);}

    // New specialists have a different error distribution than BrightNet.
    // An already correct label is a reference, not a reason to push the decision boundary.
    private static float evidence(byte[] pool,boolean include,int cutoff){
        int n=pool.length/DIM;if(n==0)return 0;
        int conflicts=0;
        for(int i=5;i<pool.length;i+=DIM){
            int u=pool[i]&255;
            if(include?u+.5<cutoff*2.55:u-.5>=cutoff*2.55)conflicts++;
        }
        return Math.min(.40f,conflicts/(float)Math.max(16,n));
    }
    float[] conservative(ImagePlus gray,float[] base,int cutoff){return scorePlane(gray,base,cutoff,true);}
    private float[] scorePlane(ImagePlus gray,float[] base,int cutoff,boolean careful){
        check(cutoff>=1&&cutoff<=99,"分数范围为 1–99");
        ImageProcessor ip=validate(gray,base);
        if(rounds==0)return base.clone();
        int w=ip.getWidth(),h=ip.getHeight();
        float up=careful?evidence(positive,true,cutoff):1,down=careful?evidence(negative,false,cutoff):1;
        if(up==0&&down==0)return base.clone();
        byte[] image=normalized(ip),features=new byte[DIM];
        Window a=new Window(image,w,h,1),b=new Window(image,w,h,5);
        float[] scores=new float[base.length],vector=new float[DIM];
        for(int y=0;y<h;y++){
            if((y&31)==0)interrupted();
            a.start(y);b.start(y);
            for(int x=0;x<w;x++){
                a.step(x);b.step(x);
                int i=y*w+x;
                describe(features,0,image[i],base[i],a.sum,a.squares,a.rows*a.cols,
                         b.sum,b.squares,b.rows*b.cols);
                scale(features,0,vector);
                float delta=0.95f*(support(vector,yes)-support(vector,no));
                if(careful)delta*=delta>=0?up:down;
                float p=base[i];
                scores[i]=p+delta*(delta>=0?1-p:p);
            }
        }
        if(!legacy||careful)limitTransfer(base,scores,cutoff/100f);
        return scores;
    }

    /**
     * Mistake-only annotations can select very common image features. Global
     * transfer from a few strokes should not silently reverse the whole field.
     * Reduce both directions together until at most 1/8 of the plane changes
     * class at the requested threshold, before component/ROI processing.
     * A 256-pixel floor preserves tiny local edits. The user's explicit local
     * marks are applied separately by the vision panel after inference.
     */
    private static void limitTransfer(float[] base,float[] scores,float cutoff){
        int budget=Math.max(256,base.length/8);
        if(base.length<=budget)return;
        float gain=1;
        while(gain>=1f/64){
            int flips=0;
            for(int i=0;i<base.length;i++){
                if((i&65535)==0)interrupted();
                float next=gain==1?scores[i]:base[i]+gain*(scores[i]-base[i]);
                if((base[i]>=cutoff)!=(next>=cutoff)&&++flips>budget)break;
            }
            if(flips<=budget)break;
            gain*=.5f;
        }
        if(gain==1)return;
        if(gain<1f/64){System.arraycopy(base,0,scores,0,base.length);return;}
        for(int i=0;i<base.length;i++){
            if((i&65535)==0)interrupted();
            scores[i]=base[i]+gain*(scores[i]-base[i]);
        }
    }

    // URL-safe single line, suitable for Properties. Counts are unsigned shorts.
    // Header: magic/version, round count, two lengths. CRC32 follows both pools.
    private static final String OLD="FPC1.",PREFIX="FPC2.";
    private static final int LEGACY_MAGIC=0x46504301,MAGIC=0x46504302, OVERHEAD=16, MAX_BYTES=OVERHEAD+2*DIM*LIMIT;
    private static int checksum(byte[] bytes){
        CRC32 crc=new CRC32();crc.update(bytes,0,bytes.length-4);
        return (int)crc.getValue();
    }
    public String encode(){
        ByteBuffer buf=ByteBuffer.allocate(OVERHEAD+positive.length+negative.length);
        buf.putInt(legacy?LEGACY_MAGIC:MAGIC).putInt(rounds).putShort((short)positives()).putShort((short)negatives());
        buf.put(positive).put(negative);
        buf.putInt(checksum(buf.array()));
        return (legacy?OLD:PREFIX)+Base64.getUrlEncoder().withoutPadding().encodeToString(buf.array());
    }

    public static CorrectionModel decode(String encoded){
        boolean legacy=encoded!=null&&encoded.startsWith(OLD);
        check(legacy||encoded!=null&&encoded.startsWith(PREFIX),"纠错模型格式或版本不支持");
        check(encoded.length()<=PREFIX.length()+(MAX_BYTES*4+2)/3,"纠错模型超过容量限制");
        String text=encoded.substring(PREFIX.length());
        byte[] bytes;
        try{bytes=Base64.getUrlDecoder().decode(text);}
        catch(IllegalArgumentException e){throw new IllegalArgumentException("纠错模型编码已损坏",e);}
        check(bytes.length>=OVERHEAD && bytes.length<=MAX_BYTES &&
              Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(text),
              "纠错模型长度或编码错误");
        ByteBuffer buf=ByteBuffer.wrap(bytes);
        check(buf.getInt()==(legacy?LEGACY_MAGIC:MAGIC),"纠错模型版本不匹配");
        int rounds=buf.getInt(),p=buf.getShort()&65535,n=buf.getShort()&65535;
        check(rounds>=0 && (rounds==0)==(p+n==0) && p<=LIMIT && n<=LIMIT &&
              Math.max(p,n)<=(long)rounds*PER_ROUND && (p+n>=LIMIT || p+n>=rounds) &&
              bytes.length==OVERHEAD+DIM*(p+n),"纠错模型样本数不一致");
        check(buf.getInt(bytes.length-4)==checksum(bytes),"纠错模型校验失败");
        byte[] yes=new byte[p*DIM],no=new byte[n*DIM];
        buf.get(yes).get(no);
        return new CorrectionModel(legacy,rounds,yes,no);
    }
}
