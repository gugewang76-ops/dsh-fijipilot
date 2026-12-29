package lens;
import java.io.IOException;
import java.util.*;
import static lens.Segments.check;

/** Detached snapshots for reproducible replays. Never consult local experiment names in imported files. */
final class ShapeModel {
    final String kind,version;
    final byte[] data;
    final boolean ordering;
    ShapeModel(String key,String version,byte[] bytes){this(key,version,bytes,false);}
    ShapeModel(String key,String version,byte[] bytes,boolean ordering){
        this.ordering=ordering;
        check(key.matches("if-[a-z0-9_-]{1,66}")&&version.matches("[a-f0-9-]{36}")&&bytes.length>0&&bytes.length<=2000000,"分合模型格式或大小不符");
        this.kind=key;this.version=version;data=bytes.clone();
    }
    static String key(Analysis a){
        check(!a.wb()&&a.p.watershed&&a.p.splitTouching,"请先运行核引导或启用粘连核并采纳");
        CellPlan c=a.cellPlan;
        String prefix=c!=null&&c.irregular?"irregular-n":"cells-n";
        if(c!=null&&c.smart){
            String used=a.cellOutput==null?"":a.cellOutput.summary.get("seedAlgorithm");
            prefix=MembraneCells.NAME.equals(used)?"membrane1-m":ScaleCells.U2OS.equals(used)?"u2os1-n":ShoreCells.NAME.equals(used)?"prospc2-n":ProSpc.NAME.equals(used)?"prospc1-n":c.compact?c.method+"-n":"FP-Culture-1".equals(used)?"culture1-n":"FP-Tissue-2".equals(used)?"tissue2-n":
                   "FP-Broad-1".equals(used)?"broad1-n":"routed-seed-n";
        }
        return "if-"+(c==null?(a.p.dense?"dense":"nuclei"):prefix+c.nucleus+"-b"+c.body)
            +"-c"+a.p.channel+"-"+a.p.expectedBits+(c==null?"-s"+a.p.structureChannel:"");
    }
    String code(){return (ordering?"RANK ":"SHAPE ")+kind+" "+version+" "+Base64.getEncoder().encodeToString(data);}
    String label(){return (ordering?"只按经验排序 · ":"分合经验 · ")+kind+" · "+version.substring(0,8);}
    void run(Analysis a){
        check(!a.hasFeedback()&&a.instanceModel==null,"本图已有分合或模型，请先导出或撤销");
        check(key(a).equals(kind),"分合模型与当前实例类型、通道或位深不符");
        a.instanceModel=this;a.needsReview=true;a.compute();a.events.add(label()+" · 仅预览，请复核");
    }
    Result apply(Analysis a,Result initial){
        check(key(a).equals(kind),"分合经验不匹配，请撤销模型或重新绑定");
        try{
            if(ordering){
                // The cell review list has already been scored during CellCheck.mark.
                // Keep the immutable model snapshot for later boundary review, even
                // when the underlying experiment is edited or absent on this host.
                InstanceLearner.forField(data,a);
                initial.summary.put("reviewModel",kind);
                initial.summary.put("reviewVersion",version);
                initial.warnings.add("个人经验只用于复核排序，未自动拆分、合并、纳入或排除");
                return initial;
            }
            Result r=InstanceLearner.apply(data,a.gray,a.p,a.regions,initial);
            r.summary.put("instanceModel",kind);r.summary.put("instanceVersion",version);
            r.warnings.add("已应用分合经验，需复核。版本 "+version.substring(0,8));
            return r;
        }catch(IOException e){throw new IllegalArgumentException(Desk.message(e),e);}
    }
}
