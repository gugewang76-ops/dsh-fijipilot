package lens;

import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.awt.Point;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.*;
import static lens.Segments.check;

/** Positive, individual inspection only. No implicit acceptance from tile
 * browsing, segmentation, correction, threshold choices or learning. */
final class ObjectChecks {
    final BitSet ids=new BitSet();
    private int[] centers;
    private Rectangle[] extents;
    boolean contains(int id){return id>0&&ids.get(id);}
    int count(){return ids.cardinality();}
    int at(Result r,Point p){
        if(p==null)return 0;
        ImageProcessor mask=r.instances.getProcessor();
        if(p.x<0||p.y<0||p.x>=mask.getWidth()||p.y>=mask.getHeight())return 0;
        int id=(int)mask.getf(p.x,p.y);
        return id>=1&&id<=r.rows.size()?id:0;
    }
    void toggle(Result r,int id){
        check(id>=1&&id<=r.rows.size()&&String.valueOf(id).equals(r.rows.get(id-1).get("id")),"请点选轮廓内的一个对象");
        ids.flip(id);
    }
    // Retain a checked object if and only if exactly the same set of pixels
    // survives, irrespective of label renumbering. Neither part of a split
    // inherits the check. A union cannot inherit either parent's check.
    void synchronize(Result before,Result after){
        centers=null;extents=null;
        if(ids.isEmpty())return;
        if(before==null||before.instances==null||after.instances==null){ids.clear();return;}
        ImageProcessor x=before.instances.getProcessor(),y=after.instances.getProcessor();
        if(x.getWidth()!=y.getWidth()||x.getHeight()!=y.getHeight()){ids.clear();return;}
        int[] match=new int[ids.length()],area=new int[ids.length()],sizes=new int[after.rows.size()+1];
        for(int k=0;k<x.getPixelCount();k++){
            int i=(int)x.getf(k),j=(int)y.getf(k);
            if(j>0&&j<sizes.length)sizes[j]++;
            if(!contains(i))continue;
            area[i]++;
            if(j<=0||j>=sizes.length||match[i]!=0&&match[i]!=j)match[i]=-1;
            else match[i]=j;
        }
        ids.clear();
        for(int i=1;i<match.length;i++)if(match[i]>0&&area[i]==sizes[match[i]])ids.set(match[i]);
    }
    // A centroid can lie in background or another object. Select the nearest
    // pixel inside this label, with no horizontal or vertical crop assumption.
    Point next(Result r,int after){
        int n=r.rows.size();if(n==0||count()==n)return null;
        int id=ids.nextClearBit(Math.max(1,after+1));
        if(id>n)id=ids.nextClearBit(1);
        if(id>n)return null;
        index(r);int w=r.instances.getWidth(),k=centers[id];check(k>=0,"找不到当前编号，请重新分析");
        return new Point(k%w,k/w);
    }
    Rectangle bounds(Result r,int id){index(r);return new Rectangle(extents[id]);}
    private void index(Result r){
        int n=r.rows.size();
        ImageProcessor ip=r.instances.getProcessor();int w=ip.getWidth();
        if(centers==null){
            double[] x=new double[n+1],y=new double[n+1],distance=new double[n+1];
            Arrays.fill(distance,Double.POSITIVE_INFINITY);
            for(int i=1;i<=n;i++){
                Map<String,String> row=r.rows.get(i-1);
                x[i]=Double.parseDouble(row.get("x"));y[i]=Double.parseDouble(row.get("y"));
            }
            int[] points=new int[n+1];Arrays.fill(points,-1);extents=new Rectangle[n+1];
            for(int k=0;k<ip.getPixelCount();k++){
                int i=(int)ip.getf(k);if(i<=0||i>n)continue;
                if(extents[i]==null)extents[i]=new Rectangle(k%w,k/w,1,1);
                else{
                    Rectangle b=extents[i];int x0=Math.min(b.x,k%w);
                    b.width=Math.max(b.x+b.width,k%w+1)-x0;b.x=x0;b.height=k/w-b.y+1;
                }
                double dx=k%w+.5-x[i],dy=k/w+.5-y[i],d=dx*dx+dy*dy;
                if(d<distance[i]){points[i]=k;distance[i]=d;}
            }
            centers=points;
        }
    }
    static final class Selection {
        final List<Map<String,String>> rows=new ArrayList<>(),chosen=new ArrayList<>();
        final ImagePlus labels;
        Selection(ImagePlus gray,Result r)throws IOException{
            int n=r.rows.size();
            if(r.checked.get(0)||r.checked.length()>n+1)throw new IOException("核定编号已失效");
            for(int i=1;i<=n;i++){
                Map<String,String> item=new LinkedHashMap<>(r.rows.get(i-1));
                if(!Integer.toString(i).equals(item.get("id")))throw new IOException("核定明细编号不一致");
                boolean keep=r.checked.get(i);
                item.put("checkedByUser",keep?"yes":"no");rows.add(item);
                if(keep)chosen.add(item);
            }
            if(chosen.isEmpty()){labels=null;return;}
            ImageProcessor mask=r.instances.getProcessor().duplicate();
            int[] area=new int[n+1];
            for(int k=0;k<mask.getPixelCount();k++){
                float v=mask.getf(k);int id=(int)v;
                if(id!=v||id<0||id>n)throw new IOException("核定图存在无效编号");
                if(r.checked.get(id))area[id]++;else if(id!=0)mask.setf(k,0);
            }
            for(int i=r.checked.nextSetBit(1);i>=0;i=r.checked.nextSetBit(i+1))
                if(area[i]<=0||!Integer.toString(area[i]).equals(rows.get(i-1).get("pixels")))
                    throw new IOException("核定面积和编号图不一致，请重新分析");
            labels=new ImagePlus("checked-instances",mask);
            Engine.copyScale(gray,labels);
        }
    }
}
