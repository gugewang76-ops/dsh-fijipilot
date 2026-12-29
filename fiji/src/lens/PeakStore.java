package lens;

import ij.gui.Roi;
import ij.io.RoiEncoder;
import java.awt.Color;
import java.awt.Rectangle;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.zip.*;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import lens.LanePeaks.Trace;
import static lens.LanePeaks.*;
import static lens.WholeBlot.check;
import static lens.WholeBlotStore.row;

/** Separate, human-reviewed signed peak integrals. Never appended to bands.csv. */
final class PeakStore {
    private PeakStore(){}
    static final String FORMAT="FijiPilot.peaks.v1";
    static Writer sheet(Path root,String name)throws IOException{
        Writer out=Files.newBufferedWriter(root.resolve(name+".csv"),StandardCharsets.UTF_8,CREATE_NEW);
        out.write('\ufeff');return out;
    }
    private static String note(Peak p,PeakStability s){
        return p.warning()+(p.warning().isEmpty()||s.flag().isEmpty()?"":" · ")+s.flag();
    }
    static Path write(Path parent,LanePeaks book,String name,int z,int frame,Runnable guard)throws IOException{
        int revision=book.revision;
        guard.run();book.verify();
        Path root=Files.createTempDirectory(parent,"FijiPilot-Peaks-");
        Path marker=root.resolve("INCOMPLETE");
        Files.write(marker,Collections.singleton("本次导出未完成，请勿使用"),StandardCharsets.UTF_8,CREATE_NEW);
        WholeBlot.Analysis a=book.source;
        int c=a.settings.channel,bits=a.plane.getBitDepth();
        boolean color=a.marks!=null;
        try(Writer lanes=sheet(root,"lanes");Writer peaks=sheet(root,"peaks");
            Writer profiles=sheet(root,"profiles");Writer shifts=sheet(root,"endpoint-check");
            ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(root.resolve("peaks.zip"),CREATE_NEW))){
            row(lanes,"source","C","Z","T","bits","polarity","lane","role","sampleCode","state","x","y","width","height",
                "offsetPx","proposed","peakCount","area","netSum","review");
            row(peaks,"lane","peak","roi","origin","copyFromLane","x","yStart","yEndInclusive","width","height","yApex",
                "rawSum","baseStart","baseEnd","area","netSum","extremePixels","colorMarks","validTrials","minInclBase","maxInclBase","maxAbsFraction","crossesZero","review");
            row(profiles,"lane","y","width","rawSum","mean","extremePixels","colorMarks","peak","baseline","signedMeanDiff");
            row(shifts,"lane","peak","yStartOffset","yEndOffset","baseNet","testNet","unavailableReason");
            for(Trace t:book.lanes){
                Segments.interrupted();
                boolean use=t.state==State.CONFIRMED,sampled=t.state!=State.EXCLUDED;
                Rectangle span=t.span;
                StringJoiner reviews=new StringJoiner(" / ");
                for(int i=0;i<t.items.size();i++){
                    Peak p=t.items.get(i);PeakStability s=new PeakStability(t,p,i);
                    if(s.review())reviews.add("P"+(i+1)+" "+note(p,s));
                }
                row(lanes,name,c,z,frame,bits,a.dark?"dark":"bright",t.lane,book.map.role(t.lane).code(),
                    book.map.code(t.lane),t.state.name().toLowerCase(Locale.ROOT),sampled?span.x:"",sampled?span.y:"",
                    sampled?span.width:"",sampled?t.n:"",sampled?t.offset:"",sampled?t.hints.size():"",
                    use?t.items.size():"",use?t.total(false):"",use?t.total(true):"",reviews.toString());
                if(!use)continue;
                int k=0;
                for(Peak p:t.items){
                    String id=String.format(Locale.ROOT,"L%03d-P%02d",t.lane,++k);
                    Roi roi=new Roi(span.x,span.y+p.first,span.width,p.size());
                    roi.setName(id);roi.setStrokeColor(new Color(0,151,128));
                    roi.setPosition(c,z,frame);
                    zip.putNextEntry(new ZipEntry(id+".roi"));zip.write(RoiEncoder.saveAsByteArray(roi));zip.closeEntry();
                    PeakStability study=new PeakStability(t,p,k-1);
                    for(PeakStability.Trial trial:study.trials)row(shifts,t.lane,k,trial.left,trial.right,p.net,
                        WholeBlotStore.number(trial.net),trial.reason);
                    row(peaks,t.lane,k,id,p.origin(),p.fromLane==0?"":p.fromLane,span.x,span.y+p.first,span.y+p.last,
                        span.width,p.size(),span.y+p.apex,p.raw,p.base0,p.base1,p.area,p.net,
                        bits==32?"":p.extreme,color?p.marked:"",study.valid,study.valid==0?"":study.low,study.valid==0?"":study.high,
                        WholeBlotStore.number(study.maxChange),study.valid==0?"":study.crossing,note(p,study));
                }
                int i=0;
                for(int y=0;y<t.n;y++){
                    if((y&127)==0)Segments.interrupted();
                    if(i<t.items.size()&&t.items.get(i).last<y)i++;
                    Peak p=i<t.items.size()&&t.items.get(i).contains(y)?t.items.get(i):null;
                    row(profiles,t.lane,span.y+y,span.width,t.raw[y],t.mean[y],bits==32?"":t.extreme[y],
                        color?t.marks[y]:"",p==null?"":i+1,p==null?"":p.base(y),p==null?"":t.sign*(t.mean[y]-p.base(y)));
                }
            }
        }
        PeakInterpolation.export(root,book);
        Rectangle r=book.region;
        List<String> notes=new ArrayList<>(Arrays.asList("FijiPilot "+Preview.VERSION+"  /  "+FORMAT+"  /  ImageJ "+ij.IJ.getVersion()+"  /  "+Instant.now(),
            "原图 "+name.replace('\n',' ').replace('\r',' ')+"  ·  C"+c+" Z"+z+" T"+frame+"  ·  "+bits+" bit  ·  "+
            (a.dark?"暗带亮底":"亮带暗底")+"  ·  "+a.plane.getWidth()+" × "+a.plane.getHeight(),
            "原图左上为 (0,0)，纵坐标向下。框 x="+r.x+" y="+r.y+" w="+r.width+" h="+r.height+"，从左向右 "+book.lanes.length+" 道，等距 "+book.pitch+" px，取样宽 "+book.percent+"%。",
            "核定 "+book.accepted()+" 道。仅核定道有数值。跳过和排除保留为空，候选数不代表蛋白数。",
            "peaks.zip 为独立峰框，在原图的 ROI Manager 打开。yStart 与 yEndInclusive 均包含在内。rawSum 为原始像素和。",
            "每行先取取样窗内原始像素均值。端点取本行与相邻两行均值的中位数，在取样框首尾仅用本行。两端线性插值得到 baseline。",
            "暗带的 signedMeanDiff 为基线减行均值，亮带则相反。area 为区间内这些值的有符号和，netSum 为 area 乘取样宽度。保留负值。",
            "同道峰区无重叠，按纵坐标排列并求和。proposal 为选用候选，manual 为手绘或改界，copied 仅复用标明泳道的边界后重算，均经人工核定。",
            "interpolated 是按左右参照推算，interpolated-edited 是推算后改界。使用时另存 interpolation.csv，左右端点为当时的快照。",
            "anchorsUnchanged 为 false 时参照已改，结果没有追随变化，请核对原图。所有坐标从零起并包含两端。",
            "极值统计同时计入整数位深的 0 和上限。32 位不判极值。色标仅检查 RGB 来源。显示拉伸不改数值，极值和净积分不能确证曝光线性。",
            "endpoint-check.csv 把每个峰的上下端点分别试移 −2、0、+2 行，排除原组合。其他峰保持不动，不改变实际测量。",
            "试移越界、少于三行、与已选峰重叠或靠近已识别框线时留空。至少一组有效时最小、最大值包含原净积分。触零或变号记为 crossesZero。",
            "maxAbsFraction 以原净积分绝对值为分母，原值为零时不计算。0.15 表示变动 15%。这项检查只提示复核，范围不是置信区间。",
            "曲线按原像素计算。已检测到的框线及其紧邻一行不作为峰顶建议。文字、未发现的框线和颜色都可能干扰。请优先使用无标注原图。",
            "仅供图像定量复核。与常规条带框和背景条扣除方法不同，不自动计算内参比值，不写入个人模型。",
            "本图提示 "+String.join(" / ",a.alerts),"操作顺序和每次操作后的峰区如下"));
        notes.addAll(book.log);
        Files.write(root.resolve("events.txt"),notes,StandardCharsets.UTF_8,CREATE_NEW);
        guard.run();
        check(revision==book.revision,"导出期间记录有变化，请重新导出");
        Files.delete(marker);return root;
    }
}
