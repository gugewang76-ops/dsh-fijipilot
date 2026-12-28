package lens;
import javax.swing.*;
import java.awt.Dimension;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static lens.Controls.*;
import static lens.Segments.check;

/** Explicit local feedback. New images and imported workflows never write personal records. */
final class ExperimentPanel {
    final Desk d;
    final PersonalLibrary lib;
    final JPanel page=stack();
    final JTextField nuc=field("1"),cell=field("2"),measure=field("2"),min=field("0");
    final JCheckBox weak=Controls.check("自适应弱信号");
    final JComboBox<String> route=new JComboBox<>(new String[]{"自动选择","自动＋组织模型（非商业）","经典核引导","旧组织模型（非商业）","组织＋弱标记补查（非商业）","宽胞质核引导"});
    final JComboBox<String> names=new JComboBox<>();
    final JLabel active=new JLabel("当前未启用个人学习");
    final DefaultListModel<PersonalLibrary.Entry> list=new DefaultListModel<>();
    final JList<PersonalLibrary.Entry> versions=new JList<>(list);
    final JTextArea help=area(3);
    boolean busy;
    ExperimentPanel(Desk owner){
        d=owner;lib=d.library;
        section(page,"01   核引导整细胞    /    同一视野的配准通道");
        page.add(row("核 C",nuc,"胞质 C",cell,"测量 C",measure));
        page.add(row("核下限 px²",min,weak));
        route.setToolTipText("每张图重新判断。组织模型仅限非商业研究。弱标记补查较慢，可能检出碎片，只标出位置，不自动增加计数。");
        weak.setSelected(true);weak.setEnabled(false);
        JLabel scope=new JLabel("按图选法 · 请核对弱信号");
        route.addActionListener(e->{
            int k=route.getSelectedIndex();
            if(k!=2)weak.setSelected(true);
            weak.setEnabled(k==2);
            scope.setText(k==5?"检查扩展范围和相邻边界":k==4?"补查不计数 · 需确认":k==0?"按图选法 · 请核对弱信号":k==2?"一个核对应一个候选":"限非商业研究 · 请复核");
            scope.setForeground(k==0||k==2||k==5?new java.awt.Color(31,92,91):new java.awt.Color(141,71,23));
        });
        page.add(row("方法",route,scope));
        min.setToolTipText("0 自动估计最小核面积。核与胞质必须是两个独立通道。");
        weak.setToolTipText("让局部胞质证据较弱的核也可成为种子，需检查误检。");
        page.add(row(d.primary("labRun","分割并逐细胞测量"),d.b("labReview","计数复核 →"),d.b("labFlow","转工作流 →")));
        section(page,"02   个人模型    /    按实验条件隔离，保存在本机");
        names.setEditable(true);page.add(row(names,d.primary("labSelect","新建或切换实验"),d.b("labOff","停用")));
        names.setToolTipText("例如 HeLa · 40× · DAPI/Actin，同一实验应使用相同标记、通道顺序和采集设置");
        page.add(row(active,d.b("labList","刷新模型列表")));
        section(page,"03   分合与轮廓    /    先预览，新图确认后可继续学习");
        page.add(row(d.primary("advPersonal","逐处看建议"),d.b("labRank","只排复核顺序"),d.b("labLearn","学习本图复核")));
        d.buttons.get("labRank").setToolTipText("在新图上按当前实验的单细胞和分合反馈排序，不修改任何轮廓。");
        page.add(row(d.b("labApply","整图预览经验"),new JLabel("可能改变分合，请先核对")) );
        page.add(row(d.b("labVisionSave","保存视觉模型入库"),d.b("labVisionLoad","载入选中视觉模型")));
        versions.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane items=new JScrollPane(versions);items.setPreferredSize(new Dimension(390,74));items.setMaximumSize(new Dimension(2000,90));page.add(items);
        page.add(row(d.b("labInfo","版本详情"),d.b("labRollback","回退选中模型")));
        JScrollPane msg=new JScrollPane(help);msg.setMaximumSize(new Dimension(2000,83));page.add(msg);
        help.setText("核面积 0 为自动。复核后可通过工作流保存。实验名可直接输入，点切换生效。WB 在「整膜扫描」中学习。");
        d.tabs.addTab("个人模型",page);
        try{reload();}catch(Exception ex){help.setText(Desk.message(ex));}
    }
    void reload()throws Exception{
        names.removeAllItems();for(String key:lib.names())names.addItem(key);
        names.setSelectedItem(lib.name());list.clear();for(PersonalLibrary.Entry entry:lib.entries())list.addElement(entry);
        if(list.size()>0)versions.setSelectedIndex(0);
        active.setText(lib.name().isEmpty()?"未选择实验":"实验 · "+lib.name());active.setToolTipText(active.getText());
        d.buttons.get("labHome").setToolTipText(active.getText());
        d.buttons.get("labWB").setToolTipText(active.getText());
        d.buttons.get("labLearnQC").setToolTipText(active.getText());
    }
    void note(String msg){help.setText(msg);help.setCaretPosition(0);d.say(msg.startsWith("当前实验 · ")?"已切换个人实验":msg);}
    void select(String key)throws Exception{
        check(d.vision.draft==null&&!busy&&!d.batch.active,"请完成候选或批次后再切换实验");
        if(!lib.name().equals(key.trim())){
            check(d.a==null||d.a.instanceModel==null&&(!d.a.hasFeedback()||lib.name().isEmpty()&&d.a.editExperiment.isEmpty()),"本图已有分合记录或经验。请先保存当前工作，重新绑定后再切换实验");
            if(d.vision.trained!=null&&!d.yes("切换时将清除内存中的视觉学习和回退记录，已入库或另存的模型保留。继续？"))return;
            lib.select(key);d.vision.trained=null;d.vision.versions.clear();d.vision.resetDisplay(null);d.revision++;
        }
        reload();note(lib.name().isEmpty()?"个人学习已停用，已保存的版本保留":"当前实验 · "+lib.name()+"。新图请主动预览匹配的经验。");
    }
    void runCells(){
        d.ready();d.noEdits();final Analysis old=d.a;
        check(!old.wb()&&!d.batch.active&&!d.recording&&!d.flow.recording&&d.vision.draft==null,"请结束录制、批次或待确认候选，并绑定 IF 图");
        check(old.src.getProcessor()!=null&&old.src.getZ()==old.z&&old.src.getT()==old.t,"原图已关闭或 Z/T 已改变，请重新绑定");
        if((old.hasFeedback()||!old.regions.isEmpty()||old.instanceModel!=null||old.survey!=null&&old.survey.started())&&!d.yes("将以整张原图建立新实例，未导出的选区、核定对象与分合记录会被替换。继续？"))return;
        String method=new String[]{"auto","auto-tissue","classic","irregular","auto-tissue-check","broad"}[route.getSelectedIndex()];
        CellPlan plan=new CellPlan(Desk.integer(nuc),Desk.integer(cell),weak.isSelected(),Desk.integer(min),method);
        Params p=d.fresh(false);p.channel=Desk.integer(measure);p.threshold="fixed";p.low=0;p.high=old.p.expectedBits==8?255:65535;
        final int rev=d.revision;busy=true;note("正在检测核和胞质边界…");
        new SwingWorker<Analysis,Void>(){
            protected Analysis doInBackground(){
                Analysis a=new Analysis(old.src,p,null);
                check(a.z==old.z&&a.t==old.t,"Z/T 已改变");plan.run(a);return a;
            }
            protected void done(){
                busy=false;
                try{
                    Analysis fresh=get();if(!d.isDisplayable())return;
                    check(d.a==old&&d.revision==rev&&old.src.getZ()==old.z&&old.src.getT()==old.t,"当前图片已变更，请重算");
                    d.ready();d.noEdits();d.view(fresh);d.tabs.setSelectedComponent(d.inspector.page);
                    String msg="整细胞 "+fresh.result.rows.size()+" 个，疑点 "+fresh.result.suspects.size()+" 处，原始强度 C"+p.channel;
                    if(plan.smart)msg=CellPlan.explain(fresh.cellOutput)+" · "+msg;
                    if(plan.irregular)msg=(fresh.cellOutput.summary.containsKey("seedFallback")?"已回退原核引导 · ":"不规则胞质 · 弱核或无核 "+fresh.cellOutput.summary.getOrDefault("seedWithoutCore","0")+" 个 · ")+msg;
                    d.inspector.update();note(msg);
                }catch(Exception e){Throwable cause=e.getCause()==null?e:e.getCause();help.setText(Desk.message(cause));d.fail(cause);}
            }
        }.execute();
    }
    void checkEdit(){
        d.ready();d.noEdits();
        check(d.vision.draft==null&&d.a.result.instances!=null&&!d.a.wb(),"请先完成实例分析并确认候选");
        check(!lib.name().isEmpty(),"请先到「个人模型」新建或选择实验");
    }
    void learn()throws Exception{
        checkEdit();Analysis a=d.a;
        check(a.hasFeedback(),"请先复核细胞、确认分合或明确保留原状。跳过不参与学习");
        check(a.editExperiment.isEmpty()||a.editExperiment.equals(lib.name()),"请使用进行分合时的实验，避免跨实验学习");
        String k=ShapeModel.key(a);PersonalLibrary.Entry record=lib.current(k);
        byte[] prev=record==null?null:record.data;
        check(a.instanceModel==null||record!=null&&record.version.equals(a.instanceModel.version),"模型已切换。请在新图预览匹配版本后继续");
        for(BoundaryAdvisor.Hint h:a.kept)check(h.stillFits(a.result),"保留意见已过期，请重新核对");
        byte[] next=InstanceLearner.feedback(prev,a);
        String stats=InstanceLearner.describe(next);
        if(!d.yes("写入「"+lib.name()+"」的 "+k+"？\n"+stats+"。\n本图单细胞复核 "+a.cellEdits.size()+" 次，分合 "+a.instanceEdits.size()+" 次，明确保留 "+a.kept.size()+" 处。\n仅保存特征，跳过与已撤销操作不写入。"))return;
        check(Arrays.equals(lib.read(k),prev),"经验版本已变更，请重新复核");lib.save(k,prev,next,stats);a.editExperiment=lib.name();reload();a.events.add("已保存本图复核经验 "+k+" · "+stats);
        note("已保存 · "+stats+"。在下一张同条件图预览分合经验。");d.revision++;
    }
    void preview()throws Exception{preview(false);}
    void preview(boolean ordering)throws Exception{
        checkEdit();Analysis a=d.a;
        check(!d.flow.recording&&!d.recording,"先停止录制。预览通过后可转工作流");
        check(!a.hasFeedback()&&a.instanceModel==null,"请先在未修改的自动实例上预览");
        String k=ShapeModel.key(a);PersonalLibrary.Entry entry=lib.current(k);
        check(entry!=null,"当前实验缺少匹配经验 · "+k);
        ShapeModel model=new ShapeModel(k,entry.version,entry.data,ordering);
        int before=a.result.rows.size();a.saveUndo();
        try{model.run(a);}catch(RuntimeException e){a.undo();throw e;}
        d.inspector.reset();d.hidden=false;d.tabs.setSelectedComponent(d.inspector.page);d.refresh();
        note(ordering?"按当前经验排序 · 轮廓和计数未变。可点下个疑点或查找分合建议":"分合预览 "+before+" → "+a.result.rows.size()+"。撤销可恢复自动结果");
    }
    void action(String id)throws Exception{
        if(id.equals("labHome")||id.equals("labWB")||id.equals("labOpen")){
            d.tabs.setSelectedComponent(page);reload();return;
        }
        if(id.equals("labRun")){runCells();return;}
        if(id.equals("labReview")){d.inspector.action("countQC");return;}
        if(id.equals("labFlow")){d.ready();d.noEdits();check(!d.batch.active&&d.vision.draft==null,"请先完成当前任务");d.flow.prepareCurrent();return;}
        if(id.equals("labSelect")||id.equals("labOff")){
            String key=id.equals("labOff")?"":Objects.toString(names.getEditor().getItem(),"").trim();
            check(!key.isEmpty()||id.equals("labOff"),"请输入实验名称");
            select(key);return;
        }
        if(id.equals("labList")){reload();note("已刷新当前实验的版本列表");return;}
        if(lib.name().isEmpty()&&!id.equals("labUndo")){d.tabs.setSelectedComponent(page);throw new IllegalArgumentException("请先输入实验名称并点「新建或切换实验」");}
        if(id.startsWith("labLearn")){learn();return;}
        if(id.startsWith("labRank")){preview(true);return;}
        if(id.startsWith("labApply")){preview();return;}
        if(id.equals("labUndo")){d.ready();check(d.a.instanceModel!=null&&!d.a.hasFeedback()&&!d.a.history.isEmpty()&&d.a.history.getLast().model==null,"请先撤销后续编辑。模板内的模型请在工作流中移除");d.action("undo");return;}
        if(id.equals("labVisionSave")){
            VisionRecipe v=d.vision.trained;check(v!=null&&v.model.rounds()>0,"请在视觉分割页完成纠错学习或载入模型");
            String key="vision-m"+v.mode+"-c"+v.channel+"-"+v.bits;
            byte[] old=lib.read(key);
            if(!d.yes("将当前视觉模型保存到「"+lib.name()+"」？\n"+v.describe()+(old!=null?"\n将建立新版本，旧版本可回退。":"")))return;
            lib.save(key,old,v.code().getBytes(StandardCharsets.UTF_8),v.describe());reload();note("视觉模型已入库");return;
        }
        PersonalLibrary.Entry pick=versions.getSelectedValue();check(pick!=null,"请先选择模型");
        if(id.equals("labInfo")){note(pick.kind+" · "+pick.note+"\n"+pick.time+"  版本 "+pick.version.substring(0,8)+"  "+(pick.parent.isEmpty()?"首版":"上版 "+pick.parent.substring(0,8)));return;}
        if(id.equals("labRollback")){
            if(!d.yes("回退「"+lib.name()+"」下 "+pick.kind+"？\n"+(pick.parent.isEmpty()?"首版回退后该模型停用。":"将启用上一版。")+"当前图及已加载模板保留原结果。"))return;
            lib.rollback(pick.kind,pick.version);reload();note("已回退库中版本。请重新载入或在新图预览。");return;
        }
        if(id.equals("labVisionLoad")){
            d.ready();check(pick.kind.startsWith("vision-")&&d.vision.draft==null,"请选择视觉模型并清除待确认候选");
            VisionRecipe v=VisionRecipe.decode(new String(pick.data,StandardCharsets.UTF_8));v.source(d.a);
            d.vision.remember(d.vision.trained);d.vision.trained=v;d.vision.resetDisplay(v);d.tabs.setSelectedComponent(d.vision.page);d.revision++;note("已载入实验模型，请重新识别");return;
        }
        throw new IllegalArgumentException("未知个人模型操作");
    }
}
