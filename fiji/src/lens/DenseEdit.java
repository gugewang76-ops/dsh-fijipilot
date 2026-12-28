package lens;

import ij.ImagePlus;
import ij.gui.Line;
import ij.gui.Roi;
import ij.process.FloatPolygon;
import ij.process.ImageProcessor;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.util.BitSet;
import java.util.List;

/** Local corrections to an already measured instance map. Neither inputs nor earlier edits are mutated. */
public final class DenseEdit {
    private DenseEdit(){}

    private static void check(boolean ok,String reason){
        if(!ok)throw new IllegalArgumentException(reason);
    }
    static int[] copy(ImagePlus gray,Params p,Result current){
        check(gray!=null && p!=null && current!=null && current.instances!=null && current.mask!=null &&
              "IF".equals(p.mode) && p.watershed && p.splitTouching,"请先勾选「粘连核」并测量实例");
        ImageProcessor labels=current.instances.getProcessor(),mask=current.mask.getProcessor();
        int w=gray.getWidth(),h=gray.getHeight();
        check(labels!=null && mask!=null && labels.getWidth()==w && labels.getHeight()==h &&
              mask.getWidth()==w && mask.getHeight()==h,"实例图与测量平面不匹配，请重新测量");
        int[] ids=new int[labels.getPixelCount()];
        for(int i=0;i<ids.length;i++){
            float value=labels.getf(i);
            check(value==(int)value && value>=0 && value<=current.rows.size() && (value==0)==(mask.get(i)==0),
                  "实例编号与掩膜不一致，请重新测量");
            ids[i]=(int)value;
        }
        return ids;
    }
    static Result finish(ImagePlus gray,Params p,List<Roi> regions,Result current,int[] ids,
                                 int count,String action,BitSet changed){
        Result r=Engine.recount(gray,p,regions,current,ids);
        check(r.rows.size()==count,action.equals("merge")?"只能合并相邻且连成一体的实例":"请确保分开后得到两个连通实例");
        int w=gray.getWidth();
        ReviewPins.retain(current,r,changed);
        r.summary.remove("countReviewZones");
        if(!r.suspects.isEmpty())r.summary.put("countReviewZones",""+r.suspects.size());
        ReviewPins.recount(r,false);
        r.warnings.removeIf(s->s.startsWith("计数疑点 "));
        r.summary.put("manualInstanceEdits",Integer.toString(1+Integer.parseInt(current.summary.getOrDefault("manualInstanceEdits","0"))));
        r.summary.put("lastInstanceEdit",action);
        return r;
    }

