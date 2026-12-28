package lens;

import ij.ImagePlus;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import java.awt.image.IndexColorModel;
import java.io.IOException;
import java.util.*;

/** Provenance of the current label image. This counts final instances, not clicks.
 * Keeping a boundary or allowing export is not an individual cell acceptance.
 * Excluded or merely suggested objects never enter this partition. */
final class CellAudit {
    enum Source {
        OTHER("ungraded","自动计入，未分级",0x8294ad),
        SUPPORTED("higher_support","自动计入，较强依据",0x477fc1),
        REVIEW("review","自动计入，待核对",0xe1a02a),
        MODEL("model_boundary","个人模型分合，待核对",0xdf6556),
        INCLUDED("user_included","手动纳入或保留单个细胞",0x248e76),
        DRAWN("manual_outline","手绘补入或改画",0x92bf52),
        POINT("point_assisted","点选辅助，已采纳",0x49ced0),
        BOUNDARY("boundary_changed","人工分开或合并",0xb67be5);
        final String key,title;
        final int rgb;
        Source(String key,String title,int rgb){this.key=key;this.title=title;this.rgb=rgb;}
        int code(){return ordinal()+1;}
        boolean direct(){return this==INCLUDED||this==DRAWN||this==POINT;}
        static final Map<String,Source> aliases=new HashMap<>();
        static {for(Source s:values())aliases.put(s.key,s);}
        static Source of(Map<String,String> row){return aliases.getOrDefault(row.get("cellReview"),OTHER);}
    }
    static boolean active(Result r){return r!=null&&"cells".equals(r.summary.get("instanceSeparation"));}
    static void describe(Result r){
        if(!active(r))return;
        int single=0,boundary=0;
        for(Map<String,String> row:r.rows){
            row.putIfAbsent("cellReview",Source.OTHER.key);
            Source s=Source.of(row);
            if(s.direct())single++;
            if(s==Source.BOUNDARY)boundary++;
            row.put("reviewCode",Integer.toString(s.code()));
        }
        r.summary.put("cellAutomatic",Integer.toString(r.rows.size()-single-boundary));
        r.summary.put("cellChosen",Integer.toString(single));
        r.summary.put("cellReshaped",Integer.toString(boundary));
    }
    private static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("实例编号、掩膜、测量值或复核分组不一致。已停止导出，请在原始平面上重新计算");
    }
    private static void expect(Map<String,String> row,String k,long exact)throws IOException{
        require(Long.toString(exact).equals(row.get(k)));
    }
    static final class Output {
        ImagePlus map;
        final List<Map<String,String>> groups=new ArrayList<>();
    }
    static Output verify(ImagePlus source,Result r)throws IOException{
        require(active(r)&&source!=null&&r.instances!=null&&r.mask!=null);
        int w=source.getWidth(),h=source.getHeight(),n=r.rows.size();
        require((source.getBitDepth()==8||source.getBitDepth()==16)&&w==r.instances.getWidth()&&h==r.instances.getHeight()
            &&w==r.mask.getWidth()&&h==r.mask.getHeight());
        ImageProcessor ids=r.instances.getProcessor(),raw=source.getProcessor(),mask=r.mask.getProcessor();
        int[] area=new int[n+1];long[] sum=new long[n+1];
        byte[] values=new byte[w*h],codes=new byte[n+1];
        for(int j=1;j<=n;j++){
            Source s=Source.of(r.rows.get(j-1));
            codes[j]=(byte)s.code();
            expect(r.rows.get(j-1),"reviewCode",s.code());
        }
        long total=0;
        for(int i=0;i<values.length;i++){
            if((i&65535)==0)Segments.interrupted();
            float v=ids.getf(i);int id=(int)v;
            require(id==v&&id>=0&&id<=n&&(id==0)==(mask.get(i)==0));
            if(id==0)continue;
            values[i]=codes[id];area[id]++;sum[id]+=raw.get(i);total++;
        }
        expect(r.summary,"count",n);expect(r.summary,"positivePixels",total);
        Source[] all=Source.values();
        int[] count=new int[all.length+1],pixels=new int[all.length+1];long[] integrals=new long[all.length+1];
        int single=0,boundary=0;
        for(int j=1;j<=n;j++){
            require(area[j]>0);
            Map<String,String> row=r.rows.get(j-1);
            expect(row,"id",j);expect(row,"pixels",area[j]);expect(row,"rawSum",sum[j]);
            require(Double.toString((double)sum[j]/area[j]).equals(row.get("mean"))||
                sum[j]%area[j]==0&&Long.toString(sum[j]/area[j]).equals(row.get("mean")));
            int code=codes[j]&255;
            count[code]++;pixels[code]+=area[j];integrals[code]+=sum[j];
            if(all[code-1].direct())single++;
            if(all[code-1]==Source.BOUNDARY)boundary++;
        }
        expect(r.summary,"cellAutomatic",n-single-boundary);expect(r.summary,"cellChosen",single);
        expect(r.summary,"cellReshaped",boundary);
        int[] colors=new int[256];
        Output out=new Output();
        for(Source s:all){
            int v=s.code();colors[v]=s.rgb;
            Map<String,String> row=new LinkedHashMap<>();
            row.put("reviewCode",Integer.toString(v));row.put("cellReview",s.key);row.put("description",s.title);
            row.put("color",String.format(Locale.ROOT,"#%06X",s.rgb));
            row.put("instances",Integer.toString(count[v]));row.put("pixels",Integer.toString(pixels[v]));
            row.put("rawSum",Long.toString(integrals[v]));Engine.put(row,"pixelMean",pixels[v]>0?(double)integrals[v]/pixels[v]:Double.NaN);
            out.groups.add(row);
        }
        IndexColorModel lut=new IndexColorModel(8,256,colors,0,false,-1,java.awt.image.DataBuffer.TYPE_BYTE);
        out.map=new ImagePlus("cell-review",new ByteProcessor(w,h,values,lut));
        out.map.setCalibration(source.getCalibration().copy());out.map.getCalibration().disableDensityCalibration();
        return out;
    }
}
