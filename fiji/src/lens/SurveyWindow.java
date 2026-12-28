package lens;

import ij.gui.PointRoi;
import ij.process.ImageProcessor;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import static lens.Segments.check;

/** A local visual survey, separate from accepting an object or learning. */
final class SurveyWindow extends JDialog {
    final FieldSurvey s;
    final Desk desk;
    final Analysis a;
    final Result result;
    final JLabel status=new JLabel(),tip=new JLabel();
    final Board clean=new Board(false),outlined=new Board(true);
    final JButton accept=new JButton("已核，下一块"),next=new JButton("下个待核"),back=new JButton("上块"),
        forward=new JButton("下块"),locate=new JButton("送到工作图"),restore=new JButton("重置本块");
    final Chart chart=new Chart();
    final JButton verify=new JButton("核定此对象"),unchecked=new JButton("下个未核定");
    final JLabel progress=new JLabel();
    int cursorId;
    final JComboBox<String> channel;
    Rectangle area,box;
    BufferedImage raw,overlay;
    Point pick,send;
    SurveyWindow(Desk d){
        super(d,"像析 · 逐块查漏",true);
        desk=d;a=d.a;result=a.result;
        if(a.survey==null||!a.survey.matches(a))a.survey=new FieldSurvey(a);
        s=a.survey;s.synchronize(a);
        channel=new JComboBox<>(a.cellPlan==null?new String[]{"测量通道"}:ReviewCrop.VIEWS);
        channel.setSelectedIndex(s.view);
        int width=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width;
        int height=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height;
        int side=Math.max(220,Math.min(490,Math.min((width-84)/2,height-344)));
        JPanel content=new JPanel(new BorderLayout(8,6));
        content.setBorder(BorderFactory.createEmptyBorder(10,12,12,12));
        JPanel header=new JPanel(new BorderLayout());
        JPanel info=new JPanel(new GridLayout(2,1,1,3));info.add(status);info.add(new JLabel("左为原图，右为当前轮廓。白框内为本块，框外为相邻区域。"));
        header.add(info,BorderLayout.CENTER);header.add(channel,BorderLayout.EAST);content.add(header,BorderLayout.NORTH);
        JPanel pictures=new JPanel(new GridLayout(1,2,6,0));
        for(Board image:new Board[]{clean,outlined}){image.setPreferredSize(new Dimension(side,side));pictures.add(image);}
        content.add(pictures,BorderLayout.CENTER);
        JPanel foot=new JPanel();foot.setLayout(new BoxLayout(foot,BoxLayout.Y_AXIS));
        JPanel navigation=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));chart.setPreferredSize(new Dimension(96,60));navigation.add(chart);
        JPanel actions=new JPanel(new GridLayout(2,1,2,2));
        actions.add(line(back,forward,next,restore));actions.add(line(accept,locate,button("关闭",this::dispose)));
        navigation.add(actions);foot.add(navigation);
        JPanel confirm=line(verify,unchecked);confirm.add(progress);foot.add(confirm);
        verify.setToolTipText("只核定选中的完整编号。青色为已核定，可另存为子集。核定不会改变计数或学习。");
        unchecked.setToolTipText("按编号查看下一处未核定对象。仅定位，不会采纳或训练。");
        unchecked.addActionListener(e->{
            if(!valid())return;
            int current=s.checks.at(result,pick);
            Point seen=s.checks.next(result,current==0?cursorId:current);
            if(seen==null)return;
            cursorId=s.checks.at(result,seen);
            s.position=s.at(seen.x,seen.y);render();pick=seen;updatePick();
        });
        verify.addActionListener(e->{
            if(!valid())return;
            int id=s.checks.at(result,pick);if(id<=0)return;
            cursorId=id;s.checks.toggle(result,id);render();
            tip.setText((s.checks.contains(id)?"已核定 #":"已取消核定 #")+id+"。主表保留全部对象。核定子集单独导出。");
        });
        JPanel notes=new JPanel(new GridLayout(0,1,1,3));notes.add(tip);
        notes.add(new JLabel("左下方格可跳转。绿为已看，橙为改后待核，灰为待看。查看整块不会核定其中的对象。"));
        notes.add(new JLabel("各块独立拉伸。点轮廓内部可单独核定或送到工作图修正。核定不改原计数，不参与学习。"));
        foot.add(notes);content.add(foot,BorderLayout.SOUTH);
        next.addActionListener(e->{s.advance(true);render();});
        forward.addActionListener(e->{s.advance(false);render();});
        back.addActionListener(e->{s.position=(s.position+s.total-1)%s.total;render();});
        channel.addActionListener(e->{s.view=channel.getSelectedIndex();updatePick();});
        restore.addActionListener(e->{s.mark(false);render();});
        locate.addActionListener(e->{if(valid()&&pick!=null){send=pick;dispose();}});
        accept.addActionListener(e->{
            if(!valid()||pick!=null)return;
            s.mark(true);s.advance(true);render();
        });
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JScrollPane scroll=new JScrollPane(content);scroll.setBorder(null);setContentPane(scroll);
        render();pack();setSize(Math.min(width-16,getWidth()+10),Math.min(height-12,getHeight()+4));setLocationRelativeTo(d);
    }
    private JButton button(String label,Runnable fn){JButton b=new JButton(label);b.addActionListener(e->fn.run());return b;}
    private JPanel line(JButton... buttons){
        JPanel row=new JPanel(new FlowLayout(FlowLayout.LEFT,4,1));for(JButton b:buttons)row.add(b);return row;
    }
    private boolean valid(){
        if(desk.a!=a||a.result!=result||a.survey!=s||!s.matches(a)||desk.work==null||desk.work.getWindow()==null){
            desk.say("图像或分析已经变动，请重新查看");dispose();return false;
        }
        return true;
    }
    void render(){
        pick=null;area=s.core(s.position);
        int k=s.position;
        status.setText("第 "+(k+1)+" / "+s.total+" 块 · "+s.label(k)+" · "+s.summary()+" · 提示 "+s.alerts[k]+" 处，含漏检候选 "+s.missed[k]);
        restore.setEnabled(s.status[k]==FieldSurvey.SEEN);
        back.setEnabled(s.total>1);forward.setEnabled(s.total>1);next.setEnabled(s.remaining()>0);
        updatePick();
    }
    void updatePick(){
        int selectedId=s.checks.at(result,pick);
        box=s.crop(s.position);
        boolean clipped=false;
        if(selectedId>0){
            Rectangle span=s.checks.bounds(result,selectedId);
            clipped=span.x==0||span.y==0||span.x+span.width==s.width||span.y+span.height==s.height;
            span.grow(5,5);
            if(!box.contains(span)){
                Rectangle combined=box.union(span);
                int wide=Math.max(combined.width,combined.height);
                box=new Rectangle(combined.x-(wide-combined.width)/2,combined.y-(wide-combined.height)/2,wide,wide);
            }
        }
        showRegion(selectedId);
        boolean selected=pick!=null;
        tip.setText(selected?"已选 x="+pick.x+"，y="+pick.y+"。再次单击同一点取消，换块放弃此点。":
            s.remaining()==0?"所有块已查看。请处理未决疑点，再按需导出。":"没有提示的位置也请核对。核完本块再点「已核，下一块」。");
        accept.setEnabled(!selected&&s.status[s.position]!=FieldSurvey.SEEN);locate.setEnabled(selected);
        int id=s.checks.at(result,pick),done=s.checks.count();
        verify.setEnabled(id>0);
        verify.setText(id<=0?"核定此对象":(s.checks.contains(id)?"取消核定 #":"核定 #")+id);
        progress.setText("青色 · 已核定 "+done+" / "+result.rows.size()+" 个");
        unchecked.setEnabled(done<result.rows.size());
        if(id>0){
            java.util.Map<String,String> row=result.rows.get(id-1);
            String value=row.get("mean");
            tip.setText("#"+id+" · "+row.get("pixels")+" px² · 均值 "+Desk.num(Double.parseDouble(value))+" · 积分 "+row.get("rawSum")+(clipped?"。触及原图边缘，请检查截断。":"。选中轮廓为紫色。"));
        }
        chart.repaint();clean.repaint();outlined.repaint();
    }
    // Include an entire selected label, even across block edges.
    // Resampling caps the display allocation. Measurements stay at full size.
    void showRegion(int selected){
        int side=Math.min(768,box.width);
        ReviewCrop region=new ReviewCrop(a,box.x,box.y,box.width);
        raw=new BufferedImage(side,side,BufferedImage.TYPE_INT_RGB);
        overlay=new BufferedImage(side,side,BufferedImage.TYPE_INT_RGB);
        ImageProcessor ids=result.instances.getProcessor();
        for(int v=0;v<side;v++)for(int u=0;u<side;u++){
            int x=box.x+(int)((u+.5)*box.width/side),y=box.y+(int)((v+.5)*box.width/side);
            int rgb=region.rgb(s.view,x,y);
            raw.setRGB(u,v,rgb);
            if(s.at(x,y)>=0){
                int id=(int)ids.getf(x,y);
                if(FieldSurvey.edge(ids,x,y))rgb=id==selected?0xe277ff:s.checks.contains(id)?0x24ffe1:0xffd738;
                else if(id>0&&id==selected)rgb=((rgb&0xfefefe)>>>1)+0x54156b;
            }
            overlay.setRGB(u,v,rgb);
        }
    }
    final class Board extends JPanel {
        final boolean show;
        Board(boolean outline){
            show=outline;setBackground(Color.BLACK);setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
            addMouseListener(new MouseAdapter(){
                public void mouseClicked(MouseEvent e){
                    int n=Math.min(getWidth(),getHeight()),u=e.getX()-(getWidth()-n)/2,v=e.getY()-(getHeight()-n)/2;
                    if(u<0||v<0||u>=n||v>=n)return;
                    Point p=new Point(box.x+(int)((u+.5)*box.width/n),box.y+(int)((v+.5)*box.height/n));
                    if(s.at(p.x,p.y)<0)return;
                    pick=p.equals(pick)?null:p;
                    if(pick!=null&&s.checks.at(result,pick)>0)cursorId=s.checks.at(result,pick);
                    updatePick();
                }
            });
        }
        protected void paintComponent(Graphics g){
            super.paintComponent(g);if(raw==null)return;
            int n=Math.min(getWidth(),getHeight()),u=(getWidth()-n)/2,v=(getHeight()-n)/2;
            double factor=(double)n/box.width;
            g.drawImage(show?overlay:raw,u,v,n,n,null);
            g.setColor(new Color(255,255,255,182));
            g.drawRect(u+(int)((area.x-box.x)*factor)-1,v+(int)((area.y-box.y)*factor)-1,
                (int)Math.ceil(area.width*factor)+1,(int)Math.ceil(area.height*factor)+1);
            if(pick!=null){
                int x=u+(int)((pick.x-box.x+.5)*factor),y=v+(int)((pick.y-box.y+.5)*factor);
                g.setColor(Color.CYAN);g.drawOval(x-7,y-7,14,14);g.drawOval(x-8,y-8,16,16);
            }
        }
    }
    final class Chart extends JPanel {
        Chart(){
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter(){
                public void mouseClicked(MouseEvent e){
                    if(!contains(e.getPoint()))return;
                    int col=e.getX()*s.columns/getWidth(),row=e.getY()*s.rows/getHeight();
                    s.position=row*s.columns+col;render();
                }
            });
        }
        protected void paintComponent(Graphics g){
            super.paintComponent(g);if(s==null)return;
            int cw=getWidth(),ch=getHeight();
            for(int i=0;i<s.total;i++){
                int x=i%s.columns,y=i/s.columns;
                int u=x*cw/s.columns,v=y*ch/s.rows,ww=Math.max(1,(x+1)*cw/s.columns-u-1),hh=Math.max(1,(y+1)*ch/s.rows-v-1);
                g.setColor(new Color(s.status[i]==FieldSurvey.SEEN?0x27866f:s.status[i]==FieldSurvey.CHANGED?0xe89045:0xcdd8dd));
                g.fillRect(u,v,ww,hh);
                if(s.position==i){g.setColor(Color.BLACK);g.drawRect(u,v,ww-1,hh-1);}
            }
        }
    }
    static void open(ReviewUI ui){
        Desk d=ui.d;
        check(!ui.busy&&ui.preview==null&&d.work.getRoi()==null,"请先完成或清除当前副本选区");
        SurveyWindow f=new SurveyWindow(d);
        f.setVisible(true);
        if(d.a!=f.a||d.a.result!=f.result||d.a.survey!=f.s)return;
        ui.update();d.ready();
        if(f.send!=null){
            check(d.work.getRoi()==null&&!d.dirty()&&d.lastNative.equals(d.nativeLevels()),"请先处理图中现有选区或参数");
            PointRoi target=new PointRoi(f.send.x,f.send.y);
            ui.focus=-1;ui.mark.setSelected(true);
            d.hidden=false;d.work.setRoi(target);d.work.setHideOverlay(false);
            ui.update();d.draw();ReviewUI.reveal(d.work,target);d.work.getWindow().toFront();
            d.say("已送到工作图。可点选预览或重画。未改变计数。");
        }else d.say(f.s.summary()+" · 单独核定 "+f.s.checks.count()+" 个，不改变计数或模型");
        d.revision++;
    }
}
