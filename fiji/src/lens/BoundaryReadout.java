package lens;

import ij.process.ImageProcessor;
import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.BitSet;
import static lens.BoundaryAdvisor.Hint;
import static lens.Controls.*;
import static lens.Segments.check;

/** Local estimate for the candidate exactly as drawn. No application, registration or feedback. */
final class BoundaryReadout {
    static final class Part {
        int area,core;
        double integral;
        final FloatIntegral exact=new FloatIntegral();
        double mean(){return integral/(double)area;}
        static Part sum(Part x,Part y){
            Part both=new Part();
            both.area=x.area+y.area;both.core=x.core+y.core;
            both.exact.include(x.exact);both.exact.include(y.exact);both.integral=both.exact.value();
            return both;
        }
    }
    final Part first,second,joint;
    final int count,other,channel,nucleus;
    final boolean split,floating;
    static boolean available(Analysis a){
        return a!=null&&a.cellPlan!=null&&!a.cellPlan.single&&a.cellOutput!=null&&a.result!=null&&a.result.instances!=null&&
            (a.gray.getBitDepth()==8||a.gray.getBitDepth()==16||a.gray.getBitDepth()==32);
    }
    private static Part measure(ImageProcessor p,BitSet footprint,int[] pixels,BitSet seen){
        Part q=new Part();
        for(int i:pixels){
            check(i>=0&&i<p.getPixelCount()&&!seen.get(i),"分合范围异常，请重新查找");
            seen.set(i);q.area++;q.exact.add(p.getf(i));if(footprint.get(i))q.core++;
        }
        check(q.area>0,"缺少有效范围");q.integral=q.exact.value();return q;
    }
    private static void verify(Analysis a,Part part,int pos){
        int id=(int)a.result.instances.getProcessor().getf(pos);
        java.util.Map<String,String> row=a.result.rows.get(id-1);
        check(part.area==Integer.parseInt(row.get("pixels"))&&part.integral==Double.parseDouble(row.get("rawSum")),
                "原轮廓读数不一致，请重新分析");
    }
    BoundaryReadout(Analysis a,Hint h){
        check(available(a)&&h!=null&&h.stillFits(a.result),"请在当前整细胞结果中重新选择位置");
        PixelGuard.check(a);
        ImageProcessor p=a.gray.getProcessor();floating=p.getBitDepth()==32;
        BitSet mask=a.cellOutput.nuclearCore;
        BitSet used=new BitSet();
        first=measure(p,mask,h.first,used);second=measure(p,mask,h.second,used);
        joint=Part.sum(first,second);
        count=a.result.rows.size();split=h.split;other=count+(split?1:-1);
        channel=a.p.channel;nucleus=a.cellPlan.nucleus;
        if(split)verify(a,joint,h.first[0]);
        else{verify(a,first,h.first[0]);verify(a,second,h.second[0]);}
    }
    private static JLabel text(String label,boolean strong){
        JLabel c=new JLabel(label,SwingConstants.CENTER);
        c.setForeground(strong?TEAL:NAVY);c.setFont(BASE.deriveFont(strong?Font.BOLD:Font.PLAIN));
        return c;
    }
    private void append(JPanel rows,String role,Part q,boolean combined){
        rows.add(text(role,combined));
        rows.add(text(Integer.toString(q.area),false));rows.add(text(Integer.toString(q.core),false));
        rows.add(text(Desk.num(q.integral),false));rows.add(text(Desk.meanText(q.mean(),3,floating),false));
    }
    JDialog create(Window owner,Analysis a,Hint q){
        JDialog win=new JDialog(owner,"分合前后的原始读数 · 仅预览",Dialog.ModalityType.DOCUMENT_MODAL);
        win.setName("boundary-measurements");win.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel main=new JPanel(new BorderLayout(6,8));main.setBackground(PAPER);main.setBorder(new EmptyBorder(15,16,14,16));
        win.setContentPane(main);
        JLabel heading=text("测量 C"+channel+"    ·    全图计数 "+count+" → "+other+"    ·    "+(split?"备选拆分":"备选合并")+q.evidenceNote(),true);
        heading.setFont(BASE.deriveFont(Font.BOLD,16f));main.add(heading,BorderLayout.NORTH);
        JPanel images=new JPanel(new GridLayout(1,3,5,0));images.setOpaque(false);
        BoundaryCrops signal=new BoundaryCrops(a,q,0,480),overlay=new BoundaryCrops(a,q,3,480);
        for(int i=0;i<3;i++){
            BoundaryCrops.Patch at=new BoundaryCrops.Patch();
            at.show(i==0?signal.signal():overlay.outline(i==2));
            String caption=i==0?"测量通道 C"+channel:i==1?"现有轮廓":"备选轮廓 · 未应用";
            images.add(VisitDetails.pane(at,text(caption,false)));
        }
        main.add(images,BorderLayout.CENTER);
        JPanel foot=new JPanel(new BorderLayout(4,7));foot.setOpaque(false);
        JPanel table=new JPanel(new GridLayout(4,5,0,1));table.setName("boundary-values");
        table.setPreferredSize(new Dimension(600,103));table.setBackground(Color.WHITE);
        for(String title:new String[]{"范围","面积 (px)","核信号 (px)","原始积分","像素均值"})table.add(text(title,true));
        append(table,split?"现有 · 整块":"备选 · 整块",joint,true);
        append(table,split?"备选 · 青":"现有 · 青",first,false);
        append(table,split?"备选 · 金":"现有 · 金",second,false);
        foot.add(table,BorderLayout.NORTH);
        JPanel notes=new JPanel(new GridLayout(2,1,0,1));notes.setOpaque(false);
        notes.add(text("核信号为核通道 C"+nucleus+" 在引导掩膜内的像素数，不能据此判断核个数。紫为核，绿为胞质。",false));
        notes.add(text((signal.clipped()?"图块已裁切，读数含完整轮廓。":"图像仅作局部显示。")+"未扣背景。仅分组变化，整块面积和原始积分不变。",false));
        foot.add(notes,BorderLayout.CENTER);
        JButton back=new JButton("返回继续核对");back.setName("return-from-measurements");back.setFont(BASE);back.addActionListener(e->win.dispose());
        JPanel close=new JPanel(new FlowLayout(FlowLayout.RIGHT,0,0));close.setOpaque(false);close.add(back);foot.add(close,BorderLayout.SOUTH);
        main.add(foot,BorderLayout.SOUTH);
        win.getRootPane().setDefaultButton(back);
        win.getRootPane().registerKeyboardAction(e->win.dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        win.setSize(Math.min(754,screen.width-30),Math.min(536,screen.height-40));
        win.setMinimumSize(new Dimension(Math.min(win.getWidth(),661),Math.min(win.getHeight(),410)));
        win.setLocationRelativeTo(owner);
        return win;
    }
    static void show(Component parent,Analysis a,Hint q){
        JDialog win=new BoundaryReadout(a,q).create(SwingUtilities.getWindowAncestor(parent),a,q);
        try{win.setVisible(true);}finally{win.dispose();}
    }
}
