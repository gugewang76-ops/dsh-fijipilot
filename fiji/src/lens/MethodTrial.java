package lens;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import java.util.*;
import static lens.Segments.check;

/** Contrast two segmentations on the same input. Neither is a reference.
 * Never choose a method by maximizing or minimizing object count. */
final class MethodTrial {
    final Analysis current,other;
    final FieldSurvey grid;
    final int[] difference;
    final Integer[] order;
    final int changed;
    static String algorithm(Analysis a){return a.result.summary.getOrDefault("seedAlgorithm","");}
    static String alternative(Analysis a){
        if(a==null||a.cellPlan==null)return "";
        if("FP-Broad-1".equals(a.result.summary.get("seedAlternative")))return "broad";
        if("classic".equals(a.cellPlan.method)||"broad".equals(a.cellPlan.method)&&
            "culture".equals(a.result.summary.get("seedDomain")))return "auto";
        return "classic";
    }
    static String label(String method){
        switch(method){case "broad":return "宽胞质";case "auto":return "自动选法";default:return "经典核引导";}
    }
    static String caption(Analysis a){
        switch(algorithm(a)){
            case "FP-Broad-1":return "宽胞质";
            case "FP-Culture-1":return "培养细胞";
            case "FP-Tissue-2":return "组织模型";
            case "FP-Irregular-1":return "旧组织模型";
            default:return "经典核引导";
        }
    }
    MethodTrial(Analysis a){
        current=a;
        String mode=alternative(a);check(!mode.isEmpty(),"请先运行核引导");
        CellPlan p=a.cellPlan;PixelGuard.check(a);
        Params recipe=a.p.copy();
        other=new Analysis(a.src,recipe,null);
        check(other.z==a.z&&other.t==a.t&&Objects.equals(a.sourceName,other.sourceName)&&PixelGuard.same(a.gray,other.gray),
            "原图已更新，请重新绑定后比较");
        new CellPlan(p.nucleus,p.body,true,p.min,mode).run(other);
        PixelGuard.check(a);PixelGuard.check(other);
        check(PixelGuard.same(a.cellOutput.bodyImage,other.cellOutput.bodyImage)&&
              PixelGuard.same(a.cellOutput.nuclearImage,other.cellOutput.nuclearImage)&&
              (a.second==null||other.second!=null&&PixelGuard.same(a.second.image,other.second.image)),
              "辅助通道不一致，请重新绑定后比较");
        grid=new FieldSurvey(a);
        difference=grid.differences(other.result.instances.getProcessor());
        int nonzero=0;order=new Integer[grid.total];
        for(int i=0;i<order.length;i++){order[i]=i;if(difference[i]>0)nonzero++;}
        changed=nonzero;
        Arrays.sort(order,Comparator.comparingInt(i->-difference[i]));
    }
    static boolean replaceable(Desk d,Analysis a){
        return d.a==a&&!d.recording&&!d.flow.recording&&!d.batch.active&&a.program==null&&
            a.instanceModel==null&&!a.hasFeedback()&&(a.survey==null||!a.survey.started())&&
            d.work!=null&&d.work.getWindow()!=null&&d.work.getRoi()==null;
    }
    static void open(ReviewUI ui){
        Desk d=ui.d;Analysis a=d.a;Result previous=a.result;
        d.noEdits();check(d.work.getRoi()==null&&a.cellPlan!=null,"请先运行核引导并完成手动标记");
        int revision=d.revision;
        ui.busy=true;ui.update();ui.guide.setText("正在同一图像上生成对照分割，原结果保持不变…");
        new SwingWorker<MethodTrial,Void>(){
            protected MethodTrial doInBackground(){return new MethodTrial(a);}
            private void unchanged(){
                check(d.isDisplayable()&&d.a==a&&a.result==previous&&d.revision==revision,"分析已更新，请重新比较");
                d.ready();d.noEdits();PixelGuard.check(a);
            }
            protected void done(){
                try{
                    MethodTrial trial=get();unchanged();
                    Window w=new Window(d,trial);
                    w.setVisible(true);
                    if(!w.chosen){d.say("已保留当前方法，未更改计数");return;}
                    unchanged();PixelGuard.check(trial.other);
                    check(replaceable(d,a)&&Objects.equals(a.src.getTitle(),a.sourceName),"原结果、图像或复核标记已更新，未替换");
                    trial.other.events.add("人工查看分割差异后改用 "+trial.other.cellPlan.code()+" · 原方法 "+a.cellPlan.code());
                    d.view(trial.other);d.tabs.setSelectedComponent(ui.page);
                    String mode=trial.other.cellPlan.method;
                    d.personal.route.setSelectedIndex(mode.equals("broad")?5:mode.equals("auto")?0:2);
                    d.personal.weak.setSelected(true);
                    d.say("已应用对照方法 · 请重新复核后再导出或保存流程");
                }catch(Exception err){d.fail(err.getCause()==null?err:err.getCause());}
                finally{ui.busy=false;if(d.isDisplayable())ui.update();}
            }
        }.execute();
    }
    static final class Window extends JDialog {
        final MethodTrial trial;
        final JComboBox<String> channel=new JComboBox<>(ReviewCrop.VIEWS);
        final JLabel status=new JLabel();
        final JLabel[] views={new JLabel(),new JLabel(),new JLabel()};
        final JButton back=new JButton("上块"),next=new JButton("下块"),apply=new JButton("改用右图方法"),close=new JButton("保留当前");
        int index,side;
        boolean chosen;
        Window(Desk d,MethodTrial t){
            super(d,"像析 · 比较分割方法",true);
            trial=t;channel.setSelectedIndex(3);
            Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            side=Math.max(158,Math.min(410,Math.min((screen.width-82)/3,screen.height-245)));
            String[] titles={"原信号","当前 · "+caption(t.current)+" · "+t.current.result.rows.size()+" 个","对照 · "+caption(t.other)+" · "+t.other.result.rows.size()+" 个"};
            JPanel main=new JPanel(new BorderLayout(6,6));
            main.setBorder(BorderFactory.createEmptyBorder(10,12,12,12));
            JPanel grid=new JPanel(new GridLayout(1,3,4,0));
            for(int i=0;i<views.length;i++){
                JPanel part=new JPanel(new BorderLayout(0,4));
                part.add(new JLabel(titles[i],SwingConstants.CENTER),BorderLayout.NORTH);
                part.add(views[i],BorderLayout.CENTER);grid.add(part);
            }
            main.add(grid,BorderLayout.CENTER);
            JPanel upper=new JPanel(new BorderLayout());upper.add(status,BorderLayout.CENTER);upper.add(channel,BorderLayout.EAST);
            main.add(upper,BorderLayout.NORTH);
            JPanel lower=new JPanel(new GridLayout(0,1,1,3));
            lower.add(new JLabel("按轮廓差异排序。三图使用同一局部显示范围。差异和计数均不表示哪个结果更准确。"));
            boolean editable=replaceable(d,t.current);
            apply.setEnabled(editable&&t.changed>0);
            lower.add(new JLabel(!editable?"已有修正、复核、流程或批次进行中，仅供查看。对照图不含个人分合或手工调整。":
                t.changed==0?"两种方法当前的轮廓相同。":"仅在点击改用后替换全图。请先核实边缘、过曝、漏核及粘连，再决定复用哪种方法。"));
            JPanel buttons=new JPanel();for(JButton b:new JButton[]{back,next,apply,close})buttons.add(b);lower.add(buttons);
            back.setEnabled(t.grid.total>1);next.setEnabled(t.grid.total>1);
            back.addActionListener(e->{index=(index+t.grid.total-1)%t.grid.total;showBlock();});
            next.addActionListener(e->{index=(index+1)%t.grid.total;showBlock();});
            channel.addActionListener(e->showBlock());
            close.addActionListener(e->dispose());
            apply.addActionListener(e->{if(apply.isEnabled()){chosen=true;dispose();}});
            main.add(lower,BorderLayout.SOUTH);
            JScrollPane scroll=new JScrollPane(main);scroll.setBorder(null);setContentPane(scroll);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);getRootPane().setDefaultButton(close);
            showBlock();pack();setSize(Math.min(screen.width-20,getWidth()+15),Math.min(screen.height-20,getHeight()+5));setLocationRelativeTo(d);
        }
        void showBlock(){
            FieldSurvey g=trial.grid;int b=trial.order[index];
            Rectangle crop=g.crop(b);int n=crop.width;
            status.setText("第 "+(index+1)+" / "+g.total+" 块 · 列 "+(b%g.columns+1)+" 行 "+(b/g.columns+1)+" · "+trial.changed+" 块有差异");
            BufferedImage raw=new ReviewCrop(trial.current,crop.x,crop.y,n).image(channel.getSelectedIndex());
            for(int j=0;j<3;j++){
                BufferedImage canvas=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);
                Graphics2D p=canvas.createGraphics();p.drawImage(raw,0,0,null);p.dispose();
                if(j>0){
                    ij.process.ImageProcessor labels=(j==1?trial.current:trial.other).result.instances.getProcessor();
                    for(int y=0;y<n;y++)for(int x=0;x<n;x++)
                        if(g.at(x+crop.x,y+crop.y)>=0&&FieldSurvey.edge(labels,x+crop.x,y+crop.y))
                            canvas.setRGB(x,y,j==1?0xffd74d:0x28e6ff);
                }
                views[j].setIcon(new ImageIcon(canvas.getScaledInstance(side,side,Image.SCALE_FAST)));
            }
        }
    }
}
