package lens;

import ij.*;
import ij.gui.*;
import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import java.nio.file.Path;
import static lens.Segments.check;

/** A non-modal comparison snapshot. The viewer may locate an error, never
 * place an ROI or change a measurement in the analysis window. */
final class CompareWindow extends JDialog {
    final Desk desk;
    final Analysis owner;
    final Result state;
    final LabelComparison evidence;
    final String title,reference,scope;
    final List<LabelComparison.ObjectInfo> problems=new ArrayList<>();
    final JLabel status=new JLabel("未匹配只表示轮廓差异，请回到原图检查");
    final JButton next=new JButton("下一处"),previous=new JButton("上一处");
    final JButton open=new JButton("查看差异图"),save=new JButton("保存对照");
    int refs,index=-1;
    ImagePlus display;
    static void choose(ReviewUI page){
        Desk d=page.d;
        check(!page.busy&&page.preview==null&&d.work.getRoi()==null,"先处理或取消工作图上的选区与草稿");
        Analysis a=d.a;Result measured=a.result;ImagePlus source=d.work;
        List<ImagePlus> eligible=new ArrayList<>();JComboBox<String> names=new JComboBox<>();
        int[] ids=WindowManager.getIDList();
        if(ids!=null)for(int id:ids){
            ImagePlus p=WindowManager.getImage(id);
            if(p==a.src||p==a.gray||p==d.work||!LabelComparison.plane(p)||p.getWidth()!=a.gray.getWidth()||p.getHeight()!=a.gray.getHeight())continue;
            eligible.add(p);String label=p.getTitle();names.addItem("ID "+id+"   "+label.substring(0,Math.min(70,label.length())));
        }
        check(!eligible.isEmpty(),"请先在 Fiji 打开完整同视野的单平面实例编号图，或只有一个前景值的二值掩膜");
        JComboBox<String> mode=new JComboBox<>(new String[]{"实例编号图 · 0 为背景，每个对象一个正整数","二值掩膜 · 只比较区域，不计对象"});
        JCheckBox ok=new JCheckBox("已核对同一视野、层面和完整标注，未经缩放");
        Object[] prompt={"请选择独立标注。编号可以不同，像素坐标必须一一对应。",names,mode,
            "比较整张图。不裁剪、不自动配准、不保存训练样本。",ok};
        if(JOptionPane.showConfirmDialog(d,prompt,"像析 · 对照标注",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        check(ok.isSelected(),"对照前请核对视野和层面");
        check(a==d.a&&a.result==measured&&source==d.work&&source.getRoi()==null&&!page.busy&&page.preview==null,"当前图像已变动，请重新对照");
        ImagePlus selected=eligible.get(names.getSelectedIndex());
        check(WindowManager.getImage(selected.getID())==selected&&LabelComparison.plane(selected),"标注已关闭或变动，请重新选择");
        start(page,selected,mode.getSelectedIndex()==1);
    }
    static void start(ReviewUI page,ImagePlus label,boolean mask){
        Desk d=page.d;d.ready();
        Analysis a=d.a;Result r=a.result;
        check(!page.busy&&page.preview==null&&r.instances!=null&&LabelComparison.plane(label),"当前图像或标注不可用");
        String title=a.src.getTitle(),ref=label.getTitle();
        String scope="C"+a.p.channel+" Z"+a.z+" T"+a.t+" · "+(a.cellPlan==null?"核 / 颗粒":a.cellPlan.label())+
            " · 人工修正 "+(a.cellEdits.size()+a.instanceEdits.size())+" 次";
        page.busy=true;page.update();page.guide.setText("正在本机比对编号与重叠区域…");d.say("正在核对完整视野…");
        new SwingWorker<LabelComparison,Void>(){
            protected LabelComparison doInBackground(){
                ImagePlus untouched=new ImagePlus("annotation",label.getProcessor().duplicate());
                LabelComparison result=new LabelComparison(r.instances,untouched,mask);
                check(mask||result.predicted.size()==r.rows.size(),"实例编号与明细数不一致，请重新计算");
                check(PixelGuard.same(untouched,label),"对照标注已变化，请重新核对");
                return result;
            }
            protected void done(){
                page.busy=false;if(!d.isDisplayable()||d.a!=a)return;
                page.update();
                try{
                    LabelComparison report=get();d.ready();
                    check(a.result==r&&!d.dirty()&&d.nativeLevels().equals(d.lastNative),"结果已变化，请重新对照");
                    new CompareWindow(d,report,title,ref,scope).setVisible(true);d.say("对照已完成，保留原编号和测量");
                }catch(Exception ex){
                    Throwable error=ex.getCause()==null?ex:ex.getCause();
                    d.fail(error);page.guide.setText(Desk.message(error));
                }
            }
        }.execute();
    }
    CompareWindow(Desk desk,LabelComparison report,String title,String ref,String scope){
        super(desk,"像析 · 标注对照快照",false);
        this.desk=desk;owner=desk.a;state=owner.result;evidence=report;
        this.title=title;reference=ref;this.scope=scope;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        for(LabelComparison.ObjectInfo v:report.reference)if(v.matched==0)problems.add(v);
        refs=problems.size();
        for(LabelComparison.ObjectInfo v:report.predicted)if(v.matched==0)problems.add(v);
        JPanel panel=new JPanel(new BorderLayout(8,8));
        panel.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        JTextArea info=new JTextArea("当前  "+title+"\n参考  "+ref+"\n"+scope+"\n\n"+report.report()+"\n\n"+
            LabelComparison.KEY+"\n未匹配可能是漏检、边界偏差或标注不一致。修改后需再次对照。",12,41);
        info.setEditable(false);info.setLineWrap(true);info.setWrapStyleWord(true);info.setCaretPosition(0);
        info.setFont(UIManager.getFont("Label.font").deriveFont(14f));
        panel.add(new JScrollPane(info),BorderLayout.CENTER);
        JPanel footer=new JPanel(new BorderLayout());footer.add(status,BorderLayout.NORTH);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT));footer.add(actions,BorderLayout.CENTER);
        for(JButton b:new JButton[]{previous,next,open,save})actions.add(b);
        previous.setEnabled(!problems.isEmpty());next.setEnabled(!problems.isEmpty());
        previous.addActionListener(e->step(-1));next.addActionListener(e->step(1));
        open.addActionListener(e->showMap());save.addActionListener(e->write());
        panel.add(footer,BorderLayout.SOUTH);setContentPane(panel);pack();setLocationRelativeTo(desk);
    }
    void showMap(){
        if(display==null||display.getWindow()==null){
            display=evidence.difference.duplicate();display.setTitle("对照快照 · "+title);display.show();
        }
        display.getWindow().toFront();
    }
    void step(int delta){
        if(problems.isEmpty())return;
        index=index==-1?(delta<0?problems.size()-1:0):Math.floorMod(index+delta,problems.size());
        LabelComparison.ObjectInfo v=problems.get(index);showMap();
        Roi pin=new OvalRoi(v.x-9,v.y-9,19,19);pin.setStrokeColor(Color.WHITE);pin.setStrokeWidth(2);
        display.setOverlay(new Overlay(pin));ReviewUI.reveal(display,pin);
        boolean active=desk.a==owner&&owner.result==state&&desk.work!=null&&desk.work.getWindow()!=null;
        if(active)ReviewUI.reveal(desk.work,pin);
        status.setText((index+1)+" / "+problems.size()+" · "+(index<refs?"标注":"当前")+" #"+v.id+
            "  ("+v.x+", "+v.y+")  最佳 IoU "+LabelComparison.fmt(v.best())+(active?"":" · 旧快照"));
        toFront();
    }
    void write(){
        Path parent=desk.choose("选择对照结果父目录",true,false,null);if(parent==null)return;
        save.setEnabled(false);
        new SwingWorker<Path,Void>(){
            protected Path doInBackground()throws Exception{return evidence.save(parent,title,reference,scope);}
            protected void done(){
                save.setEnabled(true);
                try{Path dir=get();status.setText("已保存 · "+dir.getFileName());status.setToolTipText(dir.toString());}
                catch(Exception ex){Throwable error=ex.getCause()==null?ex:ex.getCause();status.setText("未完成 · "+Desk.message(error));}
            }
        }.execute();
    }
}
