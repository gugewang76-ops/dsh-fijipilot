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
        if(ProSpc.targeted(a.cellPlan.method))return "auto-tissue-check";
        if(ScaleCells.LARGE.equals(a.cellPlan.method))return "broad";
        if(a.cellPlan.compact)return CompactNuclei.detector(a.cellPlan.method)+(CompactNuclei.radius(a.cellPlan.method)==0?"2":"0");
        if("FP-Broad-1".equals(a.result.summary.get("seedAlternative")))return "broad";
        if("classic".equals(a.cellPlan.method)||"broad".equals(a.cellPlan.method)&&
            "culture".equals(a.result.summary.get("seedDomain")))return "auto";
        return "classic";
    }
    static String label(String method){
        if(CompactNuclei.method(method))return CompactNuclei.radius(method)==0?"仅核":"核外扩 "+CompactNuclei.radius(method)+" px";
        switch(method){case "auto-tissue-check":return "组织＋弱标记补查";case "broad":return "宽胞质";case "auto":return "自动选法";default:return "经典核引导";}
    }
    static String caption(Analysis a){
        switch(algorithm(a)){
            case ScaleCells.SCALES:return "多尺度组织核 · "+label(a.cellPlan.method);
            case ScaleCells.U2OS:return "U2OS 双通道";
            case MosaicNuclei.NAME:return "DAPI 组织核 · "+label(a.cellPlan.method);
            case CompactNuclei.NAME:return "密集小核 · "+label(a.cellPlan.method);
            case CompactNuclei.SECTION:return "切片亮核 · "+label(a.cellPlan.method);
            case "FP-Broad-1":return "宽胞质";
            case "FP-Culture-1":return "培养细胞";
            case ShoreCells.NAME:return "肺组织 proSPC 2";
            case ProSpc.NAME:return "肺组织 proSPC";
            case "FP-Tissue-2":return "组织模型";
            case "FP-Irregular-1":return "旧组织模型";
            default:return "经典核引导";
        }
    }
    MethodTrial(Analysis a){this(a,false);}
    MethodTrial(Analysis a,boolean marker){this(a,marker,false);}
    MethodTrial(Analysis a,boolean marker,boolean shore){
        current=a;
        boolean nuclear=a.cellPlan!=null&&a.cellPlan.compact;
        if(shore)check(marker&&!nuclear&&a.cellPlan!=null&&("FP-Tissue-2".equals(algorithm(a))||ProSpc.NAME.equals(algorithm(a))),"先选组织或 proSPC 方法，再比较 proSPC 2");
        else if(marker)check(a.cellPlan!=null&&(nuclear||"FP-Tissue-2".equals(algorithm(a))||ShoreCells.NAME.equals(algorithm(a))),"请先运行组织或核分割");
        String mode=shore?ShoreCells.METHOD:marker?(nuclear?(CompactNuclei.scales(a.cellPlan.method)?"mosaic":CompactNuclei.section(a.cellPlan.method)?"compact":"section")+CompactNuclei.radius(a.cellPlan.method):ProSpc.METHOD):alternative(a);check(!mode.isEmpty(),"请先运行核引导");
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
    static void open(ReviewUI ui){open(ui,false);}
    static void open(ReviewUI ui,boolean marker){open(ui,marker,false);}
    static void open(ReviewUI ui,boolean marker,boolean shore){
        Desk d=ui.d;Analysis a=d.a;Result previous=a.result;
        d.noEdits();check(d.work.getRoi()==null&&a.cellPlan!=null,"请先运行核引导并完成手动标记");
        int revision=d.revision;
        ui.busy=true;ui.update();ui.guide.setText("正在同一图像上生成对照分割，原结果保持不变…");
        new SwingWorker<MethodTrial,Void>(){
            protected MethodTrial doInBackground(){return new MethodTrial(a,marker,shore);}
            private void unchanged(){
                check(d.isDisplayable()&&d.a==a&&a.result==previous&&d.revision==revision,"分析已更新，请重新比较");
                d.ready();d.noEdits();PixelGuard.check(a);
            }
            protected void done(){
                try{
                    MethodTrial trial=get();unchanged();
                    Window w=new Window(d,trial);
                    w.setVisible(true);
                    if(w.single!=null){
                        unchanged();PixelGuard.check(trial.other);
                        check(ReferenceOutline.available(trial)&&d.work.getRoi()==null&&!d.recording&&!d.flow.recording&&
                            !d.batch.active&&w.single.before==a.result,"图像、流程或选区已变，请重新比较");
                        d.work.setRoi((ij.gui.Roi)w.single.roi.clone());
                        ui.preview=w.single;d.hidden=false;ui.mark.setSelected(true);d.revision++;
                        d.tabs.setSelectedComponent(ui.page);ui.update();d.draw();ReviewUI.reveal(d.work,w.single.roi);
                        d.say("仅预览 · "+w.single.describe()+"。核对后点「采纳轮廓」");
                        return;
                    }
                    if(!w.chosen){d.say("已保留当前方法，未更改计数");return;}
                    unchanged();PixelGuard.check(trial.other);
                    check(replaceable(d,a)&&Objects.equals(a.src.getTitle(),a.sourceName),"原结果、图像或复核标记已更新，未替换");
                    trial.other.events.add("人工查看分割差异后改用 "+trial.other.cellPlan.code()+" · 原方法 "+a.cellPlan.code());
                    d.view(trial.other);d.tabs.setSelectedComponent(ui.page);
                    String mode=trial.other.cellPlan.method;
                    if(CompactNuclei.method(mode)){
                        d.personal.route.setSelectedIndex(CompactNuclei.route(mode));d.personal.rim.setSelectedIndex(CompactNuclei.radius(mode));
                    }else d.personal.route.setSelectedIndex(ShoreCells.METHOD.equals(mode)?10:ProSpc.METHOD.equals(mode)?7:mode.equals("auto-tissue-check")?4:mode.equals("broad")?5:mode.equals("auto")?0:2);
                    d.personal.weak.setSelected(true);
                    d.say("已应用对照方法 · 请重新复核后再导出或保存流程");
                }catch(Exception err){d.fail(err.getCause()==null?err:err.getCause());}
                finally{ui.busy=false;if(d.isDisplayable())ui.update();}
            }
        }.execute();
    }
    static final class Window extends JDialog {
        final MethodTrial trial;
        final JComboBox<String> channel;
        final JLabel status=new JLabel();
        final JLabel[] views={new JLabel(),new JLabel(),new JLabel()};
        final JButton back=new JButton("上块"),next=new JButton("下块"),apply=new JButton("改用右图方法"),close=new JButton("保留当前");
        final JCheckBox showMiss=new JCheckBox("右图看备选");
        final JButton useOne=new JButton("预览这一个");
        final JLabel pointer=new JLabel();
        final JLabel rightTitle=new JLabel("",SwingConstants.CENTER);
        String originalCaption;
        boolean mayReplace;
        final boolean canPick;
        ij.process.ImageProcessor missed;
        PointContour draft,single;
        int index,side;
        boolean chosen;
        Window(Desk d,MethodTrial t){
            super(d,"像析 · 比较分割方法",true);
            canPick=ReferenceOutline.available(t)&&!d.recording&&!d.flow.recording&&!d.batch.active;
            trial=t;channel=new JComboBox<>(ReviewCrop.views(trial.current));channel.setSelectedIndex(3);
            Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            side=Math.max(158,Math.min(410,Math.min((screen.width-82)/3,screen.height-245)));
            String[] titles={"原信号","当前 · "+caption(t.current)+" · "+t.current.result.rows.size()+" 个","对照 · "+caption(t.other)+" · "+t.other.result.rows.size()+" 个"};
            JPanel main=new JPanel(new BorderLayout(6,6));
            main.setBorder(BorderFactory.createEmptyBorder(10,12,12,12));
            JPanel grid=new JPanel(new GridLayout(1,3,4,0));
            for(int i=0;i<views.length;i++){
                JPanel part=new JPanel(new BorderLayout(0,4));
                if(i==2){
                    originalCaption=titles[i];rightTitle.setText(originalCaption);
                    part.add(rightTitle,BorderLayout.NORTH);
                }else part.add(new JLabel(titles[i],SwingConstants.CENTER),BorderLayout.NORTH);
                views[i].setHorizontalAlignment(SwingConstants.CENTER);
                part.add(views[i],BorderLayout.CENTER);grid.add(part);
            }
            main.add(grid,BorderLayout.CENTER);
            JPanel upper=new JPanel(new BorderLayout());upper.add(status,BorderLayout.CENTER);upper.add(channel,BorderLayout.EAST);
            main.add(upper,BorderLayout.NORTH);
            JPanel lower=new JPanel(new GridLayout(0,1,1,3));
            lower.add(new JLabel("按轮廓差异排序。三图使用同一局部显示范围。差异和计数均不表示哪个结果更准确。"));
            if(canPick){
                JPanel option=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));
                option.add(showMiss);option.add(useOne);option.add(pointer);
                lower.add(option);
                showMiss.addActionListener(e->showBlock());
                useOne.addActionListener(e->{if(draft!=null){single=draft;dispose();}});
                views[2].setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
                views[2].addMouseListener(new java.awt.event.MouseAdapter(){
                    public void mouseClicked(java.awt.event.MouseEvent e){
                        if(!SwingUtilities.isLeftMouseButton(e))return;
                        JLabel label=views[2];int dx=e.getX()-(label.getWidth()-side)/2,dy=e.getY()-(label.getHeight()-side)/2;
                        if(dx<0||dy<0||dx>=side||dy>=side)return;
                        Rectangle b=trial.grid.crop(trial.order[index]);
                        pick(b.x+(int)((dx+.5)*b.width/side),b.y+(int)((dy+.5)*b.width/side));
                    }
                });
            }
            boolean editable=replaceable(d,t.current);
            mayReplace=editable&&t.changed>0;
            apply.setEnabled(mayReplace);
            lower.add(new JLabel(!editable?(canPick?"已有核定，不能替换全图。仍可预览未核定区域的单个轮廓。":"已有修正、复核、流程或批次进行中，仅供查看。对照图不含个人分合或手工调整。"):
                t.changed==0?"两种方法当前的轮廓相同。":"仅在点击改用后替换全图。请先核实边缘、过曝、漏核及粘连，再决定复用哪种方法。"));
            JPanel buttons=new JPanel();for(JButton b:new JButton[]{back,next,apply,close})buttons.add(b);lower.add(buttons);
            back.setEnabled(t.grid.total>1);next.setEnabled(t.grid.total>1);
            back.addActionListener(e->{index=(index+t.grid.total-1)%t.grid.total;showBlock();});
            next.addActionListener(e->{index=(index+1)%t.grid.total;showBlock();});
            channel.addActionListener(e->paintViews());
            close.addActionListener(e->dispose());
            apply.addActionListener(e->{if(apply.isEnabled()){chosen=true;dispose();}});
            main.add(lower,BorderLayout.SOUTH);
            JScrollPane scroll=new JScrollPane(main);scroll.setBorder(null);setContentPane(scroll);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);getRootPane().setDefaultButton(close);
            showBlock();pack();setSize(Math.min(screen.width-20,getWidth()+15),Math.min(screen.height-20,getHeight()+5));setLocationRelativeTo(d);
        }
        void pick(int x,int y){
            draft=null;
            try{
                draft=ReferenceOutline.prepare(trial,x,y,showMiss.isSelected());
                pointer.setText((draft.target==null?"补入新对象":draft.target.id==0?"补入备选":"修改一个轮廓")+" · "+draft.count+" px，确认前可改画");
            }catch(IllegalArgumentException ex){pointer.setText(ex.getMessage());}
            useOne.setEnabled(draft!=null);paintViews();
        }
        void showBlock(){
            draft=null;useOne.setEnabled(false);
            pointer.setText(showMiss.isSelected()?"紫色为未计入备选，点击轮廓内选取":"点击右图青色轮廓内，选取单个轮廓");
            paintViews();
        }
        void paintViews(){
            FieldSurvey g=trial.grid;int b=trial.order[index];
            boolean backup=showMiss.isSelected();
            rightTitle.setText(backup?"对照备选 · "+caption(trial.other)+" · 未计入 "+trial.other.result.summary.getOrDefault("possibleMisses","0")+" 处":originalCaption);
            apply.setEnabled(mayReplace&&!backup&&draft==null);
            apply.setToolTipText(backup||draft!=null?"请先关闭备选并清除单个选择，确认全图后再改用":"替换整图方法，不自动纳入漏检备选");
            Rectangle crop=g.crop(b);int n=crop.width;
            status.setText("第 "+(index+1)+" / "+g.total+" 块 · 列 "+(b%g.columns+1)+" 行 "+(b/g.columns+1)+" · "+trial.changed+" 块有差异");
            BufferedImage raw=new ReviewCrop(trial.current,crop.x,crop.y,n).image(channel.getSelectedIndex());
            for(int j=0;j<3;j++){
                BufferedImage canvas=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);
                Graphics2D p=canvas.createGraphics();p.drawImage(raw,0,0,null);p.dispose();
                if(j>0){
                    ij.process.ImageProcessor labels=(j==1?trial.current:trial.other).result.instances.getProcessor();
                    if(j==2&&showMiss.isSelected()){
                        if(missed==null)missed=ReferenceOutline.omissions(trial.other);
                        labels=missed;
                    }
                    for(int y=0;y<n;y++)for(int x=0;x<n;x++)
                        if(g.at(x+crop.x,y+crop.y)>=0&&FieldSurvey.edge(labels,x+crop.x,y+crop.y))
                            canvas.setRGB(x,y,j==1?0xffd74d:showMiss.isSelected()?0xee86ff:0x28e6ff);
                    if(j==2&&draft!=null){
                        for(int y=0;y<n;y++)for(int x=0;x<n;x++)if(draft.roi.contains(x+crop.x,y+crop.y)&&((x+y)&3)==0)
                            canvas.setRGB(x,y,0x66ff99);
                    }
                }
                views[j].setIcon(new ImageIcon(canvas.getScaledInstance(side,side,Image.SCALE_FAST)));
            }
        }
    }
}
