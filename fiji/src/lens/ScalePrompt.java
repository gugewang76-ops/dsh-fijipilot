package lens;
import ij.gui.*;
import ij.process.*;
import ij.plugin.filter.ThresholdToSelection;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.Arrays;
import static lens.Segments.check;

/** Local, click-conditioned drafts for two explicitly selected detectors. A
 * user-selected point is never part of automatic detection or batch replay. */
final class ScalePrompt {
    static final String NUC_PATH="/lens/scales-click-1.bin", CELL_PATH="/lens/u2os-click-1.bin";
    static final int NUC_TYPE=0x46504e39,CELL_TYPE=0x46504339;
    static final String SUBSET="新轮廓只覆盖原对象的一部分。请核对粘连，分开两个目标可用「双点试分」";
    private static MosaicMap.Model one,two,rim,lung;
    static synchronized MosaicMap.Model extra(boolean membrane){
        try{
            if(membrane){
                if(rim==null)rim=new MosaicMap.Model(ScalePrompt.class.getResourceAsStream("/lens/membrane-click-1.bin"),0x46504d43);
                return rim;
            }
            if(lung==null)lung=new MosaicMap.Model(ScalePrompt.class.getResourceAsStream("/lens/prospc-click-1.bin"),0x4650504c);
            return lung;
        }catch(IOException ex){throw new IllegalArgumentException("专用点选模型缺失或已损坏，请核对配套 JAR",ex);}
    }
    static synchronized MosaicMap.Model model(boolean paired){
        try{
            if(paired){
                if(two==null)two=new MosaicMap.Model(ScalePrompt.class.getResourceAsStream(CELL_PATH),CELL_TYPE);
                return two;
            }
            if(one==null)one=new MosaicMap.Model(ScalePrompt.class.getResourceAsStream(NUC_PATH),NUC_TYPE);
            return one;
        }catch(IOException ex){throw new IllegalArgumentException("点选模型缺失或已损坏，请核对配套 JAR",ex);}
    }
    static boolean supported(Analysis a){
        if(a==null||a.cellPlan==null||a.cellOutput==null)return false;
        String name=a.cellOutput.summary.get("seedAlgorithm");
        return a.cellPlan.membrane&&MembraneCells.NAME.equals(name)&&!"abstained".equals(a.cellOutput.summary.get("membraneStructureCheck"))||
            ShoreCells.METHOD.equals(a.cellPlan.method)&&ShoreCells.NAME.equals(name)||
            "scales0".equals(a.cellPlan.method)&&ScaleCells.SCALES.equals(name)||
            ScaleCells.LARGE.equals(a.cellPlan.method)&&ScaleCells.U2OS.equals(name);
    }
    final Analysis owner;
    final boolean paired,membrane,prospc;
    final int w,h,iw,ih,factor,size,grid,span,zoom;
    final float[][] raw;
    ScalePrompt(Analysis a){
        check(supported(a),"请先分析亮膜整细胞、proSPC 2、U2OS 双通道或仅核范围的多尺度组织核");
        owner=a;
        paired=ScaleCells.LARGE.equals(a.cellPlan.method);
        membrane=a.cellPlan.membrane;prospc=ShoreCells.METHOD.equals(a.cellPlan.method);
        w=a.gray.getWidth();h=a.gray.getHeight();factor=paired?2:1;
        iw=(w+factor-1)/factor;ih=(h+factor-1)/factor;
        zoom=membrane&&"2".equals(a.cellOutput.summary.get("membraneDetectorScale"))?2:1;
        size=paired?160:prospc?144:112;grid=size/2;span=size*factor/zoom;
        check(Segments.room((zoom==2?16L:10L)*w*h+28L*1024*1024+1),"点选内存不足，请裁小图像");
        raw=new float[paired||prospc?2:1][];
        for(int j=0;j<raw.length;j++){
            ImageProcessor plane=CellPlan.locator(a,j==0);
            raw[j]=prospc?new ShoreMap.Plane(plane,j==0?"DAPI":"proSPC").v:
                new ScaleMap.Plane(plane,paired,membrane?"膜":j==0?"核":"胞质").z;
            if(zoom==2)raw[j]=MembraneScale.detail(raw[j],w,h);
        }
    }
    final class Patch {
        final int x,y,left,top;
        final float[] logits;
        final double valid;
        final Polygon points;
        Patch(Polygon p){
            points=p;x=p.xpoints[0];y=p.ypoints[0];
            left=(x/factor-grid/zoom)*factor;top=(y/factor-grid/zoom)*factor;
            int nc=raw.length+2;
            float[] input=new float[nc*size*size];
            double variance=paired?4.5*4.5:prospc?3.8*3.8:2.6*2.6;
            float[] gx=new float[size*p.npoints],gy=new float[size*p.npoints];
            for(int j=0;j<p.npoints;j++)for(int i=0;i<size;i++){
                double dx=(p.xpoints[j]-left+.5)*zoom/factor-(i+.5),dy=(p.ypoints[j]-top+.5)*zoom/factor-(i+.5);
                gx[j*size+i]=(float)Math.exp(-.5*dx*dx/variance);gy[j*size+i]=(float)Math.exp(-.5*dy*dy/variance);
            }
            double weighted=0;
            float[] support=new float[grid*grid];
            for(int v=0;v<size;v++)for(int u=0;u<size;u++){
                int ix=left/factor*zoom+u,iy=top/factor*zoom+v,j=(v/2)*grid+u/2,b=(v%2)*2+u%2;
                int c=j*4*nc+b;
                if(ix>=0&&iy>=0&&ix<iw*zoom&&iy<ih*zoom){
                    if(zoom==2)input[c]=MembraneScale.sample(raw[0],w,h,ix,iy);
                    else for(int k=0;k<raw.length;k++)input[c+4*k]=raw[k][iy*iw+ix];
                }
                float prompt=gx[u]*gy[v];
                support[j]+=prompt;weighted+=prompt;input[c+4*raw.length]=prompt;
                float blocked=0;
                for(int k=1;k<p.npoints;k++)blocked=Math.max(blocked,gx[k*size+u]*gy[k*size+v]);
                input[c+4*(nc-1)]=blocked;
            }
            logits=(membrane||prospc?extra(membrane):model(paired)).forward(input,grid,grid);
            for(float z:logits)check(Float.isFinite(z),"点选结果数值异常，请检查权重");
            double s=0;
            for(int j=0;j<support.length;j++)s+=support[j]*sigmoid(logits[j*4+3]);
            valid=s/weighted;
        }
        float value(int ch,int u,int v){
            int dx=u-left,dy=v-top;
            if(dx<0||dx>=span||dy<0||dy>=span)return 0;
            float x=Math.max(0,(dx+.5f)*zoom/(2*factor)-.5f),y=Math.max(0,(dy+.5f)*zoom/(2*factor)-.5f);
            int a=(int)x,b=(int)y,r=Math.min(a+1,grid-1),d=Math.min(b+1,grid-1);
            float t=x-a,s=y-b;
            float f=(1-t)*logits[4*(b*grid+a)+ch]+t*logits[4*(b*grid+r)+ch];
            float g=(1-t)*logits[4*(d*grid+a)+ch]+t*logits[4*(d*grid+r)+ch];
            return sigmoid((1-s)*f+s*g);
        }
        boolean border(int i){return i%span<2||i%span>=span-2||i/span<2||i/span>=span-2;}
    }
    private static float sigmoid(float z){return (float)(1./(1+Math.exp(-z)));}
    private int connected(byte[] mask,int start,int[] queue){
        if(mask[start]==0)return 0;
        int n=1;queue[0]=start;mask[start]=1;
        for(int j=0;j<n;j++){
            int i=queue[j],row=i/span,col=i%span;
            for(int v=Math.max(0,row-1);v<=Math.min(span-1,row+1);v++)
                for(int u=Math.max(0,col-1);u<=Math.min(span-1,col+1);u++){
                    int t=v*span+u;
                    if(mask[t]==(byte)255){mask[t]=1;queue[n++]=t;}
                }
        }
        Arrays.fill(mask,(byte)0);
        for(int j=0;j<n;j++)mask[queue[j]]=(byte)255;
        return n;
    }
    // Reject absent or implausible support. In particular a click on an
    // even background cannot be sufficient evidence for a foreground mask.
    boolean structure(int x,int y){
        int radius=membrane?23:paired||prospc?19:10;
        int cx=x/factor,cy=y/factor;
        for(float[] values:raw){
            double sum=0,sum2=0,edges=0;int n=0,links=0,signal=0;
            int first=Math.max(0,cx-radius),top=Math.max(0,cy-radius);
            for(int v=top;v<=Math.min(cy+radius,ih-1);v++)
                for(int u=first;u<=Math.min(cx+radius,iw-1);u++){
                    int at=v*iw+u;
                    float z=values[at];sum+=z;sum2+=z*z;n++;
                    if((membrane||Math.abs(v-cy)<=4&&Math.abs(u-cx)<=4)&&z>(paired||membrane?.13:.035))signal++;
                    if(u>first){double d=z-values[at-1];edges+=d*d;links++;}
                    if(v>top){double d=z-values[at-iw];edges+=d*d;links++;}
                }
            double var=(sum2-sum*sum/n)/n;
            if(var<=1.e-6||signal<4)continue;
            double r=edges/(2*links*var);
            if(r>.001&&r<.88)return true;
        }
        return false;
    }
    final class Outline {
        final Patch prompt;
        final byte[] mask;
        final int[] q;
        final int initial,count;
        final float center,foreground;
        final boolean cut,negative;
        final double strong,body;
        int index(int i){return (prompt.top+i/span)*w+prompt.left+i%span;}
        Outline(Patch p,ImageProcessor taken,int id){
            prompt=p;
            center=p.value(0,p.x,p.y);foreground=p.value(1,p.x,p.y);
            mask=new byte[span*span];q=new int[mask.length];
            int seed=(p.y-p.top)*span+p.x-p.left;
            for(int y=Math.max(0,p.top);y<Math.min(h,p.top+span);y++){
                if((y&63)==0)Segments.interrupted();
                for(int x=Math.max(0,p.left);x<Math.min(w,p.left+span);x++)
                    if(p.value(0,x,y)>.5)mask[(y-p.top)*span+x-p.left]=(byte)255;
            }
            initial=connected(mask,seed,q);
            boolean end=false,neg=false;
            for(int j=1;j<p.points.npoints;j++){
                int x=p.points.xpoints[j]-p.left,y=p.points.ypoints[j]-p.top;
                if(x>=0&&y>=0&&x<span&&y<span&&mask[y*span+x]!=0)neg=true;
            }
            for(int j=0;j<initial;j++){
                int i=q[j];end|=p.border(i);
                if(taken!=null){
                    int other=(int)taken.getf(index(i));
                    if(other>0&&other!=id)mask[i]=0;
                }
            }
            count=connected(mask,seed,q);
            int clear=0,inside=0;
            for(int j=0;j<count;j++){
                int k=index(q[j]);
                if(p.value(0,k%w,k/w)>.81)clear++;
                if(p.value(1,k%w,k/w)>.45)inside++;
            }
            strong=clear/(double)Math.max(1,count);body=inside/(double)Math.max(1,count);
            cut=end;negative=neg;
        }
        boolean likely(){
            if(membrane||prospc)return !cut&&!negative&&count>=(membrane?(zoom==2?16:35):48)&&4L*count>=3L*initial&&
                prompt.valid>=(membrane?.945:.955)&&foreground>(membrane?.84f:.88f)&&center>.82f&&
                strong>(membrane?.51:.725)&&body>.76&&structure(prompt.x,prompt.y);
            return !cut&&!negative&&count>=(paired?200:12)&&4L*count>=3L*initial&&
                prompt.valid>=(paired?.96:.78)&&foreground>.57f&&center>(paired?.90f:.76f)&&strong>.50&&body>.73&&structure(prompt.x,prompt.y);
        }
        PointContour preview(CellCheck target,PointRoi points,boolean trial){
            check(!negative,"试画仍覆盖排除点。请点近邻居中心或手绘区分");
            check(!cut,"目标超出点选视野，请改用手绘");
            check(4L*count>=3L*initial,PointContour.OCCUPIED);
            check(likely(),PointContour.UNCLEAR);
            int before=0,common=0;
            FloatIntegral old=new FloatIntegral();
            ImageProcessor ip=owner.gray.getProcessor();
            if(target!=null){
                if(target.id>0){
                    for(int i=0;i<owner.cellOutput.labels.length;i++)if(owner.cellOutput.labels[i]==target.id){
                        before++;old.add(ip.getf(i));
                    }
                }else{
                    before=target.missed.length;
                    for(int i:target.missed)old.add(ip.getf(i));
                }
                for(int j=0;j<count;j++){
                    int k=index(q[j]);
                    if(target.id>0?owner.cellOutput.labels[k]==target.id:Arrays.binarySearch(target.missed,k)>=0)common++;
                }
                check(target.id==0?common*5L>=Math.min(count,before):common*2L>=before,SUBSET);
            }
            ByteProcessor image=new ByteProcessor(span,span,mask,null);
            image.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
            Roi area=new ThresholdToSelection().convert(image);
            check(area!=null&&area.isArea(),PointContour.UNCLEAR);
            Rectangle b=area.getBounds();area.setLocation(b.x+prompt.left,b.y+prompt.top);
            check(area.contains(prompt.x,prompt.y),PointContour.UNCLEAR);
            area.setStrokeColor(new java.awt.Color(255,233,78));
            boolean fragile=prospc&&(prompt.valid<.99||strong<.79)||membrane&&prompt.valid<.98||target==null||target.id==0||3L*common<count+before||strong<.72||prompt.valid<(paired?.985:.93)||paired&&center<.98||count<.95*initial;
            return new PointContour(owner,target,area,points,prompt.points,count,initial-count,prospc,fragile,before,old.value(),trial,common);
        }
    }
}
