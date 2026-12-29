package lens;

import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** Intersection with the exact four sides of the measured image. This is
 * not a classifier of truncation. Updating the count only needs the perimeter.
 * IDs and extents always refer to the final mask, even after a renumbering. */
final class FieldEdges {
    final byte[] flags;
    final int w,h,edge;
    static final int WEST=1,NORTH=2,EAST=4,SOUTH=8;
    private static final String[] EN={"left","top","right","bottom"},CN={"左","上","右","下"};
    FieldEdges(Result r){
        check(CellAudit.active(r)&&r.instances!=null,"请先计算核或细胞实例");
        flags=new byte[r.rows.size()+1];
        ImageProcessor ids=r.instances.getProcessor();
        w=ids.getWidth();h=ids.getHeight();
        for(int x=0;x<w;x++){mark(ids.getf(x,0),NORTH);mark(ids.getf(x,h-1),SOUTH);}
        for(int y=0;y<h;y++){mark(ids.getf(0,y),WEST);mark(ids.getf(w-1,y),EAST);}
        int count=0;for(int id=1;id<flags.length;id++)if(flags[id]!=0)count++;
        edge=count;
    }
    private void mark(float value,int side){
        int k=(int)value;
        check(k==value&&k>=0&&k<flags.length,"图边编号无效，请重新计算实例");
        if(k>0)flags[k]|=side;
    }
    int sides(int[] indices){
        int mask=0;
        for(int p:indices){
            check(p>=0&&p<w*h,"未计入轮廓超出图像，请重新计算实例");
            if(p%w==0)mask|=WEST;
            if(p%w==w-1)mask|=EAST;
            if(p<w)mask|=NORTH;
            if(p>=w*(h-1))mask|=SOUTH;
            if(mask==15)break;
        }
        return mask;
    }
    static String names(int mask,boolean cn){
        StringJoiner s=new StringJoiner(cn?"、":"|");
        String[] options=cn?CN:EN;
        for(int i=0;i<4;i++)if((mask&(1<<i))!=0)s.add(options[i]);
        return s.toString();
    }
    static final class Group {
        final String name;
        int instances,pixels;
        long sum;
        final FloatIntegral raw=new FloatIntegral();
        Group(String name){this.name=name;}
        void add(int n,long total,FloatIntegral fp){
            instances++;pixels+=n;sum+=total;
            if(fp!=null)raw.include(fp);
        }
        Map<String,String> row(boolean fp){
            Map<String,String> row=new LinkedHashMap<>();
            row.put("location",name);
            row.put("instances",""+instances);row.put("pixels",""+pixels);
            double intensity=fp?raw.value():(double)sum;
            Engine.put(row,"rawSum",intensity);
            Engine.put(row,"pixelMean",pixels==0?Double.NaN:intensity/pixels);
            return row;
        }
    }
    /** A row for every measured ID. Objects marked on multiple sides appear once. */
    List<Map<String,String>> objects(Result r){
        return new AbstractList<Map<String,String>>(){
            public int size(){return flags.length-1;}
            public Map<String,String> get(int index){
                Map<String,String> measured=r.rows.get(index),m=new LinkedHashMap<>();
                int mask=flags[index+1];
                m.put("id",""+(index+1));m.put("location",mask==0?"interior":"edge");
                m.put("sides",names(mask,false));
                for(String s:new String[]{"pixels","rawSum","mean","cellReview"})m.put(s,measured.get(s));
                return m;
            }
        };
    }
    static final class Entry {
        final int index,id,mask,pixels;
        final CellCheck cell;
        final boolean first,inspect;
        Entry(int index,int id,int mask,int pixels,CellCheck cell,boolean first,boolean inspect){
            this.index=index;this.id=id;this.mask=mask;this.pixels=pixels;this.cell=cell;this.first=first;this.inspect=inspect;
        }
        Map<String,String> row(){
            Map<String,String> m=new LinkedHashMap<>();
            m.put("queueIndex",""+(index+1));m.put("includedId",id==0?"":""+id);
            m.put("x",""+cell.x);m.put("y",""+cell.y);
            m.put("location",mask<0?"unknown":mask==0?"interior":"edge");
            m.put("sides",mask<0?"":names(mask,false));m.put("footprintPixels",pixels<0?"":""+pixels);
            m.put("priorityMiss",first?"yes":"");m.put("priorityCounted",inspect?"yes":"");m.put("rimOverlap",cell.rimConflict?"yes":"");
            m.put("reason",cell.reason);return m;
        }
    }
    List<Entry> pending(Result r){
        List<Entry> out=new ArrayList<>();
        boolean mosaic=MosaicNuclei.NAME.equals(r.summary.get("seedAlgorithm"));
        ImageProcessor ids=r.instances.getProcessor();
        for(int i=0;i<r.suspects.size();i++){
            CellCheck q=ReviewPins.cell(r.suspects,i);
            if(q==null)continue;
            check(q.x>=0&&q.y>=0&&q.x<w&&q.y<h,"复核坐标无效，请重新计算实例");
            int id=0,mask=-1,area=-1;
            if(q.id>0){
                float f=ids.getf(q.x,q.y);id=(int)f;
                check(f==id&&id>0&&id<flags.length,"待复核编号已变动，请重新计算实例");
                mask=flags[id];area=Integer.parseInt(r.rows.get(id-1).get("pixels"));
            }else if(q.missed!=null){
                mask=sides(q.missed);area=q.missed.length;
            }
            out.add(new Entry(i,id,mask,area,q,mosaic&&q.id==0&&q.rank>=MosaicNuclei.PRIOR,
                    mosaic&&q.id>0&&q.reviewRank<MosaicNuclei.CAUTION_FIRST));
        }
        return out;
    }
}
