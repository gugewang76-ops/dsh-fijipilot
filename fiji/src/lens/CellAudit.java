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
        POINT("point_assisted","点选辅助，人工采纳或改画",0x49ced0),
        BOUNDARY("boundary_changed","人工分开或合并",0xb67be5),
        COMPARISON("method_comparison","对照轮廓，人工采纳或改画",0x73ba98),
        BOX("box_assisted","粗框试画，人工采纳或改画",0xf59a9b);
        final String key,title;
        final int rgb;
        Source(String key,String title,int rgb){this.key=key;this.title=title;this.rgb=rgb;}
        int code(){return ordinal()+1;}
        boolean direct(){return this==INCLUDED||this==DRAWN||this==POINT||this==COMPARISON||this==BOX;}
        static final Map<String,Source> aliases=new HashMap<>();
        static {for(Source s:values())aliases.put(s.key,s);}
        static Source of(Map<String,String> row){return aliases.getOrDefault(row.get("cellReview"),OTHER);}
    }
    static boolean active(Result r){return r!=null&&("cells".equals(r.summary.get("instanceSeparation"))||"nuclear_regions".equals(r.summary.get("instanceSeparation")));}
    /** The label audit must retain its exact zero-pixel cardinalities. The
     * measurement report must not turn an abstention into a biological zero. */
    static boolean undecided(Map<String,String> m){
        String state=m.get("membraneCountStatus");
        return MembraneCells.NAME.equals(m.get("seedAlgorithm"))&&"0".equals(m.get("count"))&&
            ("unresolved".equals(state)||"no_supported_proposal".equals(state));
    }
    static Map<String,String> report(Map<String,String> m){
        if(!undecided(m))return m;
        Map<String,String> safe=new LinkedHashMap<>(m);
        for(String k:new String[]{"count","positivePixels","positivePercent","positiveArea","positiveMean",
                "cellArea","cellMean","cellPercent","imageEdgeCount","cellAutomatic","cellChosen","cellReshaped"})
            if(safe.containsKey(k))safe.put(k,"");
        return safe;
    }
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
        if(MosaicNuclei.NAME.equals(r.summary.get("seedAlgorithm"))){
            int caution=0,miss=0;
            for(int j=0;j<r.suspects.size();j++){
                CellCheck q=ReviewPins.cell(r.suspects,j);
                if(q==null)continue;
                if(q.id>0&&q.reviewRank<MosaicNuclei.CAUTION_FIRST)caution++;
                if(q.id==0&&q.rank>=MosaicNuclei.PRIOR)miss++;
            }
            r.summary.put("mosaicReviewFirst",""+caution);
            r.summary.put("mosaicFirstLook",""+miss);
        }
        r.summary.put("imageEdgeCount",""+new FieldEdges(r).edge);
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
        FieldEdges borders;
        final List<Map<String,String>> locations=new ArrayList<>();
        final List<Map<String,String>> groups=new ArrayList<>();
    }
    static Output verify(ImagePlus source,Result r)throws IOException{
        require(active(r)&&source!=null&&r.instances!=null&&r.mask!=null);
        int w=source.getWidth(),h=source.getHeight(),n=r.rows.size();
        boolean fp=source.getBitDepth()==32;
        require((source.getBitDepth()==8||source.getBitDepth()==16||fp&&(
            "nuclear_regions".equals(r.summary.get("instanceSeparation"))&&NuclearInput.raw(r.summary,true)||
            "cells".equals(r.summary.get("instanceSeparation"))&&NuclearInput.raw(r.summary,false)))&&w==r.instances.getWidth()&&h==r.instances.getHeight()
            &&w==r.mask.getWidth()&&h==r.mask.getHeight());
        ImageProcessor ids=r.instances.getProcessor(),raw=source.getProcessor(),mask=r.mask.getProcessor();
        int[] area=new int[n+1];long[] sum=new long[n+1];
        FloatIntegral[] exact=fp?new FloatIntegral[n+1]:null;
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
            values[i]=codes[id];area[id]++;total++;
            if(fp){
                if(exact[id]==null)exact[id]=new FloatIntegral();
                float f=raw.getf(i);require(Float.isFinite(f));exact[id].add(f);
            }else sum[id]+=raw.get(i);
        }
        expect(r.summary,"count",n);expect(r.summary,"positivePixels",total);
        Source[] all=Source.values();
        int[] count=new int[all.length+1],pixels=new int[all.length+1];long[] integrals=new long[all.length+1];
        FloatIntegral[] grouped=fp?new FloatIntegral[all.length+1]:null;
        if(fp)for(int j=1;j<grouped.length;j++)grouped[j]=new FloatIntegral();
        FieldEdges borders=new FieldEdges(r);
        expect(r.summary,"imageEdgeCount",borders.edge);
        FieldEdges.Group[] groups={new FieldEdges.Group("all"),new FieldEdges.Group("edge"),new FieldEdges.Group("interior")};
        int single=0,boundary=0;
        for(int j=1;j<=n;j++){
            require(area[j]>0);
            Map<String,String> row=r.rows.get(j-1);
            expect(row,"id",j);expect(row,"pixels",area[j]);
            int code=codes[j]&255;
            if(fp){
                double value=exact[j].value();
                Map<String,String> verified=new HashMap<>();
                Engine.put(verified,"rawSum",value);Engine.put(verified,"mean",value/area[j]);
                require(verified.get("rawSum").equals(row.get("rawSum"))&&verified.get("mean").equals(row.get("mean")));
                grouped[code].include(exact[j]);
            }else{
                expect(row,"rawSum",sum[j]);
                require(Double.toString((double)sum[j]/area[j]).equals(row.get("mean"))||
                    sum[j]%area[j]==0&&Long.toString(sum[j]/area[j]).equals(row.get("mean")));
            }
            count[code]++;pixels[code]+=area[j];integrals[code]+=sum[j];
            groups[0].add(area[j],sum[j],fp?exact[j]:null);
            groups[borders.flags[j]!=0?1:2].add(area[j],sum[j],fp?exact[j]:null);
            if(all[code-1].direct())single++;
            if(all[code-1]==Source.BOUNDARY)boundary++;
        }
        expect(r.summary,"cellAutomatic",n-single-boundary);expect(r.summary,"cellChosen",single);
        expect(r.summary,"cellReshaped",boundary);
        int[] colors=new int[256];
        Output out=new Output();out.borders=borders;
        require(groups[1].instances==borders.edge&&groups[0].pixels==total);
        for(FieldEdges.Group g:groups)out.locations.add(g.row(fp));
        for(Source s:all){
            int v=s.code();colors[v]=s.rgb;
            if((s==Source.COMPARISON||s==Source.BOX)&&count[v]==0)continue;
            Map<String,String> row=new LinkedHashMap<>();
            row.put("reviewCode",Integer.toString(v));row.put("cellReview",s.key);row.put("description",s.title);
            row.put("color",String.format(Locale.ROOT,"#%06X",s.rgb));
            row.put("instances",Integer.toString(count[v]));row.put("pixels",Integer.toString(pixels[v]));
            double intensity=fp?grouped[v].value():integrals[v];
            Engine.put(row,"rawSum",intensity);Engine.put(row,"pixelMean",pixels[v]>0?intensity/pixels[v]:Double.NaN);
            out.groups.add(row);
        }
        IndexColorModel lut=new IndexColorModel(8,256,colors,0,false,-1,java.awt.image.DataBuffer.TYPE_BYTE);
        out.map=new ImagePlus("cell-review",new ByteProcessor(w,h,values,lut));
        out.map.setCalibration(source.getCalibration().copy());out.map.getCalibration().disableDensityCalibration();
        return out;
    }
}
