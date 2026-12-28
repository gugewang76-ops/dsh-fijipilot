package lens;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import static lens.Controls.*;
import static lens.Segments.check;

/** Editor for a bounded ordered pipeline. Replay always uses a frozen copy. */
final class FlowPanel {
    final Desk d;
    final JPanel page=stack();
    final JLabel status=new JLabel("请绑定代表图，开始录制");
    final DefaultListModel<String> labels=new DefaultListModel<>();
    final JList<String> list=new JList<>(labels);
    final JTextArea note=area(3);
    final String[] ops={"MEASURE","CHECK","MANUAL","BG","NOBG","FULL","AUTO","THRESH","FILTER","VISION","open","close","fill","largest","expand","shrink","WB","PAIR","UNPAIR"};
    final JComboBox<String> add=new JComboBox<>();
    Workflow plan,run;
    boolean recording,linked,busy;
    Analysis owner;
    Params last;
    VisionRecipe lastVision;
    int lastLocks;
    FlowPanel(Desk desk){
        d=desk;
        section(page,"01   录制已采纳的操作    /    坐标不带到新图");
        page.add(row(status));page.add(row(d.primary("fRec","开始录制"),d.b("fLoad","载入流程"),d.b("fSave","另存流程")));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setFont(BASE);list.setFixedCellHeight(25);
        list.setSelectionBackground(new Color(198,239,233));list.setForeground(NAVY);
        JScrollPane pane=new JScrollPane(list);pane.setPreferredSize(new Dimension(375,151));pane.setMaximumSize(new Dimension(2000,174));page.add(pane);
        page.add(row(d.b("fUp","上移"),d.b("fDown","下移"),d.b("fDrop","移除"),d.b("fReplace","更新此步")));
        for(String op:ops)add.addItem(Workflow.names.get(op));
        page.add(row(add,d.b("fAdd","插入所选步骤")));
        section(page,"02   运行到复核点    /    先用一张新图检查");
        page.add(row(d.b("fRestart","从头预览"),d.b("fStep","单步执行"),d.primary("fContinue","继续运行")));
        page.add(row(d.b("fTrial","试跑前 5 张"),d.b("fBatch","按流程批量")));
        note.setText("可插入形态学操作、手绘、暂停和记录读数。选中步骤后「更新此步」读取当前已采纳的设置。");
        JScrollPane pane2=new JScrollPane(note);pane2.setMaximumSize(new Dimension(2000,87));page.add(pane2);
        d.tabs.addTab("工作流",page);
    }
    int size(){return plan==null?0:plan.steps.size();}
    void render(int index){
        labels.clear();int k=0;
        if(plan!=null)for(Workflow.Step s:plan.steps)labels.addElement(String.format(Locale.ROOT,"%02d    %s",++k,s.label()));
        if(!labels.isEmpty()){int i=Math.max(0,Math.min(labels.size()-1,index));list.setSelectedIndex(i);list.ensureIndexIsVisible(i);}
        d.buttons.get("fRec").setText(recording?"结束录制":"开始录制");
        d.tabs.setTitleAt(d.tabs.indexOfComponent(page),recording?"● 工作流":"工作流");
        status.setText(plan==null?"请绑定代表图，开始录制":plan.mode+"    C"+plan.channel+"   "+plan.bits+" bit      "+size()+" 步"+(recording?"    正在录制":""));
        d.revision++;
    }
    void mark(){
        last=d.a.p.copy();lastVision=d.a.vision;lastLocks=d.a.locked.size();
    }
    void prepareCurrent(){
        d.tabs.setSelectedComponent(page);
        if(recording)stop();
        if(size()>0){
            int choice=JOptionPane.showOptionDialog(d,"步骤列表已有内容。请确认是否按当前图像和视觉模型重新生成。\n保留原流程时，后续运行仍使用其中保存的参数与模型。","选择工作流",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,
                new String[]{"从当前图新建","保留原流程","取消"},"取消");
            if(choice!=0){
                note.setText("未改动原流程。当前图像的新参数与模型没有写入，请先核对。");return;
            }
        }
        plan=Workflow.start(d.a);plan.add("MEASURE");run=null;render(0);
        note.setText("已根据本图建立流程。复用视觉模型请点「另存流程」。批量前建议先试跑。");
    }
    void start(boolean fromLesson){
        d.ready();check(!d.batch.active,"批量执行中不能录制");d.noEdits();
        if(plan!=null&&size()>0){
            if(fromLesson||!d.yes("开始录制会替换当前步骤列表。已保存的文件不受影响，继续？"))return;
        }
        plan=Workflow.start(d.a);run=null;recording=true;linked=fromLesson;owner=d.a;mark();render(size()-1);
        note.setText("已记录起始设置。去分析或视觉页操作，采纳后自动追加。手绘和单图纠错将变成复核点。");
    }
    void stop(){
        recording=false;linked=false;owner=null;
        if(plan!=null&&size()>0&&size()<Workflow.LIMIT&&!plan.steps.get(size()-1).key.equals("MEASURE"))plan.add("MEASURE");
        render(size()-1);note.setText("录制结束。检查每个步骤，特别是固定阈值与逐图定位。可插入复核点或记录多次读数。");
    }
    void onView(){
        if(recording&&d.a!=owner)stop();
        if(d.a.program!=null)showPosition(d.a);
        else if(!d.batch.active)run=null;
    }
    void append(String line){
        if(size()>0&&plan.steps.get(size()-1).line.equals(line))return;
        plan.add(line);
    }
    void watch(){
        if(!recording||owner!=d.a)return;
        Analysis a=d.a;Params p=a.p;
        try{
            if(a.wb()){
                if(!Workflow.bands(last).equals(Workflow.bands(p)))append(Workflow.bands(p));
                if(a.locked.size()!=lastLocks)append("CHECK");
            }else{
                if(a.vision!=lastVision&&a.vision!=null){
                    if(a.visionScoped)append("MANUAL");
                    append((a.visionScoped?"INSIDE ":"VISION ")+a.vision.code());append("CHECK");
                }else if(!p.region.equals(last.region)||a.vision!=lastVision||p.structureChannel!=last.structureChannel&&p.region.equals("auto")){
                    append(Workflow.region(a));
                }else if(a.locked.size()!=lastLocks&&p.background==last.background)append("CHECK");
                if(p.background!=last.background)append(p.background?"BG":"NOBG");
                if(!Workflow.threshold(p).equals(Workflow.threshold(last)))append(Workflow.threshold(p));
                if(!Workflow.filter(p).equals(Workflow.filter(last)))append(Workflow.filter(p));
                if(!p.pair.equals(last.pair))append(p.pair.isEmpty()?"UNPAIR":"PAIR "+p.pair);
            }
            mark();render(size()-1);
        }catch(RuntimeException e){stop();note.setText("录制已停止 · "+Desk.message(e));d.say(note.getText());}
    }
    void showPosition(Analysis a){
        if(a.program==null)return;
        String msg="流程 "+a.position+"/"+a.program.steps.size()+"    "+(a.hold.isEmpty()?"已完成":a.hold);
        note.setText(msg+(a.stages.isEmpty()?"":"\n已记录 "+a.stages.size()+" 组中间读数，导出时见 workflow.csv"));
        if(a.position<=size()&&a.position>0){list.setSelectedIndex(a.position-1);list.ensureIndexIsVisible(a.position-1);}
        d.say(msg);
    }
    void match(){
        d.ready();check(plan!=null&&size()>0,"请先录制或载入流程");
        check(plan.mode.equals(d.a.p.mode)&&plan.channel==d.a.p.channel&&plan.bits==d.a.p.expectedBits,"请先绑定同一分析类型、目标通道号和位深的代表图");
    }
    String current(String key){
        if(key.equals("PAIR")){check(!d.a.p.pair.isEmpty(),"请先在双通道页预览");return "PAIR "+d.a.p.pair;}
        if(key.equals("CELLS")){check(d.a.cellPlan!=null,"请先运行核引导");return d.a.cellPlan.code();}
        if(key.equals("SHAPE")||key.equals("RANK")){check(d.a.instanceModel!=null&&d.a.instanceModel.ordering==key.equals("RANK"),"请先选择相应的个人模型预览方式");return d.a.instanceModel.code();}
        if(key.equals("THRESH"))return Workflow.threshold(d.a.p);
        if(key.equals("FILTER"))return Workflow.filter(d.a.p);
        if(key.equals("AUTO"))return "AUTO "+d.a.p.structureChannel;
        if(key.equals("WB"))return Workflow.bands(d.a.p);
        if(key.equals("VISION")||key.equals("INSIDE")){
            check(d.a.vision!=null,"请先在视觉页采纳分析区");
            return (d.a.visionScoped?"INSIDE ":"VISION ")+d.a.vision.code();
        }
        return key;
    }
    void edit(String op){
        check(plan!=null,"请先录制或载入流程");
        int i=list.getSelectedIndex();Workflow next=plan.copy();
        if(op.equals("fAdd")||op.equals("fReplace")){
            d.ready();d.noEdits();
            check(plan.mode.equals(d.a.p.mode)&&plan.channel==d.a.p.channel&&plan.bits==d.a.p.expectedBits,"代表图与流程不匹配");
            if(op.equals("fReplace"))check(i>=0,"请选择要更新的步骤");
            String line=current(op.equals("fReplace")?plan.steps.get(i).key:ops[add.getSelectedIndex()]);
            if(op.equals("fReplace"))next.steps.remove(i);else i=i<0?size():i+1;
            next.add(line);Workflow.Step s=next.steps.remove(next.steps.size()-1);next.steps.add(i,s);
        }else{
            check(i>=0,"请选择步骤");
            if(op.equals("fDrop"))next.steps.remove(i);
            else{int j=i+(op.equals("fUp")?-1:1);check(j>=0&&j<size(),"已到边界");Collections.swap(next.steps,i,j);i=j;}
        }
        plan=next;run=null;render(i);
        note.setText("已更新流程。形态学步骤处理分析区轮廓，原图像素保持不变。");
    }
    void play(boolean restart,boolean one){
        match();d.noEdits();plan.validate();
        Analysis original=d.a;
        boolean fresh=restart||run==null||original.program!=run;
        if(!fresh)check(original.position<run.steps.size(),"流程已结束，可点「从头预览」");
        if(fresh&&(!original.locked.isEmpty()||original.hasFeedback())&&!d.yes("从原图重新运行将替换当前分析区。未导出的调整不会保留，继续？"))return;
        if(fresh)check(original.src.getZ()==original.z&&original.src.getT()==original.t,"原图 Z/T 已改变，请重新绑定");
        final Workflow frozen=fresh?plan.copy():run;
        final int revision=d.revision;
        busy=true;note.setText("正在计算，完成后将在复核点暂停。");d.say("正在执行工作流…");
        new SwingWorker<Analysis,Void>(){
            protected Analysis doInBackground(){
                if(fresh)return frozen.begin(original.src,one);
                Analysis a=original.fork();frozen.advance(a,one);return a;
            }
            protected void done(){
                busy=false;
                try{
                    Analysis result=get();if(!d.isDisplayable())return;
                    check(d.a==original&&revision==d.revision,"当前图像已变化，结果未替换");
                    d.ready();d.noEdits();
                    check(d.nativeLevels().equals(d.lastNative),"副本阈值已改变，请先采纳");
                    run=frozen;d.view(result);showPosition(result);
                    if(result.hold.isEmpty()||one)d.tabs.setSelectedComponent(page);
                }catch(Exception e){Throwable x=e.getCause()==null?e:e.getCause();note.setText(Desk.message(x));d.fail(x);}
            }
        }.execute();
    }
    void action(String op)throws Exception{
        check(!d.batch.active,"批量中请使用「确认并下一张」继续各步骤");
        if(op.equals("fRec")){if(recording)stop();else start(false);return;}
        if(Arrays.asList("fAdd","fUp","fDown","fDrop","fReplace").contains(op)){
            if(recording&&!op.equals("fAdd"))throw new IllegalStateException("请结束录制后再编辑顺序");
            edit(op);return;
        }
        check(!recording,"请先结束流程录制");
        if(op.equals("fLoad")){
            Path f=d.choose("选择流程模板",false,false,null);if(f==null)return;
            Workflow read=Workflow.load(f);
            if(size()>0&&!d.yes("载入后替换当前列表，继续？"))return;
            plan=read;run=null;render(0);note.setText("已载入 "+f.getFileName()+"。先核对通道，再点「从头预览」。");return;
        }
        check(plan!=null,"请先录制或载入流程");plan.validate();
        if(op.equals("fSave")){
            Path f=d.choose("另存为工作流（含所用的纠错模型特征）",false,true,"FijiPilot-"+plan.mode+".fpflow");
            if(f!=null){plan.save(f);note.setText("已保存 "+f.getFileName()+"，可在新图载入。");}return;
        }
        check(!d.recording,"请先停止示范记录");match();
        if(op.equals("fTrial")||op.equals("fBatch")){
            d.noEdits();boolean trial=op.equals("fTrial");
            if(!d.yes(size()+" 步 · 从原图运行，每张最终确认后才导出。"+(trial?"按文件名取前 5 张。":"处理当前目录内支持的文件。")+"\n流程副本会随批次保存，可能包含模型特征。"))return;
            Path in=d.choose("输入目录",true,false,null);if(in==null)return;
            Path out=d.choose("输出父目录",true,false,null);if(out==null)return;
            d.batch.start(in,Desk.newRoot(out,trial?"FlowTrial":"FlowBatch"),trial,plan.copy());return;
        }
        play(op.equals("fRestart"),op.equals("fStep"));
    }
}
