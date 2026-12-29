package lens;

import ij.gui.Roi;
import ij.gui.PointRoi;
import ij.process.ImageProcessor;
import ij.process.ByteProcessor;
import ij.plugin.filter.ThresholdToSelection;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.util.*;
import static lens.Segments.check;

/** A transient, local mask. The only output is a fully specified area ROI.
 * Never modifies the acquisition, label image, profile, or pending decision. */
final class ContourBrush {
    static final int MAX=384, DEPTH=40;
    static final String TIP="请单击一个目标，或框住一个目标。也可在黄色轮廓上修边。返回副本后需再采纳。";
    static final String BUSY="这处已有修正或与相邻对象冲突。请先撤销相关操作，或改用手绘。";
    final Analysis owner;
    final Result before;
    final PointContour pending;
    final CellCheck target;
    final int width,height,side,left,top,n,seed;
    final int x,y;
    final Rectangle guide;
    final int startRadius;
    final ReviewCrop display;
    final BitSet initial=new BitSet(),old=new BitSet(),locked=new BitSet(),excluded=new BitSet();
    final float[] signal;
    final float[] smoothed;
    final int oldArea;
    final double oldSum;
    private final Deque<BitSet> back=new ArrayDeque<>(),next=new ArrayDeque<>();
    private BitSet mask;
    private BitSet start;
    private int last=-1;
    private boolean grow,edge;
    private int radius;
    int hits,skipped;
    static boolean supported(Analysis a){
        return PointContour.editable(a)&&(a.p.expectedBits==8||a.p.expectedBits==16||a.p.expectedBits==32);
    }
    ContourBrush(Analysis a,PointContour draft,Roi selection){
        check(supported(a),"请先完成核引导分析，处理完分合编辑再修边");
        PixelGuard.check(a);
        owner=a;before=a.result;pending=draft;
        width=a.gray.getWidth();height=a.gray.getHeight();
        boolean box=draft==null&&selection!=null&&selection.getType()==Roi.RECTANGLE&&selection.getCornerDiameter()==0;
        guide=box?new Rectangle(selection.getBounds()):null;
        if(box){
            check(guide.width>=6&&guide.height>=6&&guide.width<=144&&guide.height<=144&&
                new Rectangle(0,0,width,height).contains(guide),"请在工作图内框住一个目标，宽高分别为 6 至 144 像素。也可单击中心起笔。");
            selection=new PointRoi(guide.x+guide.width/2,guide.y+guide.height/2);
        }
        startRadius=box?Math.max(2,Math.min(24,(int)Math.round(.40*Math.min(guide.width,guide.height)))):a.cellPlan.compact?2:5;
        Rectangle boundary;
        if(draft!=null){
            check(draft.owner==a&&draft.before==a.result&&selection!=null&&selection.isArea(),"请在副本保留完整预览选区，或清除预览后重新点选");
            boundary=selection.getBounds();
            check(boundary.width>0&&boundary.height>0&&new Rectangle(0,0,width,height).contains(boundary),"选区超出原图");
            x=draft.x;y=draft.y;target=draft.target;
            check(selection.contains(x,y),"请保留目标点，或返回点位重新选择");
        }else{
            check(selection instanceof PointRoi&&selection.getPolygon().npoints==1,TIP);
            Polygon p=selection.getPolygon();
            x=p.xpoints[0];y=p.ypoints[0];
            check(x>=0&&y>=0&&x<width&&y<height,TIP);
            target=CellCheck.point(a,selection);
            boundary=box?new Rectangle(guide):new Rectangle(x,y,1,1);
        }
        int[] base=a.cellOutput.labels;
        ImageProcessor assigned=a.result.instances.getProcessor();
        int id=target==null?0:target.id;
        if(target!=null){
            check(!target.rimConflict,"此处涉及核外扩重分。请先在计数复核中核对相邻核");
            for(CellCheck.Edit e:a.cellEdits)check(e.origin!=target&&(id<=0||e.origin==null||e.origin.id!=id),BUSY);
        }
        if(id>0){
            int seen=0;
            for(int k=0;k<base.length;k++)if(base[k]==id){
                boundary.add(new Rectangle(k%width,k/width,1,1));seen++;
            }
            check(seen>0,BUSY);
        }else if(target!=null){
            for(int k:target.missed)boundary.add(new Rectangle(k%width,k/width,1,1));
        }
        int span=Math.max(boundary.width,boundary.height);
        check(span<=MAX-8,"目标太大，请分开核对或在副本直接手绘");
        side=Math.min(MAX,Math.max(a.cellPlan.compact?80:128,span+Math.max(48,span/2)));
        left=clamp(boundary.x+(boundary.width-side)/2,width-side);
        top=clamp(boundary.y+(boundary.height-side)/2,height-side);
        n=side*side;seed=index(x,y);
        display=new ReviewCrop(a,left,top,side);
        ImageProcessor raw=a.gray.getProcessor();
        ImageProcessor ref=CellPlan.locator(a,a.cellPlan.compact);
        signal=new float[n];
        int[] strength=new int[n];int[] sample=new int[n];
        int sampleCount=0,original=0;FloatIntegral sum=new FloatIntegral();
        for(int i=0;i<n;i++){
            int u=left+i%side,v=top+i/side;
            if(u>=width||v>=height){locked.set(i);continue;}
            int k=v*width+u;
            boolean was=id>0?base[k]==id:target!=null&&Arrays.binarySearch(target.missed,k)>=0;
            if(was)old.set(i);
            if((assigned.getf(k)>0&&!(id>0&&was))||(base[k]!=0&&base[k]!=id))locked.set(i);
            if(draft==null?was:boundary.contains(u,v)&&selection.contains(u,v))initial.set(i);
            signal[i]=raw.getf(k);
            if(was){original++;sum.add(signal[i]);}
            strength[i]=sample[sampleCount++]=ref.get(k);
        }
        oldArea=original;oldSum=sum.value();
        if(draft!=null){
            Polygon p=draft.points.getPolygon();
            for(int j=1;j<p.npoints;j++){
                int other=index(p.xpoints[j],p.ypoints[j]);
                if(other>=0)excluded.set(other);
            }
            locked.or(excluded);
        }
        check(seed>=0&&!locked.get(seed)&&!initial.intersects(locked),"选区涉及邻居、排除点或已修正的对象。请先避开后再试。");
        if(target!=null&&id>0&&a.survey!=null){
            int current=(int)assigned.getf(target.x,target.y);
            check(current>0&&!a.survey.checks.contains(current),"此处已逐块核定，请先撤销后再改画");
        }
        if(draft==null&&target==null)initial.set(seed);
        check(initial.get(seed),"当前点不在所选对象内部。请另点目标中心。");
        mask=copy(initial);
        smoothed=contrast(strength,sample,sampleCount);
    }
    static int clamp(int p,int limit){return Math.max(0,Math.min(p,limit));}
    int index(int u,int v){return u<left||v<top||u>=left+side||v>=top+side?-1:(v-top)*side+u-left;}
    static BitSet copy(BitSet b){return (BitSet)b.clone();}
    boolean inside(int i){return i>=0&&i<n&&mask.get(i);}
    int area(){return mask.cardinality();}
    double sum(){FloatIntegral s=new FloatIntegral();for(int k=mask.nextSetBit(0);k>=0;k=mask.nextSetBit(k+1))s.add(signal[k]);return s.value();}
    boolean changed(){return !mask.equals(initial);}
    boolean active(){return start!=null;}
    boolean canUndo(){return !back.isEmpty();}
    boolean canRedo(){return !next.isEmpty();}
    private float[] contrast(int[] strength,int[] sample,int used){
        Arrays.sort(sample,0,used);
        int low=sample[used/100],high=sample[Math.min(used-1,used*99/100)];
        float[] out=new float[n];
        // The feature image is for edge costs only. Measurements always use signal[].
        float scale=1f/Math.max(1,high-low);
        for(int k=0;k<n;k++){
            int r=k/side,c=k%side,weight=0;long sum=0;
            for(int y=Math.max(0,r-1);y<=Math.min(r+1,side-1);y++)
            for(int x=Math.max(0,c-1);x<=Math.min(c+1,side-1);x++){
                if(x+left>=width||y+top>=height)continue;
                int w=(x==c?2:1)*(y==r?2:1);
                sum+=strength[y*side+x]*w;weight+=w;
            }
            out[k]=weight==0?0:(float)Math.sqrt(Math.max(0,Math.min(1,((double)sum/weight-low)*scale)));
        }
        return out;
    }
    void begin(int at,boolean include,int r,boolean follow){
        check(!active()&&at>=0&&at<n&&r>=0&&r<=24,"画笔位置或半径无效");
        start=copy(mask);radius=r;edge=follow;grow=include;hits=0;skipped=0;last=-1;drag(at);
    }
    void drag(int at){
        if(!active()||at==last)return;
        if(at<0||at>=n){last=-1;return;}
        if(last<0){stamp(at);last=at;return;}
        int u=last%side,v=last/side;
        int dx=at%side-u,dy=at/side-v;
        int steps=Math.max(Math.abs(dx),Math.abs(dy));
        for(int p=1;p<=steps;p++)stamp((v+Math.round((float)dy*p/steps))*side+u+Math.round((float)dx*p/steps));
        last=at;
    }
    boolean end(){
        if(!active())return false;
        boolean edited=!start.equals(mask);
        if(edited)remember(start);
        start=null;last=-1;return edited;
    }
    void cancel(){if(active()){mask=start;start=null;last=-1;}}
    private void remember(BitSet old){
        if(back.size()==DEPTH)back.removeFirst();
        back.addLast(old);next.clear();
    }
    void undo(){cancel();if(canUndo()){next.addLast(mask);mask=back.removeLast();}}
    void redo(){cancel();if(canRedo()){back.addLast(mask);mask=next.removeLast();}}
    void reset(){cancel();if(changed()){remember(mask);mask=copy(initial);}}
    private void put(int i){
        if(locked.get(i)||!grow&&i==seed){skipped++;return;}
        if(inside(i)!=grow){mask.set(i,grow);hits++;}
    }
    private void stamp(int at){
        if(locked.get(at)||!grow&&at==seed){skipped++;return;}
        if(radius==0){put(at);return;}
        int u=at%side,v=at/side;
        if(edge)flood(at,u,v);
        else for(int dy=-radius;dy<=radius;dy++){
            int row=v+dy;
            if(row<0||row>=side)continue;
            for(int dx=-radius;dx<=radius;dx++){
                int col=u+dx;
                if(col>=0&&col<side&&dx*dx+dy*dy<=radius*radius)put(row*side+col);
            }
        }
    }
    private static final class Node implements Comparable<Node>{
        final int index;
        final float value;
        Node(int i,float v){index=i;value=v;}
        public int compareTo(Node b){
            int cmp=Float.compare(value,b.value);
            return cmp!=0?cmp:Integer.compare(index,b.index);
        }
    }
    /** A bounded geodesic disk, clipped by local changes in the guide channel.
     * The central pixel always remains under direct user control. */
    private void flood(int at,int cx,int cy){
        int stride=2*radius+1;
        float[] dist=new float[stride*stride];Arrays.fill(dist,Float.POSITIVE_INFINITY);
        dist[radius*stride+radius]=0;
        PriorityQueue<Node> q=new PriorityQueue<>();
        q.add(new Node(at,0));
        while(!q.isEmpty()){
            Node here=q.remove();int i=here.index,x=i%side,y=i/side;
            if(here.value>dist[(y-cy+radius)*stride+x-cx+radius])continue;
            put(i);
            for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                if(dx==0&&dy==0)continue;
                int u=x+dx,v=y+dy,rx=u-cx,ry=v-cy;
                if(u<0||v<0||u>=side||v>=side||rx*rx+ry*ry>radius*radius)continue;
                int k=v*side+u;
                if(locked.get(k)||!grow&&k==seed){skipped++;continue;}
                if(dx*dy!=0&&(locked.get(y*side+u)||locked.get(v*side+x)))continue;
                float gradient=Math.abs(smoothed[k]-smoothed[i]);
                float drift=Math.abs(smoothed[k]-smoothed[at]);
                // Small texture differences are common inside dim objects. Impose
                // the extra cost only on sharper edges rather than each noisy step.
                float edge=Math.max(0,gradient-.075f),away=Math.max(0,drift-.35f);
                float cost=here.value+(dx*dy==0?1:1.414214f)+radius*(3.4f*edge+.16f*away);
                int z=(ry+radius)*stride+rx+radius;
                if(cost<=radius+.5f&&cost<dist[z]){
                    dist[z]=cost;q.add(new Node(k,cost));
                }
            }
        }
    }
    int detached(){
        BitSet left=copy(mask);left.clear(seed);
        int[] q=new int[area()];q[0]=seed;
        int count=1;
        for(int i=0;i<count;i++){
            int x=q[i]%side,y=q[i]/side;
            for(int v=Math.max(0,y-1);v<=Math.min(side-1,y+1);v++)
            for(int u=Math.max(0,x-1);u<=Math.min(side-1,x+1);u++){
                int k=v*side+u;if(left.get(k)){left.clear(k);q[count++]=k;}
            }
        }
        return left.cardinality();
    }
    String issue(){
        if(active())return "松开画笔后检查";
        if(area()<4)return "请从目标点开始，画出一个完整轮廓";
        int loose=detached();
        if(loose>0)return loose+" 个像素与中心分离。请连起来或擦除。";
        if(target!=null&&!mask.intersects(old))return "请保留原候选的一部分";
        if(!changed())return "尚未更改轮廓";
        return "";
    }
    Roi selection(){
        String note=issue();check(note.isEmpty(),note);
        check(owner.result==before&&supported(owner),"结果已改变。请返回副本重新打开。");
        PixelGuard.check(owner);
        check(mask.get(seed)&&!mask.intersects(locked),BUSY);
        ByteProcessor pixels=new ByteProcessor(side,side);
        for(int k=mask.nextSetBit(0);k>=0;k=mask.nextSetBit(k+1))pixels.set(k,255);
        pixels.setThreshold(255,255,ImageProcessor.NO_LUT_UPDATE);
        Roi area=new ThresholdToSelection().convert(pixels);
        check(area!=null,"未生成有效选区");
        Rectangle b=area.getBounds();area.setLocation(left+b.x,top+b.y);
        int[] ids=CellCheck.raster(owner,area);
        check(ids.length==area(),"工作图选区与笔迹不符，请重新核对");
        for(int k:ids)check(inside(index(k%width,k/width)),"选区转换有误，未提交");
        return area;
    }
    PointContour result(Roi area){
        if(pending!=null)return pending;
        PointContour result=PointContour.drawn(owner,target,area,x,y,area(),oldArea,oldSum,intersection());
        if(guide!=null)result.retainBrushBox(guide);
        return result;
    }
    int intersection(){BitSet b=copy(old);b.and(mask);return b.cardinality();}
}
