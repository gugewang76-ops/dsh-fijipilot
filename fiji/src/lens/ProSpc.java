package lens;
import ij.process.ImageProcessor;
import java.util.*;
/**
 * Collect connected alternatives for marker-positive proSPC fields. Compare the raw
 * distributions, outward contrast, nuclear support and two independent network outputs.
 * No study identifier, filename, absolute location, annotation, or subject metadata.
 */
final class ProSpc {
    static final String NAME="FP-proSPC-1";
    static final String METHOD="prospc";
    static final int DIM=92;
    static boolean usesTissue(String code){return "FP-Tissue-2".equals(code)||NAME.equals(code)||ShoreCells.NAME.equals(code);}
    static boolean targeted(String method){return METHOD.equals(method)||ShoreCells.METHOD.equals(method);}
    static void run(SeedCells.Output out,ImageProcessor nu,ImageProcessor body,SeedCells.Plane sg,
                    float high,float low,int[] queue,int minimum,int typical){
        CellMap first=new CellMap(nu,body,true);
        CellMap second=new CellMap(nu,body,ProSpc.class.getResourceAsStream("/lens/prospc-1.bin"));
        ProSpc model=new ProSpc(nu,body,out.nuclearCore,sg,high,low,first.maps,second.maps,queue);
        model.finish(out,minimum,typical);
    }
    static final class Part {
        final int src;
        final int[] points;
        final CellRegions.Candidate cell;
        final double[] vector;
        double rank;
        Part(int src,CellRegions.Candidate c,int[] pp){
            this.src=src;cell=c;points=pp;vector=Arrays.copyOf(c.features(),DIM);
        }
    }
    private final int w,h;
    private final ImageProcessor nucleus,marker;
    private final double lo,span,nlo,nspan;
    private final BitSet cores;
    private final SeedCells.Plane sig;
    private final float high,low;
    private final CellRegions original,other;
    private final int[] ids,queue;
    private final ArrayList<Part> rows=new ArrayList<>();
    static double[] window(ImageProcessor x){
        int n=x.getWidth()*x.getHeight();int[] hist=new int[65536];
        for(int p=0;p<n;p++)hist[x.get(p)]++;
        int a=(int)Math.ceil(n*.15),b=(int)Math.ceil(n*.9995),u=0,v=0;
        while((a-=hist[u])>0)u++;
        while((b-=hist[v])>0)v++;
        return new double[]{u,Math.max(1,v-u)};
    }
    private ProSpc(ImageProcessor nu,ImageProcessor body,BitSet cc,SeedCells.Plane sg,float hi,float l,
           float[][] base,float[][] faint,int[] temp){
        w=body.getWidth();h=body.getHeight();nucleus=nu;marker=body;cores=cc;sig=sg;high=hi;low=l;queue=temp;
        double[] a=window(body),b=window(nu);lo=a[0];span=a[1];nlo=b[0];nspan=b[1];
        ids=new int[w*h];
        original=new CellRegions(w,h,base,true,ids);other=new CellRegions(w,h,faint,true,ids);
    }
    private float[][] fused(){
        float[][] mid=new float[6][original.nx*original.ny];
        for(int i=0;i<6;i++)for(int j=0;j<mid[i].length;j++)mid[i][j]=.5f*(original.maps[i][j]+other.maps[i][j]);
        return mid;
    }
    private void gather(int source,float[][] maps,float gate,float peak,int radius){
        Segments.interrupted();
        CellRegions z=new CellRegions(w,h,maps,true,ids);
        z.grow(queue,cores,sig.values,high,low,sig.base,gate,peak,radius);
        int n=z.candidates.size();
        int[][] points=new int[n][];
        int[] used=new int[n];
        for(int k=1;k<n;k++){
            CellRegions.Candidate a=z.candidates.get(k);
            if(a.area>=60&&a.weak>=3)points[k]=new int[a.area];
        }
        for(int p=0;p<ids.length;p++){
            int id=ids[p];if(points[id]!=null)points[id][used[id]++]=p;
        }
        for(int k=1;k<n;k++)if(points[k]!=null){
            if((k&127)==1)Segments.interrupted();
            Part a=new Part(source,z.candidates.get(k),points[k]);
            evidence(a,gate,n-1);rows.add(a);
        }
    }
    private double nm(int p){return Math.min(2,Math.max(0,(marker.get(p)-lo)/span));}
    private double nn(int p){return Math.min(2,Math.max(0,(nucleus.get(p)-nlo)/nspan));}
    private int neighbor(int p,int x,int y,int r,int d){
        return d==0?(x>=r?p-r:-1):d==1?(x+r<w?p+r:-1):d==2?(y>=r?p-w*r:-1):(y+r<h?p+w*r:-1);
    }
    private void evidence(Part a,float gate,int count){
        double[] v=a.vector;
        int[] pp=a.points;
        CellRegions.Candidate m=a.cell;
        int n=pp.length;
        double scale=1./n;
        double sx=0,sy=0,sxx=0,syy=0,sxy=0,sm=0,sn=0,su=0,sv=0,sNuX=0,sNuY=0;
        int left=w,right=-1,top=h,bottom=-1,perimeter=0;
        double tot=0,ns=0,delta=0,dist=0,sq=0,nsq=0,cov=0,away=0,outer=0,max=0,nmax=0;
        long links=0,nout=0;
        for(int p:pp){
            int x=p%w,y=p/w;
            int dx=x-m.x,dy=y-m.y;
            double f=nm(p),r=nn(p);
            left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
            sx+=dx;sy+=dy;sxx+=dx*(double)dx;syy+=dy*(double)dy;sxy+=dx*(double)dy;
            sm+=f;sn+=r;su+=f*dx;sv+=f*dy;sNuX+=r*dx;sNuY+=r*dy;
            max=Math.max(max,f);nmax=Math.max(nmax,r);sq+=f*f;nsq+=r*r;cov+=f*r;
            if(f>.002)v[23]++;if(f>.025)v[24]++;if(f>.09)v[25]++;if(f>.24)v[26]++;if(f>.5)v[27]++;
            if(r>.05)v[28]++;if(r>.20)v[29]++;if(r>.45)v[30]++;
            if(f>.05&&r>.12)v[31]++;
            if(cores.get(p))tot+=f;
            else ns+=f;
            dist+=Math.hypot(dx,dy)*f;
            for(int d=0;d<4;d++){
                int i=neighbor(p,x,y,1,d);
                if(i<0||ids[i]!=m.id)perimeter++;
                else if(d%2==1){delta+=Math.abs(f-nm(i));links++;}
                int u=neighbor(p,x,y,4,d);
                if(u>=0&&ids[u]!=m.id){
                    nout++;outer+=nm(u);away+=f;
                    if(ids[u]!=0)v[32]++;
                    if(cores.get(u))v[33]++;
                }
            }
        }
        v[17]=a.src;v[18]=gate;v[19]=Math.log1p(count);
        v[20]=sm*scale;v[21]=sn*scale;v[22]=max;
        for(int i=23;i<=31;i++)v[i]*=scale;
        v[32]/=Math.max(1,nout);v[33]/=Math.max(1,nout);
        v[34]=nmax;v[35]=Math.sqrt(Math.max(0,sq*scale-v[20]*v[20]));
        v[36]=Math.sqrt(Math.max(0,nsq*scale-v[21]*v[21]));
        v[37]=(cov*scale-v[20]*v[21])/(.0002+v[35]*v[36]);
        v[38]=tot/Math.max(1,m.core);v[39]=ns/Math.max(1,n-m.core);
        v[40]=v[39]-v[38];v[41]=delta/Math.max(1,links);v[42]=v[41]/(.015+v[20]);
        v[43]=outer/Math.max(1,nout);v[44]=(away-outer)/Math.max(1,nout);
        v[45]=v[20]/(.018+v[43]);v[46]=perimeter*(double)perimeter*scale;
        v[47]=n/((right-left+1.)*(bottom-top+1.));
        double r=Math.sqrt(n),u=sx*scale,t=sy*scale;
        v[48]=Math.hypot(u,t)/r;
        double aa=sxx*scale-u*u,bb=syy*scale-t*t,cc=sxy*scale-u*t;
        v[49]=Math.hypot(aa-bb,2*cc)/(aa+bb+.01);
        v[50]=Math.hypot(su/(sm+.01)-u,sv/(sm+.01)-t)/r;
        v[51]=Math.hypot(sNuX/(sn+.01)-u,sNuY/(sn+.01)-t)/r;
        v[52]=Math.hypot(sNuX/(sn+.01)-su/(sm+.01),sNuY/(sn+.01)-sv/(sm+.01))/r;
        v[53]=dist/((sm+.01)*r);
        describe(v,54,original,pp,m);describe(v,73,other,pp,m);
    }
    private void describe(double[] v,int j,CellRegions z,int[] pp,CellRegions.Candidate m){
        double scale=1./pp.length;
        v[j+5]=v[j+6]=v[j+7]=-1e6;
        for(int p:pp){
            int x=p%w,y=p/w;
            double f=z.at(0,x,y),dep=z.at(1,x,y),heat=z.at(2,x,y);
            double dx=z.at(3,x,y)*24+x-m.x,dy=z.at(4,x,y)*24+y-m.y;
            double edge=z.at(5,x,y);
            v[j]+=f;v[j+1]+=dep;v[j+2]+=heat;v[j+3]+=edge;v[j+4]+=Math.min(48,Math.hypot(dx,dy));
            v[j+5]=Math.max(v[j+5],f);v[j+6]=Math.max(v[j+6],dep);v[j+7]=Math.max(v[j+7],heat);
            v[j+8]+=f*f;v[j+9]+=dep*dep;
            if(f>-.55)v[j+10]++;
            if(f>0)v[j+11]++;
            if(f>1.5)v[j+12]++;
            if(dep>.34)v[j+13]++;
            if(heat>.30)v[j+14]++;
            if(edge>-1.2)v[j+15]++;
        }
        for(int i=0;i<16;i++)if(i<5||i>7)v[j+i]*=scale;
        v[j+8]-=v[j]*v[j];v[j+9]-=v[j+1]*v[j+1];
        v[j+16]=z.at(0,m.x,m.y);v[j+17]=z.at(1,m.x,m.y);v[j+18]=z.at(2,m.x,m.y);
    }

