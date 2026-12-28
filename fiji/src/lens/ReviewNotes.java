package lens;

import ij.gui.*;
import java.awt.Color;
import java.awt.Rectangle;
import java.util.*;

/** Immutable audit of inference, never a measurement ROI. No raw planes or scores retained. */
final class ReviewNotes {
    final String actual,reason;
    final List<Roi> zones;
    ReviewNotes(String method,String why,List<Roi> marks){
        actual=method;reason=why;zones=Collections.unmodifiableList(marks);
    }
    static ReviewNotes from(MethodChoice.Pick pick,float[] score,int cutoff,int w,int h,BitSet scope){
        int size=Math.max(20,(Math.max(w,h)+23)/24);
        int across=(w+size-1)/size,down=(h+size-1)/size;
        int count=across*down;
        int[] near=new int[count],conflict=new int[count],changed=new int[count],seen=new int[count];
        float gate=cutoff/100f;
        for(int i=0;i<score.length;i++){
            if((i&65535)==0)Segments.interrupted();
            if(scope!=null&&!scope.get(i))continue;
            int t=(i/w/size)*across+(i%w)/size;
            seen[t]++;
            if(Math.abs(score[i]-gate)<=.08f&&score[i]>0&&score[i]<1)near[t]++;
            if(pick.disputed!=null&&pick.disputed.get(i))conflict[t]++;
            if((score[i]>=gate)!=(pick.base[i]>=gate))changed[t]++;
        }
        List<Roi> boxes=new ArrayList<>();boolean[] skip=new boolean[count];
        for(int step=0;step<12;step++){
            int best=-1;double high=0;
            for(int j=0;j<count;j++)if(!skip[j]&&seen[j]>0){
                int concern=Math.max(near[j],Math.max(changed[j],conflict[j]));
                if(concern<Math.max(5,seen[j]/25))continue;
                double value=(near[j]+1.4*conflict[j]+1.2*changed[j])/Math.sqrt(seen[j]);
                if(value>high){high=value;best=j;}
            }
            if(best<0)break;
            int col=best%across,row=best/across,x=col*size,y=row*size;
            int max=Math.max(near[best],Math.max(changed[best],conflict[best]));
            String why=max==conflict[best]?"网络与 Otsu 分歧":max==changed[best]?"纠错使分类改变":"分数接近下限";
            Roi r=new Roi(x,y,Math.min(size,w-x),Math.min(size,h-y));
            r.setName(why+" · "+max+" px");boxes.add(r);
            for(int b=Math.max(0,row-1);b<=Math.min(down-1,row+1);b++)
                for(int a=Math.max(0,col-1);a<=Math.min(across-1,col+1);a++)skip[b*across+a]=true;
        }
        return new ReviewNotes(pick.actual,pick.reason,boxes);
    }
    void record(Result out){
        out.summary.put("selectedMethod",actual);out.summary.put("selectionBasis",reason);
        out.summary.put("visionReviewZones",Integer.toString(zones.size()));
        out.visionChecks=zones;
        if(!zones.isEmpty())out.warnings.add("分割前有 "+zones.size()+" 处疑点，详见复核表");
    }
    static void paint(Overlay overlay,List<Roi> zones,int active,int w,int h){
        if(zones==null)return;
        int start=active<0||active>=zones.size()?0:active/ReviewPins.PAGE*ReviewPins.PAGE;
        int stop=Math.min(zones.size(),start+ReviewPins.PAGE);
        for(int i=start;i<stop;i++){
            Rectangle b=zones.get(i).getBounds();
            if(b.width<=1&&b.height<=1){
                int x=Math.max(0,b.x-16),y=Math.max(0,b.y-16);
                b=new Rectangle(x,y,Math.min(33,w-x),Math.min(33,h-y));
            }
            Roi r=new Roi(b.x,b.y,b.width,b.height);
            r.setStrokeColor(i==active?Color.YELLOW:new Color(255,132,31));
            r.setStrokeWidth(i==active?3.0:1.15);r.setName("Review-"+(i+1));overlay.add(r);
        }
    }
    static String label(List<Roi> zones,int id){
        if(zones.isEmpty())return "无明显疑点，仍请检查原图";
        if(id<0||id>=zones.size())return zones.size()+" 处待核对";
        Roi r=zones.get(id);Rectangle b=r.getBounds();
        return (id+1)+"/"+zones.size()+"  "+r.getName()+"  x="+(b.x+b.width/2)+" y="+(b.y+b.height/2);
    }
}
