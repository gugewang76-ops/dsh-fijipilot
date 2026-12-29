package lens;
import ij.gui.PointRoi;
import ij.gui.Roi;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.util.*;

/** Lightweight review queue. An ImageJ PointRoi is created only for a visible or
 * requested item. Navigation and export use all candidates, not just page one. */
final class ReviewPins extends AbstractList<Roi> implements RandomAccess {
    static final int PAGE=150;
    private static final class Pin {
        final CellCheck cell;
        final String text;
        final boolean first;
        Pin(CellCheck c,boolean corrected,boolean first,boolean grouped){
            cell=c;this.first=first;
            text=(grouped?(first?"优先 · ":"其余待核 · "):"")+(c.id==0?"未计入 · ":"已计入 · ")+c.reason+(corrected?" · 相似特征曾修正":"");
        }
        Roi roi(){PointRoi r=new PointRoi(cell.x,cell.y);r.setName(text);return r;}
    }
    private final List<Roi> base;
    private final List<Pin> pins=new ArrayList<>();
    private ReviewPins(List<Roi> first){base=first;}
    static void install(Result r,List<CellCheck> queue,Set<CellCheck> raised){
        install(r,queue,raised,null);
    }
    static void install(Result r,List<CellCheck> queue,Set<CellCheck> raised,Set<CellCheck> first){
        if(queue.isEmpty())return;
        ReviewPins out=new ReviewPins(r.suspects);
        for(CellCheck c:queue)out.pins.add(new Pin(c,raised.contains(c),first!=null&&first.contains(c),first!=null));
        r.suspects=out;
    }
    public int size(){return base.size()+pins.size();}
    public Roi get(int i){
        if(i<base.size())return base.get(i);
        return pins.get(i-base.size()).roi();
    }
    static CellCheck cell(List<Roi> marks,int index){
        if(!(marks instanceof ReviewPins))return null;
        ReviewPins list=(ReviewPins)marks;
        int i=index-list.base.size();
        return i<0||i>=list.pins.size()?null:list.pins.get(i).cell;
    }
    static int priorityCount(List<Roi> marks,boolean omitted){
        if(!(marks instanceof ReviewPins))return 0;
        int n=0;for(Pin p:((ReviewPins)marks).pins)if(p.first&&(p.cell.id==0)==omitted)n++;
        return n;
    }
    static boolean priority(List<Roi> marks,int index){
        if(!(marks instanceof ReviewPins))return false;
        ReviewPins list=(ReviewPins)marks;int i=index-list.base.size();
        return i>=0&&i<list.pins.size()&&list.pins.get(i).first;
    }
    static String difference(Result old,Result now){
        Map<CellCheck,Integer> previous=new IdentityHashMap<>();
        for(int j=0;j<old.suspects.size();j++){
            CellCheck c=cell(old.suspects,j);
            if(c!=null)previous.put(c,previous.size());
        }
        int index=0,changed=0,added=0,first=0;
        for(int j=0;j<now.suspects.size();j++){
            CellCheck c=cell(now.suspects,j);if(c==null)continue;
            Integer at=previous.get(c);
            if(at==null)added++;
            else{
                if(at!=index)changed++;
                if(priority(old.suspects,at+old.suspects.size()-previous.size())!=priority(now.suspects,j))first++;
            }
            index++;
        }
        if(previous.isEmpty()&&index==0)return "本图没有单细胞待核项";
        if(changed+added+first==0&&index==previous.size())return "本图单细胞顺序未变";
        return "单细胞顺序变化 "+changed+" 项，新增提示 "+added+" 项，优先标记变化 "+first+" 项";
    }
    static int nextFirst(List<Roi> marks,int index){
        if(!(marks instanceof ReviewPins))return -1;
        for(int i=1;i<=marks.size();i++){
            int j=(index+i)%marks.size();
            if(priority(marks,j))return j;
        }
        return -1;
    }
    static int nextMiss(List<Roi> marks,int index){
        if(!(marks instanceof ReviewPins))return -1;
        for(int i=1;i<=marks.size();i++){
            int j=(index+i)%marks.size();
            CellCheck c=cell(marks,j);
            if(c!=null&&c.id==0)return j;
        }
        return -1;
    }
    // Map by original pixels, never by row number after renumbering.
    static void retain(Result old,Result current,BitSet touched){
        ImageProcessor labels=old.instances.getProcessor();
        ReviewPins pending=old.suspects instanceof ReviewPins?(ReviewPins)old.suspects:null;
        for(Roi zone:pending==null?old.suspects:pending.base){
            Rectangle b=zone.getBounds();int x=b.x+b.width/2,y=b.y+b.height/2;
            if(x>=0&&y>=0&&x<labels.getWidth()&&y<labels.getHeight()&&!touched.get((int)labels.getf(x,y)))
                current.suspects.add((Roi)zone.clone());
        }
        if(pending==null)return;
        ReviewPins next=new ReviewPins(current.suspects);
        for(Pin p:pending.pins){
            CellCheck c=p.cell;
            if(c.id==0||!touched.get((int)labels.getf(c.x,c.y)))next.pins.add(p);
        }
        if(!next.pins.isEmpty())current.suspects=next;
    }
    /** Count individual output instances, not split instructions. */
    static void recount(Result result,boolean automatic){
        if(!result.summary.containsKey("pendingCells"))return;
        int open=0,auto=0;
        for(Map<String,String> row:result.rows){
            String state=row.get("cellReview");
            if(automatic&&"boundary_changed".equals(state)){
                state="model_boundary";row.put("cellReview",state);
            }
            if("model_boundary".equals(state)){open++;auto++;}
            else if("review".equals(state))open++;
        }
        result.summary.put("pendingCells",""+open);
        result.summary.put("pendingModelCells",""+auto);
    }
}
