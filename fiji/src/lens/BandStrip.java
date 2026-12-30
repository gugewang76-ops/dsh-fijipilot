package lens;

import java.awt.*;
import java.awt.event.*;
import java.util.Locale;
import java.util.Map;
import javax.swing.*;
import static lens.Blue.*;

/** Unnormalised background-corrected values for the selected row. */
final class BandStrip extends JComponent {
    final BlueHome home;
    int over=-1;
    BandStrip(BlueHome h){
        home=h;setName("pilot.net");setPreferredSize(new Dimension(420,65));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        MouseAdapter m=new MouseAdapter(){
            @Override public void mouseMoved(MouseEvent e){
                over=lane(e);repaint();
                if(over<0)return;
                Analysis a=home.d.a;int k=offset(a)+over;
                Map<String,String> row=a.result.rows.get(over);
                String v=row.get((k<a.p.lanes?"target":"reference")+"Net");
                setToolTipText(a.regions.get(k).getName()+"   净灰度 "+(v==null||v.isEmpty()?"—":v)+
                    ("OK".equals(row.get("status"))?"":"   "+row.get("status")));
            }
            @Override public void mouseExited(MouseEvent e){over=-1;repaint();}
            @Override public void mousePressed(MouseEvent e){
                int at=lane(e);if(at<0||home.gesture!=null)return;
                int k=offset(home.d.a)+at;
                home.veiled=false;home.select(k);home.canvas.reveal(k);home.canvas.requestFocusInWindow();
            }
        };addMouseListener(m);addMouseMotionListener(m);
    }
    int offset(Analysis a){return Math.max(0,home.selected)%BandEdits.count(a)/a.p.lanes*a.p.lanes;}
    int lane(MouseEvent e){
        Analysis a=home.d.a;
        if(BandEdits.count(a)==0||getWidth()<2)return -1;
        return Math.max(0,Math.min(a.p.lanes-1,(int)(e.getX()*(double)a.p.lanes/getWidth())));
    }
    static String compact(double v){
        if(!Double.isFinite(v))return "—";
        if(Math.abs(v)>1e8||Math.abs(v)>0&&Math.abs(v)<.01)return String.format(Locale.ROOT,"%.2g",v);
        if(Math.abs(v)<100)return String.format(Locale.ROOT,"%.2f",v);
        return String.format(Locale.ROOT,"%,.0f",v);
    }
    @Override protected void paintComponent(Graphics source){
        Analysis a=home.d.a;
        if(BandEdits.count(a)==0||a.result.rows.size()<a.p.lanes)return;
        Graphics2D g=graphics(source);int n=a.p.lanes,base=offset(a);
        int selected=home.selected<0?-1:home.selected%n;
        double max=0;double[] v=new double[n];
        for(int i=0;i<n;i++){
            try{v[i]=Double.parseDouble(a.result.rows.get(i).get((base==0?"target":"reference")+"Net"));}
            catch(Exception ex){v[i]=Double.NaN;}
            if(Double.isFinite(v[i]))max=Math.max(max,v[i]);
        }
        int height=getHeight()-2;
        boolean valuesFit=true;
        FontMetrics measure=g.getFontMetrics(font(12,true));
        for(int i=0;i<n;i++)if(measure.stringWidth(HorizontalBands.name(i+base,n)+"   "+compact(v[i]))>getWidth()/n-9)valuesFit=false;
        for(int i=0;i<n;i++){
            int x=i*getWidth()/n,right=(i+1)*getWidth()/n,w=right-x-4;
            boolean sel=i==selected;
            if(sel||over==i){g.setColor(sel?LIGHT:WASH);g.fillRoundRect(x+1,1,w,height,12,12);}
            int cx=x+(w+2)/2;
            boolean valid=Double.isFinite(v[i])&&v[i]>0;
            int barW=Math.max(1,Math.min(46,(int)(w*.45))),barH=valid?Math.max(1,(int)Math.round(v[i]/max*Math.max(5,height-28))):2;
            g.setColor(!valid?new Color(0xe3984a):sel?ACCENT:new Color(0x7ab9f6));
            g.fillRoundRect(cx-barW/2,height-22-barH,barW,barH,Math.min(6,barW),6);
            g.setFont(font(12,sel));FontMetrics fm=g.getFontMetrics();
            String name=HorizontalBands.name(i+base,n),label=name+"   "+compact(v[i]);
            if(!valuesFit||fm.stringWidth(label)>w-5)label=name;
            if(fm.stringWidth(label)>w-1&&!sel)continue;
            g.setColor(!valid?WARN:sel?BOLD:MUTED);
            g.drawString(label,cx-fm.stringWidth(label)/2,height-6);
        }
        g.dispose();
    }
}
