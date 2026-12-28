package lens;

import ij.ImagePlus;
import ij.io.FileSaver;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import java.awt.image.IndexColorModel;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static lens.Segments.check;

/** Local full-frame validation against a user-chosen mask. Original integer
 * identities may be sparse and unrelated between the images. More than half
 * of the union must overlap. With a strict cutoff this is one to one without
 * heuristic assignment. No reference data are used for learning. */
final class LabelComparison {
    static final class ObjectInfo {
        final int id,x,y;
        int size,other,bestIntersection,bestUnion,partners,matched;
        ObjectInfo(int id,int x,int y){this.id=id;this.x=x;this.y=y;}
        void consider(ObjectInfo v,int common){
            int union=size+v.size-common;
            if(4L*common>=Math.min(size,v.size))partners++;
            if(bestUnion==0||(long)common*bestUnion>(long)union*bestIntersection||
                (long)common*bestUnion==(long)union*bestIntersection&&v.id<other){
                other=v.id;bestIntersection=common;bestUnion=union;
            }
            if(2L*common>union){
                check(matched==0,"标注匹配冲突");matched=v.id;
            }
        }
        double best(){return bestUnion==0?0:bestIntersection/(double)bestUnion;}
    }
    private static final class Contact {int n;}
    private static final int LIMIT=1000000;
    private static final class Index {
        ObjectInfo[] all=new ObjectInfo[128];
        int count;
        int add(float raw,int x,int y){
            check(raw>=0&&raw<=LIMIT&&raw==(int)raw,"需要 0 为背景、正整数为对象编号的图，最大编号 1000000");
            int id=(int)raw;if(id==0)return 0;
            if(id>=all.length)all=Arrays.copyOf(all,Math.max(id+1,all.length*2));
            if(all[id]==null){check(++count<=160000,"同图编号过多，请确认是实例编号图");all[id]=new ObjectInfo(id,x,y);}
            all[id].size++;return id;
        }
        List<ObjectInfo> entries(){
            List<ObjectInfo> list=new ArrayList<>(count);
            for(ObjectInfo item:all)if(item!=null)list.add(item);
            return list;
        }
    }
    final int w,h;
    final boolean areaOnly;
    final List<ObjectInfo> predicted,reference;
    final int tp,fp,fn,merged,split;
    final int pixels,annotated,shared;
    final double precision,recall,f1,maskIoU,dice,matchedIoU;
    final ImagePlus difference;
    static double div(double x,double y){return y==0?Double.NaN:x/y;}
    static String number(double x){return Double.isFinite(x)?Double.toString(x):"";}
    static String fmt(double x){return Double.isFinite(x)?String.format(Locale.ROOT,"%.3f",x):"—";}
    static boolean plane(ImagePlus im){
        return im!=null&&im.getStackSize()==1&&im.getProcessor()!=null&&
            (im.getBitDepth()==8||im.getBitDepth()==16||im.getBitDepth()==32);
    }
    static final String KEY="0 黑色为背景，1 绿色为匹配重叠，2 紫色为未匹配重叠，3 橙色为仅当前结果，4 青色为仅标注。";
    LabelComparison(ImagePlus current,ImagePlus truth,boolean mask){
        check(plane(current)&&plane(truth),"请使用单平面灰度编号图或二值掩膜");
        w=current.getWidth();h=current.getHeight();areaOnly=mask;
        check(w==truth.getWidth()&&h==truth.getHeight(),"两图尺寸不同。不自动裁切或缩放");
        check((long)w*h<=32_000_000,"对照图过大，请在相同视野上分区对照");
        ImageProcessor p=current.getProcessor(),q=truth.getProcessor();
        Index a=new Index(),b=new Index();
        Map<Long,Contact> links=new HashMap<>();
        int pa=0,pb=0,both=0,n=w*h;float first=0;
        for(int i=0;i<n;i++){
            if((i&65535)==0)Segments.interrupted();
            float raw=q.getf(i);
            int s=a.add(p.getf(i),i%w,i/w),t;
            if(mask){
                check(Float.isFinite(raw)&&raw>=0,"二值掩膜不能包含负数或非有限值");
                if(raw>0&&first==0)first=raw;
                check(raw==0||raw==first,"掩膜有多个前景值。请检查标注类型，二值掩膜只能有 0 和一个前景值");
                t=raw==0?0:1;
            }else t=b.add(raw,i%w,i/w);
            if(s!=0)pa++;if(t!=0)pb++;
            if(s==0||t==0)continue;
            both++;
            if(!mask){
                long code=((long)s<<32)|t;
                Contact edge=links.computeIfAbsent(code,k->new Contact());edge.n++;
                check(links.size()<=500000,"重叠关系过多，请检查是否选中了原始灰度图");
            }
        }
        pixels=pa;annotated=pb;shared=both;
        maskIoU=div(shared,pa+pb-shared);dice=div(2.*shared,pa+pb);
        if(!mask&&b.count==1)singleReference(q,b.entries().get(0));
        int correct=0;double agreement=0;
        for(Map.Entry<Long,Contact> e:links.entrySet()){
            long code=e.getKey();
            ObjectInfo u=a.all[(int)(code>>>32)],v=b.all[(int)code];
            int count=e.getValue().n;
            u.consider(v,count);v.consider(u,count);
            if(u.matched==v.id){correct++;agreement+=count/(double)(u.size+v.size-count);}
        }
        predicted=mask?Collections.emptyList():a.entries();reference=b.entries();
        tp=correct;fp=predicted.size()-tp;fn=reference.size()-tp;
        merged=(int)predicted.stream().filter(v->v.partners>1).count();
        split=(int)reference.stream().filter(v->v.partners>1).count();
        precision=div(tp,tp+fp);recall=div(tp,tp+fn);
        f1=div(2.*tp,2*tp+fp+fn);matchedIoU=div(agreement,tp);
        byte[] plane=new byte[n];
        for(int i=0;i<n;i++){
            int s=(int)p.getf(i);float v=q.getf(i);
            plane[i]=(byte)(s==0?v==0?0:4:v==0?3:mask||a.all[s].matched==(int)v?1:2);
        }
        byte[] red={0,39,(byte)184,(byte)250,38},green={0,(byte)171,93,(byte)134,(byte)201},blue={0,109,(byte)232,36,(byte)232};
        difference=new ImagePlus("FijiPilot · 对照差异",new ByteProcessor(w,h,plane,new IndexColorModel(8,5,red,green,blue)));
    }
    // A binary mask with several disconnected components cannot be read as
    // a single instance by accident. Leave its foreground metric available.
    private void singleReference(ImageProcessor q,ObjectInfo object){
        int seed=object.y*w+object.x;
        BitSet seen=new BitSet(w*h);seen.set(seed);
        int[] stack=new int[Math.min(object.size,4096)];stack[0]=seed;int n=1,count=0;
        while(n>0){
            int j=stack[--n],x=j%w,y=j/w;count++;
            if((count&65535)==0)Segments.interrupted();
            for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)
                for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++){
                    int k=yy*w+xx;
                    if(seen.get(k)||q.getf(k)==0)continue;
                    if(n>=stack.length)stack=Arrays.copyOf(stack,Math.min(object.size,stack.length*2));
                    stack[n++]=k;seen.set(k);
                }
        }
        check(count==object.size,"标注中多个分离区域共用一个编号。请改选二值掩膜模式，或提供逐个编号图");
    }
    String report(){
        String area="前景 IoU "+fmt(maskIoU)+"，Dice "+fmt(dice)+"。当前 "+pixels+" px，标注 "+annotated+" px。";
        if(areaOnly)return "仅比较前景面积和重叠，不计算实例匹配。\n"+area;
        return "当前 "+predicted.size()+"，标注 "+reference.size()+"，匹配 "+tp+"（IoU > 0.5）。\n"+
            "未匹配的当前实例 "+fp+"，未匹配的标注 "+fn+"。\n"+
            "精确率 "+fmt(precision)+"，召回率 "+fmt(recall)+"，F1 "+fmt(f1)+"。\n"+
            "一个当前实例跨多个标注 "+merged+" 处，一个标注跨多个当前实例 "+split+" 处。\n"+area;
    }
    private static void objects(BufferedWriter w,String side,List<ObjectInfo> list)throws IOException{
        for(ObjectInfo v:list)w.write(side+","+v.id+","+v.size+","+v.x+","+v.y+","+
            (v.matched==0?"":v.matched)+","+(v.other==0?"":v.other)+","+number(v.best())+","+v.partners+"\n");
    }
    Path save(Path parent,String title,String refName,String scope)throws IOException{
        Path dir=Files.createTempDirectory(parent,"FijiPilot-check-");
        Path marker=dir.resolve("INCOMPLETE");Files.write(marker,Collections.singletonList("对照保存未完成"),StandardCharsets.UTF_8);
        List<String> lines=Arrays.asList("mode,current,reference,tp,fp,fn,precision,recall,f1,matchedIoU,currentPx,referencePx,sharedPx,maskIoU,dice",
            (areaOnly?"mask,,,,,,,,,":"instances,"+predicted.size()+","+reference.size()+","+tp+","+fp+","+fn+","+number(precision)+","+
            number(recall)+","+number(f1)+","+number(matchedIoU))+
            ","+pixels+","+annotated+","+shared+","+number(maskIoU)+","+number(dice));
        Files.write(dir.resolve("comparison.csv"),lines,StandardCharsets.UTF_8);
        if(!areaOnly)try(BufferedWriter w=Files.newBufferedWriter(dir.resolve("comparison-objects.csv"),StandardCharsets.UTF_8)){
            w.write("side,id,pixels,firstX,firstY,matchedId,bestOverlapId,bestIoU,otherLabelsCoveringQuarterOfSmaller\n");
            objects(w,"current",predicted);objects(w,"reference",reference);
        }
        if(!new FileSaver(difference).saveAsTiff(dir.resolve("difference.tif").toString()))throw new IOException("无法保存差异图");
        Files.write(dir.resolve("对照说明.txt"),Arrays.asList("像析 "+Preview.VERSION+" · 当前结果快照",title,refName,scope,report(),
            KEY,"只比较已对齐的完整同一视野，不自动配准。每个正整数代表一个实例，0 为背景。二值模式只核对前景。",
            "未匹配可来自漏检、误检、边界偏差或标注差异。只有重叠超过并集一半才匹配。分母为零时留空。",
            "firstX 和 firstY 是从左上角 0 开始的首个对象像素。跨对象提示要求交集至少为两者中较小面积的四分之一。它不决定拆分或合并。",
            "对照不应用任何修改，也不保存训练样本。图像标题和坐标仅用于本地核对，分享前请检查。"),StandardCharsets.UTF_8);
        Files.delete(marker);return dir;
    }
}
