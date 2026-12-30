package lens;

import ij.gui.Roi;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import javax.swing.*;
import static lens.Blue.*;

/** One hit-test, drag, and commit path for the embedded and ImageJ canvases.
 * Pixel rectangles are [left,right) x [top,bottom). Never round the origin
 * separately from the endpoint of a translation. */
final class BandPointer extends MouseAdapter {
    interface Plane {
        double scale();
        double x0();
        double y0();
        Component surface();
        boolean live();
    }
    static final int L=1,R=2,U=4,D=8,MOVE=16,DRAW=32,STRIP=64;
    final BlueHome home;
    final Plane plane;
    int index=-1,edge=-1,revision;
    double startX,startY,scale,x0,y0;
    Analysis snapshot;
    Rectangle before,draft;
    boolean moved;
    String conflict;
    Point menuOrigin;
    BandPointer(BlueHome h,Plane p){home=h;plane=p;}
    boolean active(){return snapshot!=null;}
    void attach(){plane.surface().addMouseListener(this);plane.surface().addMouseMotionListener(this);}
    void detach(){cancel();plane.surface().removeMouseListener(this);plane.surface().removeMouseMotionListener(this);}
    void cancel(){
        snapshot=null;draft=null;before=null;moved=false;conflict=null;edge=-1;index=-1;
        if(home.gesture==this)home.gesture=null;
        home.redraw();
    }
    static int handle(Rectangle r,double x,double y,double zoom){
        // Hit the centre even when two very thin adjacent bands are zoomed out.
        double cx=x-r.x,cy=y-r.y;
        if(cx*zoom<-4||cy*zoom<-4||(cx-r.width)*zoom>4||(cy-r.height)*zoom>4)return -1;
        double dx=Math.min(5.5/zoom,r.width*.247),dy=Math.min(5.5/zoom,r.height*.247);
        int h=cx<=dx?L:cx>=r.width-dx?R:0;
        int v=cy<=dy?U:cy>=r.height-dy?D:0;
        return (h|v)==0?MOVE:h|v;
    }
    int hit(double x,double y,int[] flags){
        Analysis a=home.d.a;
        if(!a.wb()||home.scope)return -1;
        int n=BandEdits.count(a),count=home.bg?2*n:n;
        int best=-1;double score=Double.MAX_VALUE;
        for(int i=0;i<count;i++){
            Rectangle b=a.regions.get(i).getBounds();
            int code=handle(b,x,y,plane.scale());
            if(code<0)continue;
            double dist=Math.max(0,Math.max(Math.abs(x-b.getCenterX())-b.width*.5,
                Math.abs(y-b.getCenterY())-b.height*.5))*plane.scale();
            // Prefer the selected handle on a shared edge, but favour a
            // neighbouring interior over an unselected handle.
            double weight=dist+(code==MOVE?0:.10)-(i==home.selected?(code==MOVE?.25:1.75):0);
            if(weight<score){score=weight;best=i;flags[0]=code;}
        }
        return best;
    }
    static int cursor(int f){
        switch(f){
            case MOVE:return Cursor.MOVE_CURSOR;
            case L:case R:return Cursor.E_RESIZE_CURSOR;
            case U:case D:return Cursor.N_RESIZE_CURSOR;
            case L|U:case R|D:return Cursor.NW_RESIZE_CURSOR;
            case R|U:case L|D:return Cursor.NE_RESIZE_CURSOR;
            default:return Cursor.CROSSHAIR_CURSOR;
        }
    }
    boolean ready(){return plane.live()&&home.d.a!=null&&!home.veiled;}
    @Override public void mouseMoved(MouseEvent e){
        if(!ready()){plane.surface().setCursor(Cursor.getDefaultCursor());return;}
        int[] code={DRAW};hit((e.getX()-plane.x0())/plane.scale(),(e.getY()-plane.y0())/plane.scale(),code);
        plane.surface().setCursor(Cursor.getPredefinedCursor(cursor(code[0])));
    }
    @Override public void mousePressed(MouseEvent e){
        menuOrigin=null;
        if(ready()&&home.gesture==null&&SwingUtilities.isRightMouseButton(e)){menuOrigin=e.getPoint();return;}
        if(!ready()||home.gesture!=null||!SwingUtilities.isLeftMouseButton(e)||e.isAltDown()||e.isPopupTrigger())return;
        if(home.d.a.cellPlan!=null){home.message("整细胞请在更多工具中的计数复核页调整");return;}
        plane.surface().requestFocusInWindow();
        scale=plane.scale();x0=plane.x0();y0=plane.y0();
        startX=(e.getX()-x0)/scale;startY=(e.getY()-y0)/scale;
        Analysis a=home.d.a;
        int[] code={home.scope?STRIP:DRAW};
        index=hit(startX,startY,code);
        if(index<0&&(startX<0||startX>a.gray.getWidth()||startY<0||startY>a.gray.getHeight()))return;
        if(index>=0){home.select(index);before=a.regions.get(index).getBounds();}
        edge=code[0];snapshot=a;revision=home.d.revision;home.gesture=this;
        draft=before;moved=false;e.consume();
    }
    boolean valid(){
        if(!active())return false;
        if(!ready()||home.d.a!=snapshot||home.d.revision!=revision||plane.scale()!=scale||plane.x0()!=x0||plane.y0()!=y0){
            cancel();home.message("视图已变化，未写入刚才的拖动");return false;
        }
        return true;
    }
    static int round(double k){return (int)Math.round(k);}
    static int clip(int x,int hi){return Math.max(0,Math.min(hi,x));}
    Rectangle to(double x,double y){
        int w=snapshot.gray.getWidth(),h=snapshot.gray.getHeight();
        if(index<0){
            int x1=clip(round(startX),w),y1=clip(round(startY),h),x2=clip(round(x),w),y2=clip(round(y),h);
            return new Rectangle(Math.min(x1,x2),Math.min(y1,y2),Math.abs(x2-x1),Math.abs(y2-y1));
        }
        int dx=round(x-startX),dy=round(y-startY);
        if(edge==MOVE)return new Rectangle(clip(before.x+dx,w-before.width),clip(before.y+dy,h-before.height),before.width,before.height);
        int x1=before.x,y1=before.y,x2=x1+before.width,y2=y1+before.height;
        if((edge&L)!=0)x1=clip(x1+dx,x2-2);
        if((edge&R)!=0)x2=Math.max(x1+2,Math.min(x2+dx,w));
        if((edge&U)!=0)y1=clip(y1+dy,y2-2);
        if((edge&D)!=0)y2=Math.max(y1+2,Math.min(y2+dy,h));
        return new Rectangle(x1,y1,x2-x1,y2-y1);
    }
    @Override public void mouseDragged(MouseEvent e){
        if(menuOrigin!=null&&menuOrigin.distance(e.getPoint())>3)menuOrigin=null;
        if(!valid())return;
        double x=(e.getX()-x0)/scale,y=(e.getY()-y0)/scale;
        if(!moved&&Math.max(Math.abs(x-startX),Math.abs(y-startY))*scale<1.5)return;
        moved=true;draft=to(x,y);conflict=null;
        try{
            if(edge!=STRIP&&snapshot.wb()){
                BandEdits.valid(snapshot,draft);
                if(index<0&&snapshot.p.rows!=1)conflict="配对图请先框选一排";
                else BandEdits.validatePosition(snapshot,index,draft);
            }
        }catch(IllegalArgumentException invalid){conflict=invalid.getMessage();}
        home.redraw();e.consume();
    }
    @Override public void mouseReleased(MouseEvent e){
        if(ready()&&home.d.a.wb()&&SwingUtilities.isRightMouseButton(e)&&menuOrigin!=null&&
               !home.scope&&menuOrigin.distance(e.getPoint())<=3){
            menuOrigin=null;
            double sx=(e.getX()-plane.x0())/plane.scale(),sy=(e.getY()-plane.y0())/plane.scale();
            int id=hit(sx,sy,new int[]{DRAW});
            if(id>=0){home.select(id);home.context(e,id,round(sx));}
            else home.gapAt(e,sx,sy);
            return;
        }
        if(e.getButton()!=MouseEvent.BUTTON1||!valid())return;
        e.consume();mouseDragged(e);
        Rectangle r=draft;int k=index,f=edge;boolean write=moved&&r!=null&&!r.equals(before);
        cancel();
        if(!write){
            if(k<0&&f==DRAW&&home.d.a.wb())home.gapAt(e,startX,startY);
            return;
        }
        home.commit(k,r,f==STRIP);
    }

