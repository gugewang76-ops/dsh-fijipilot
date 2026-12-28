package lens;
import ij.gui.*;
import ij.process.*;
import java.util.*;
import java.util.List;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import static lens.Controls.*;
import static lens.Segments.check;

/** Browsing and skipping are read-only. Only explicit decisions enter the undo history. */
final class BoundaryPanel {
    final Desk d;
    final JPanel page=stack();
    final JLabel line=new JLabel("打开 IF 图，先运行核引导或密集核");
    final JTextArea status=area(3);
    final JCheckBox more=Controls.check("显示备查");
    final JCheckBox direct=Controls.check("直接对照");
    final JLabel alternative=new JLabel("原图局部",JLabel.CENTER);
    boolean compare;
    final JLabel counts=new JLabel("优先 — · 备查 —");
    final JLabel foot=new JLabel();
    final Patch before=new Patch(),after=new Patch();
    final JCheckBox overlays=Controls.check("显示标记");
    final JComboBox<String> backdrop=new JComboBox<>(ReviewCrop.VIEWS);
    boolean busy;
    private Analysis owner;
    private String experiment="",task="";
    private ShapeModel applied;
    private final ArrayList<BoundaryAdvisor.Hint> queue=new ArrayList<>();
    private final Set<BoundaryAdvisor.Hint> skipped=new HashSet<>();
    private final Deque<Decision> done=new ArrayDeque<>();
    private BoundaryAdvisor.Hint focus;
    private Roi left,right;
    private static final Color GREEN=new Color(54,226,190),GOLD=new Color(255,196,72);
    private static final class Decision{
        final Analysis.Snapshot snapshot;final BoundaryAdvisor.Hint hint;
        Decision(Analysis a,BoundaryAdvisor.Hint h){snapshot=a.history.peekLast();hint=h;}
    }
    private static final class Patch extends JPanel {
        BufferedImage im;
        Patch(){setPreferredSize(new Dimension(185,152));setBackground(new Color(17,36,43));}
        protected void paintComponent(Graphics g){
            super.paintComponent(g);if(im==null)return;
            int s=Math.min(getWidth(),getHeight());g.drawImage(im,(getWidth()-s)/2,(getHeight()-s)/2,s,s,null);
        }
    }
    BoundaryPanel(Desk owner){
        d=owner;overlays.setSelected(true);
        overlays.addActionListener(e->{if(d.a!=null)d.draw();});
        backdrop.setSelectedIndex(3);backdrop.setToolTipText(ReviewCrop.NOTE);
        backdrop.addActionListener(e->{
            try{if(valid()&&focus!=null&&pending(focus))patches();}
            catch(Exception ex){d.fail(ex);}
        });
        page.add(row(d.primary("advGo","查找边界"),d.b("advLib","选择实验"),overlays,backdrop));
        more.setToolTipText("显示把握较低、形态证据冲突或类似已拒绝位置的候选，仍需手动确认。");
        more.addActionListener(e->{
            if(!valid()||busy)return;
            if(d.work!=null&&d.work.getRoi()!=null){more.setSelected(!more.isSelected());d.say("请先处理副本上的手绘标记");return;}
            next();d.revision++;
        });
        direct.setToolTipText("本轮逐个显示备选轮廓，换图或重新查找后恢复先看原图。");
        direct.addActionListener(e->{
            if(valid()&&!busy&&focus!=null&&pending(focus)){
                try{compare=direct.isSelected();patches();update();d.draw();}
                catch(Exception ex){compare=false;direct.setSelected(false);d.fail(ex);update();}
            }
        });
        counts.setForeground(TEAL);page.add(row(counts,more,direct));
        line.setForeground(TEAL);page.add(row(line));
        JPanel pics=new JPanel(new GridLayout(1,2,4,0));pics.setMaximumSize(new Dimension(2000,164));
        pics.add(before);pics.add(after);page.add(pics);
        page.add(row(new JLabel("当前轮廓",JLabel.CENTER),alternative,d.b("advCompare","看备选")));
        status.setText("核引导、粘连核或密集核生成实例后，在这里逐处复核。选择实验可用个人经验辅助排序。");
        JScrollPane msg=new JScrollPane(status);msg.setMaximumSize(new Dimension(2000,78));page.add(msg);
        page.add(row(d.b("advYes","采用右图"),d.b("advKeep","保留原状"),d.b("advSkip","跳过"),d.b("advUndo","撤销决定")));
        page.add(row(d.b("advDraw","改画后采纳"),d.b("advDiscard","清除手绘"),d.b("advAgain","重看跳过项")));
        page.add(row(foot));
        page.add(row(d.primary("advTeach","学习本图反馈"),d.b("advBack","计数复核"),d.b("advFlow","建议流程"),d.b("advExport","导出本图")));
        JTextArea text=area(2);text.setText("先核对原图，再点「看备选」。分合方向可能有误。保留原状是反例，跳过不学习。点学习并确认才入库。");
        text.setMaximumSize(new Dimension(2000,51));page.add(text);
        d.tabs.addTab("分合建议",page);
    }
    boolean visible(){return d.tabs.getSelectedComponent()==page;}
    void reset(){compare=false;direct.setSelected(false);more.setSelected(false);owner=null;focus=null;left=right=null;queue.clear();skipped.clear();done.clear();before.im=after.im=null;before.repaint();after.repaint();}
    boolean valid(){
        return d.a!=null&&owner==d.a&&owner.result.instances!=null&&owner.p.watershed&&owner.p.splitTouching&&experiment.equals(d.library.name())
            &&applied==owner.instanceModel&&task.equals(ShapeModel.key(owner));
    }
    private boolean pending(BoundaryAdvisor.Hint h){
        return (!h.deferred||more.isSelected())&&unseen(h);
    }
    private boolean unseen(BoundaryAdvisor.Hint h){
        if(skipped.contains(h)||!h.stillFits(owner.result))return false;
        for(BoundaryAdvisor.Hint old:owner.kept)if(old.split==h.split&&old.first[0]==h.first[0]&&old.second[0]==h.second[0])return false;
        return true;
    }
    int count(boolean deferred){
        if(!valid())return 0;
        int n=0;for(BoundaryAdvisor.Hint h:queue)if(h.deferred==deferred&&unseen(h))n++;
        return n;
    }
    int remaining(){
        if(!valid())return 0;
        int n=0;for(BoundaryAdvisor.Hint h:queue)if(pending(h))n++;return n;
    }
    void update(){
        if(busy)return;
        if(owner!=null&&!valid())reset();
        backdrop.setEnabled(d.a!=null&&d.a.cellPlan!=null);
        int n=remaining(),later=count(true);
        counts.setText(owner==null?"优先 —   ·   备查 —":"优先 "+count(false)+" 处   ·   备查 "+later+" 处");
        more.setEnabled(owner!=null&&(later>0||more.isSelected()));
        if(d.a!=null){
            foot.setText("计数 "+d.a.result.rows.size()+"   ·   已改 "+d.a.instanceEdits.size()+" 次，保留 "+d.a.kept.size()+" 处，跳过 "+skipped.size()+" 处");
            if(owner==null)line.setText("请先查找边界 · 仅在本机分析");
        }
        boolean open=focus!=null&&pending(focus);
        direct.setEnabled(owner!=null);
        d.buttons.get("advSkip").setEnabled(open);
        d.buttons.get("advCompare").setEnabled(open);
        d.buttons.get("advCompare").setText(open&&compare?"看原图":"看备选");
        alternative.setText(open&&compare?"备选轮廓 · 未应用":"原图局部");
        for(String key:new String[]{"advYes","advKeep","advDraw"})d.buttons.get(key).setEnabled(open&&compare);
        d.buttons.get("advUndo").setEnabled(owner!=null&&!done.isEmpty()&&done.peekLast().snapshot==owner.history.peekLast());
        d.buttons.get("advAgain").setEnabled(!skipped.isEmpty());
        if(!open){
            focus=null;left=right=null;before.im=after.im=null;before.repaint();after.repaint();
            if(owner!=null){
                if(n==0&&later>0){
                    line.setText("优先项已看完 · 还可检查 "+later+" 处");
                    status.setText("勾选「显示备查」查看低把握的位置。每轮最多显示 24 处，不会涵盖所有漏检。可以直接在计数复核里手工校正。");
                    return;
                }
                line.setText(n==0?"没有其他待确认建议":"请重新查找边界");
                status.setText(n==0?"仍请核对未标记区域。可返回计数复核自由修订，或确认学习本图的有效反馈。":"原建议位置已修改，请重扫。");
            }else status.setText("先运行核引导、粘连核或密集核。选择实验后可以结合已保存的经验查找边界。");
        }else{
            if(!compare){
                line.setText((focus.deferred?"备查":"优先")+" · 核对边界 ("+focus.x+", "+focus.y+") · 当前 "+owner.result.rows.size()+" 个");
                status.setText((owner.cellPlan!=null&&backdrop.getSelectedIndex()==3?"核紫 · 胞质绿 · 显示已拉伸\n":"")
                    +"先比较左图轮廓和右图原始信号。此处值得核对，分合方向尚不确定。点「看备选」对照另一种分法，或跳过此处。");
                status.setCaretPosition(0);return;
            }
            line.setText((focus.cue==null?"":focus.deferred?"备查  ":"优先  ")+focus.title()+"   ·   "+owner.result.rows.size()+" → "+(owner.result.rows.size()+(focus.split?1:-1)));
            status.setText((owner.cellPlan!=null&&backdrop.getSelectedIndex()==3?"核紫 · 胞质绿 · 局部拉伸，仅供判读\n":"")+(focus.prompt.isEmpty()?"":focus.prompt+"\n")+focus.reason+"\n"+(focus.split?"金色和青色为拟分开的两部分。可画线代替分界，或多点选中两个中心，点「改画后采纳」预览双点试分。":"青色与金色为相邻对象。要调整范围，在副本多点选中待合并的对象。"));status.setCaretPosition(0);
        }
    }
    void paint(Overlay marks){
        if(!visible()||!valid()||!overlays.isSelected()||focus==null||!pending(focus))return;
        for(Roi r:new Roi[]{left,right})if(r!=null)marks.add((Roi)r.clone());
        marks.selectable(false);marks.setDraggable(false);
    }
    private Roi contour(int[] pix,Color color,Rectangle bounds){
        Segments seg=new Segments(bounds.width,bounds.height);BitSet set=new BitSet();
        for(int p:pix)set.set((p/focus.w-bounds.y)*bounds.width+p%focus.w-bounds.x);
        Roi r=seg.contour(set);Rectangle xy=r.getBounds();r.setLocation(xy.x+bounds.x,xy.y+bounds.y);
        r.setStrokeColor(color);r.setStrokeWidth(2.2);
        r.setFillColor(new Color(color.getRed(),color.getGreen(),color.getBlue(),54));return r;
    }
    private void patches(){
        int w=focus.w,h=focus.h;
        Rectangle box=new Rectangle(focus.x,focus.y,1,1);
        for(int[] part:new int[][]{focus.first,focus.second})for(int j:part)box.add(j%w,j/w);
        box.grow(3,3);box=box.intersection(new Rectangle(w,h));
        if(!compare&&focus.split){
            int[] union=Arrays.copyOf(focus.first,focus.first.length+focus.second.length);
            System.arraycopy(focus.second,0,union,focus.first.length,focus.second.length);
            left=contour(union,GREEN,box);right=null;
        }else{
            left=contour(focus.first,GREEN,box);right=contour(focus.second,GOLD,box);
        }
        ReviewUI.reveal(d.work,new Roi(box.x,box.y,box.width,box.height));
        int side=Math.max(38,Math.min(1024,Math.max(box.width,box.height)+10));
        int x0=box.x+(box.width-side)/2,y0=box.y+(box.height-side)/2;
        ReviewCrop crop=new ReviewCrop(owner,x0,y0,side);
        int mode=owner.cellPlan==null?0:backdrop.getSelectedIndex();
        int[] obj=new int[side*side];
        int label=1;
        for(int[] part:new int[][]{focus.first,focus.second}){
            for(int i:part){int x=i%w-x0,y=i/w-y0;if(x>=0&&y>=0&&x<side&&y<side)obj[y*side+x]=label;}label++;
        }
        for(Patch patch:new Patch[]{before,after}){
            boolean separate=focus.split==(patch==after);
            BufferedImage img=new BufferedImage(side,side,BufferedImage.TYPE_INT_RGB);
            for(int i=0;i<obj.length;i++){
                int cx=i%side,cy=i/side,x=cx+x0,y=cy+y0;
                if(x<0||y<0||x>=w||y>=h)continue;
                int shade=crop.rgb(mode,x,y);
                if(obj[i]>0&&(patch==before||compare)){
                    boolean edge=cx==0||cy==0||cx+1==side||cy+1==side;
                    if(!edge)for(int q:new int[]{i-1,i+1,i-side,i+side})
                        if(obj[q]==0||separate&&obj[q]!=obj[i])edge=true;
                    Color c=obj[i]==2&&separate?GOLD:GREEN;
                    if(edge)shade=c.getRGB();
                    else if(mode!=3){int v=shade&255;shade=((v*4+c.getRed())/5<<16)|((v*4+c.getGreen())/5<<8)|(v*4+c.getBlue())/5;}
                }
                img.setRGB(cx,cy,shade);
            }
            patch.im=img;patch.repaint();
        }
    }
    void recordPointDecision(Analysis a,BoundaryAdvisor.Hint q){
        if(!valid()||a!=owner)return;
        if(done.size()==30)done.removeFirst();
        done.addLast(new Decision(a,q));
    }
    private void next(){
        compare=direct.isSelected();
        focus=null;
        for(BoundaryAdvisor.Hint h:queue)if(pending(h)){focus=h;break;}
        if(focus!=null)patches();
        d.hidden=false;update();d.draw();
    }
    private void ready(){
        d.ready();check(!d.a.wb()&&d.a.result.instances!=null&&d.vision.draft==null,"请先完成实例分割、采纳待处理候选");
        check(!d.dirty()&&d.nativeLevels().equals(d.lastNative),"请先采纳参数或阈值修改");
    }
    private void scan()throws Exception{
        ready();d.noEdits();Analysis current=d.a;
        String profile=d.library.name(),kind=ShapeModel.key(current);
        byte[] bytes=profile.isEmpty()?null:d.library.read(kind);
        if(current.instanceModel!=null)bytes=current.instanceModel.data;
        final byte[] model=bytes;
        final int revision=d.revision;
        d.tabs.setSelectedComponent(page);reset();busy=true;
        line.setText("正在查找可疑边界…");status.setText("未修改实例图。正在比较形状和接触信号。");
        d.say("正在生成复核建议");d.draw();
        new SwingWorker<List<BoundaryAdvisor.Hint>,Void>(){
            protected List<BoundaryAdvisor.Hint> doInBackground()throws Exception{return BoundaryAdvisor.review(current,model);}
            protected void done(){
                busy=false;
                try{
                    if(!d.isDisplayable())return;
                    List<BoundaryAdvisor.Hint> rows=get();
                    check(d.a==current&&d.revision==revision&&profile.equals(d.library.name()),"图像或实验已切换，请重新查找");
                    ready();d.noEdits();
                    owner=current;task=kind;experiment=profile;applied=owner.instanceModel;queue.addAll(rows);
                    next();d.revision++;d.say("优先 "+count(false)+" 处，备查 "+count(true)+" 处 · 计数未变");
                }catch(Exception e){reset();update();d.fail(e.getCause()==null?e:e.getCause());}
            }
        }.execute();
    }
    void restore(Analysis a){
        reset();owner=a;task=ShapeModel.key(a);experiment=d.library.name();applied=a.instanceModel;
        queue.addAll(a.advisory);a.advisory=null;d.tabs.setSelectedComponent(page);next();
    }
    void action(String op)throws Exception{
        if(op.equals("advFlow")){
            ready();d.noEdits();
            check(!d.batch.active&&!d.flow.recording&&!d.recording&&(d.a.instanceModel==null||d.a.instanceModel.ordering),"请在没有整图模型预览的实例上操作，并先结束录制或批次");
            if(d.flow.size()>0&&!d.yes("将用当前设置生成停下对照边界的流程，替换现有步骤列表。继续？"))return;
            Workflow f=Workflow.start(d.a);
            while(!f.steps.isEmpty()&&"CHECK".equals(f.steps.get(f.steps.size()-1).key))f.steps.remove(f.steps.size()-1);
            String key=ShapeModel.key(d.a);
            boolean frozen=d.a.instanceModel!=null&&d.a.instanceModel.ordering;
            PersonalLibrary.Entry r=frozen||d.library.name().isEmpty()?null:d.library.current(key);
            f.add(r==null?"TRIAGE":"TRIAGE "+key+" "+r.version+" "+Base64.getEncoder().encodeToString(r.data));
            f.add("MEASURE");f.validate();
            d.flow.plan=f;d.flow.run=null;d.flow.render(f.steps.size()-2);d.tabs.setSelectedComponent(d.flow.page);
            d.flow.note.setText((frozen?"只按经验排序 "+d.a.instanceModel.version.substring(0,8):r==null?"内置模型复核":"冻结当前实验建议版本 "+r.version.substring(0,8))+"。换图重算后停下复核。点「另存流程」保存。");return;
        }
        if(op.equals("advLib")){d.personal.action("labOpen");return;}
        if(op.equals("advBack")){d.tabs.setSelectedComponent(d.inspector.page);return;}
        if(op.equals("advExport")){d.action("export");return;}
        if(op.equals("advTeach")){d.personal.action("labLearnQC");return;}
        if(op.equals("advGo")||op.equals("advScan")||op.equals("advPersonal")){scan();return;}
        ready();
        if(op.equals("advDiscard")){d.work.deleteRoi();d.selectedBefore="";d.say("已清除活动手绘");return;}
        check(valid(),"请先查找边界");
        Analysis a=owner;boolean draw=op.equals("advDraw");
        if(op.equals("advCompare")){
            check(focus!=null&&pending(focus),"没有可对照的边界");
            compare=!compare;if(!compare)direct.setSelected(false);
            try{patches();}catch(RuntimeException error){compare=false;direct.setSelected(false);throw error;}
            finally{update();d.draw();}
            return;
        }
        if(!draw)check(d.work.getRoi()==null,"有手绘选区，请点改画后采纳或清除手绘");
        if(op.equals("advAgain")){skipped.clear();next();d.revision++;return;}
        if(op.equals("advUndo")){
            check(!done.isEmpty()&&done.peekLast().snapshot==a.history.peekLast(),"最近的操作已变更，请在分析页撤销");
            a.undo();done.removeLast();d.refresh();next();d.say("已撤销本图决定，已入库模型需单独回退");return;
        }
        check(focus!=null&&pending(focus),"当前没有待处理建议");
        if(op.equals("advSkip")){a.events.add("跳过 · "+focus.title()+" · ("+focus.x+","+focus.y+") · 本次未学习");skipped.add(focus);next();d.revision++;d.say("已跳过，不作为反例");return;}
        check(compare,"请先点「看备选」，对照原图和两种轮廓后再决定");
        if(draw){
            if(focus.split&&d.work.getRoi() instanceof ij.gui.PointRoi){
                d.inspector.startPoint(true,focus);return;
            }
            a.adjust(focus,d.work.getRoi());d.work.deleteRoi();d.selectedBefore="";
        }else if(op.equals("advKeep"))a.keep(focus);
        else if(op.equals("advYes"))focus.accept(a);
        else throw new IllegalArgumentException("未知复核操作");
        if(a.editExperiment.isEmpty())a.editExperiment=experiment;
        if(done.size()==30)done.removeFirst();
        done.addLast(new Decision(a,focus));
        if(d.flow.recording&&d.flow.owner==a&&d.flow.size()<Workflow.LIMIT-1){d.flow.append("CHECK");d.flow.render(d.flow.size()-1);}
        d.refresh();next();d.say("当前 "+a.result.rows.size()+" 个，决定仅用于本图，点学习才会入库");
    }
}
