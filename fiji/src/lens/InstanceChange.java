package lens;
import ij.ImagePlus;
import ij.gui.Roi;
import java.util.List;

final class InstanceChange {
    private final Roi selection;
    private final PointSplit.Partition partition;
    final BoundaryAdvisor.Hint hint;
    BoundaryAdvisor.Hint original;
    String review;
    private final boolean split;
    private final String origin;
    InstanceChange(Analysis a,boolean split,Roi selection){
        Segments.check(selection!=null,"请在副本上画分隔线或选定相邻实例");
        this.selection=(Roi)selection.clone();this.selection.setImage(null);
        this.split=split;origin=state(a);hint=null;partition=null;
    }
    InstanceChange(Analysis a,BoundaryAdvisor.Hint candidate){
        hint=candidate;review=Analysis.decision("accept",hint);split=candidate.split;origin=state(a);selection=null;partition=null;
    }
    InstanceChange(Analysis a,PointSplit.Partition plan){
        hint=null;selection=null;partition=plan;split=true;origin=state(a);
    }
    private static String state(Analysis a){
        Params p=a.p;
        String key=p.channel+"|"+p.threshold+"|"+p.low+"|"+p.high+"|"+p.region+"|"+p.background+"|"+Workflow.filter(p);
        for(Roi roi:a.regions)key+="|"+Desk.fingerprint(roi);
        return key;
    }
    void verify(Analysis a){
        Segments.check(origin.equals(state(a)),"本图有手工分合。更改阈值、区域或筛选前请在计数复核中清除分合，或先导出。");
    }
    Result apply(Analysis a,Result current){
        return apply(a.gray,a.p,a.regions,current);
    }
    Result apply(ImagePlus gray, Params p, List<Roi> regions, Result current){
        Result r=partition!=null?partition.apply(gray,p,regions,current):hint!=null?hint.apply(gray,p,regions,current):split?DenseEdit.split(gray,p,regions,current,selection):DenseEdit.merge(gray,p,regions,current,selection);
        // Cues describe original locations. Changing one label must not lose the other review sites.
        if(!r.suspects.isEmpty())r.summary.put("countReviewZones",""+r.suspects.size());
        else r.summary.remove("countReviewZones");
        r.warnings.removeIf(s->s.startsWith("计数疑点 "));
        return r;
    }
}
