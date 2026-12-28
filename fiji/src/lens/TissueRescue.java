package lens;

import java.util.*;
import ij.process.ImageProcessor;

/**
 * Independent weak-marker search. Never expands the measurement mask. A proposal
 * must be free of all counted objects AND all existing omitted proposals.
 * A partial-nucleus candidate is allowed only when no minimum was requested.
 */
final class TissueRescue {
    static final int DIM=37;
    static final class Region {
        final int[] pixels;
        final CellRegions.Candidate c;
        final double[] features;
        double rank;
        Region(CellRegions.Candidate cell,int[] p,double[] f){
            c=cell;pixels=p;features=f;
        }
    }
    static List<Region> collect(SeedCells.Output out,CellRegions base,float[][] alt,
                                SeedCells.Plane sig,float high,float low,int[] queue,int minimum){
        int w=base.w,h=base.h;
        int[] ids=new int[w*h];
        CellRegions next=new CellRegions(w,h,alt,true,ids);
        next.grow(queue,out.nuclearCore,sig.values,high,low,sig.base,-.55f,.17f,7);
        // An omitted footprint is already actionable in the review panel. Reserve it
        // as well, so a second pass never offers the same pixels twice.
        for(int i=0;i<ids.length;i++)if(out.labels[i]!=0)ids[i]=0;
        for(CellCheck check:out.checks)if(check.missed!=null)for(int p:check.missed)ids[p]=0;
        List<Region> rows=new ArrayList<>();
        for(int k=1;k<next.candidates.size();k++){
            CellRegions.Candidate m=next.candidates.get(k);
            int index=m.y*w+m.x;
            if(m.area<64||m.strong<3||m.core<minimum||ids[index]!=k)continue;
            int tail=1;
            ids[index]=0;queue[0]=index;
            int core=0,strong=0;
            for(int j=0;j<tail;j++){
                int p=queue[j],x=p%w,y=p/w;
                if(out.nuclearCore.get(p))core++;
                if(sig.values[p]>=high)strong++;
                for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                    for(int col=Math.max(0,x-1);col<=Math.min(w-1,x+1);col++){
                        int q=r*w+col;
                        if(ids[q]==k){ids[q]=0;queue[tail++]=q;}
                    }
            }
            if(tail<64||tail<m.area*.65||core<minimum||strong<3)continue;
            int[] part=Arrays.copyOf(queue,tail);
            Arrays.sort(part);
            double[] f=describe(m,part,base,next,sig,high,core,strong);
            rows.add(new Region(m,part,f));
        }
        return rows;
    }
    private static double[] describe(CellRegions.Candidate m,int[] pixels,CellRegions base,
                       CellRegions next,SeedCells.Plane sig,float high,int core,int strong){
        double[] x=Arrays.copyOf(m.features(),DIM);
        double denom=Math.max(.001,high-sig.base);
        int n=pixels.length;
        double norm=1./n;
        double best=-1e5,maxDepth=-1e5,peak=-1e5,xc=0,yc=0,dist=0,mean=0,sq=0,bias=0;
        for(int p:pixels){
            int a=p%base.w,b=p/base.w;
            double f=base.at(0,a,b),d=base.at(1,a,b),t=base.at(2,a,b);
            x[17]+=f*norm;x[18]+=d*norm;x[19]+=t*norm;
            x[20]+=base.at(5,a,b)*norm;
            best=Math.max(best,f);maxDepth=Math.max(maxDepth,d);peak=Math.max(peak,t);
            x[21]+=(f>=-.55?norm:0);
            double s=Math.max(0,Math.min(4,(sig.values[p]-sig.base)/denom));
            mean+=norm*s;sq+=norm*s*s;
            dist+=norm*((a-m.x)*(double)(a-m.x)+(b-m.y)*(double)(b-m.y));
            double du=base.at(3,a,b)-next.at(3,a,b),dv=base.at(4,a,b)-next.at(4,a,b);
            bias+=norm*Math.hypot(du,dv);
            xc+=norm*a;yc+=norm*b;
        }
        x[22]=best;x[23]=maxDepth;x[24]=peak;x[25]=Math.max(0,sq-mean*mean);
        x[26]=dist/n;x[27]=bias;x[28]=Math.hypot(xc-m.x,yc-m.y)/Math.sqrt(n);
        x[29]=n/(double)m.area;x[30]=core*norm;x[31]=strong*norm;
        x[32]=base.at(0,m.x,m.y);x[33]=base.at(2,m.x,m.y);
        x[34]=Math.log1p(base.candidates.size());x[35]=Math.log1p(next.candidates.size());
        x[36]=Math.log1p(n);
        return x;
    }
    static void find(SeedCells.Output out,ImageProcessor nu,ImageProcessor body,CellRegions primary,
                     SeedCells.Plane sig,float high,float low,int[] queue,int minimum){
        CellMap second=new CellMap(nu,body,TissueRescue.class.getResourceAsStream("/lens/tissue-rescue.bin"));
        List<Region> rows=collect(out,primary,second.maps,sig,high,low,queue,minimum);
        EvidenceForest forest=new EvidenceForest("tissue-rescue-review.bin",DIM);
        for(Region r:rows)r.rank=forest.score(r.features);
        rows.sort(Comparator.comparingDouble((Region x)->x.rank).reversed());
        int added=0;
        for(Region r:rows){
            if(r.rank<.15||added>=6)break;
            out.checks.add(new CellCheck(r.c.x,r.c.y,r.c.features(),r.rank,0,r.pixels,true,"弱标记补查，需排除碎片与背景"));
            added++;
        }
        out.summary.put("seedSecondary",""+added);
        if(added>0){
            for(String key:new String[]{"seedReviewCandidates","seedUnassigned"})
                out.summary.put(key,""+(added+Integer.parseInt(out.summary.get(key))));
            out.warnings.add("初始另标出 "+added+" 处弱信号，未自动计入。请核对核染、背景和相邻细胞");
        }
    }
}
