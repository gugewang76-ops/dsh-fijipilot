package lens;

import ij.ImagePlus;
import ij.io.FileInfo;
import java.awt.*;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;

/** A rule learner for confirmed ImageJ measurements. Never keeps ImagePlus pixel arrays alive. */
final class Teacher {
    final List<Example> samples=new ArrayList<>();

    static final class Example {
        private final WeakReference<ImagePlus> ref;
        private final String file;
        final String title;
        final int z,t,locks,events,menus,edits,warnings;
        final Params p;
        final boolean decision, fallback;
        final double dx,dy;

        Example(Analysis a,Example previous){
            p=a.p.copy();
            z=a.z;t=a.t;locks=a.locked.size();warnings=a.result==null?0:a.result.warnings.size();
            ref=new WeakReference<>(a.src);file=fileId(a.src);
            String raw=a.src.getTitle();
            title=(raw==null?"未命名":raw.replaceAll("[\\r\\n\\t]"," ").replaceFirst("^.*[/\\\\]",""));
            dx=a.gray.getCalibration().pixelWidth;dy=a.gray.getCalibration().pixelHeight;
            int count=0,commands=0;
            boolean manual=false,failed=false;
            for(String e:a.events){
                if(e.startsWith("菜单"))commands++;
                if(e.startsWith("采纳")||e.startsWith("手工")||e.startsWith("撤销"))count++;
                if(e.contains("Otsu 不可用")||e.contains("自动阈值不可用"))failed=true;
            }
            for(Analysis.Snapshot h:a.history)if(!Objects.equals(p.threshold,h.p.threshold))manual=true;
            events=count;menus=commands;fallback=failed;decision=manual;edits=previous==null?0:previous.edits+1;
        }
        private static String fileId(ImagePlus im){
            FileInfo f=im.getOriginalFileInfo();
            if(f==null||f.fileName==null||f.directory==null||f.directory.isEmpty())return null;
            try{return Paths.get(f.directory,f.fileName).toAbsolutePath().normalize().toString();}
            catch(InvalidPathException ex){return null;}
        }
        boolean same(Analysis a){
            return p.mode.equals(a.p.mode)&&p.channel==a.p.channel&&z==a.z&&t==a.t&&
                (ref.get()==a.src || file!=null&&file.equals(fileId(a.src)));
        }
        String plane(){return "C"+p.channel+" · Z"+z+" T"+t+" · "+p.expectedBits+" bit";}
        String settings(){
            if("WB".equals(p.mode))return p.lanes+" 泳道 × "+p.rows+" 排 · "+p.boxW+"×"+p.boxH+" px";
            return method(p.threshold)+" "+num(p.low)+"–"+num(p.high)+" · "+area(p);
        }
        String notes(){
            return (locks>0?"手调 "+locks+" 处  ":"")+(edits>0?"已更新 "+edits+" 次  ":"")+
                (warnings>0?"警告 "+warnings+" 项":"");
        }
    }

    int size(){return samples.size();}
    void add(Analysis a){
        Objects.requireNonNull(a,"请先选择图片");a.p.validate();
        Example previous=null;
        for(Example s:samples)if(s.same(a)){previous=s;break;}
        Example e=new Example(a,previous);
        if(previous!=null)samples.remove(previous);
        samples.add(e);
    }
    void clear(){samples.clear();}
    String summary(){
        int wb=0;for(Example s:samples)if("WB".equals(s.p.mode))wb++;
        if(samples.isEmpty())return "尚未收录示范";
        Example last=samples.get(samples.size()-1);
        List<Example> same=new ArrayList<>();
        for(Example item:samples)if(item.p.mode.equals(last.p.mode))same.add(item);
        String heading="IF "+(size()-wb)+" 项 · WB "+wb+" 项    最近 "+last.p.mode+" 示范\n"+last.settings()+"\n";
        try{
            Plan plan=new Plan(same);
            String method=plan.wb?(plan.p.autoBands?"逐图估计布局":"固定布局，逐图定位"):
                region(plan.p.region)+" · "+method(plan.p.threshold);
            return heading+"建议  "+method+"\n"+(plan.uncertain?"有差异或需复核，点「审核规则」检查。":"可在「审核规则」中修改并另存。");
        }catch(IllegalArgumentException problem){return heading+problem.getMessage();}

    }
    static String num(double x){return x==(long)x?Long.toString((long)x):Double.toString(x);}
    static String area(Params p){return num(p.minArea)+(p.physical?" μm²":" px²");}
    static String structure(Params p){
        return p.structureChannel==0?"目标通道 C"+p.channel:"结构通道 C"+p.structureChannel;
    }
    static String method(String s){
        switch(s){
        case "fixed":return "固定";
        case "review":return "预设并复核";
        case "triangle":return "Triangle";
        case "li":return "Li";
        default:return "Otsu";
        }
    }
    static String region(String s){
        switch(s){
        case "fixed":return "本批同坐标";
        case "manual":return "逐图手绘";
        case "auto":return "前景预设后复核";
        default:return "整图";
        }
    }
    static <T> int distinct(List<Example> list,Function<Example,T> key){
        Set<T> values=new HashSet<>();for(Example s:list)values.add(key.apply(s));return values.size();
    }