    /** A screen-space rendering shared by both surfaces. */
    void paint(Graphics source){
        Analysis a=home.d.a;
        if(a==null||home.veiled)return;
        Graphics2D g=graphics(source);
        int n=BandEdits.count(a),limit=home.bg?2*n:n;
        BandPointer p=home.gesture;
        int active=home.selected;
        if(a.wb()){
            for(Rectangle hint:a.gaps)draw(g,-2,hint,new Color(0xb2751f),false,false);
            for(int k=limit-1;k>=0;k--)if(k!=active)draw(g,k,a.regions.get(k).getBounds(),k>=n?BG:BAND,false,false);
            if(active>=0&&active<limit){
                Rectangle b=p!=null&&p.index==active&&p.moved?p.draft:a.regions.get(active).getBounds();
                draw(g,active,b,active>=n?BG:ACTIVE,true,false);
            }
        }
        if(p!=null&&p.index<0&&p.draft!=null)draw(g,-1,p.draft,p.edge==STRIP?BAND:ACTIVE,false,true);
        g.dispose();
    }
    void draw(Graphics2D g,int k,Rectangle b,Color c,boolean chosen,boolean drawing){
        if(b==null)return;
        double z=plane.scale();int x=round(plane.x0()+b.x*z),y=round(plane.y0()+b.y*z);
        int w=round(plane.x0()+(b.x+b.width)*z)-x,h=round(plane.y0()+(b.y+b.height)*z)-y;
        if(x+w<-8||y+h<-32||x>plane.surface().getWidth()+6||y>plane.surface().getHeight()+32)return;
        Analysis a=home.d.a;
        boolean bg=k>=BandEdits.count(a),suggestion=k==-2;
        // Keep the inside clear. Highlight the edges rather than painting on the signal.
        g.setColor(c);
        g.setStroke(drawing||suggestion||bg&&!chosen?
            new BasicStroke(1.6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND,1f,new float[]{5,4},0):
            new BasicStroke(chosen?2.2f:1.45f));
        BandPointer drag=home.gesture;
        boolean active=drag!=null&&drag.moved&&(chosen&&drag.index==k||drawing);
        boolean invalid=active&&drag.conflict!=null;
        if(invalid){c=new Color(0xc23932);g.setColor(c);}
        g.drawRect(x,y,w,h);
        int[] cuts=active?null:a.dividers.get(k);
        if(cuts!=null){
            g.setStroke(new BasicStroke(2.0f,BasicStroke.CAP_BUTT,BasicStroke.JOIN_ROUND,1f,new float[]{4,3},0));
            for(int at:cuts){
                int px=round(plane.x0()+at*z);
                g.setColor(WHITE);g.drawLine(px-1,y-4,px-1,y+h+4);
                g.setColor(ACTIVE);g.drawLine(px,y-4,px,y+h+4);
            }
        }
        if(chosen){
            int rad=h<14||w<19?2:3;
            g.setStroke(new BasicStroke(1.5f));
            for(int i=0;i<3;i++)for(int j=0;j<3;j++){
                if(i==1&&j==1||i==1&&w<20||j==1&&h<17)continue;
                int u=x+round(w*i*.5)-rad,v=y+round(h*j*.5)-rad;
                g.setColor(WHITE);g.fillRect(u,v,2*rad,2*rad);g.setColor(c);g.drawRect(u,v,2*rad,2*rad);
            }
        }
        if(bg&&!chosen)return;
        String name=invalid?drag.conflict:suggestion?"?":drawing||active?b.width+" × "+b.height+" px":a.regions.get(k).getName();
        if(cuts!=null)name+=" ?";
        if(name==null)return;
        g.setFont(font(12,true));FontMetrics fm=g.getFontMetrics();int tw=fm.stringWidth(name)+11,th=fm.getHeight()+3;
        if(!chosen&&!drawing&&w<tw+1)return;
        int left=x+(w-tw)/2,top=y-th-7;
        if((a.wb()&&!bg&&k>=a.p.lanes)||top<3)top=y+h+7;
        // Move the label away from a nearby background or neighbouring row.
        if(home.bg&&!bg&&k>=0){
            Rectangle back=a.regions.get(k+BandEdits.count(a)).getBounds();
            if(back.getCenterY()<b.getCenterY())top=y+h+7;
            else if(y-th-7>=1)top=y-th-7;
        }
        if(active){
            left=Math.max(1,Math.min(plane.surface().getWidth()-tw-1,left));
            top=Math.max(1,Math.min(plane.surface().getHeight()-th-1,top));
        }
        g.setColor(chosen||invalid?c:drawing?BOLD:suggestion||cuts!=null?new Color(0xffefd4):new Color(0xdcefff));
        g.fillRoundRect(left,top,tw,th,8,8);
        g.setColor(chosen||drawing?WHITE:suggestion||cuts!=null?WARN:BOLD);
        g.drawString(name,left+5,top+fm.getAscent()+1);
    }
}
