package lens;

import ij.ImagePlus;
import ij.process.ImageProcessor;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.Locale;
import java.util.Map;
import javax.swing.*;
import javax.swing.event.*;
import static lens.Controls.*;

/** The scatter plot edits a draft. Only the explicit preview updates measurements. */
final class PairPanel {
    final Desk d;
    final JPanel page=stack();
    final JLabel title=new JLabel(),state=new JLabel();
    final JTextField channel=field("2"),cut=field("0"),lowA=field("1"),lowB=field("1");
    final String[] alg={"otsu","triangle","li","fixed"};
    final String[] choices={"逐图 Otsu","逐图 Triangle","逐图 Li","固定下限"};
    final JComboBox<String> a=new JComboBox<>(choices),b=new JComboBox<>(choices);
    final JTextArea details=area(5),help=area(3);
    final Graph graph=new Graph();
    final JLabel thumb=new JLabel("",JLabel.CENTER);
    Analysis owner;
    private String saved="";
    boolean writing,dirty;
    private Result drawn;
    private void changed(){
        lowA.setEnabled(a.getSelectedIndex()==3);lowB.setEnabled(b.getSelectedIndex()==3);
        if(writing||owner==null)return;
        if(owner.wb())return;
        dirty=true;state.setText("草稿 · 下方是上次预览");
        d.buttons.get("pairMap").setEnabled(false);
    }
    PairPanel(Desk desk){
        d=desk;
        section(page,"01   同一分析区   /   仅限已配准的灰度通道");
        page.add(row(title,state));
        page.add(row("通道 A · 主测量",a,lowA));
        page.add(row(row("B 序号",channel),b,lowB));
        page.add(row("单个对象阳性占比 ≥ %",cut,"0 关闭对象判定"));
        cut.setToolTipText("各通道在对象内的阳性像素百分比均达到指定值时判为双阳性。两种信号可在不同位置。");
        page.add(row(d.primary("pairApply","更新双通道"),d.b("pairReset","还原草稿"),d.b("pairClear","取消双通道"),d.b("pairMap","查看分类图")));
        page.add(row("散点密度 · 点击设下限","品红 A  青 B  黄 双阳性"));
        JPanel pics=new JPanel(new GridLayout(1,2,4,0));pics.setOpaque(false);
        pics.setMaximumSize(new Dimension(2000,155));pics.setPreferredSize(new Dimension(400,150));
        pics.add(graph);pics.add(thumb);page.add(pics);
        details.setText("先在分析页绑定 IF 图，确认计数和 ROI。这里的阳性下限独立于颗粒筛选和分割。");
        JScrollPane result=new JScrollPane(details);result.setMaximumSize(new Dimension(2000,116));page.add(result);
        help.setText("相关性与共定位按 ROI 原始值计算。手绘背景仅校正均值和积分。请用阴性对照核实下限，核对饱和、串色及配准。共定位不证明相互作用。");
        help.setMaximumSize(new Dimension(2000,76));page.add(help);
        page.add(row(d.b("pairDetails","对象明细"),d.b("pairUndo","撤销上一步"),d.b("pairExport","导出本图")));
        DocumentListener watch=new DocumentListener(){
            public void insertUpdate(DocumentEvent e){changed();}
            public void removeUpdate(DocumentEvent e){changed();}
            public void changedUpdate(DocumentEvent e){changed();}
        };
        for(JTextField f:new JTextField[]{channel,lowA,lowB,cut})f.getDocument().addDocumentListener(watch);
        a.addActionListener(e->changed());b.addActionListener(e->changed());
        d.tabs.addTab("双通道",page);update();
    }
    private String level(JComboBox<String> k,JTextField f){
        return k.getSelectedIndex()==3?f.getText().trim():alg[k.getSelectedIndex()];
    }
    void level(JComboBox<String> k,JTextField f,String v){
        for(int i=0;i<3;i++)if(v.equals(alg[i])){k.setSelectedIndex(i);f.setText("1");return;}
        f.setText(v);k.setSelectedIndex(3);
    }
    void reset(){
        owner=d.a;dirty=false;saved=owner==null?"":owner.p.pair;writing=true;
        try{
            PairPlan base=new PairPlan(saved.isEmpty()?((owner!=null&&owner.p.channel==2?"1":"2")+" otsu otsu 0"):saved);
            channel.setText(""+base.channel);cut.setText(Desk.num(base.fraction));
            level(a,lowA,base.a);level(b,lowB,base.b);changed();
            if(owner!=null&&owner.result!=null&&!saved.isEmpty()){
                if(a.getSelectedIndex()!=3)lowA.setText(owner.result.summary.getOrDefault("pairLowA",""));
                if(b.getSelectedIndex()!=3)lowB.setText(owner.result.summary.getOrDefault("pairLowB",""));
            }else{
                lowA.setText("");lowB.setText("");
            }
        }finally{writing=false;}
    }
    private String show(String key){
        String v=owner.result.summary.getOrDefault("pair"+key,"");
        if(v.isEmpty())return "—";
        double n=Double.parseDouble(v);
        return n==(long)n?Long.toString((long)n):String.format(Locale.ROOT,"%.4g",n);
    }
    void update(){
        if(d.a!=owner||owner!=null&&!owner.p.pair.equals(saved))reset();
        boolean ok=owner!=null&&!owner.wb();
        boolean enabled=ok&&owner.second!=null&&!saved.isEmpty();
        title.setText(!ok?"请先绑定 IF 图":"A = C"+owner.p.channel+" · Z"+owner.z+" T"+owner.t);
        if(!dirty)state.setText(enabled?"已预览 · B = C"+owner.second.channel:"尚未启用");
        d.buttons.get("pairApply").setEnabled(ok);
        d.buttons.get("pairMap").setEnabled(enabled&&!dirty&&owner.result.pairMask!=null);
        d.buttons.get("pairClear").setEnabled(enabled);
        d.buttons.get("pairDetails").setEnabled(enabled);
        d.buttons.get("pairUndo").setEnabled(ok&&!owner.history.isEmpty());
        d.buttons.get("pairExport").setEnabled(enabled&&!d.batch.active);
        if(!enabled){
            drawn=null;thumb.setIcon(null);graph.clear();
            details.setText("初次使用请先点「更新双通道」。阈值只判断阳性，不改变 ROI、分割或对象数。可用固定下限，也可分别逐图估算。");
            return;
        }
        if(drawn!=owner.result){
            drawn=owner.result;
            boolean valid=drawn.pairMask!=null;
            if(!dirty){
                writing=true;
                try{
                    if(a.getSelectedIndex()!=3)lowA.setText(drawn.summary.getOrDefault("pairLowA",""));
                    if(b.getSelectedIndex()!=3)lowB.setText(drawn.summary.getOrDefault("pairLowB",""));
                }finally{writing=false;}
            }
            if(valid){
                graph.render(owner,drawn);
                ImagePlus m=drawn.pairMask;
                double factor=142./Math.max(m.getWidth(),m.getHeight());
                thumb.setIcon(new ImageIcon(m.getBufferedImage().getScaledInstance(Math.max(1,(int)(m.getWidth()*factor)),Math.max(1,(int)(m.getHeight()*factor)),Image.SCALE_REPLICATE)));
            }else{thumb.setIcon(null);graph.clear();}
            StringBuilder info=new StringBuilder("ROI  A / B 下限 ").append(show("LowA")).append(" / ").append(show("LowB"))
                .append("   ·   B 均值 ").append(show("MeanB")).append("\n双阳性 ").append(show("BothPercent")).append("%   ·   ").append(show("BothArea")).append(" ").append(drawn.summary.get("areaUnit"))
                .append("\nPearson r  ").append(show("Pearson")).append("    tM1  ").append(show("TM1")).append("    tM2  ").append(show("TM2"));
            if(!show("CountBoth").equals("—"))info.append("\n对象 ").append(drawn.rows.size()).append("   A+ ").append(show("CountA")).append("   B+ ").append(show("CountB")).append("   双阳性 ").append(show("CountBoth"));
            if(owner.cellPlan!=null)info.append("\n对象表按亮核核心和其余区域记录。核心只代表强核信号，不能作完整核质比。");
            for(String warning:drawn.warnings)if(warning.startsWith(PairPlan.PREFIX))info.append("\n").append(warning);
            details.setText(info.toString());details.setCaretPosition(0);
        }
    }
    void action(String id){
        d.ready();
        if(owner!=d.a||owner.wb())throw new IllegalArgumentException("请先绑定 IF 图像");
        if(id.equals("pairReset")){reset();update();return;}
        if(id.equals("pairMap")){
            if(dirty||owner.result.pairMask==null)throw new IllegalArgumentException("请先更新双通道");
            ImagePlus m=owner.result.pairMask.duplicate();
            m.setTitle("ROI · 品红 A · 青 B · 黄 双阳性");m.show();return;
        }
        if(id.equals("pairDetails")){d.action("details");return;}
        if(id.equals("pairExport")){d.action("export");return;}
        if(id.equals("pairUndo")){d.action("undo");return;}
        if(d.vision.draft!=null)throw new IllegalStateException("请先处理视觉候选");
        d.noEdits();
        if(!d.nativeLevels().equals(d.lastNative))throw new IllegalStateException("请先采纳阈值调整");
        String rule="";
        if(id.equals("pairApply")){
            owner.requireReady();
            rule=channel.getText().trim()+" "+level(a,lowA)+" "+level(b,lowB)+" "+cut.getText().trim();
        }else if(!id.equals("pairClear"))throw new IllegalArgumentException("未知双通道操作");
        if(!rule.equals(owner.p.pair)){
            PairPlan.set(owner,rule,true);
            d.recordChange("双通道定量");
        }
        reset();d.refresh();d.say(rule.isEmpty()?"已取消双通道":"双通道已更新，光标点散点图可预设新下限");
    }
    final class Graph extends JPanel{
        BufferedImage data;
        int xmax,ymax,tx,ty;
        int left(){return 33;}
        int sizeX(){return Math.max(1,getWidth()-left()-9);}
        int sizeY(){return Math.max(1,getHeight()-29);}
        Graph(){
            setPreferredSize(new Dimension(187,148));
            setBackground(new Color(17,36,43));
            setToolTipText("横轴 A 纵轴 B，颜色表示像素密度。点按十字交点设置两路下限，再点更新。");
            addMouseListener(new MouseAdapter(){
                public void mouseClicked(MouseEvent event){
                    if(data==null||owner==null||owner!=d.a||drawn!=owner.result||d.batch.busy)return;
                    int i=event.getX()-left(),j=8+sizeY()-event.getY();
                    if(i<0||j<0||i>sizeX()||j>sizeY())return;
                    level(a,lowA,""+Math.max(1,Math.round(i*xmax/(double)sizeX())));
                    level(b,lowB,""+Math.max(1,Math.round(j*ymax/(double)sizeY())));
                }
            });
        }
        void clear(){data=null;repaint();}
        void render(Analysis t,Result r){
            ImageProcessor x=t.gray.getProcessor(),y=t.second.image.getProcessor(),roi=r.pairMask.getProcessor();
            Map<String,String> s=r.summary;
            tx=Integer.parseInt(s.get("pairLowA"));ty=Integer.parseInt(s.get("pairLowB"));
            xmax=Math.max(tx,Integer.parseInt(s.get("pairPeakA")));ymax=Math.max(ty,Integer.parseInt(s.get("pairPeakB")));
            int[] bins=new int[128*128];int max=1;
            for(int k=0;k<roi.getPixelCount();k++)if(roi.get(k)>0){
                int i=x.get(k)*127/xmax,j=127-y.get(k)*127/ymax;
                max=Math.max(max,++bins[j*128+i]);
            }
            data=new BufferedImage(128,128,BufferedImage.TYPE_INT_RGB);
            for(int j=0;j<bins.length;j++){
                double f=Math.log1p(bins[j])/Math.log1p(max);
                data.setRGB(j%128,j/128,bins[j]==0?0x10232e:new Color((int)(38+205*f),(int)(122+122*f),(int)(176-50*f)).getRGB());
            }
            repaint();
        }
        protected void paintComponent(Graphics g){
            super.paintComponent(g);if(data==null)return;
            int w=sizeX(),h=sizeY(),x=left(),y=8;
            g.drawImage(data,x,y,w+1,h+1,null);g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,10));
            g.setColor(Color.WHITE);g.drawString("B",4,h/2);g.drawString(""+ymax,1,y+6);g.drawString("0",x-8,h+y+4);
            g.drawString("A",x+w/2,h+y+15);g.drawString(""+xmax,x+w-31,h+y+15);
            g.setColor(new Color(255,200,111));
            g.drawLine(x+tx*w/xmax,y,x+tx*w/xmax,y+h);
            g.drawLine(x,y+h-ty*h/ymax,x+w,y+h-ty*h/ymax);
        }
    }
}