    // Only a disjoint component attached to the predicted centre may be offered for review.
    // Never expand the primary labels, even when the secondary evidence is strong.
    private int[] freePart(Part part,BitSet taken,int minimum){
        int seed=part.cell.y*w+part.cell.x;
        if(taken.get(seed))return null;
        int id=part.cell.id;
        for(int p:part.points)if(taken.get(p))ids[p]=0;
        queue[0]=seed;ids[seed]=0;
        int n=1,strong=0,core=0;
        for(int j=0;j<n;j++){
            int p=queue[j],x=p%w,y=p/w;
            if(cores.get(p))core++;
            if(sig.values[p]>=high)strong++;
            for(int u=Math.max(0,y-1);u<=Math.min(h-1,y+1);u++){
                for(int v=Math.max(0,x-1);v<=Math.min(w-1,x+1);v++){
                    int k=u*w+v;
                    if(ids[k]==id){queue[n++]=k;ids[k]=0;}
                }
            }
        }
        if(n<64||n<.72*part.points.length||core<minimum||strong<3)return null;
        int[] result=Arrays.copyOf(queue,n);
        Arrays.sort(result);return result;
    }
    private void finish(SeedCells.Output out,int minimum,int typical){
        EvidenceForest judge=new EvidenceForest("prospc-order.bin",DIM);
        float[][] mix=fused();
        gather(1,mix,-.20f,.14f,7);
        BitSet taken=new BitSet(w*h);
        Arrays.fill(out.labels,0);
        int kept=0,weak=0,absent=0,review=0,omitted=0,additional=0;
        for(Part part:rows){
            CellRegions.Candidate m=part.cell;
            if(m.area<64||m.core<minimum||m.strong<3)continue;
            double rank=judge.score(part.vector);
            if(rank<.10)continue;
            for(int p:part.points)taken.set(p);
            if(rank>=.40){
                boolean sparse=m.core<Math.max(16,Math.min(typical*.09,.048*m.area));
                boolean faint=m.strong<.22*m.area;
                boolean flag=sparse||faint||m.edge>0||rank<.88;
                String reason=sparse?"核弱或不完整":faint?"proSPC 信号偏弱":m.edge>0?"靠近图像边缘":"proSPC 轮廓待核";
                kept++;for(int p:part.points)out.labels[p]=kept;
                if(sparse)absent++;if(faint)weak++;if(flag)review++;
                out.checks.add(new CellCheck(m.x,m.y,m.features(),rank,kept,null,flag,reason));
            }else{
                omitted++;
                out.checks.add(new CellCheck(m.x,m.y,m.features(),rank,0,part.points,true,"proSPC 可能漏检"));
            }
        }
        rows.clear();
        gather(3,other.maps,-.55f,.14f,7);
        for(Part p:rows)p.rank=judge.score(p.vector);
        rows.sort(Comparator.comparingDouble((Part p)->p.rank).reversed());
        for(Part p:rows){
            if(p.rank<.22||additional>=4)break;
            int[] missing=freePart(p,taken,minimum);
            if(missing==null)continue;
            for(int j:missing)taken.set(j);
            out.checks.add(new CellCheck(p.cell.x,p.cell.y,p.cell.features(),p.rank,0,missing,true,
                    "弱标记补查 · proSPC，请排除邻近碎片及背景"));
            additional++;omitted++;
        }
        out.contact=new ContactMap(w,mix);
        out.summary.put("seedAlgorithm",NAME);
        out.summary.put("seedRankGate","0.4000");
        out.summary.put("seedReviewPolicy","prospc-review-1");
        out.summary.put("seedWithoutCore",""+absent);
        out.summary.put("seedSupported",""+kept);
        out.summary.put("seedWeakOnly",""+weak);
        out.summary.put("seedUnassigned",""+omitted);
        out.summary.put("seedCaution",""+review);
        out.summary.put("seedReviewCandidates",""+(omitted+review));
        out.summary.put("seedHigherSupport",""+(kept-review));
        out.summary.put("seedSecondary",""+additional);
        out.warnings.add("proSPC 肺组织试用 · 仅限非商业研究。已计入 "+kept+" 个，其中 "+review+" 个待核。另有 "+omitted+" 处未计入");
        out.warnings.add("请核对 DAPI 和 proSPC 原图，特别是无核切面、弱阳性和不规则边缘，必要时逐块查漏。请勿用于 CD68 或其他标记");
    }
}