    static final class Plan {
        final Params p;
        final List<Example> used;
        final List<String> facts=new ArrayList<>();
        final boolean wb;
        boolean uncertain=false;
        void flag(String text){uncertain=true;facts.add("核对　"+text);}
        void info(String text){facts.add("依据　"+text);}
        Plan(List<Example> data){
            if(data.isEmpty())throw new IllegalArgumentException("请至少勾选一项示范");
            used=new ArrayList<>(data);p=used.get(used.size()-1).p.copy();
            wb="WB".equals(p.mode);p.channelLabel="";
            if(distinct(used,e->e.p.mode)>1)throw new IllegalArgumentException("WB 与 IF 需要分别生成模板");
            if(distinct(used,e->e.p.expectedBits)>1)throw new IllegalArgumentException("位深不同，请分开学习，避免直接套用灰度范围");
            if(distinct(used,e->e.p.pair)>1)throw new IllegalArgumentException("双通道或阳性判定不同，请分别生成模板");
            if(distinct(used,e->e.p.channel)>1)throw new IllegalArgumentException("通道号不同，请只勾选使用同一目标通道的示范");
            if(used.size()==1)flag("仅有一个示范，暂时逐张确认。可以再收录一张不同视野。");
            if(used.stream().anyMatch(e->e.warnings>0))flag("有示范带有测量警告，请回看这些图。");
            if(distinct(used,e->e.z+"/"+e.t)>1)flag("Z 或时间点不同。模板不指定层号，批次沿用代表图所选层。");
            if(wb){
                boolean shape=distinct(used,e->e.p.boxW+"/"+e.p.boxH)>1;
                boolean lanes=distinct(used,e->e.p.lanes+"/"+e.p.rows)>1;
                boolean polarity=distinct(used,e->e.p.dark)>1;
                p.autoBands=shape||lanes||polarity||used.stream().anyMatch(e->e.p.autoBands);
                if(shape||lanes||polarity)flag("框尺寸、泳道布局或明暗方向有变化，建议重新估计后确认。请检查内参所在排。");
                if(!p.autoBands)info("保留 "+p.lanes+" 泳道、"+p.rows+" 排和 "+p.boxW+" × "+p.boxH+" px。位置逐图重新寻找。");
                if(distinct(used,e->e.p.gap)>1)flag("背景间距有差异，暂用最后一项的 "+p.gap+" px。");
                if(used.stream().anyMatch(e->e.locks>0))info("手动移框仅属于原图。新图重新定位条带和背景，保留泳道编号。");
                p.review="all";
            }else{
                if(!p.pair.isEmpty())info(new PairPlan(p.pair).label()+"，固定下限沿用原值，其余策略逐通道重算。");
                boolean sameMethod=distinct(used,e->e.p.threshold)==1;
                int n=distinct(used,e->num(e.p.low)+"/"+num(e.p.high));
                if(!sameMethod||used.stream().anyMatch(e->e.fallback)){
                    flag("方法不一致或有自动阈值失败，建议逐图重新预设并确认。");p.threshold="review";
                }else if("fixed".equals(p.threshold)){
                    if(n>1||used.size()==1){
                        flag("手调值无法确定为通用阈值。若本批来自同一对照，请选择固定值并核对上下限。");
                        p.threshold="review";
                    }else info("所选示范均明确使用同一数值范围，建议固定；仍需检查曝光与对照。");
                }else if("review".equals(p.threshold))info("沿用逐图 Otsu 预设及人工确认。");
                else info("沿用 "+method(p.threshold)+" 算法。观测到 "+n+" 组阈值，新图重新计算。");
                if(used.stream().anyMatch(e->e.decision))info("检测到算法和手调之间的切换。未将差值推广成自动偏移。");
                List<Example> foreground=new ArrayList<>();
                for(Example s:used)if(s.p.region.equals("auto"))foreground.add(s);
                if(!foreground.isEmpty()){
                    p.structureChannel=foreground.get(foreground.size()-1).p.structureChannel;
                    if(distinct(foreground,e->e.p.structureChannel)>1)
                        flag("前景来源通道有差异，暂用最后一次前景示范的"+structure(p)+"。请确认标记一致。");
                    else info("自动前景依据"+structure(p)+"。定量目标保持 C"+p.channel+"。");
                }else p.structureChannel=0;
                if(distinct(used,e->e.p.region)>1||"fixed".equals(p.region)){
                    flag("分析范围不同或依赖本批坐标，改为逐图手绘。");p.region="manual";
                }else info("分析范围采用"+region(p.region)+"，不保存原图轮廓。");
                if(distinct(used,e->area(e.p))>1)flag("最小面积或单位有变化，暂用最后一项的 "+area(p)+"，请核对。");
                else if(p.physical)info("固定 "+area(p)+"，按每张图空间标尺计算对应像素数。");
                else info("固定 "+area(p)+"，请确认像素尺寸是否一致。");
                if(!p.physical&&distinct(used,e->e.dx+"/"+e.dy)>1)flag("各图像素标尺不同，相同像素面积可能代表不同实际面积。");
                if(distinct(used,e->e.p.background)>1){
                    flag("部分示范手绘背景，建议新图逐张指定。");p.background=true;
                }
                if(distinct(used,e->e.p.watershed+"/"+e.p.splitTouching+"/"+e.p.dense+"/"+e.p.excludeEdge)>1)flag("分水岭或排边缘设置有变，暂用最后一项的选择。");
                if(uncertain||used.stream().anyMatch(e->"all".equals(e.p.review)))p.review="all";
            }
            if(used.stream().anyMatch(e->e.menus>0))info("原生菜单仅留操作记录。只重用当前面板列出的测量方式。");
            p.validate();
        }
        String evidence(Params finalRules){
            StringBuilder b=new StringBuilder("像析 FijiPilot  ·  示范与审核记录\n");
            b.append("采纳的示范 ").append(used.size()).append(" 项，按收录顺序排列。省略文件名、坐标和原图。\n");
            int i=0;
            for(Example e:used){
                b.append("\n").append(++i).append("   ").append(e.plane()).append("   ").append(e.settings())
                 .append("   ").append(e.notes()).append("\n");
                if(!wb)b.append("    区域 ").append(region(e.p.region)).append("auto".equals(e.p.region)?"（"+structure(e.p)+"）":"").append("，指定背景 ").append(e.p.background)
                     .append("，分水岭 ").append(e.p.watershed).append("，粘连核 ").append(e.p.splitTouching).append("，密集核 ").append(e.p.dense).append("，排边缘 ").append(e.p.excludeEdge).append("\n");
                b.append("    编辑与采纳 ").append(e.events).append(" 条，原生菜单 ").append(e.menus).append(" 条\n");
            }
            b.append("\n");for(String fact:facts)b.append(fact).append("\n");
            b.append("\n建议规则\n").append(describe(p)).append("\n审核后保存的规则\n").append(describe(finalRules)).append("\n");
            return b.toString();
        }
    }
    static String describe(Params p){
        String base=p.mode+" · C"+p.channel+" · "+p.expectedBits+" bit\n";
        if("WB".equals(p.mode)){
            base+=(p.autoBands?"逐图估计并审核，初始设置":"固定布局，逐图重新定位")+"  "+p.lanes+
                " 泳道 × "+p.rows+" 排，"+p.boxW+" × "+p.boxH+" px，"+(p.dark?"暗带":"亮带")+"，背景间距 "+p.gap+" px";
        }else{
            base+=region(p.region)+("auto".equals(p.region)?"（"+structure(p)+"）":"")+" · "+method(p.threshold);
            if("fixed".equals(p.threshold))base+=" "+num(p.low)+"–"+num(p.high);
            base+=" · 最小面积 "+area(p)+"\n"+(p.background?"每图取背景":"不扣背景")+
                (p.dense?" · 密集核":p.splitTouching?" · 粘连核":p.watershed?" · 分水岭":"")+(p.excludeEdge?" · 排边缘":"");
        }
        if(!p.pair.isEmpty())base+="\n"+new PairPlan(p.pair).label();
        return base+"\n"+("all".equals(p.review)?"逐张确认":"警告与需人工操作的步骤确认");
    }
    static Path notesFor(Path file){return file.resolveSibling(file.getFileName()+".notes.txt");}
    static void save(Path file,Plan plan,Params approved,boolean notes)throws IOException{
        Path evidence=notesFor(file);
        if(notes&&Files.exists(evidence,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(evidence.toString());
        Store.saveTemplate(file,approved);
        if(notes){
            try{Files.write(evidence,plan.evidence(approved).getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);}
            catch(IOException e){throw new IOException("模板已保存，审核记录写入失败。"+e.getMessage(),e);}
        }
    }

    static class Choices extends AbstractTableModel {
        final List<Example> all;final boolean[] selected;
        String[] columns={"参与","示范图","平面","最终取值","复核"};
        Choices(List<Example> list){all=list;selected=new boolean[list.size()];Arrays.fill(selected,true);}
        public int getRowCount(){return all.size();}
        public int getColumnCount(){return columns.length;}
        public String getColumnName(int c){return columns[c];}
        public Class<?> getColumnClass(int c){return c==0?Boolean.class:String.class;}
        public boolean isCellEditable(int r,int c){return c==0;}
        public Object getValueAt(int r,int c){
            Example s=all.get(r);
            switch(c){
            case 0:return selected[r];
            case 1:return (r+1)+" · "+s.title;
            case 2:return s.plane();
            case 3:return s.settings();
            default:return s.notes();
            }
        }
        public void setValueAt(Object v,int r,int c){if(c==0){selected[r]=Boolean.TRUE.equals(v);fireTableCellUpdated(r,c);}}
        List<Example> included(){
            List<Example> result=new ArrayList<>();
            for(int i=0;i<selected.length;i++)if(selected[i])result.add(all.get(i));
            return result;
        }
    }

    static final Color ACCENT=new Color(3,100,94),INK=new Color(22,47,59);
    static JLabel heading(String text){
        JLabel l=new JLabel(text);l.setFont(l.getFont().deriveFont(Font.BOLD,15f));l.setForeground(ACCENT);
        l.setBorder(new EmptyBorder(4,0,6,0));return l;
    }
    static JTextArea notes(String text){
        JTextArea result=new JTextArea(text);
        result.setEditable(false);result.setOpaque(false);result.setForeground(INK);
        result.setLineWrap(true);result.setWrapStyleWord(true);result.setBorder(new EmptyBorder(4,4,4,4));
        result.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,13));return result;
    }
    static JScrollPane fit(JComponent panel,int width,int height){
        Rectangle r=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        JScrollPane scroll=new JScrollPane(panel);scroll.setBorder(null);
        scroll.setPreferredSize(new Dimension(Math.max(250,Math.min(r.width-114,width)),Math.max(170,Math.min(r.height-188,height))));
        scroll.getVerticalScrollBar().setUnitIncrement(16);return scroll;
    }
    static final String[] methods={"otsu","triangle","li","fixed","review"};
    static final String[] regions={"full","auto","manual"};
    static final class Editor extends JPanel {
        final Plan plan;
        final JPanel fields=new JPanel(new GridBagLayout());
        final Map<String,JTextField> text=new LinkedHashMap<>();
        final JCheckBox background=new JCheckBox("逐图手绘背景"),split=new JCheckBox("分水岭"),touch=new JCheckBox("粘连核"),dense=new JCheckBox("密集核"),edge=new JCheckBox("排除边缘"),
            log=new JCheckBox("同时保存示范依据与审核记录",true),dark=new JCheckBox("亮底暗带"),paired=new JCheckBox("内参排");
        final JComboBox<String> rule=new JComboBox<>(new String[]{"逐图 Otsu","逐图 Triangle","逐图 Li","固定原始灰度区间","每图 Otsu 后手动确认"}),
            regionBox=new JComboBox<>(new String[]{"整图","前景预设并确认","每图手绘"}),
            layout=new JComboBox<>(new String[]{"固定布局，位置逐图定位","每图估计布局并确认"}),
            review=new JComboBox<>(new String[]{"每张确认","仅警告与人工步骤确认"});
        int line=0;
        Editor(Plan value){
            super(new BorderLayout(0,6));plan=value;Params p=value.p;
            add(heading("02   审核复用规则   /   "+p.mode+" · C"+p.channel+" · "+p.expectedBits+" bit"),BorderLayout.NORTH);
            JPanel content=new JPanel(new BorderLayout(0,6));
            if(plan.wb){
                layout.setSelectedIndex(p.autoBands?1:0);paired.setSelected(p.rows==2);dark.setSelected(p.dark);
                pair("定位方案",layout);
                pair("布局或初值",inline(field("泳道",p.lanes),new JLabel("泳道"),paired,dark));
                pair("等大框或初值",inline(field("宽",p.boxW),new JLabel("×"),field("高",p.boxH),new JLabel("px")));
                pair("局部背景间距",inline(field("间距",p.gap),new JLabel("px")));
            }else{
                regionBox.setSelectedIndex(Arrays.asList(regions).indexOf(p.region));
                rule.setSelectedIndex(Arrays.asList(methods).indexOf(p.threshold));
                pair("分析区域",inline(regionBox,background));
                JTextField source=field("结构通道",p.structureChannel);
                pair("结构通道",inline(source,new JLabel("0 沿用目标通道，仅预设前景时使用")));
                source.setEnabled(regionBox.getSelectedIndex()==1);
                regionBox.addActionListener(ev->source.setEnabled(regionBox.getSelectedIndex()==1));
                pair("荧光阈值",rule);
                JTextField low=field("下限",p.low),high=field("上限",p.high);
                pair("固定阈值区间",inline(low,new JLabel("至"),high));
                Runnable activate=()->{boolean on=rule.getSelectedIndex()==3;low.setEnabled(on);high.setEnabled(on);};
                activate.run();rule.addActionListener(e->activate.run());
                pair("最小面积",inline(field("最小面积",p.minArea),new JLabel(p.physical?"μm²":"px²"),split,touch,dense,edge));
                touch.setSelected(p.splitTouching);dense.setSelected(p.dense);
                dense.addActionListener(e->{if(dense.isSelected()){touch.setSelected(true);split.setSelected(true);}});
                touch.addActionListener(e->{if(touch.isSelected())split.setSelected(true);else dense.setSelected(false);});
                split.addActionListener(e->{if(!split.isSelected()){touch.setSelected(false);dense.setSelected(false);}});
                background.setSelected(p.background);split.setSelected(p.watershed);edge.setSelected(p.excludeEdge);
            }
            review.setSelectedIndex("all".equals(p.review)?0:1);pair("人工复核",review);pair("保存选项",log);
            content.add(fields,BorderLayout.NORTH);
            JPanel why=new JPanel(new BorderLayout());
            why.add(heading("如何得出这些建议"),BorderLayout.NORTH);
            JTextArea facts=notes(String.join("\n",value.facts)+"\n更改规则只影响新模板。确认后请用未参与示范的图片试跑。");
            facts.setColumns(35);facts.setSize(500,400);
            why.add(facts);content.add(why);add(content);
        }
        JTextField field(String label,double n){
            JTextField f=new JTextField(num(n),8);text.put(label,f);f.setToolTipText(label);return f;
        }
        static JPanel inline(Component... cs){
            JPanel x=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
            for(Component c:cs)x.add(c);
            return x;
        }
        void pair(String label,JComponent field){
            GridBagConstraints c=new GridBagConstraints();c.gridx=0;c.gridy=line++;c.anchor=GridBagConstraints.WEST;
            c.insets=new Insets(4,4,4,12);fields.add(new JLabel(label),c);
            c.gridx=1;c.weightx=1;c.fill=GridBagConstraints.HORIZONTAL;fields.add(field,c);
        }
        double read(String label){
            try{double n=Double.parseDouble(text.get(label).getText().trim());if(Double.isFinite(n))return n;}
            catch(NumberFormatException ignored){}
            throw new IllegalArgumentException(label+"需要填写有效数字");
        }
        int intField(String label){
            double n=read(label);if(n!=(int)n)throw new IllegalArgumentException(label+"需要填写整数");
            return (int)n;
        }
        Params approved(){
            Params p=plan.p.copy();p.review=review.getSelectedIndex()==0?"all":"errors";
            if(plan.wb){
                p.autoBands=layout.getSelectedIndex()==1;p.lanes=intField("泳道");p.rows=paired.isSelected()?2:1;p.dark=dark.isSelected();
                p.boxW=intField("宽");p.boxH=intField("高");p.gap=intField("间距");
            }else{
                p.region=regions[regionBox.getSelectedIndex()];p.background=background.isSelected();p.threshold=methods[rule.getSelectedIndex()];
                p.structureChannel=p.region.equals("auto")?intField("结构通道"):0;
                if(p.threshold.equals("fixed")){
                    p.low=read("下限");p.high=read("上限");
                    if((p.expectedBits==8||p.expectedBits==16)&&(p.low<0||p.high>(p.expectedBits==8?255:65535)))
                        throw new IllegalArgumentException("请核对原始灰度区间和位深");
                }
                p.minArea=read("最小面积");p.watershed=split.isSelected();p.splitTouching=p.watershed&&touch.isSelected();p.dense=p.splitTouching&&dense.isSelected();p.excludeEdge=edge.isSelected();
            }
            p.validate();return p;
        }
    }
    static JPanel selection(Choices c,String mode){
        JTable table=new JTable(c);table.setRowHeight(29);table.setFillsViewportHeight(true);
        table.setShowVerticalLines(false);table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] widths={45,160,142,191,160};
        for(int i=0;i<widths.length;i++)table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        JScrollPane scroller=fit(table,721,Math.min(260,Math.max(125,30*c.all.size()+45)));
        JPanel box=new JPanel(new BorderLayout(0,8));
        box.add(heading("01   选择示范   /   "+mode+" · "+c.all.size()+" 项"),BorderLayout.NORTH);
        box.add(scroller,BorderLayout.CENTER);
        box.add(new JLabel("取消勾选可排除单图例外。按收录顺序比较，保留同一平面的最新设置。"),BorderLayout.SOUTH);
        return box;
    }
    void review(Component owner){
        if(samples.isEmpty()){JOptionPane.showMessageDialog(owner,"请先收录一张完成调整的图片。");return;}
        String mode=samples.get(size()-1).p.mode;
        if(distinct(samples,e->e.p.mode)>1){
            Object choice=JOptionPane.showInputDialog(owner,"请选择要学习的示范类型。","像析 · 分开审核",JOptionPane.QUESTION_MESSAGE,null,
                new String[]{"IF","WB"},mode);
            if(choice==null)return;mode=choice.toString();
        }
        List<Example> group=new ArrayList<>();for(Example s:samples)if(mode.equals(s.p.mode))group.add(s);
        Choices choices=new Choices(group);JPanel source=selection(choices,mode);
        while(true){
            if(option(owner,source,"从示范生成规则","取消")!=0)return;
            Plan recommendation;
            try{recommendation=new Plan(choices.included());}
            catch(IllegalArgumentException e){alert(owner,e);continue;}
            Editor edit=new Editor(recommendation);JScrollPane form=fit(edit,650,Math.min(550,edit.getPreferredSize().height+24));
            while(true){
                int pick=option(owner,form,"保存新模板…","返回选图","取消");
                if(pick==1)break;if(pick!=0)return;
                try{
                    Params finalRules=edit.approved();
                    JFileChooser fc=new JFileChooser();fc.setDialogTitle("另存为新模板 · 不覆盖已有文件");
                    fc.setSelectedFile(new java.io.File("FijiPilot-"+mode+".properties"));
                    if(fc.showSaveDialog(owner)!=JFileChooser.APPROVE_OPTION)continue;
                    Path file=fc.getSelectedFile().toPath();
                    if(!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".properties"))
                        file=file.resolveSibling(file.getFileName()+".properties");
                    save(file,recommendation,finalRules,edit.log.isSelected());
                    JOptionPane.showMessageDialog(owner,"已另存模板 "+file.getFileName()+"\n当前图片未改变。打开代表图后，在「批量与模板」载入模板并试跑。");
                    return;
                }catch(FileAlreadyExistsException e){alert(owner,new IOException("文件已存在，请另取名称。"));}
                catch(IOException|IllegalArgumentException e){alert(owner,e);}
            }
        }
    }
    static int option(Component c,Object body,String... labels){
        return JOptionPane.showOptionDialog(c,body,"像析 FijiPilot · 示范学习",JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,null,labels,labels[0]);
    }
    static void alert(Component owner,Exception e){
        JOptionPane.showMessageDialog(owner,e.getMessage(),"请核对示范",JOptionPane.WARNING_MESSAGE);
    }
}
