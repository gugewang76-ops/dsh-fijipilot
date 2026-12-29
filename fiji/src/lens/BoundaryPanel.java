package lens;
import ij.gui.*;
import ij.process.*;
import java.util.*;
import java.util.List;
import java.awt.*;
import static lens.BoundaryCrops.*;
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
    final CardLayout choices=new CardLayout();
    final JPanel branches=new JPanel(choices);
    final Patch before=new Patch(),after=new Patch();
    final JCheckBox overlays=Controls.check("显示标记");
    final JComboBox<String> backdrop=new JComboBox<>(ReviewCrop.VIEWS);
    boolean busy,cross,switchingView;
    private Analysis owner;
    private String experiment="",task="";
    private ShapeModel applied;
    private final ArrayList<BoundaryAdvisor.Hint> queue=new ArrayList<>();
    private final Set<BoundaryAdvisor.Hint> skipped=new HashSet<>();
    private final Deque<Decision> done=new ArrayDeque<>();
    private BoundaryAdvisor.Hint focus;
    private Roi left,right;
    private static final class Decision{
        final Analysis.Snapshot snapshot;final BoundaryAdvisor.Hint hint;
        Decision(Analysis a,BoundaryAdvisor.Hint h){snapshot=a.history.peekLast();hint=h;}
    }
    BoundaryPanel(Desk owner){
        d=owner;overlays.setSelected(true);
        overlays.addActionListener(e->{if(d.a!=null)d.draw();});
        backdrop.setSelectedIndex(3);backdrop.setToolTipText(ReviewCrop.NOTE);
        backdrop.addActionListener(e->{
            if(switchingView)return;
            try{if(valid()&&focus!=null&&pending(focus)){patches();update();}}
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
                try{compare=direct.isSelected()&&!needsExplicitPreview();patches();update();d.draw();}
                catch(Exception ex){compare=false;direct.setSelected(false);d.fail(ex);update();}
            }
        });
        counts.setForeground(TEAL);page.add(row(counts,more,direct));
        JButton nuclear=d.b("advNuc","对照两种核分割");
        nuclear.setToolTipText("仅核时比较密集小核与切片亮核。优先提示部分合并分歧，拆分只列备查。不会直接改动。");
        JButton ledger=d.b("advOrder","复核清单与排序依据");
        ledger.setToolTipText("查看原图、现有轮廓与个人排序，可筛选分合依据有限的位置。这里只浏览，不产生反馈。");
        ledger.setEnabled(false);branches.setOpaque(false);
        branches.add(nuclear,"nuclear");branches.add(ledger,"order");branches.add(new JPanel(),"none");
        choices.show(branches,"none");page.add(row(branches));
        line.setForeground(TEAL);page.add(row(line));
        JPanel pics=new JPanel(new GridLayout(1,2,4,0));pics.setMaximumSize(new Dimension(2000,164));
        pics.add(before);pics.add(after);page.add(pics);
        page.add(row(new JLabel("当前轮廓",JLabel.CENTER),alternative,d.b("advCompare","看备选"),d.b("advValues","对照读数")));
        d.buttons.get("advValues").setToolTipText("查看整细胞分合前后，测量通道的面积、原始积分与均值。只读，不应用。");
        status.setText("核引导、粘连核或密集核生成实例后，在这里逐处复核。选择实验可用个人经验辅助排序。");
        JScrollPane msg=new JScrollPane(status);msg.setMaximumSize(new Dimension(2000,78));page.add(msg);
        page.add(row(d.b("advYes","采用右图"),d.b("advKeep","保留原状"),d.b("advSkip","跳过"),d.b("advUndo","撤销决定")));
        page.add(row(d.b("advDraw","改画后采纳"),d.b("advDiscard","清除手绘"),d.b("advAgain","重看跳过项")));
        page.add(row(foot));
        page.add(row(d.primary("advTeach","学习本图反馈"),d.b("advBack","计数复核"),d.b("advFlow","建议流程"),d.b("advExport","导出本图")));
        JTextArea text=area(2);text.setText("先核对原图。有备选时可点开对照。保留原状是反例，跳过不学习。确认学习后才入库。未标记处也须核实。");
        text.setMaximumSize(new Dimension(2000,51));page.add(text);
        d.tabs.addTab("分合建议",page);
    }
    boolean visible(){return d.tabs.getSelectedComponent()==page;}
    void reset(){cross=false;compare=false;direct.setSelected(false);more.setSelected(false);owner=null;focus=null;left=right=null;queue.clear();skipped.clear();done.clear();before.im=after.im=null;before.repaint();after.repaint();}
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
    void evidenceTotals(java.util.Map<String,Object> status){
        if(!valid()||busy)return;
        int checked=0,limited=0;
        for(BoundaryAdvisor.Hint q:queue)if(q.guardAvailable&&unseen(q)){
            checked++;if(q.limitedEvidence)limited++;
        }
        if(checked>0){
            status.put("evidenceChecked",checked);
            status.put("evidenceLimited",limited);
        }
    }
    int remaining(){
        if(!valid())return 0;
        int n=0;for(BoundaryAdvisor.Hint h:queue)if(pending(h))n++;return n;
    }
    private void views(){
        String[] names=ReviewCrop.views(d.a);
        boolean small=d.a!=null&&d.a.cellPlan!=null&&d.a.cellPlan.compact;
        if(!names[2].equals(backdrop.getItemAt(2))){
            switchingView=true;
            try{
                int mode=backdrop.getSelectedIndex();
                backdrop.setModel(new DefaultComboBoxModel<String>(names));
                backdrop.setSelectedIndex(mode<0?3:mode);
            }finally{switchingView=false;}
        }
        backdrop.setToolTipText(d.a!=null&&d.a.cellPlan!=null&&d.a.cellPlan.membrane?"紫为膜，绿为测量。黄线为当前轮廓，显示已拉伸。":small?"局部拉伸。核与测量通道可以相同。黄线标记邻近核，不能据此推断胞质边界。":ReviewCrop.NOTE);
    }
    private String legend(){
        if(owner.cellPlan==null)return "";
        int mode=backdrop.getSelectedIndex();
        if(owner.cellPlan.membrane)return (mode==2?"黄线为细胞轮廓":owner.cellPlan.nucleus==owner.p.channel?"膜与测量为同一通道":mode==3?"膜紫 · 测量绿":mode==1?"膜通道":"测量通道")+" · 局部拉伸，仅供判读\n";
        if(!owner.cellPlan.compact)return mode==3?"核紫 · 胞质绿 · 局部拉伸，仅供判读\n":"";
        if(mode==2)return "测量及邻核轮廓 · 黄色为邻核 · 显示已拉伸\n";
        if(owner.cellPlan.nucleus==owner.p.channel)return "核与测量为同一通道 · 局部显示已拉伸\n";
        return (mode==3?"核紫 · 测量绿":mode==1?"核通道":"测量通道")+" · 局部显示已拉伸\n";
    }
    void update(){
        if(busy)return;
        views();
        if(owner!=null&&!valid())reset();
        backdrop.setEnabled(d.a!=null&&d.a.cellPlan!=null);
        JButton nuclear=d.buttons.get("advNuc");
        boolean narrow=d.a!=null&&d.a.cellPlan!=null&&d.a.cellPlan.compact;
        boolean mosaic=MosaicPairs.current(d.a),scales=ScaleContacts.active(d.a);
        boolean hasOrder=owner!=null&&owner.cellPlan!=null&&!queue.isEmpty();
        JButton ledger=d.buttons.get("advOrder");
        choices.show(branches,narrow?"nuclear":hasOrder?"order":"none");
        ledger.setEnabled(hasOrder&&!narrow);
        if(hasOrder){
            int changed=VisitOrder.changes(queue);
            int limited=0;
            for(BoundaryAdvisor.Hint q:queue)if(q.limitedEvidence&&unseen(q))limited++;
            ledger.setText((queue.get(0).place==null?"复核清单与局部对照":"复核清单与排序依据")+(changed==0?"":" · "+changed+" 处调整")+(limited>0?" · 依据有限 "+limited+" 处":""));
        }
        nuclear.setEnabled(NuclearPairs.supported(d.a));
        nuclear.setText(scales?(nuclear.isEnabled()?cross?"重查尺度分歧":"核对尺度分歧":"当前图幅或分合状态不适用"):cross?"重查核分歧":nuclear.isEnabled()?mosaic?"核对中心分歧":"对照两种核分割":"对照仅适用于未外扩的核");
        nuclear.setToolTipText(scales?"仅核范围，短边至少 95 px，放大后不超过 8388608 px。用同一 DAPI 平面比较 67% 与 150% 两种尺度并检查两侧。原始信号不变，可能耗时。仅在未应用整图分合时可用。":mosaic?"改变同一 DAPI 模型的核中心判定，筛选会改变分合的区域，仅供备查。请勾选「显示备查」逐处查看。":"仅核时比较密集小核与切片亮核。优先提示部分合并分歧，拆分只列备查。不会直接改动。");
        d.buttons.get("advFlow").setText(cross?"核对照流程":"建议流程");
        int n=remaining(),later=count(true);
        counts.setText(owner==null?"优先 —   ·   备查 —":"优先 "+count(false)+" 处   ·   备查 "+later+" 处");
        more.setEnabled(owner!=null&&(later>0||more.isSelected()));
        if(d.a!=null){
            foot.setText("计数 "+d.a.result.rows.size()+"   ·   已改 "+d.a.instanceEdits.size()+" 次，保留 "+d.a.kept.size()+" 处，跳过 "+skipped.size()+" 处");
            if(owner==null)line.setText("请先查找边界 · 仅在本机分析");
        }
        boolean open=focus!=null&&pending(focus);
        boolean manual=open&&focus.locationOnly();
        boolean marker=manual&&focus.viewScale>0;
        direct.setEnabled(owner!=null&&!needsExplicitPreview());
        direct.setToolTipText(manual?"仅提示位置，请先看原图。模拟结果可能更差，不能直接套用。":focus!=null&&focus.limitedEvidence?"备选依据有限。这里暂停直接对照，请先看原图，点「看备选」只预览这一处。":needsExplicitPreview()?"核分歧中的拆分容易误判，逐处点「看备选」。":"本轮逐个显示备选轮廓，换图或重新查找后恢复先看原图。");
        d.buttons.get("advSkip").setEnabled(open);
        d.buttons.get("advCompare").setEnabled(open&&!marker);
        d.buttons.get("advCompare").setText(marker?"仅提示位置":open&&compare?"看原图":manual?"看模拟":"看备选");
        alternative.setText(open&&compare?(manual?"模拟 · 不可套用":"备选 · 未应用"):"原图局部");
        d.buttons.get("advValues").setEnabled(open&&compare&&!busy&&BoundaryReadout.available(owner));
        d.buttons.get("advValues").setVisible(BoundaryReadout.available(owner));
        d.buttons.get("advYes").setEnabled(open&&compare&&!manual);
        d.buttons.get("advYes").setVisible(!manual);
        d.buttons.get("advDraw").setText(marker&&!focus.split?"合并选中两核":manual?"使用手绘或选点":"改画后采纳");
        for(String key:new String[]{"advKeep","advDraw"})d.buttons.get(key).setEnabled(open&&(compare||manual));
        d.buttons.get("advUndo").setEnabled(owner!=null&&!done.isEmpty()&&done.peekLast().snapshot==owner.history.peekLast());
        d.buttons.get("advAgain").setEnabled(!skipped.isEmpty());
        boolean limited=open&&focus.limitedEvidence;
        line.setForeground(limited?new Color(147,74,11):TEAL);
        if(!open){
            focus=null;left=right=null;before.im=after.im=null;before.repaint();after.repaint();
            if(owner!=null){
                if(n==0&&later>0){
                    if(cross&&scales){
                        line.setText("尺度分歧 · 备查 "+later+" 处");
                        status.setText("勾选「显示备查」逐处看原图。修改时请选点或手绘。每轮最多 24 处，仍请检查未标记的核。");
                        return;
                    }
                    if(ScaleOrder.grouped(owner)){
                        line.setText("仅提示位置 · 备查 "+later+" 处");
                        status.setText("此模型的分合模拟可能让结果变差。勾选「显示备查」，先看原图。确认需要修改时，请手动划分或合并。");
                        return;
                    }
                    line.setText(cross&&mosaic?"核中心分歧 · 备查 "+later+" 处":"优先项已看完 · 还可检查 "+later+" 处");
                    status.setText((cross?mosaic?"同一模型的中心判定改变了分合，全部列为备查。":"两种核方法对照 · 拆分仅备查。":"")+"勾选「显示备查」查看低把握的位置。每轮最多显示 24 处，不会涵盖所有漏检。可以直接在计数复核里手工校正。");
                    return;
                }
                line.setText(n==0?"没有其他待确认建议":"请重新查找边界");
                status.setText(n==0&&cross?"没有其他符合筛选条件的核分歧。仍请检查暗核、连核和未提示区域。":n==0?"仍请核对未标记区域。可返回计数复核自由修订，或确认学习本图的有效反馈。":"原建议位置已修改，请重扫。");
            }else status.setText("先运行核引导、粘连核或密集核。选择实验后可以结合已保存的经验查找边界。");
        }else{
            if(marker){
                line.setText("仅核对位置 ("+focus.x+", "+focus.y+") · 当前 "+owner.result.rows.size()+" 个");
                status.setText(focus.split?"先看原图。需要分开时，在同一核内点两个中心或画切线。\n点「使用手绘或选点」。不确定可跳过。":
                    "先核对两侧是否各有独立的核。仅在确定为同一个核时，\n用多点工具各点一次，点「合并选中两核」。不确定可跳过。");
                status.setCaretPosition(0);return;
            }
            if(manual){
                line.setText("核对局部 ("+focus.x+", "+focus.y+") · 当前 "+owner.result.rows.size()+" 个");
                status.setText((CellContacts.active(owner)?"中心判定有分歧，仅定位。":"仅标出复核位置。")+(compare?"右图只模拟另一种分法，可能更差。":"请先核对原图和当前轮廓。")
                    +"\n"+legend()+"\n"+(focus.split?"如需分开，在副本上画分界线或点两个中心。":"如需合并，在副本上点选相邻的两个对象。")
                    +"\n用手绘或选点确认修改。保留原状记录本次决定，跳过不学习。");status.setCaretPosition(0);return;
            }
            if(!compare){
                line.setText((focus.deferred?"备查":"优先")+(limited?" · 依据有限 (":" · 核对边界 (")+focus.x+", "+focus.y+") · 当前 "+owner.result.rows.size()+" 个");
                String moved=focus.place!=null&&focus.place.moved()?focus.place.log(focus.deferred)+"。":"";
                status.setText((limited?scales&&cross?"缩放后这两个核的分界不一致。请检查接触处及边缘，再点「看备选」。分合依据有限，不确定请跳过。\n":mosaic&&cross?"同一模型调整中心判定后的分歧。请先检查相邻轮廓和截断，再点「看备选」。学习后只影响复核提示。\n":"备选的分合依据有限。请先看两侧是否各有独立的核和胞质，再点「看备选」。不确定可跳过。\n":"")+legend()+moved
                    +(limited?"":needsExplicitPreview()?"此处有拆分分歧，误拆较多。请先检查是否有两个独立的核，再点「看备选」。不确定时请跳过。":
                        (cross?"这里两种核分割结果不同。":"")+"先比较左图轮廓和右图原始信号。分合方向尚不确定。点「看备选」对照另一种分法，或跳过此处。"));
                status.setCaretPosition(0);return;
            }
            line.setText((limited?"依据有限 · ":"")+(focus.cue==null?"":focus.deferred?"备查  ":"优先  ")+focus.title()+"   ·   "+owner.result.rows.size()+" → "+(owner.result.rows.size()+(focus.split?1:-1)));
            status.setText((limited?"分合依据有限。看不清请跳过，保留原状会记录反例。\n":"")+legend()+(focus.prompt.isEmpty()?"":focus.prompt+"\n")+focus.reason+"\n"+(focus.split?"金色和青色为拟分开的两部分。可画线代替分界，或多点选中两个中心，点「改画后采纳」预览双点试分。":"青色与金色为相邻对象。要调整范围，在副本多点选中待合并的对象。"));status.setCaretPosition(0);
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
        BoundaryCrops pair=new BoundaryCrops(owner,focus,backdrop.getSelectedIndex(),1024);
        Rectangle box=pair.box;
        if(!compare&&focus.split){
            int[] union=Arrays.copyOf(focus.first,focus.first.length+focus.second.length);
            System.arraycopy(focus.second,0,union,focus.first.length,focus.second.length);
            left=contour(union,GREEN,box);right=null;
        }else{
            left=contour(focus.first,GREEN,box);right=contour(focus.second,GOLD,box);
        }
        ReviewUI.reveal(d.work,new Roi(box.x,box.y,box.width,box.height));
        before.show(pair.outline(false));after.show(compare?pair.outline(true):pair.signal());
    }
    void recordPointDecision(Analysis a,BoundaryAdvisor.Hint q){
        if(!valid()||a!=owner)return;
        if(done.size()==30)done.removeFirst();
        done.addLast(new Decision(a,q));
    }
    private boolean needsExplicitPreview(){return focus!=null&&focus.explicitPreview();}
    private void next(){
        focus=null;
        for(BoundaryAdvisor.Hint h:queue)if(pending(h)){focus=h;break;}
        compare=direct.isSelected()&&!needsExplicitPreview();
        if(focus!=null)patches();
        d.hidden=false;update();d.draw();
    }
    private void ready(){
        d.ready();check(!d.a.wb()&&d.a.result.instances!=null&&d.vision.draft==null,"请先完成实例分割、采纳待处理候选");
        check(!d.dirty()&&d.nativeLevels().equals(d.lastNative),"请先采纳参数或阈值修改");
    }
    private void scan(boolean contrast)throws Exception{
        check(!busy,"正在查找，请稍后再试");
        if(contrast)check(NuclearPairs.supported(d.a),"请先选择仅核，核对图幅及分合状态");
        ready();d.noEdits();Analysis current=d.a;
        String profile=d.library.name(),kind=ShapeModel.key(current);
        byte[] bytes=profile.isEmpty()?null:d.library.read(kind);
        if(current.instanceModel!=null)bytes=current.instanceModel.data;
        final byte[] model=bytes;
        final int revision=d.revision;
        d.tabs.setSelectedComponent(page);reset();busy=true;
        boolean scaled=contrast&&ScaleContacts.active(current);
        line.setText(scaled?"正在核对尺度分歧…":contrast?MosaicPairs.current(current)?"正在核对中心分歧…":"正在对照两种核分割…":"正在查找可疑边界…");
        status.setText(scaled?"正在本机对照核通道，分别试画两侧。这一步不会更改计数和强度。":contrast?MosaicPairs.current(current)?"正在用同一核通道比较四组中心设置。只生成备查清单。":"正在用另一种方法重算核通道。此操作只生成复核列表。":"未修改实例图。正在比较形状和接触信号。");
        d.say("正在生成复核建议");d.draw();
        new SwingWorker<List<BoundaryAdvisor.Hint>,Void>(){
            protected List<BoundaryAdvisor.Hint> doInBackground()throws Exception{return contrast?NuclearPairs.review(current,model):BoundaryAdvisor.review(current,model);}
            protected void done(){
                busy=false;
                try{
                    if(!d.isDisplayable())return;
                    List<BoundaryAdvisor.Hint> rows=get();
                    check(d.a==current&&d.revision==revision&&profile.equals(d.library.name()),"图像或实验已切换，请重新查找");
                    ready();d.noEdits();
                    PixelGuard.check(current);
                    cross=contrast;
                    owner=current;task=kind;experiment=profile;applied=owner.instanceModel;queue.addAll(rows);
                    if(CellContacts.active(owner)&&!rows.isEmpty()){
                        more.setSelected(true);
                        current.events.add("细胞中心分歧 · 仅定位 "+rows.size()+" 处，需手动核定");
                    }
                    if(contrast)current.events.add((scaled?"核尺度分歧":MosaicPairs.current(current)?"同模型核中心分歧":"核分歧对照")+" · 仅标记 "+rows.size()+" 处，计数不变");
                    next();d.revision++;d.say((contrast?"核分歧 · ":"")+"优先 "+count(false)+" 处，备查 "+count(true)+" 处 · 计数未变");
                }catch(Exception e){reset();update();d.fail(e.getCause()==null?e:e.getCause());}
            }
        }.execute();
    }
    void restore(Analysis a){
        reset();owner=a;task=ShapeModel.key(a);experiment=d.library.name();applied=a.instanceModel;
        cross=a.nuclearDisagreement;
        queue.addAll(a.advisory);a.advisory=null;
        if(CellContacts.active(owner)&&!queue.isEmpty())more.setSelected(true);
        d.tabs.setSelectedComponent(page);next();
    }
    private void inspectOrder()throws Exception{
        ready();
        check(valid()&&!busy&&!queue.isEmpty()&&owner.cellPlan!=null&&!owner.cellPlan.compact,"请先查找整细胞分合建议");
        check(d.work.getRoi()==null&&!d.inspector.pending(),"请先处理当前手绘或预览草稿");
        PixelGuard.check(owner);
        final int revision=d.revision;Analysis selected=owner;
        String[] status=new String[queue.size()];
        for(int i=0;i<queue.size();i++){
            BoundaryAdvisor.Hint q=queue.get(i);
            status[i]=skipped.contains(q)?"已跳过":!q.stillFits(owner.result)?"轮廓已变化":unseen(q)?"待复核":"已保留";
        }
        VisitDialog dialog=new VisitDialog(d,new ArrayList<>(queue),status,focus);
        busy=true;
        try{dialog.setVisible(true);}finally{dialog.dispose();busy=false;}
        if(dialog.picked==null)return;
        check(d.isDisplayable()&&valid()&&owner==selected&&d.revision==revision&&queue.contains(dialog.picked),
            "图像或实验已切换，请重新查找");
        ready();PixelGuard.check(owner);
        check(d.work.getRoi()==null&&!d.inspector.pending()&&unseen(dialog.picked),"位置已变化，请先处理当前手绘或重新查找");
        if(dialog.picked.deferred)more.setSelected(true);
        direct.setSelected(false);compare=false;focus=dialog.picked;patches();
        d.hidden=false;update();d.revision++;d.draw();d.say("已定位原图，尚未采用备选");
    }
    void action(String op)throws Exception{
        if(op.equals("advOrder")){inspectOrder();return;}
        if(op.equals("advFlow")){
            ready();d.noEdits();
            check(!d.batch.active&&!d.flow.recording&&!d.recording&&(d.a.instanceModel==null||d.a.instanceModel.ordering),"请在没有整图模型预览的实例上操作，并先结束录制或批次");
            if(d.flow.size()>0&&!d.yes("将用当前设置生成停下对照边界的流程，替换现有步骤列表。继续？"))return;
            Workflow f=Workflow.start(d.a);
            while(!f.steps.isEmpty()&&"CHECK".equals(f.steps.get(f.steps.size()-1).key))f.steps.remove(f.steps.size()-1);
            String key=ShapeModel.key(d.a);
            boolean frozen=d.a.instanceModel!=null&&d.a.instanceModel.ordering;
            PersonalLibrary.Entry r=frozen||d.library.name().isEmpty()?null:d.library.current(key);
            String step=cross?"NUCDIFF":"TRIAGE";
            f.add(r==null?step:step+" "+key+" "+r.version+" "+Base64.getEncoder().encodeToString(r.data));
            f.add("MEASURE");f.validate();
            d.flow.plan=f;d.flow.run=null;d.flow.render(f.steps.size()-2);d.tabs.setSelectedComponent(d.flow.page);
            d.flow.note.setText((cross?ScaleContacts.active(d.a)?"核对尺度分歧 · ":MosaicPairs.current(d.a)?"核对中心分歧 · ":"对照两种核分割 · ":"")+(frozen?"只按经验排序 "+d.a.instanceModel.version.substring(0,8):r==null?"内置模型复核":"冻结当前实验建议版本 "+r.version.substring(0,8))+"。换图重算后停下复核。点「另存流程」保存。");return;
        }
        if(op.equals("advLib")){d.personal.action("labOpen");return;}
        if(op.equals("advBack")){d.tabs.setSelectedComponent(d.inspector.page);return;}
        if(op.equals("advExport")){d.action("export");return;}
        if(op.equals("advTeach")){d.personal.action("labLearnQC");return;}
        if(op.equals("advGo")||op.equals("advScan")||op.equals("advPersonal")||op.equals("advNuc")){scan(op.equals("advNuc"));return;}
        ready();
        if(op.equals("advDiscard")){d.work.deleteRoi();d.selectedBefore="";d.say("已清除活动手绘");return;}
        check(valid(),"请先查找边界");
        Analysis a=owner;boolean draw=op.equals("advDraw");
        if(op.equals("advValues")){
            check(focus!=null&&pending(focus)&&compare,"请先查看当前备选");
            check(d.work.getRoi()==null&&!d.inspector.pending(),"请先处理手绘或预览草稿");
            busy=true;
            try{BoundaryReadout.show(page,a,focus);}finally{busy=false;update();}
            return;
        }
        if(op.equals("advCompare")){
            check(focus!=null&&pending(focus),"没有可对照的边界");
            check(!(focus.viewScale>0&&focus.locationOnly()),"这里仅标记复核位置，请选点或手绘确认");
            if(!compare)PixelGuard.check(a);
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
        if(op.equals("advSkip")){a.events.add("跳过 · "+focus.title()+focus.evidenceNote()+" · 本次未学习");skipped.add(focus);next();d.revision++;d.say("已跳过，不作为反例");return;}
        check(!focus.locationOnly()||draw||op.equals("advKeep"),"此处仅提示位置，请手动复核");
        check(compare||focus.locationOnly(),"请先点「看备选」，对照原图和两种轮廓后再决定");
        PixelGuard.check(a);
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
