package lens;

import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import static lens.Segments.check;

/** Per-field visual coverage, independent of labels, teaching and classification.
 * Blocks partition every pixel once. A small shared margin is for context only. */
final class FieldSurvey {
    static final int SPAN=224, MARGIN=16;
    static final int UNSEEN=0,SEEN=1,CHANGED=2;
    final int width,height,columns,rows,total;
    final int[] status,alerts,missed;
    private byte[] footprint;
    private final SeedCells.Output context;
    private final int channel;
    private Result last;
    final ObjectChecks checks=new ObjectChecks();
    boolean started(){return reviewed()>0||checks.count()>0;}
    int position,view;
    FieldSurvey(Analysis a){
        check(available(a),"仅适用于有编号图的 IF 结果");
        context=a.cellOutput;channel=a.p.channel;view=context==null?0:3;
        width=a.gray.getWidth();height=a.gray.getHeight();
        columns=(width+SPAN-1)/SPAN;rows=(height+SPAN-1)/SPAN;total=columns*rows;
        status=new int[total];alerts=new int[total];missed=new int[total];
        synchronize(a);
    }
    static boolean available(Analysis a){return a!=null&&!a.wb()&&a.result!=null&&a.result.instances!=null;}
    boolean matches(Analysis a){return available(a)&&a.cellOutput==context&&a.p.channel==channel
        &&a.gray.getWidth()==width&&a.gray.getHeight()==height;}
    // The batch job retains only tile flags and digests, never a stack or
    // segmentation. The input file itself is independently checked by Batch.
    private static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static void include(MessageDigest d,ImageProcessor ip){
        d.update((byte)ip.getBitDepth());
        if(ip.getPixels() instanceof byte[]){d.update((byte[])ip.getPixels());return;}
        byte[] slab=new byte[8192];int n=0;
        for(int i=0;i<ip.getPixelCount();i++){
            int v=Float.floatToIntBits(ip.getf(i));
            slab[n++]=(byte)v;slab[n++]=(byte)(v>>>8);slab[n++]=(byte)(v>>>16);slab[n++]=(byte)(v>>>24);
            if(n==slab.length){d.update(slab);n=0;}
        }
        if(n>0)d.update(slab,0,n);
    }
    private static byte[] image(Analysis a){
        MessageDigest d=digest();include(d,a.gray.getProcessor());
        if(a.cellOutput!=null){
            include(d,a.cellOutput.nuclearImage);
            include(d,a.cellOutput.bodyImage);
        }
        return d.digest();
    }
    private static String plan(Analysis a){return a.cellPlan==null?"":a.cellPlan.code();}
    static final class Progress {
        final int width,height,channel,z,t,position,view;
        final String plan,name;
        final int[] status;
        final BitSet checked;
        final byte[] image,shape,numbers;
        private Progress(Analysis a,FieldSurvey s){
            width=s.width;height=s.height;channel=s.channel;z=a.z;t=a.t;position=s.position;view=s.view;
            plan=plan(a);name=a.sourceName;status=s.status.clone();
            image=image(a);shape=digest().digest(s.footprint);
            checked=(BitSet)s.checks.ids.clone();numbers=checked.isEmpty()?null:numbers(a);
        }
    }
    private static byte[] numbers(Analysis a){
        MessageDigest d=digest();include(d,a.result.instances.getProcessor());return d.digest();
    }
    static Progress save(Analysis a){
        FieldSurvey s=a.survey;
        if(s==null||!s.matches(a))return null;
        s.synchronize(a);
        return new Progress(a,s);
    }
    static void restore(Analysis a,Progress p){
        if(p==null||!available(a)||a.p.channel!=p.channel||a.z!=p.z||a.t!=p.t||
           a.gray.getWidth()!=p.width||a.gray.getHeight()!=p.height||!Objects.equals(p.name,a.sourceName)||
           !p.plan.equals(plan(a))||!Arrays.equals(p.image,image(a)))return;
        FieldSurvey s=new FieldSurvey(a);
        System.arraycopy(p.status,0,s.status,0,s.total);
        if(!Arrays.equals(p.shape,digest().digest(s.footprint)))
            for(int i=0;i<s.total;i++)if(s.status[i]==SEEN)s.status[i]=CHANGED;
        if(p.numbers!=null&&Arrays.equals(p.numbers,numbers(a)))s.checks.ids.or(p.checked);
        s.position=p.position;s.view=p.view;a.survey=s;
    }
    int at(int x,int y){
        if(x<0||y<0||x>=width||y>=height)return -1;
        return (int)(((x+1L)*columns-1)/width)+columns*(int)(((y+1L)*rows-1)/height);
    }
    Rectangle core(int index){
        int x=index%columns,y=index/columns;
        int x0=(int)((long)x*width/columns),y0=(int)((long)y*height/rows);
        return new Rectangle(x0,y0,(int)((long)(x+1)*width/columns)-x0,(int)((long)(y+1)*height/rows)-y0);
    }
    Rectangle crop(int index){
        Rectangle t=core(index);
        int side=Math.max(t.width,t.height)+2*MARGIN;
        return new Rectangle(t.x-(side-t.width)/2,t.y-(side-t.height)/2,side,side);
    }
    static boolean edge(ImageProcessor z,int x,int y){
        float c=z.getf(x,y);
        return c>0&&(x==0||y==0||x+1==z.getWidth()||y+1==z.getHeight()||
            z.getf(x-1,y)!=c||z.getf(x+1,y)!=c||z.getf(x,y-1)!=c||z.getf(x,y+1)!=c);
    }
    // Record occupied pixels and the four previous 8-neighbour joins, not
    // numeric ids. This detects a split or join even if the union is identical.
    private byte[] geometry(ImageProcessor labels){
        check(labels.getWidth()==width&&labels.getHeight()==height,"编号图尺寸变化");
        byte[] bits=new byte[Math.multiplyExact(width,height)];
        for(int y=0,k=0;y<height;y++)for(int x=0;x<width;x++,k++){
            float v=labels.getf(k);if(v==0)continue;
            bits[k]=(byte)(1|(x>0&&labels.getf(k-1)==v?2:0)|(y>0&&labels.getf(k-width)==v?4:0)|
                (y>0&&x>0&&labels.getf(k-width-1)==v?8:0)|
                (y>0&&x+1<width&&labels.getf(k-width+1)==v?16:0));
        }
        return bits;
    }
    int[] differences(ImageProcessor labels){
        byte[] next=geometry(labels);int[] local=new int[total];
        for(int k=0;k<next.length;k++)if(footprint[k]!=next[k])local[at(k%width,k/width)]++;
        return local;
    }
    private boolean changed(Rectangle patch,byte[] next){
        Rectangle part=patch.intersection(new Rectangle(0,0,width,height));
        for(int y=part.y;y<part.y+part.height;y++)for(int k=y*width+part.x,end=k+part.width;k<end;k++)
            if(footprint[k]!=next[k])return true;
        return false;
    }
    void synchronize(Analysis a){
        check(matches(a),"当前分割范围已改变，请重新逐块核对");
        if(last==a.result)return;
        byte[] next=geometry(a.result.instances.getProcessor());
        if(footprint!=null)for(int i=0;i<total;i++)if(status[i]==SEEN&&changed(crop(i),next))status[i]=CHANGED;
        Arrays.fill(alerts,0);Arrays.fill(missed,0);
        List<Roi> pins=a.result.suspects;
        for(int i=0;i<pins.size();i++){
            CellCheck q=ReviewPins.cell(pins,i);
            int j;
            if(q!=null)j=at(q.x,q.y);
            else{Rectangle r=pins.get(i).getBounds();j=at(r.x+r.width/2,r.y+r.height/2);}
            if(j>=0){alerts[j]++;if(q!=null&&q.id==0)missed[j]++;}
        }
        checks.synchronize(last,a.result);
        last=a.result;footprint=next;
    }
    int reviewed(){int n=0;for(int s:status)if(s==SEEN)n++;return n;}
    int remaining(){return total-reviewed();}
    int advance(boolean onlyOpen){
        for(int i=1;i<=total;i++){
            int j=(position+i)%total;
            if(!onlyOpen||status[j]!=SEEN)return position=j;
        }
        return -1;
    }
    String label(int j){return status[j]==SEEN?"已核":status[j]==CHANGED?"改动后待核":"待核";}
    String summary(){return "已核 "+reviewed()+" / "+total+" 块";}
    void mark(boolean reviewed){status[position]=reviewed?SEEN:UNSEEN;}
    // Attach only a small, coordinate-level record to this exact export.
    // No marks enter the model or the recipe. Skipped tiles stay unreviewed.
    void record(Analysis a){
        synchronize(a);
        Result r=a.result;
        r.checked.clear();r.checked.or(checks.ids);
        r.survey.clear();
        r.survey.add("block,column,row,x,y,width,height,status,review_markers,possible_misses");
        long seen=0;
        for(int i=0;i<total;i++){
            Rectangle t=core(i);
            if(status[i]==SEEN)seen+=(long)t.width*t.height;
            r.survey.add((i+1)+","+(i%columns+1)+","+(i/columns+1)+","+t.x+","+t.y+","+t.width+","+t.height+","+
                (status[i]==SEEN?"reviewed":status[i]==CHANGED?"changed":"unreviewed")+","+alerts[i]+","+missed[i]);
        }
        r.summary.put("surveyBlocks",""+total);r.summary.put("surveyReviewed",""+reviewed());
        r.summary.put("surveyPixels",""+seen);r.summary.put("surveyTotalPixels",""+(width*(long)height));
    }
}
