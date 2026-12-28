package lens;
import ij.ImagePlus;
import ij.gui.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import static lens.Controls.*;
import static lens.Segments.check;

/** Draft overlays never enter quantification until explicitly accepted. */
final class VisionPanel {
    final Desk d;
    final JComboBox<String> modelBox=new JComboBox<>(MethodChoice.NAMES);
    final JLabel refs=new JLabel("可选 · 分别圈取");
    final JCheckBox cues=Controls.check("标出疑点");
    int focus=-1;
    final JTextField channel=field("0"), minimum=field("6");
    final JSlider score=new JSlider(1,99,50);
    final JLabel gate=new JLabel("下限 50%");
    final JCheckBox holes=Controls.check("填孔"), raw=Controls.check("仅基础模型");
    final JLabel learning=new JLabel("基础模型 · 尚未学习");
    final JTextArea info=area(3);
    final JPanel page=stack();
    final Deque<VisionRecipe> versions=new LinkedList<>();
    VisionRecipe trained;
    Draft draft;
    boolean busy;
    static final class Edit{
        BitSet plus=new BitSet(),minus=new BitSet(),seeds,priorAdd=new BitSet(),priorDel=new BitSet();
        BitSet target=new BitSet(),background=new BitSet();
        boolean referenced(){return !target.isEmpty()||!background.isEmpty();}
        Edit copy(){Edit e=new Edit();e.target=(BitSet)target.clone();e.background=(BitSet)background.clone();e.plus=(BitSet)plus.clone();e.minus=(BitSet)minus.clone();e.seeds=seeds;e.priorAdd=(BitSet)priorAdd.clone();e.priorDel=(BitSet)priorDel.clone();return e;}
    }
    static final class Draft{
        final Analysis owner;final ImagePlus plane;final Segments frame;
        final float[] base,score;
        final BitSet scope;
        final VisionRecipe recipe;
        MethodChoice.Pick choice;ReviewNotes audit;
        Edit edit=new Edit();
        final Deque<Edit> undo=new ArrayDeque<>();
        BitSet selected;Roi outline;
        boolean learned;
        Draft(Analysis a,ImagePlus im,VisionRecipe v,float[] base,float[] scores,BitSet scope){
            owner=a;plane=im;frame=new Segments(im.getWidth(),im.getHeight());
            this.base=base;score=scores;recipe=v;this.scope=scope;
        }
        void render(Edit e){
            BitSet m=frame.segment(score,recipe,scope,e.seeds);
            m.or(e.priorAdd);m.andNot(e.priorDel);m.or(e.plus);m.andNot(e.minus);
            Roi contour=m.isEmpty()?null:frame.contour(m);
            selected=m;outline=contour;edit=e;
        }
        int size(){return selected.cardinality();}
    }
    VisionPanel(Desk host){
        d=host;
        modelBox.setToolTipText("按测量目标选择自动策略，模型逐图决定。分割分数不是阳性阈值。");
        page.add(row("01   分割模型",modelBox,cues));
        cues.setSelected(true);cues.addActionListener(e->{if(d.a!=null)d.draw();});
        modelBox.addActionListener(e->{
            modelInfo();
            info.setText(MethodChoice.HELP[modelBox.getSelectedIndex()]+" 更换模型后请重新识别。");
        });
        page.add(row("视觉 C（0 同源）",channel,"最小区域 px²",minimum));
        score.setOpaque(false);score.addChangeListener(e->gate.setText("下限 "+score.getValue()+"%"));
        page.add(row(gate,score,holes,raw));
        page.add(row(d.primary("vAll","整图识别"),d.b("vScope","圈内识别"),d.b("vKeep","保留点中对象")));
        section(page,"02   调整轮廓    /    在副本手绘漏选或误选区域");
        page.add(row(d.b("vPlus","＋ 补入"),d.b("vMinus","－ 排除"),d.b("vUndo","撤销修正"),d.b("vClear","清除候选")));
        page.add(row(d.b("vAdjust","按设置重算"),d.b("vReview","下个疑点"),d.primary("vApply","采纳为分析区 →")));
        info.setText("先选 IF 图。若只想分析某一处，画出大致范围，点「圈内识别」。用点工具标记目标，再点「保留点中对象」。");
        JScrollPane text=new JScrollPane(info);text.setMaximumSize(new Dimension(2000,89));page.add(text);
        section(page,"03   纠错学习   /   有参照时只学习参照区");
        page.add(row(d.b("vTarget","典型目标"),d.b("vBackground","典型背景"),refs));
        refs.setToolTipText("在不同位置各圈一块典型目标和背景。两组参照仅用于学习，单图修补不会被推广。");
        page.add(row(learning));
        page.add(row(d.primary("vLearn","学习本次纠错"),d.b("vRevert","退回上一版"),d.b("vReset","新建模型")));
        page.add(row(d.b("vSave","另存模型"),d.b("vLoad","载入模型"),d.b("vFlow","转工作流 →")));
        channel.setToolTipText("0 使用目标通道。请优先用独立结构通道，确认已配准。");
        raw.setToolTipText("附加模型与当前图标记不符时，勾选后可临时使用基础模型。");
        page.add(row(d.b("tissue","双通道合成图"),d.b("vCompare","对照基础 / 学习 / 修正")));
        d.tabs.addTab("视觉分割",page);
    }
    boolean visible(){return draft!=null&&draft.owner==d.a&&d.tabs.getSelectedComponent()==page;}
    void paint(Overlay o){
        if(!visible())return;
        if(draft.outline!=null){
            Roi c=(Roi)draft.outline.clone();c.setStrokeColor(new Color(76,242,216));c.setStrokeWidth(1.25);
            c.setFillColor(new Color(21,198,171,54));o.add(c);
        }
        if(cues.isSelected()&&draft.audit!=null)ReviewNotes.paint(o,draft.audit.zones,focus,draft.frame.w,draft.frame.h);
        if(draft.edit.referenced()){
            for(boolean positive:new boolean[]{true,false}){
                BitSet bits=positive?draft.edit.target:draft.edit.background;
                if(bits.isEmpty())continue;
                Roi sample=draft.frame.contour(bits);sample.setStrokeColor(positive?Color.YELLOW:Color.MAGENTA);
                sample.setStrokeWidth(2);o.add(sample);
            }
        }
        o.selectable(false);o.setDraggable(false);
    }
    int rounds(){return trained==null?0:trained.model.rounds();}
    void onView(){
        draft=null;focus=-1;
        channel.setText(String.valueOf(d.a.p.structureChannel));
        info.setText(d.a.wb()?"WB 请在分析页估计泳道，或录制工作流。":"圈定范围后点「圈内识别」，或直接选整图。青色候选只在本页预览，采纳后生效。");
        modelInfo();
    }
    void modelInfo(){
        refs.setText(draft==null||!draft.edit.referenced()?"可选 · 分别圈取":
            "目标 "+draft.edit.target.cardinality()+" / 背景 "+draft.edit.background.cardinality());
        learning.setText(trained==null?"无参照时学习补入与排除，请在另一张图复核":MethodChoice.NAMES[trained.mode]+" · C"+trained.channel+" / "+trained.bits+" bit    "+rounds()+" 轮    正样本 "+trained.model.positives()+"    负样本 "+trained.model.negatives());
    }
    void resetDisplay(VisionRecipe r){
        if(r!=null){modelBox.setSelectedIndex(r.mode);score.setValue(r.cutoff);holes.setSelected(r.fill);minimum.setText(""+r.min);channel.setText(""+r.channel);}
        raw.setSelected(false);modelInfo();
    }
    VisionRecipe settings(){
        int c=Desk.integer(channel);if(c==0)c=d.a.p.channel;
        int depth=d.a.p.expectedBits;
        int mode=modelBox.getSelectedIndex();
        if(!raw.isSelected()&&trained!=null&&trained.mode!=mode)
            throw new IllegalArgumentException("学习样本属于另一种分割模型。请勾选「仅基础模型」试用，或先保存再点「新建模型」");
        if(!raw.isSelected()&&trained!=null&&!trained.fits(c,depth))
            throw new IllegalArgumentException("当前模型通道或位深不匹配。请选择对应模型，或勾选「仅基础模型」");
        return new VisionRecipe(c,depth,score.getValue(),Desk.integer(minimum),holes.isSelected(),trained==null||raw.isSelected()?new CorrectionModel():trained.model,mode);
    }
    boolean changed(){
        if(draft==null)return false;
        VisionRecipe r=settings(),b=draft.recipe;
        return r.mode!=b.mode||r.channel!=b.channel||r.cutoff!=b.cutoff||r.min!=b.min||r.fill!=b.fill||r.model!=b.model&&(r.model.rounds()>0||b.model.rounds()>0);
    }
    void requireDraft(){
        check(draft!=null&&draft.owner==d.a,"请先生成候选轮廓");
        check(!changed(),"视觉设置已更改，请先按设置重算");
    }
    void present(String lead){
        Draft v=draft;
        info.setToolTipText(v.audit.actual+" · "+v.audit.reason);
        info.setText(lead+(v.recipe.mode>=3?"\n"+v.audit.reason:"")+"\nC"+v.recipe.channel+" → 测量 C"+d.a.p.channel+"   "+v.size()+" px²    补入 "+v.edit.plus.cardinality()+"   排除 "+v.edit.minus.cardinality()+
            "\n"+(v.size()==0?"未选中目标。可降低下限重算，或手绘补入。":v.recipe.channel==d.a.p.channel?"同源圈选可能高估阳性率，请检查分母。":"请确认两通道已对齐，范围包含所需阴性区。"));
        info.setCaretPosition(0);d.revision++;d.hidden=false;d.draw();modelInfo();d.say(lead);
    }
    boolean edited(){
        return draft!=null&&(draft.scope!=null||draft.edit.referenced()||draft.edit.seeds!=null||!draft.edit.plus.isEmpty()||!draft.edit.minus.isEmpty()||
            !draft.edit.priorAdd.isEmpty()||!draft.edit.priorDel.isEmpty());
    }
    void predict(String kind){
        d.ready();check(!d.a.wb(),"视觉分割只用于 IF 图像");
        check(!busy&&!d.batch.busy&&!d.flow.busy,"正在计算，请稍候");
        boolean scoped=kind.equals("vScope"),adjust=kind.equals("vAdjust"),learn=kind.equals("vLearn");
        if(!learn&&!adjust&&edited()&&!d.yes("重新识别会清除本图的候选修正，是否继续？"))return;
        if(!scoped)d.noEdits();
        else check(!d.dirty(),"请先采纳分析页的参数");
        final Analysis owner=d.a;final VisionRecipe r=settings();
        final Draft old=draft;
        if(learn){
            requireDraft();
            check(!raw.isSelected(),"请先取消「仅基础模型」再学习");
            check(!old.learned,"已学习过本组纠错，请重新识别后补充示范");
            if(old.edit.referenced())check(!old.edit.target.isEmpty()&&!old.edit.background.isEmpty(),"请同时圈取典型目标和典型背景，或撤销参照");
            else check(!old.edit.plus.isEmpty()||!old.edit.minus.isEmpty(),"请先手画漏选或误选区域，并点击「补入」或「排除」");
        }
        if(adjust)check(old!=null&&old.recipe.channel==r.channel&&old.recipe.mode==r.mode,"更换通道或模型请重新识别");
        final boolean reuse=adjust||learn;
        final Roi area=scoped&&d.work.getRoi()!=null?(Roi)d.work.getRoi().clone():null;
        if(scoped)owner.checkRoi(area);
        final String fp=Desk.fingerprint(d.work.getRoi());
        final int revision=d.revision;
        final String levels=d.nativeLevels();
        final ImagePlus im=reuse?old.plane:r.source(owner);
        busy=true;d.say(learn?"正在学习人工标注…":"正在本机生成自由轮廓…");
        info.setText("正在计算，请稍候。此时可继续查看图像。");
        new SwingWorker<Draft,Void>(){
            int before,after;
            protected Draft doInBackground(){
                Segments frame=new Segments(im.getWidth(),im.getHeight());
                BitSet scope=reuse?old.scope:area==null?null:frame.pixels(area);
                MethodChoice.Pick pick=reuse?old.choice:VisionRecipe.infer(im,r.mode);
                float[] base=pick.base;
                VisionRecipe current=r;
                if(learn){
                    boolean refs=old.edit.referenced();
                    BitSet pos=refs?old.edit.target:old.edit.plus,neg=refs?old.edit.background:old.edit.minus;
                    Roi add=pos.isEmpty()?null:frame.contour(pos);
                    Roi remove=neg.isEmpty()?null:frame.contour(neg);
                    CorrectionModel next=r.model.update(im,base,add,remove);
                    current=new VisionRecipe(r.channel,r.bits,r.cutoff,r.min,r.fill,next,r.mode);
                }
                float[] scores=current.corrected(im,base);
                Draft v=new Draft(owner,im,current,base,scores,scope);
                v.choice=pick;
                v.audit=ReviewNotes.from(pick,scores,current.cutoff,frame.w,frame.h,scope);
                if(reuse){
                    v.edit=old.edit.copy();v.learned=learn||old.learned;
                    if(!learn)v.undo.addAll(old.undo);
                }
                if(learn){
                    before=frame.segment(old.score,r,scope,v.edit.seeds).cardinality();
                    after=frame.segment(scores,current,scope,v.edit.seeds).cardinality();
                }
                v.render(v.edit);return v;
            }
            protected void done(){
                busy=false;
                try{
                    Draft result=get();
                    if(!d.isDisplayable())return;
                    d.ready();
                    check(d.a==owner&&revision==d.revision&&!d.dirty()&&fp.equals(Desk.fingerprint(d.work.getRoi()))&&levels.equals(d.nativeLevels()),"图像或编辑已变化，旧候选已丢弃");
                    VisionRecipe now=settings();
                    check(now.mode==r.mode&&now.cutoff==r.cutoff&&now.channel==r.channel&&now.min==r.min&&now.fill==r.fill&&now.model.rounds()==r.model.rounds(),"参数有变化，请重新识别");
                    draft=result;focus=-1;
                    if(scoped){d.work.deleteRoi();d.selectedBefore="";}
                    if(learn){
                        remember(trained);trained=result.recipe;
                        d.note("用户纠错学习 "+trained.describe()+(old.edit.referenced()?" · 仅典型参照":" · 仅人工增减标注")+" · 自动面积 "+before+" → "+after);
                    }
                    boolean warn=learn&&Math.abs((long)after-before)*2>before;
                    present(learn?(warn?"面积变化超过 50%，请复核或回退 ":before==after?"已记录 · 面积不变，请换图复核 ":"请换图复核 ")+before+" → "+after+" px²":result.audit.actual+" · "+ReviewNotes.label(result.audit.zones,-1));
                }catch(Exception e){
                    Throwable x=e.getCause()==null?e:e.getCause();
                    info.setText(Desk.message(x));d.fail(x);
                }
            }
        }.execute();
    }
    void remember(VisionRecipe old){if(versions.size()>=15)versions.removeFirst();versions.addLast(old);}
    void edit(String op){
        requireDraft();Draft v=draft;
        if(op.equals("vUndo")){
            check(!v.undo.isEmpty(),"没有可撤销的候选修正");v.render(v.undo.removeLast());present("已撤销本次修正");return;
        }
        Roi r=d.work.getRoi();check(r!=null,"请先在副本上标记区域");
        Edit e=v.edit.copy();
        if(op.equals("vKeep")){
            e.seeds=v.frame.seeds(r);
            check(e.seeds.intersects(v.selected),"没有点中候选，请在轮廓内部标记");
        }else{
            BitSet mark=v.frame.pixels(r);
            if(v.learned){
                e.priorAdd.andNot(e.minus);e.priorDel.andNot(e.plus);e.priorAdd.or(e.plus);e.priorDel.or(e.minus);
                e.plus.clear();e.minus.clear();e.target.clear();e.background.clear();v.undo.clear();v.learned=false;
                v.edit=e.copy();
            }
            if(op.equals("vTarget")||op.equals("vBackground")){
                boolean pos=op.equals("vTarget");
                check(!(pos?e.background:e.target).intersects(mark),"典型目标与背景不能重叠");
                (pos?e.target:e.background).or(mark);
            }else if(op.equals("vPlus")){e.minus.andNot(mark);e.plus.or(mark);}
            else{e.plus.andNot(mark);e.minus.or(mark);}
        }
        Edit old=v.edit;v.render(e);if(v.undo.size()>=20)v.undo.removeFirst();v.undo.addLast(old);
        d.work.deleteRoi();d.selectedBefore="";present(e.referenced()?"黄线为目标，紫线为背景。学习时只用这两类参照。":"轮廓已修改 · 可撤销或采纳");
    }
    JPanel comparison(){
        requireDraft();Draft v=draft;
        JPanel box=new JPanel(new GridLayout(1,3,9,0));
        String[] names={"基础网络","纠错模型","最终候选"};
        BitSet[] masks={v.frame.segment(v.base,v.recipe,v.scope,null),v.frame.segment(v.score,v.recipe,v.scope,null),v.selected};
        for(int k=0;k<3;k++){
            ImagePlus plane=k<2?v.plane:d.a.gray;
            ij.process.ImageProcessor ip=plane.getProcessor().duplicate();ip.resetMinAndMax();
            byte[] gray=(byte[])ip.convertToByte(true).getPixels();
            double scale=Math.min(245.0/v.frame.w,210.0/v.frame.h);
            int w=Math.max(1,(int)(v.frame.w*scale)),h=Math.max(1,(int)(v.frame.h*scale));
            java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_RGB);
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int j=(y*v.frame.h/h)*v.frame.w+x*v.frame.w/w;
                int c=gray[j]&255;
                int rgb=masks[k].get(j)?((c/2<<16)|((c/2+119)<<8)|c/2+107):c*65793;
                img.setRGB(x,y,rgb);
            }
            JPanel item=new JPanel(new BorderLayout(0,6));
            item.add(new JLabel(names[k]+"  ·  C"+(k<2?v.recipe.channel:d.a.p.channel),SwingConstants.CENTER),BorderLayout.NORTH);
            item.add(new JLabel(new ImageIcon(img)));
            item.add(new JLabel(masks[k].cardinality()+" px²",SwingConstants.CENTER),BorderLayout.SOUTH);box.add(item);
        }
        return box;
    }
    void compare(){
        JOptionPane.showMessageDialog(d,new Object[]{comparison(),"前两项使用相同分数与圈选范围，最后一项包含点选和手绘修正。"},"视觉分割对照",JOptionPane.PLAIN_MESSAGE);
    }
    void accept(){
        requireDraft();d.noEdits();Draft v=draft;check(v.outline!=null,"候选为空，请修正轮廓");
        if(d.a.locked.contains(0)&&!d.yes("采纳候选会替换当前测量范围，是否继续？"))return;
        d.a.saveUndo();
        try{
            d.a.reviewInfo=v.audit;
            v.recipe.apply(d.a,v.outline,!v.edit.plus.isEmpty()||!v.edit.minus.isEmpty()||!v.edit.priorAdd.isEmpty()||!v.edit.priorDel.isEmpty());
            d.a.visionScoped=v.scope!=null;
            if(v.edit.seeds!=null)d.note("本图仅保留点中对象，其他图需逐图核对");
        }catch(RuntimeException e){d.a.undo();throw e;}
        draft=null;modelInfo();d.work.deleteRoi();d.selectedBefore="";d.tabs.setSelectedIndex(0);d.refresh();
        d.say("已采纳视觉范围 · 请核对阈值和分母");
    }
    void action(String op)throws Exception{
        if(op.equals("vFlow")){d.tabs.setSelectedComponent(d.flow.page);return;}
        d.ready();check(!d.a.wb(),"请先绑定 IF 图像");
        if(edited()&&Arrays.asList("vReset","vRevert","vLoad").contains(op)&&!d.yes("切换纠错模型会清除本图候选，是否继续？"))return;
        switch(op){
            case "vAll":case "vScope":case "vAdjust":case "vLearn":predict(op);return;
            case "vTarget":case "vBackground":case "vPlus":case "vMinus":case "vKeep":case "vUndo":edit(op);return;
            case "vReview":{
                ReviewNotes audit;
                if(draft!=null){requireDraft();audit=draft.audit;}
                else {check(d.a.vision!=null&&d.a.reviewInfo!=null,"请先生成视觉候选");audit=d.a.reviewInfo;}
                check(!audit.zones.isEmpty(),"没有明显疑点，请检查整图是否漏选");
                focus=(focus+1)%audit.zones.size();cues.setSelected(true);d.hidden=false;
                String message=ReviewNotes.label(audit.zones,focus);
                info.setText(message+"\n"+audit.actual+" · "+audit.reason+"\n"+(draft!=null?"黄色为当前疑点。请在副本上手绘补入或排除。":"这是已采纳区域的原始疑点。分析页可手工加减选区。"));
                info.setCaretPosition(0);d.draw();d.say(message);
                ReviewUI.reveal(d.work,audit.zones.get(focus));return;
            }
            case "vApply":accept();return;
            case "vCompare":compare();return;
            case "vSave":{
                check(trained!=null,"请先学习或载入纠错模型");
                Path f=d.choose("保存模型及取样特征，不含原图和坐标",false,true,"模型-"+rounds()+".fpmodel");
                if(f!=null){
                    VisionRecipe save=trained;
                    if(draft!=null&&draft.recipe.model==trained.model){requireDraft();save=draft.recipe;}
                    save.save(f);d.say("已保存模型 "+f.getFileName());
                }return;
            }
            case "vLoad":{
                Path f=d.choose("载入与图像来源匹配的模型",false,false,null);if(f==null)return;
                VisionRecipe next=VisionRecipe.decode(VisionRecipe.read(f,1100000));next.source(d.a);
                remember(trained);trained=next;break;
            }
            case "vReset":if(trained!=null)remember(trained);trained=null;break;
            case "vRevert":check(!versions.isEmpty(),"没有更早的模型版本");trained=versions.removeLast();break;
            case "vClear":break;
            default:throw new IllegalArgumentException("未知分割操作");
        }
        draft=null;if(!op.equals("vClear"))resetDisplay(trained);else modelInfo();
        info.setText("已清除候选。请重新识别。已采纳的区域不受影响。");
        d.revision++;d.draw();d.say("请重新识别，复核新轮廓");
    }
}
