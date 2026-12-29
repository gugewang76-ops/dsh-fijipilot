package lens;

import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.plugin.filter.ThresholdToSelection;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.util.Arrays;
import static lens.Segments.check;

/** One transient click-conditioned ROI on the analysis snapshot. Producing it does
 * not edit a label, count, vote, acquisition plane, history or recipe. */
final class PointContour extends PointDraft {
    private static final int N=CellMap.WINDOW,S=2*N;
    static final String UNCLEAR="这里的轮廓依据不足。请点近细胞中心、用多点再标邻居，或改用手绘";
    static final String OCCUPIED="此处牵涉相邻或已修改的细胞，请先复核相邻轮廓或使用手工分合";
    final CellCheck target;
    final int count,clipped,avoided;
    final boolean tissue;
    final int oldCount;
    final double oldRaw;
    final boolean preset;
    private int contrast;
    private boolean painted,refined;
    // How the user last adjusted a draft is independent of its original proposal.
    // Keep the AI outline, prompt type and target for the final feedback comparison.
    void markRefined(){if(!painted)refined=true;}
    boolean brushed(){return painted||refined;}
    boolean drawn(){return painted;}
    static PointContour drawn(Analysis a,CellCheck q,Roi roi,int x,int y,int size,int before,double sum,int common){
        PointRoi points=new PointRoi(x,y);
        PointContour r=new PointContour(a,q,(Roi)roi.clone(),points,points.getPolygon(),size,0,false,false,before,sum,false,common);
        r.painted=true;return r;
    }
    private Rectangle box;
    boolean fromBox(){return contrast==3;}
    String draftKind(){return brushed()?"brush":fromBox()?"box":contrast>0?"comparison":preset?"trial":"outline";}
    boolean retryBox(){return box!=null;}
    void retainBrushBox(Rectangle original){check(painted,"仅手绘起笔可保存选区");box=new Rectangle(original);}
    Roi retrySelection(){return retryBox()?new Roi(new Rectangle(box)):(Roi)points.clone();}
    private int neighbourPixels;
    BoxContour.Fringe fringe;
    boolean addingBeside(){return fringe!=null;}
    PointContour withBox(Rectangle r,int avoided,BoxContour.Fringe edge){
        fringe=edge;
        neighbourPixels=avoided;
        box=new Rectangle(r);
        contrast=3;
        return this;
    }
    static PointContour reference(Analysis a,CellCheck q,Roi roi,PointRoi p,int size,int before,double sum,int common,boolean omitted){
        PointContour r=new PointContour(a,q,roi,p,p.getPolygon(),size,0,true,omitted||q==null||3L*common<before+size,before,sum,false,common);
        r.contrast=omitted?2:1;
        return r;
    }
    final double agreement;
    PointContour(Analysis a,CellCheck q,Roi roi,PointRoi points,Polygon p,int count,int clipped,boolean tissue,boolean fragile,int oldCount,double oldRaw,boolean preset,int common){
        super(a,points,roi,p.xpoints[0],p.ypoints[0],fragile);
        target=q;
        this.count=count;this.clipped=clipped;avoided=p.npoints-1;this.tissue=tissue;this.oldCount=oldCount;this.oldRaw=oldRaw;this.preset=preset;
        agreement=oldCount>0?(double)common/(oldCount+count-common):0;
    }
    static boolean supported(Analysis a){
        if(a==null||a.cellPlan==null||a.cellOutput==null||!a.cellPlan.smart)return false;
        String name=a.cellOutput.summary.get("seedAlgorithm");
        return ScalePrompt.supported(a)||"FP-Culture-1".equals(name)||ShoreCells.NAME.equals(name)&&ShoreCells.METHOD.equals(a.cellPlan.method)||ProSpc.NAME.equals(name)&&ProSpc.METHOD.equals(a.cellPlan.method)||("FP-Tissue-2".equals(name)&&a.cellPlan.method.startsWith("auto-tissue"));
    }
    static boolean editable(Analysis a){
        return a!=null&&a.cellPlan!=null&&a.result!=null&&a.result.instances!=null&&a.instanceEdits.isEmpty()&&a.kept.isEmpty()&&
            "0".equals(a.result.summary.getOrDefault("learnedSplits","0"))&&"0".equals(a.result.summary.getOrDefault("learnedMerges","0"));
    }
    static CellMap network(Analysis a){
        check(supported(a)&&(!ScalePrompt.supported(a)||ShoreCells.METHOD.equals(a.cellPlan.method)),"此模型不使用通用整细胞点选权重");
        return CellMap.forPoint(CellPlan.locator(a,true),CellPlan.locator(a,false),ProSpc.usesTissue(a.cellOutput.summary.get("seedAlgorithm")));
    }
    boolean original(int u,int v){
        if(target==null||u<0||v<0||u>=owner.gray.getWidth()||v>=owner.gray.getHeight())return false;
        int k=v*owner.gray.getWidth()+u;
        return target.id==0?Arrays.binarySearch(target.missed,k)>=0:owner.cellOutput.labels[k]==target.id;
    }
    String describe(){
        if(addingBeside())return "保留邻居 #"+fringe.number+"，确认后新增 1 个 · 初稿 "+count+" px · 已避让相邻对象 "+neighbourPixels+" px";
        return (refined?"已修边 · ":"")+(painted?"局部修边 · ":fromBox()?"粗框试画 · ":contrast==2?"取自未计入的对照备选 · ":contrast==1?"取自对照轮廓 · ":preset?"疑点试画 · ":"")+(target==null?"补入新对象":target.id>0?"替换已计入的轮廓":"补入漏检候选")+" · "+(oldCount>0?oldCount+" → ":"")+count+" px（初稿）"+
            (oldCount>0?" · 初稿与原候选重叠 "+Math.round(agreement*100)+"%":"")+(avoided>0?" · 排除点 "+avoided:"")+(clipped>0?" · 已避让邻近对象，请核对边界":"")+(neighbourPixels>0?" · 已避让相邻对象 "+neighbourPixels+" px，请复核接触边":"");
    }
    private static void validate(Polygon p,int w,int h,int distance,int separation){
        check(p.npoints>=1&&p.npoints<=7,"请用点工具先点目标，再点最多 6 处需避开的邻居");
        for(int i=0;i<p.npoints;i++){
            int x=p.xpoints[i],y=p.ypoints[i];
            check(x>=0&&y>=0&&x<w&&y<h,"标记超出图像范围，请重新点选");
            if(i>0){
                int dx=Math.abs(x-p.xpoints[0]),dy=Math.abs(y-p.ypoints[0]);
                check(dx<=distance&&dy<=distance,"请在目标附近点选邻居，每个方向不超过 "+distance+" 像素");
                check(dx*dx+dy*dy>=separation*separation,"排除点过近，请与第一个点至少相隔 "+separation+" 像素");
            }
        }
    }
    static PointContour prepare(Analysis a,PointRoi markers,CellMap cached){return prepare(a,markers,cached,null);}
    static PointContour prepare(Analysis a,PointRoi markers,CellMap cached,CellCheck expected){
        return prepare(a,markers,cached,expected,null);
    }
    static PointContour prepare(Analysis a,PointRoi markers,CellMap cached,CellCheck expected,ScalePrompt shared){
        check(editable(a)&&supported(a),"当前分割不支持点选，请核对方法或撤销已有分合");
        check(markers!=null,"请在工作副本上用点工具单击目标中心");
        PointRoi original=(PointRoi)markers.clone();
        Polygon p=original.getPolygon();
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        boolean lung=ShoreCells.METHOD.equals(a.cellPlan.method);
        boolean local=ScalePrompt.supported(a)&&!(lung&&cached!=null),small=local&&a.cellPlan.single;
        validate(p,w,h,small?48:local?(lung?64:144):90,small?5:8);
        int x=p.xpoints[0],y=p.ypoints[0];
        boolean tissue=ProSpc.usesTissue(a.cellOutput.summary.get("seedAlgorithm"));
        CellCheck q=expected==null?CellCheck.point(a,new PointRoi(x,y)):expected;
        if(expected!=null)check(a.cellOutput.checks.contains(q)&&(q.id>0?a.cellOutput.labels[y*w+x]==q.id:
            q.missed!=null&&Arrays.binarySearch(q.missed,y*w+x)>=0),OCCUPIED);
        for(CellCheck.Edit e:a.cellEdits)if(q!=null&&e.origin!=null)
            check(e.origin!=q&&(q.id==0||e.origin.id!=q.id),"此处已修改。如需重新勾画，请先撤销上一次修改");
        ImageProcessor labels=a.result.instances.getProcessor();
        int id=(int)labels.getf(x,y);
        check((id>0)==(q!=null&&q.id>0),OCCUPIED);
        if(local){
            check(cached==null&&(shared==null||shared.owner==a),"点选上下文错误，请重新点选");
            ScalePrompt prompt=shared==null?new ScalePrompt(a):shared;
            ScalePrompt.Patch crop=prompt.new Patch(p);
            return prompt.new Outline(crop,labels,id).preview(q,original,expected!=null);
        }
        check(shared==null,"点选上下文错误，请重新点选");
        CellMap model=cached!=null?cached:network(a);
        check(localStructure(model,tissue,x>>1,y>>1),UNCLEAR);
        float[] z=model.prompt(p);
        int left=(x&~1)-N,top=(y&~1)-N;
        byte[] mask=mask(z,tissue,Math.max(0,-left),Math.max(0,-top),Math.min(S,w-left),Math.min(S,h-top),x-left,y-top);
        // A checker trained with additional off-label positions may abstain.
        // It can never generate a second contour or add an unrequested cell.
        float[] second=model.pointEvidence(p,tissue);
        double evidence=0;
        for(int j=N/2-2;j<=N/2+2;j++)for(int i=N/2-2;i<=N/2+2;i++)evidence+=second[6*(j*N+i)+3];
        evidence=evidence/25.+.35*(z[6*(N/2*N+N/2)]-5.7);
        check(Double.isFinite(evidence)&&evidence>(tissue?-.50:-1.25),UNCLEAR);
        int[] queue=new int[S*S];
        int root=(y-top)*S+x-left;
        int initial=connected(mask,root,queue);
        check(initial>=48,UNCLEAR);
        for(int n=1;n<p.npoints;n++)
            check(mask[(p.ypoints[n]-top)*S+p.xpoints[n]-left]==0,"轮廓仍覆盖排除点，请选更靠近邻居中心的位置或手绘");
        for(int j=0;j<initial;j++){
            int i=queue[j],u=left+i%S,v=top+i/S;
            int occupied=(int)labels.getf(u,v);
            if(occupied!=0&&occupied!=id)mask[i]=0;
        }
        int size=connected(mask,root,queue);
        check(size>=48&&size*4>=initial*3,OCCUPIED);
        ByteProcessor part=new ByteProcessor(S,S,mask,null);
        part.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
        Roi area=new ThresholdToSelection().convert(part);
        check(area!=null&&area.isArea(),UNCLEAR);
        Rectangle b=area.getBounds();
        area.setLocation(left+b.x,top+b.y);
        check(area.contains(x,y),UNCLEAR);
        area.setStrokeColor(new java.awt.Color(255,233,78));
        int oldCount=0,common=0,stable=0;
        ImageProcessor measured=a.gray.getProcessor();
        FloatIntegral oldRaw=new FloatIntegral();
        if(q!=null){
            if(q.id==0){
                oldCount=q.missed.length;
                for(int k:q.missed)oldRaw.add(measured.getf(k));
            }else for(int k=0;k<a.cellOutput.labels.length;k++)if(a.cellOutput.labels[k]==q.id){
                oldCount++;oldRaw.add(measured.getf(k));
            }
        }
        // A fragile outline remains editable. Make disagreement explicit rather
        // than silently replacing a previous cell or downgrading a weak one.
        float[] response=new float[N*N];
        for(int i=0;i<N*N;i++)response[i]=z[6*i];
        for(int j=0;j<size;j++){
            int i=queue[j],u=left+i%S,v=top+i/S,k=v*w+u;
            if(q!=null&&(q.id==0?Arrays.binarySearch(q.missed,k)>=0:a.cellOutput.labels[k]==q.id))common++;
            if(CellMap.value(response,N,N,i%S,i/S)>1.75f)stable++;
        }
        boolean fragile=(q!=null&&3L*common<oldCount+size)||stable<size*.80||evidence<.6||initial-size>.05*initial;
        return new PointContour(a,q,area,original,p,size,initial-size,tissue,fragile,oldCount,oldRaw.value(),expected!=null,common);
    }
    // A point channel must not fabricate an outline on flat, slowly varying
    // or uncorrelated data. Use the structure channel for cultured cells and
    // the marker for tissue sections where no visible core is required.
    static boolean localStructure(CellMap data,boolean tissue,int x,int y){
        float[] a=data.maps[tissue?1:0];
        int w=data.nx,h=data.ny,radius=tissue?12:6;
        int count=0,pairs=0,visible=0,possible=0;
        double sum=0,squares=0,delta=0;
        int top=Math.max(0,y-18),left=Math.max(0,x-18);
        for(int v=top;v<=Math.min(h-1,y+18);v++)for(int u=left;u<=Math.min(w-1,x+18);u++){
            int i=v*w+u;
            double value=a[i]*a[i];sum+=value;squares+=value*value;count++;
            if((u-x)*(u-x)+(v-y)*(v-y)<=radius*radius){
                possible++;if(value>(tissue?.018:.035))visible++;
            }
            if(v>top){double d=value-a[i-w]*a[i-w];delta+=d*d;pairs++;}
            if(u>left){double d=value-a[i-1]*a[i-1];delta+=d*d;pairs++;}
        }
        if(possible==0||visible<(tissue?.018:.045)*possible||pairs==0)return false;
        double variance=(squares-sum*sum/count)/count;
        if(variance<1e-7)return false;
        double rough=delta/(pairs*2*variance);
        return rough>.005&&rough<.91;
    }
    // Keep the component containing the positive point. Working in the patch
    // makes each refinement independent of the number of cells in the field.
    static int connected(byte[] mask,int start,int[] queue){
        if(mask[start]==0)return 0;
        int n=1;queue[0]=start;mask[start]=1;
        for(int j=0;j<n;j++){
            int k=queue[j],r=k/S,c=k%S;
            for(int y=Math.max(0,r-1);y<=Math.min(S-1,r+1);y++)
                for(int x=Math.max(0,c-1);x<=Math.min(S-1,c+1);x++){
                    int i=y*S+x;if(mask[i]==(byte)255){mask[i]=1;queue[n++]=i;}
                }
        }
        Arrays.fill(mask,(byte)0);
        for(int i=0;i<n;i++)mask[queue[i]]=(byte)255;
        return n;
    }
    static byte[] mask(float[] z,boolean tissue,int left,int top,int right,int bottom,int px,int py){
        float[][] maps=new float[4][N*N];
        for(int i=0;i<N*N;i++){
            int k=i*6;
            for(int j=0;j<6;j++)check(Float.isFinite(z[k+j]),"轮廓数值异常，请检查模型");
            maps[0][i]=z[k];maps[1][i]=z[k+1];maps[2][i]=z[k+5];maps[3][i]=z[k+3];
        }
        float cutoff=.75f;
        check(CellMap.value(maps[0],N,N,px,py)>2.6f&&CellMap.value(maps[1],N,N,px,py)>.4f,UNCLEAR);
        byte[] candidate=new byte[S*S];
        for(int v=top;v<bottom;v++)for(int u=left;u<right;u++)
            if(CellMap.value(maps[0],N,N,u,v)>cutoff)candidate[v*S+u]=(byte)255;
        int[] queue=new int[S*S];
        int size=connected(candidate,py*S+px,queue);
        check(size>=48,UNCLEAR);
        int strong=0,body=0;
        float peak=0;
        for(int i=0;i<size;i++){
            int k=queue[i],u=k%S,v=k/S;
            check(u>1&&u<S-2&&v>1&&v<S-2,"目标超出局部视野，请手绘完整边界");
            if(CellMap.value(maps[0],N,N,u,v)>cutoff+1)strong++;
            if(CellMap.value(maps[1],N,N,u,v)>0)body++;
            peak=Math.max(peak,CellMap.value(maps[2],N,N,u,v));
        }
        float inner=CellMap.value(maps[2],N,N,px,py),core=CellMap.value(maps[3],N,N,px,py);
        check(strong>=size*(tissue?.62:.68)&&body>=size*.75&&peak>.25f&&inner>=peak*(tissue?.66:.70)
            &&core>(tissue?.29f:.28f)&&inner>(tissue?.32f:.30f),UNCLEAR);
        for(int y=-4;y<=4;y++)for(int x=-4;x<=4;x++)
            if(x*x+y*y<=16)check(candidate[(py+y)*S+px+x]!=0,UNCLEAR);
        return candidate;
    }
    String readout(Roi selection){
        if(owner.result!=before||selection==null||!selection.isArea())return "当前没有可比较的有效面积选区";
        ImageProcessor ip=owner.gray.getProcessor();Rectangle b=selection.getBounds();
        if(!new Rectangle(0,0,ip.getWidth(),ip.getHeight()).contains(b)||(long)b.width*b.height>1000000L)
            return "选区过大或越界，请回工作图核对";
        FloatIntegral total=new FloatIntegral();int n=0,both=0,collision=0;
        ImageProcessor assigned=addingBeside()?owner.result.instances.getProcessor():null;
        for(int v=b.y;v<b.y+b.height;v++)for(int u=b.x;u<b.x+b.width;u++)if(selection.contains(u,v)){
            total.add(ip.getf(u,v));n++;if(original(u,v))both++;
            if(assigned!=null&&assigned.getf(u,v)>0)collision++;
        }
        if(n==0)return "当前选区没有像素";
        if(collision>0)return "选区覆盖已计入对象 "+collision+" px，无法补入。请避开已有轮廓";
        String first=oldCount==0?"":(target.id==0?"原候选（未计入）":"原轮廓")+" "+line(oldCount,oldRaw)+"  →  ";
        return (addingBeside()?"保留邻居 #"+fringe.number+" · ":"")+"测量 C"+owner.p.channel+"（原始灰度）  "+first+"当前选区 "+line(n,total.value())+
            (oldCount==0?"":"  ·  交并比 "+Math.round(100.*both/(n+oldCount-both))+"%");
    }
    private String line(int n,double raw){
        return n+" px · 均值 "+Desk.meanText(raw/n,2,owner.p.expectedBits==32)+" · 积分 "+Desk.num(raw);
    }
    boolean canKeep(){return !painted&&target!=null&&target.features!=null;}
    void keepOriginal(Analysis a){
        check(owner==a&&before==a.result&&supported(a)&&editable(a)&&canKeep(),"原候选状态已变化，请重新核对");
        PixelGuard.check(a);
        if(a.survey!=null&&target.id>0){
            int id=(int)a.result.instances.getProcessor().getf(target.x,target.y);
            check(id>0&&!a.survey.checks.contains(id),"该对象已在逐块查漏中核定，未重复记录");
        }
        if(addingBeside())fringe.verify(a);
        CellCheck.rejectDraft(a,target,fromBox()?-4:contrast>0?-3:preset?-2:-1);
    }
    void commit(Analysis a,Roi selection){
        check(owner==a&&before==a.result&&(painted?ContourBrush.supported(a):supported(a)&&editable(a)),"结果已变化，请清除预览并重新点选");
        check(selection!=null&&selection.isArea()&&selection.contains(x,y),fromBox()?"请保留黄点所在的完整目标。可返回粗框重新试画":"请保留目标点所在的完整面积轮廓，或撤回预览后重新点选");
        Polygon p=points.getPolygon();
        for(int i=1;i<p.npoints;i++)check(!selection.contains(p.xpoints[i],p.ypoints[i]),"调整后包含排除点，请修改后再采纳");
        if(painted){
            PixelGuard.check(a);
            CellCheck.edit(a,target,target==null?3:2,selection);
            a.events.add((box==null?"点选起笔":"框选起笔")+" · 局部修边 · "+(target==null?"手绘补入":"改画已有候选")+" · C"+a.p.channel);
        }else if(addingBeside()){
            fringe.verify(a);
            CellCheck.admitBeside(a,target,selection,roi,fringe);
        }else CellCheck.edit(a,target,target==null?3:2,selection,true,roi,preset||contrast>0?contrast:4);
        if(refined)a.events.add("局部修边后采纳 · "+(fromBox()?"粗框":contrast>0?"对照轮廓":preset?"疑点试画":"点选轮廓")+" · C"+a.p.channel);
    }
}