    /** Select all intersected instances by an area or by explicit points. No background bridge is created. */
    public static Result merge(ImagePlus gray,Params p,List<Roi> regions,Result current,Roi selection){
        int[] ids=copy(gray,p,current);
        int w=gray.getWidth(),h=gray.getHeight();
        check(selection!=null,"请多点标记或框选要合并的相邻实例");
        BitSet chosen=new BitSet();
        if(selection.getType()==Roi.POINT){
            Polygon points=selection.getPolygon();
            for(int k=0;k<points.npoints;k++){
                int x=points.xpoints[k],y=points.ypoints[k];
                check(x>=0 && x<w && y>=0 && y<h && ids[y*w+x]>0,"合并标记需要落在目标内部");
                chosen.set(ids[y*w+x]);
            }
        }else{
            Rectangle b=selection.getBounds();
            check(selection.isArea() && new Rectangle(w,h).contains(b),"请在图内用多点或面积选区标记相邻实例");
            Engine.RegionMask inside=new Engine.RegionMask(selection,b);
            for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++)
                if(inside.contains(x,y) && ids[y*w+x]!=0)chosen.set(ids[y*w+x]);
        }
        check(chosen.cardinality()>=2,"至少要选中两个不同的实例");
        int keep=chosen.nextSetBit(1);
        for(int i=0;i<ids.length;i++)if(chosen.get(ids[i]))ids[i]=keep;
        return finish(gray,p,regions,current,ids,current.rows.size()-chosen.cardinality()+1,"merge",chosen);
    }

    /** Rasterize the center line with a 4-connected path to cut an 8-connected foreground. */
    private static BitSet line(Roi cut,int w,int h){
        check(cut!=null && (cut.getType()==Roi.LINE || cut.getType()==Roi.POLYLINE || cut.getType()==Roi.FREELINE),
              "请用直线、折线或手绘线横穿一个粘连实例");
        FloatPolygon path=cut instanceof Line?((Line)cut).getFloatPoints():cut.getFloatPolygon();
        check(path!=null && path.npoints>=2,"请画一条完整的切线");
        BitSet stroke=new BitSet();
        int px=0,py=0;
        for(int j=0;j<path.npoints;j++){
            float x=path.xpoints[j],y=path.ypoints[j];
            check(Float.isFinite(x) && Float.isFinite(y) && x>=0 && x<=w && y>=0 && y<=h,
                  "切线应位于工作图内");
            int xx=Math.min(w-1,Math.round(x)),yy=Math.min(h-1,Math.round(y));
            if(j>0){
                int dx=xx-px,dy=yy-py,n=Math.max(Math.abs(dx),Math.abs(dy));
                int prevY=py;
                for(int t=1;t<=n;t++){
                    int u=px+(int)Math.round((double)dx*t/n),v=py+(int)Math.round((double)dy*t/n);
                    stroke.set(prevY*w+u);stroke.set(v*w+u);prevY=v;
                }
            }
            stroke.set(yy*w+xx);px=xx;py=yy;
        }
        check(stroke.cardinality()>1,"切线过短");
        return stroke;
    }

    /** Split exactly one instance. Reassign all cut pixels to a connected side, preserving foreground. */
    public static Result split(ImagePlus gray,Params p,List<Roi> regions,Result current,Roi cut){
        int[] ids=copy(gray,p,current);
        int w=gray.getWidth(),h=gray.getHeight();
        BitSet stroke=line(cut,w,h),touched=new BitSet(),seen=new BitSet();
        for(int i=stroke.nextSetBit(0);i>=0;i=stroke.nextSetBit(i+1))if(ids[i]!=0)touched.set(ids[i]);
        check(!touched.isEmpty(),"切线没有经过任何实例");
        int[] pieces=new int[current.rows.size()+1],queue=new int[ids.length];
        int target=0,added=current.rows.size()+1;
        for(int start=0;start<ids.length;start++){
            int id=ids[start];
            if(id==0 || !touched.get(id) || stroke.get(start) || seen.get(start))continue;
            int part=++pieces[id];
            check(part<=2 && (part==1 || target==0),"一次只分开一个实例，切线需要恰好分成两部分");
            if(part==2)target=id;
            queue[0]=start;seen.set(start);
            int tail=1;
            for(int k=0;k<tail;k++){
                int i=queue[k],x=i%w,y=i/w;
                if(part==2)ids[i]=added;
                for(int row=Math.max(0,y-1);row<=Math.min(h-1,y+1);row++)
                    for(int col=Math.max(0,x-1);col<=Math.min(w-1,x+1);col++){
                        int j=row*w+col;
                        if(ids[j]==id && !seen.get(j) && !stroke.get(j)){queue[tail++]=j;seen.set(j);}
                    }
            }
        }
        check(target!=0,"切线没有分开实例，请让两端越过实例边界");
        int tail=0;
        for(int i=0;i<ids.length;i++)if((ids[i]==target || ids[i]==added) && !stroke.get(i))queue[tail++]=i;
        for(int k=0;k<tail;k++){
            int i=queue[k],x=i%w,y=i/w;
            for(int row=Math.max(0,y-1);row<=Math.min(h-1,y+1);row++)
                for(int col=Math.max(0,x-1);col<=Math.min(w-1,x+1);col++){
                    int j=row*w+col;
                    if(ids[j]==target && stroke.get(j)){stroke.clear(j);ids[j]=ids[i];queue[tail++]=j;}
                }
        }
        BitSet changed=new BitSet();changed.set(target);
        return finish(gray,p,regions,current,ids,added,"split",changed);
    }
}
