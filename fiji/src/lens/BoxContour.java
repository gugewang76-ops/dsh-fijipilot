package lens;

import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.Arrays;
import java.util.BitSet;
import static lens.Segments.check;

/**
 * One local coarse box for tissue. The rectangle never becomes a measurement ROI
 * or a detector input in an unattended workflow. Used only on the explicit action.
 */
final class BoxContour {
    static final String NAME="FP-Tissue-Box-1";
    static final String TIP="仅限非商业肺组织试用。用矩形工具在副本框一个细胞，四周少留空白，宽高各 10–144 像素。支持 DAPI 配 proSPC 或 CD68。";
    static final String UNCLEAR="框内没有足够依据，未生成轮廓。请对照原始通道，缩紧框或手绘，勿按框面积直接计量";
    static final String SUBSET="新轮廓覆盖不到原对象的一半，可能是粘连。原结果已保留，请先核对原图，必要时各点一个中心再用「双点试分」";
    static final int N=CellMap.WINDOW,S=2*N;
    static boolean supported(Analysis a){
        return PointContour.supported(a)&&a.cellPlan.nucleus!=a.cellPlan.body&&
            ProSpc.usesTissue(a.cellOutput.summary.get("seedAlgorithm"));
    }
    static void rectangle(Roi roi,int w,int h){
        check(roi!=null&&roi.getType()==Roi.RECTANGLE&&roi.getCornerDiameter()==0,TIP);
        valid(roi.getBounds(),w,h);
    }
    static void valid(Rectangle r,int w,int h){
        check(r!=null&&r.width>=10&&r.height>=10&&r.width<=144&&r.height<=144&&
            new Rectangle(0,0,w,h).contains(r),TIP);
    }
    static CellMap network(Analysis a){
        check(supported(a),TIP);
        ImageProcessor n=CellPlan.locator(a,true),m=CellPlan.locator(a,false);
        boolean identical=true;
        for(int i=0;i<n.getPixelCount();i++)if(n.get(i)!=m.get(i)){identical=false;break;}
        check(!identical,"核与标记通道完全相同，不能进行粗框试画");
        return CellMap.forBox(n,m,BoxContour.class.getResourceAsStream("/lens/tissue-box-1.bin"));
    }
    static PointContour prepare(Analysis a,Rectangle r,CellMap cached){
        check(supported(a)&&PointContour.editable(a),TIP);
        PixelGuard.check(a);
        valid(r,a.gray.getWidth(),a.gray.getHeight());
        return stage(a,r,estimate(cached==null?network(a):cached,r,a.gray.getWidth(),a.gray.getHeight()));
    }
    static final class Candidate {
        final int[] pixels;
        final int seed;
        Candidate(int[] pixels,int seed){this.pixels=pixels;this.seed=seed;}
    }
    static Candidate estimate(CellMap net,Rectangle r,int w,int h){
        valid(r,w,h);
        check(net.nx==(w+1)/2&&net.ny==(h+1)/2&&net.maps.length==2,"工作图尺寸已改变");
        int cx=(int)(r.getCenterX()/2),cy=(int)(r.getCenterY()/2);
        check(PointContour.localStructure(net,true,cx,cy),UNCLEAR);
        return decode(net.rectangle(r),r,w,h);
    }
    private static double weight(double dx,double dy){
        return Math.exp(-4.5*(dx*dx+dy*dy));
    }
    static Candidate decode(float[] scores,Rectangle r,int w,int h){
        valid(r,w,h);
        check(scores.length==N*N*6,"轮廓模型输出不完整");
        int left=2*(int)(r.getCenterX()*.5)-N,top=2*(int)(r.getCenterY()*.5)-N;
        float[] logits=new float[N*N];
        double strength=0,norm=0;
        for(int j=0;j<N*N;j++){
            double f=weight((left+2*(j%N)+1.-r.getCenterX())/r.width,(top+2*(j/N)+1.-r.getCenterY())/r.height);
            logits[j]=scores[6*j];
            check(Float.isFinite(logits[j])&&Float.isFinite(scores[6*j+3]),UNCLEAR);
            strength+=f*scores[6*j+3];norm+=f;
        }
        check(norm>0&&strength/norm>=2.25,UNCLEAR);
        float[] p=new float[S*S];boolean[] available=new boolean[S*S];
        for(int j=0;j<S*S;j++){
            int x=j%S,y=j/S;
            if(left+x>=0&&left+x<w&&top+y>=0&&top+y<h){
                p[j]=CellMap.value(logits,N,N,x,y);
                available[j]=p[j]>0;
            }
        }
        int[] work=new int[p.length],best=null;
        double first=0,second=0;
        for(int start=0;start<p.length;start++){
            if(!available[start])continue;
            int end=1;work[0]=start;available[start]=false;double amount=0;
            for(int k=0;k<end;k++){
                int x=work[k]%S,y=work[k]/S;
                amount+=weight((left+x+.5-r.getCenterX())/r.width,(top+y+.5-r.getCenterY())/r.height);
                for(int v=Math.max(0,y-1);v<=Math.min(S-1,y+1);v++)for(int u=Math.max(0,x-1);u<=Math.min(S-1,x+1);u++){
                    int j=v*S+u;if(available[j]){available[j]=false;work[end++]=j;}
                }
            }
            if(amount>first){
                second=first;first=amount;
                best=Arrays.copyOf(work,end);
            }else second=Math.max(second,amount);
        }
        check(best!=null&&best.length>=48&&second<.36*first,UNCLEAR);
        double fraction=best.length/(double)(r.width*r.height);
        check(fraction>=.25&&fraction<=1.05,UNCLEAR);
        double sx=0,sy=0,most=-1,peak=0;
        int inside=0,anchor=-1,strong=0,n=0;
        int[] cells=new int[best.length];
        for(int j:best){
            int x=left+j%S,y=top+j/S;
            double dx=(x+.5-r.getCenterX())/r.width,dy=(y+.5-r.getCenterY())/r.height;
            sx+=dx;sy+=dy;
            if(r.contains(x,y))inside++;
            if(p[j]>1.5)strong++;
            peak=Math.max(peak,p[j]);double merit=p[j]*weight(dx,dy);
            if(merit>most){anchor=x+w*y;most=merit;}
            cells[n++]=x+w*y;
        }
        check(Math.hypot(sx,sy)<=.22*n&&inside>=.90*n&&peak>=3.0&&strong>=.50*n,UNCLEAR);
        check(r.contains(anchor%w,anchor/w),UNCLEAR);
        Arrays.sort(cells);
        return new Candidate(cells,anchor);
    }
    /** Leave the neighbour exactly untouched. Only trim a very narrow fringe of
     * the draft, and only when the retained area overlaps one dominant target.
     * User edits and verified objects are not eligible for this shortcut. */
    private static int[] avoidNeighbours(Analysis a,Candidate result){
        final String conflict="轮廓跨越多个已计入对象。请先核对分合，或收紧粗框";
        int[] raw=result.pixels;
        java.util.Map<Integer,Integer> hist=new java.util.HashMap<>();
        int main=0,max=0,taken=0;
        for(int p:raw){
            int id=a.cellOutput.labels[p];
            if(id<=0)continue;
            int score=hist.getOrDefault(id,0)+1;hist.put(id,score);taken++;
            if(score>max){main=id;max=score;}
        }
        if(hist.size()<=1)return raw;
        int cut=taken-max;
        check(20L*cut<=raw.length&&2L*max>=raw.length,conflict);
        check(a.cellOutput.labels[result.seed]==main,conflict);
        for(CellCheck.Edit e:a.cellEdits)if(e.origin!=null&&hist.containsKey(e.origin.id))
            throw new IllegalArgumentException("框内包含已处理的相邻对象，请单独核对");
        int[] out=new int[raw.length-cut];
        int i=0;
        for(int p:raw){
            int id=a.cellOutput.labels[p];
            if(id==main||id==0)out[i++]=p;
            else{
                int now=(int)a.result.instances.getProcessor().getf(p);
                check(now>0&&(a.survey==null||!a.survey.checks.contains(now)),conflict);
            }
        }
        check(i==out.length,conflict);
        return out;
    }
    /** A single target or no target. Never auto-cut a neighbour, never resurrect
     * a rejected object, never infer a split from the user's bounding box. */
    static PointContour stage(Analysis a,Rectangle r,Candidate result){
        check(supported(a)&&PointContour.editable(a),TIP);
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        valid(r,w,h);
        Fringe edge=previewFringe(a,result);
        int[] cells=edge==null?avoidNeighbours(a,result):outside(a,result.pixels,edge);
        BitSet mask=new BitSet(w*h);int label=0;
        int anchor=result.seed;
        double best=Double.POSITIVE_INFINITY;
        for(int p:cells){
            mask.set(p);int id=a.cellOutput.labels[p];
            if(id==0)continue;
            check(label==0||label==id,"轮廓跨越多个已计入对象。请先核对分合，或收紧粗框");
            label=id;
            double dist=distance(result.seed,p,w);
            if(dist<best){best=dist;anchor=p;}
        }
        if(label>0)checkCoverage(a,label,cells);
        if(label==0){
            CellCheck target=null;
            for(CellCheck c:a.cellOutput.checks)if(c.id==0&&c.missed!=null){
                int count=0,choice=-1;double closest=Double.POSITIVE_INFINITY;
                for(int p:c.missed)if(mask.get(p)){
                    count++;double d=distance(result.seed,p,w);
                    if(d<closest){choice=p;closest=d;}
                }
                if(count*2>=Math.min(cells.length,c.missed.length)){
                    check(target==null,"轮廓同时覆盖多个漏检候选，改用手绘或逐个核对");
                    target=c;anchor=choice;
                }
            }
        }
        PointRoi point=new PointRoi(anchor%w,anchor/w);
        PointContour draft=ReferenceOutline.draft(a,point,cells,false);
        if(cells!=result.pixels)check(CellCheck.raster(a,draft.roi).length==cells.length,"避让邻居后轮廓不完整，请手绘");
        if(edge!=null)check(label==0&&(draft.target==null||draft.target.id==0),"无法确认补入对象，原结果保留");
        return draft.withBox(r,result.pixels.length-cells.length,edge);
    }
    /** This second path is only for a prospective addition, not a redraw.
     * The small intersection must be minor for both objects. The click-equivalent
     * anchor stays on unassigned pixels. Never take pixels from the neighbour. */
    static final class Fringe {
        final int id,number;
        final int[] blocked;
        Fringe(Analysis a,int id,int[] blocked){
            this.id=id;this.blocked=blocked;
            number=(int)a.result.instances.getProcessor().getf(blocked[0]);
            verify(a);
        }
        boolean neighbour(Analysis a,int x,int y){
            int w=a.gray.getWidth(),h=a.gray.getHeight();
            return x>=0&&x<w&&y>=0&&y<h&&a.cellOutput.labels[y*w+x]==id;
        }
        void verify(Analysis a){
            final String reason="相邻对象已处理或状态已变，原结果不变。请重新核对粗框";
            check(number>0&&(a.survey==null||!a.survey.checks.contains(number)),reason);
            for(CellCheck.Edit op:a.cellEdits)check(op.origin==null||op.origin.id!=id,reason);
            ImageProcessor now=a.result.instances.getProcessor();
            for(int p:blocked)check(a.cellOutput.labels[p]==id&&(int)now.getf(p)==number,reason);
        }
    }
    private static Fringe previewFringe(Analysis a,Candidate result){
        int[] orig=a.cellOutput.labels,raw=result.pixels;
        if(orig[result.seed]!=0)return null;
        int id=0,touch=0;
        for(int p:raw)if(orig[p]!=0){
            if(id!=0&&orig[p]!=id)return null;
            id=orig[p];touch++;
        }
        if(id==0||touch*10L>raw.length||raw.length-touch<48)return null;
        int prior=0;
        for(int x:orig)if(x==id)prior++;
        if(touch*20L>prior)return null;
        int[] blocked=new int[touch];int n=0;
        for(int p:raw)if(orig[p]!=0)blocked[n++]=p;
        return new Fringe(a,id,blocked);
    }
    private static int[] outside(Analysis a,int[] raw,Fringe edge){
        int[] kept=new int[raw.length-edge.blocked.length];int n=0;
        for(int p:raw)if(a.cellOutput.labels[p]==0)kept[n++]=p;
        check(n==kept.length,SUBSET);
        return kept;
    }
    // Guard both the initial prediction and a later manually edited preview.
    static void checkCoverage(Analysis a,int original,int[] cells){
        if(original<=0)return;
        int oldArea=0,common=0;
        for(int id:a.cellOutput.labels)if(id==original)oldArea++;
        for(int k:cells)if(a.cellOutput.labels[k]==original)common++;
        check(oldArea>0&&2L*common>=oldArea,SUBSET);
    }
    private static double distance(int a,int b,int w){
        double dx=a%w-b%w,dy=a/w-b/w;return dx*dx+dy*dy;
    }
}
