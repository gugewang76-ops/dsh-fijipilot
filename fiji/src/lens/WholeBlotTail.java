package lens;

import java.util.Arrays;
import static lens.WholeBlot.*;

/** Opt-in editable dimensions for a single, well-separated row. Never applied implicitly. */
final class WholeBlotTail {
    private WholeBlotTail(){}
    static Settings propose(WholeBlot.Analysis a,int j){
        check(j>=0&&j<a.rows.size(),"请先选择单排、间距均匀的候选行");
        Row row=a.rows.get(j);
        check(a.settings.width==0&&a.settings.height==0&&!row.manual&&
                row.bands.stream().noneMatch(b->b.edited),
                "长尾建议需使用未改带框的自动宽高候选行");
        int n=row.bands.size();
        check(n>=3,"长尾建议需要至少 3 个候选条带");
        double[] dist=new double[n-1];
        for(int i=1;i<n;i++)dist[i-1]=row.bands.get(i).rect.getCenterX()-row.bands.get(i-1).rect.getCenterX();
        Arrays.sort(dist);
        double pitch=dist[(n-2)/2];
        check(dist[0]>=.8*pitch&&dist[n-2]<=1.2*pitch,"泳道间距不均，请手动调整框和背景");
        Settings s=a.settings.copy();
        int w=row.bands.get(0).rect.width,h=row.bands.get(0).rect.height;
        // Leave a pixel between adjacent boxes. Avoid extrapolating a single narrow peak across a lane.
        s.width=(int)Math.floor(Math.min(dist[0]-1,Math.min(.95*pitch,1.65*w)));
        s.height=(int)Math.ceil(1.9*h);
        s.gap=Math.max(s.gap,(int)Math.ceil(s.height*.22));
        check(s.width>=w&&s.height<=a.plane.getHeight(),"邻带过近，无法安全扩大，请手动复核");
        s.validate();
        return s;
    }
}
