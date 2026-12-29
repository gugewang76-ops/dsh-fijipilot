package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.io.RoiEncoder;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Settings intentionally exclude per-image coordinates and source paths. */
final class WholeBlotStore {
    static final String VERSION="FijiPilot.wholeWB.v1";
    static void save(Settings s,Path file)throws IOException {
        s.validate();Properties p=new Properties();p.setProperty("format",VERSION);
        p.setProperty("channel",""+s.channel);p.setProperty("polarity",""+s.polarity);
        p.setProperty("minimum",""+s.minimum);p.setProperty("gap",""+s.gap);
        p.setProperty("width",""+s.width);p.setProperty("height",""+s.height);
        try(Writer w=Files.newBufferedWriter(file,StandardCharsets.UTF_8,CREATE_NEW)){
            p.store(w,"FijiPilot whole WB settings. 0 = automatic for width, height and polarity.");
        }
    }
    static Settings load(Path file)throws IOException {
        check(Files.size(file)<=8192,"整膜规则文件过大");
        Properties p=new Properties();
        try(Reader in=Files.newBufferedReader(file,StandardCharsets.UTF_8)){p.load(in);}
        check(VERSION.equals(p.getProperty("format"))&&p.size()==7,"请选择整膜 WB 规则文件");
        Settings s=new Settings();
        try {
            s.channel=Integer.parseInt(p.getProperty("channel"));s.polarity=Integer.parseInt(p.getProperty("polarity"));
            s.minimum=Integer.parseInt(p.getProperty("minimum"));s.gap=Integer.parseInt(p.getProperty("gap"));
            s.width=Integer.parseInt(p.getProperty("width"));s.height=Integer.parseInt(p.getProperty("height"));
        }catch(NumberFormatException e){throw new IllegalArgumentException("规则参数缺失或格式无效",e);}
        s.validate();return s;
    }
    static String number(double value){return Double.isFinite(value)?Double.toString(value):"";}
    static void row(Writer w,Object... cells)throws IOException{
        StringJoiner line=new StringJoiner(",");
        for(Object value:cells){
            String v=String.valueOf(value).replace('\r',' ').replace('\n',' ');
            if(value instanceof String&&v.trim().matches("^[=+@-].*")&&!v.matches("^-?[0-9]+(\\.[0-9]+)?([Ee][+-]?[0-9]+)?$"))v="'"+v;
            line.add("\""+v.replace("\"","\"\"")+"\"");
        }
        w.write(line+"\r\n");
    }
    private static void saveBox(ZipOutputStream zip,Graphics2D g,Rectangle r,String id,Color color)throws IOException{
        Roi roi=new Roi(r);roi.setName(id);roi.setStrokeColor(color);
        zip.putNextEntry(new ZipEntry(id+".roi"));zip.write(RoiEncoder.saveAsByteArray(roi));zip.closeEntry();
        g.setColor(color);g.drawRect(r.x,r.y,r.width-1,r.height-1);
        if(id.startsWith("R"))g.drawString(id,r.x+2,r.y+Math.min(13,r.height));
    }
    static Path export(Path parent,Analysis a,String source,int z,int t,List<String> notes)throws IOException{
        return export(parent,a,source,z,t,notes,0);
    }
    static Path export(Path parent,Analysis a,String source,int z,int t,List<String> notes,int reference)throws IOException{
        BlotAudit audit=BlotAudit.inspect(a);
        BlotReference comparison=new BlotReference(a,audit,reference);
        Path root=Files.createTempDirectory(parent,"FijiPilot-WB-");
        Path incomplete=root.resolve("INCOMPLETE");
        Files.write(incomplete,Collections.singletonList("未完成导出，请勿使用本目录"),StandardCharsets.UTF_8,CREATE_NEW);
        save(a.settings,root.resolve("settings.properties"));
        ImagePlus im=a.plane;
        BlotLevels planeLevels=BlotLevels.inspect(im);
        try(Writer levels=Files.newBufferedWriter(root.resolve("image-levels.csv"),StandardCharsets.UTF_8,CREATE_NEW)){
            levels.write('\ufeff');
            BlotLevels s=planeLevels;boolean integer=s.bits!=32;
            row(levels,"bits","pixels","invertedLUT","unique","minimum","maximum","mode","modePixels","approxStep","state","note");
            row(levels,s.bits,s.pixels,s.inverted,integer?""+s.unique:"",integer?""+s.min:"",integer?""+s.max:"",
                integer?""+s.mode:"",integer?""+s.modePixels:"",s.step==0?"":""+s.step,s.state,s.describe());
        }
        try(Writer sheet=Files.newBufferedWriter(root.resolve("lane-map.csv"),StandardCharsets.UTF_8,CREATE_NEW)){
            sheet.write('\ufeff');
            row(sheet,"row","loadedLane","role","meaning","sampleCode","status","bandIndex","placement","originalRows","anchorCentersXY");
            for(BlotAudit.Slot slot:audit.slots){
                Row r=a.rows.get(slot.row-1);
                BlotLanes.Role role=slot.loaded==0?null:r.laneMap!=null?r.laneMap.role(slot.loaded):
                    slot.excluded?BlotLanes.Role.EXCLUDED:BlotLanes.Role.SAMPLE;
                row(sheet,slot.row,slot.loaded==0?"":""+slot.loaded,role==null?"unmapped":role.code(),
                    role==null?"未核对上样表":role.title,r.sample(slot.loaded),slot.state(),slot.index==0?"":""+slot.index,
                    r.target==null?(r.gridCount==0?"unmapped":"search"):r.target.mode.name().toLowerCase(Locale.ROOT),
                    r.target==null?"":r.target.sourceRows(),r.target==null?"":r.target.centers(slot.loaded));
            }
        }
        BufferedImage preview=new BufferedImage(im.getWidth(),im.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=preview.createGraphics();
        try(Writer bands=Files.newBufferedWriter(root.resolve("bands.csv"),StandardCharsets.UTF_8,CREATE_NEW);
            Writer sides=Files.newBufferedWriter(root.resolve("background-check.csv"),StandardCharsets.UTF_8,CREATE_NEW);
            Writer signals=Files.newBufferedWriter(root.resolve("signal-limits.csv"),StandardCharsets.UTF_8,CREATE_NEW);
            Writer shifts=Files.newBufferedWriter(root.resolve("box-sensitivity.csv"),StandardCharsets.UTF_8,CREATE_NEW);
            Writer ledger=Files.newBufferedWriter(root.resolve("lane-review.csv"),StandardCharsets.UTF_8,CREATE_NEW);
            Writer groups=Files.newBufferedWriter(root.resolve("rows.csv"),StandardCharsets.UTF_8,CREATE_NEW);
            Writer layout=Files.newBufferedWriter(root.resolve("layout.csv"),StandardCharsets.UTF_8,CREATE_NEW);
            ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(root.resolve("rois.zip"),CREATE_NEW))){
            g.drawImage(im.getProcessor().getBufferedImage(),0,0,null);
            if(a.marks!=null)a.marks.paint(g);
            bands.write('\ufeff');groups.write('\ufeff');
            layout.write('\ufeff');ledger.write('\ufeff');
            shifts.write('\ufeff');
            signals.write('\ufeff');sides.write('\ufeff');
            row(sides,"row","lane","loadedLane","bgMethod","rawSum","netSum","upperMedian","lowerMedian","upperOnlyNet","lowerOnlyNet","signDiffers","bandQC");
            row(signals,"row","lane","loadedLane","bitDepth","signal","pixels","minimum","maximum","minimumCount","maximumCount",
                "signalLimit","limitPixels","limitFraction","limitState","bandQC","rgbBandMarks","rgbBackgroundMarks");
            row(shifts,"row","lane","loadedLane","stepPx","background","baseNet","rightNet","downNet","leftNet","upNet",
                "validDirections","maxAbsFraction","worstDirection","state","notes");
            row(ledger,"row","lane","loadedLane","state","bitLimitPixels","weakProposal","bandQC","description");
            for(BlotAudit.Slot slot:audit.slots){
                WholeBlotQuant.Item v=slot.item;
                if(v!=null){
                    boolean integral=im.getBitDepth()!=32;
                    row(sides,slot.row,slot.index,slot.loaded==0?"":""+slot.loaded,v.band.method(),number(v.raw),number(v.net),
                        number(v.upperBg),number(v.lowerBg),number(v.upperNet),number(v.lowerNet),
                        !Double.isFinite(v.upperNet)||!Double.isFinite(v.lowerNet)?"":""+((v.upperNet>0)!=(v.lowerNet>0)),v.notes());
                    row(signals,slot.row,slot.index,slot.loaded==0?"":""+slot.loaded,im.getBitDepth(),a.dark?"dark":"bright",v.n,
                        number(v.minimum),number(v.maximum),v.lowCount,v.highCount,
                        integral?""+(a.dark?0:im.getBitDepth()==8?255:65535):"",integral?""+v.clipped:"",
                        integral?number(v.clipped/(double)v.n):"",!integral?"float_unknown":v.clipped>0?"check_limit":"not_at_limit",v.notes(),a.marks==null?"":""+v.marked,a.marks==null?"":""+v.backgroundMarked);
                    BlotShift.Trial q=audit.trials.get(slot.row).lanes[slot.index-1];
                    row(shifts,slot.row,slot.index,slot.loaded==0?"":""+slot.loaded,BlotShift.STEP,v.band.background==null?"moving_strips":"fixed_"+v.band.method(),
                        number(q.base),number(q.net[0]),number(q.net[1]),number(q.net[2]),number(q.net[3]),q.valid,
                        number(q.max),q.direction(),q.state(),q.notes());
                }
                row(ledger,slot.row,slot.index==0?"":""+slot.index,slot.loaded==0?"":""+slot.loaded,slot.state(),
                    v==null||im.getBitDepth()==32?"":""+v.clipped,v==null?"":""+v.band.weakProposal,v==null?"":v.notes(),
                    slot.excluded?"上样表排除":v==null?"未测量，未填零":Double.isFinite(v.net)?"含常规净积分":"常规净积分不可用，查看原始积分及质控");
            }
            row(layout,"row","included","pitchPx","position","type","alignedRows","x","y","width","height","origin","detectorBox","loadedLane","loadedLaneCount","personalDecision");
            row(groups,"row","included","origin","relativePeak","lanes","rowQC");
            row(bands,"source","C","Z","T","depth","polarity","row","lane","x","y","width","height","manualBand",
                "pixels","mean","rawSum","bgMethod","bgRects","bgPixels","bgValue","noiseMADscaled","netSum","bandQC","rowQC","loadedLane","loadedLaneCount","gridContrast","columnBg","columnNet","weakProposal","localBackgroundRects","localBg","localNet","profileCheckRect","profileCheckRaw","profileCheckBg","profileCheckNet");
            for(int i=0;i<a.rows.size();i++){
                Row r=a.rows.get(i);
                String flags=String.join(" / ",r.alerts);
                row(groups,i+1,r.include,r.manual?"manual":"detected",r.manual?"":number(r.relative),r.bands.size(),flags);
                WholeBlotLayout map=new WholeBlotLayout(a,i);
                String pitch=map.pitch>0?number(map.pitch):"";
                for(int k=0;k<r.bands.size();k++){
                    Band b=r.bands.get(k);Rectangle box=b.rect,d=b.detected;
                    row(layout,i+1,r.include,pitch,k+1,"band",map.matched[k],box.x,box.y,box.width,box.height,
                        b.edited?"manual":b.personal?"personal":b.gridLane>0?"reviewedGrid":"detector",d==null?"":d.x+" "+d.y+" "+d.width+" "+d.height,
                        b.gridLane>0?""+b.gridLane:"",r.gridCount>0?""+r.gridCount:"",
                        b.choice==Band.Choice.NONE?"":b.choice.name().toLowerCase(Locale.ROOT));
                }
                for(WholeBlotLayout.Gap gap:map.gaps){
                    Rectangle box=gap.rect;
                    row(layout,i+1,r.include,pitch,"after-"+gap.left,"unmeasured",gap.support,box.x,box.y,box.width,box.height,gap.reason,"","","","");
                }
                if(!r.include)continue;
                for(int k=0;k<r.bands.size();k++){
                    WholeBlotQuant.Item m=audit.values.get(i).get(k);
                    String id="R"+(i+1)+"-L"+(k+1)+(m.band.gridLane>0?"-D"+m.band.gridLane:"");
                    Rectangle b=m.band.rect;
                    saveBox(zip,g,b,id,new Color(0,187,161));
                    int q=0;StringJoiner bg=new StringJoiner(" | ");
                    for(Rectangle s:m.strips){
                        bg.add(s.x+" "+s.y+" "+s.width+" "+s.height);
                        saveBox(zip,g,s,"BG-"+id+"-"+(++q),new Color(255,139,0));
                    }
                    StringJoiner local=new StringJoiner(" | ");
                    for(Rectangle s:m.localStrips){
                        local.add(s.x+" "+s.y+" "+s.width+" "+s.height);
                        saveBox(zip,g,s,"Local-"+id+"-"+(s==m.localStrips.get(0)?1:2),new Color(107,84,200));
                    }
                    row(bands,source,a.settings.channel,z,t,im.getBitDepth(),a.dark?"dark":"bright",i+1,k+1,
                        b.x,b.y,b.width,b.height,m.band.edited,m.n,number(m.mean),number(m.raw),
                        m.band.method(),bg,m.bgPixels,number(m.bg),number(m.sigma),
                        number(m.net),m.notes(),flags,m.band.gridLane>0?""+m.band.gridLane:"",r.gridCount>0?""+r.gridCount:"",number(m.band.gridScore),number(m.columnBg),number(m.columnNet),
                        m.band.weakProposal,local,number(m.localBg),number(m.localNet),
                        m.profileRect==null?"":m.profileRect.x+" "+m.profileRect.y+" "+m.profileRect.width+" "+m.profileRect.height,
                        number(m.profileRaw),number(m.profileBg),number(m.profileNet));
                }
            }
        }finally{g.dispose();}
        if(!ImageIO.write(preview,"png",root.resolve("overlay.png").toFile()))throw new IOException("预览图写入失败");
        List<String> log=new ArrayList<>();
        log.add("FijiPilot "+Preview.VERSION+" / "+VERSION+" / ImageJ "+ij.IJ.getVersion()+" / "+Instant.now());
        log.add("来源 "+source.replace('\n',' ').replace('\r',' ')+" / "+im.getWidth()+"×"+im.getHeight()+" / "+im.getBitDepth()+" bit / C"+a.settings.channel+" Z"+z+" T"+t);
        log.add("方向 "+(a.dark?"暗带":"亮带")+" / "+String.join(" / ",a.alerts));log.addAll(notes);
        log.add(audit.summary());
        log.add("box-sensitivity.csv 只做位置敏感性检查。一次平移完整一排，其余行不动，手绘背景固定，自动背景跟随。");
        log.add("最大绝对相对变化 maxAbsFraction 中 0.15 代表 15%。按原始正净积分作分母，缺测不补零。阈值仅用来安排复核。");
        if(reference>0){
            try(Writer ratios=Files.newBufferedWriter(root.resolve("reference-ratios.csv"),StandardCharsets.UTF_8,CREATE_NEW)){
                ratios.write('\ufeff');
                row(ratios,"targetRow","referenceRow","loadedLane","targetNet","referenceNet","targetOverReference","withheldReason");
                for(BlotReference.Pair p:comparison.lines)
                    row(ratios,p.target,p.reference,p.lane,p.top==null?"":number(p.top.net),p.base==null?"":number(p.base.net),
                        number(p.ratio),p.reason);
            }
            log.add(comparison.summary());
            log.add("reference-ratios.csv 使用同图经逐道核对的原泳道号，目标排 netSum 除以所选内参排 netSum。空值见 withheldReason。");
        }
        log.add("lane-map.csv 中 originalRows 仅指开始查漏时的行号，anchorCentersXY 是原始图像上的候选中心。doublet 为合框积分，含两峰之间像素。");
        log.add("lane-map.csv 按实际泳道列出用途、代号和是否测量。代号仅供逐道复核和核对内参，不写入模板或个人框经验。");
        log.add("background-check.csv 列出实际取用两侧时各侧单独扣背景的净积分。signDiffers 表示仅一侧所得净积分为正。无双侧或净积分不可用时留空。");
        log.add("reviewed_upper 和 reviewed_lower 分别指人工选用自动背景的上侧和下侧。请保留原始灰度和坐标，不按读数高低挑选。");
        log.add("bands.csv 的 reviewed_pair 指本框单独核定的上下背景，两框位置见 bgRects。两侧任一与条带重叠时净积分留空。改变间距或带高会影响读数。");
        log.add("image-levels.csv 统计本次整幅整数测量平面。"+planeLevels.describe()+"。显示反相不改变存储像素。步长提示不表示原仪器位数或曝光线性。");
        log.add("lane-review.csv 仅列勾选行。lane 为位置序号，loadedLane 为经逐道复核的原泳道号。空编号表示未绑定上样表。");
        if(a.marks!=null)log.add("RGB 像素检查 · "+a.marks.warning()+"。signal-limits.csv 的 rgbBandMarks 和 rgbBackgroundMarks 分别记录带框和常规背景内的疑点数。");
        log.add("signal-limits.csv 逐框列出像素范围和信号方向的极值比例 limitFraction。若为 32 位浮点则留空。灰度极值不能判定曝光是否线性。");
        log.add("未量化或上样表排除的泳道没有 bands.csv 测量行。极值像素指暗带 0 或亮带位深上限，32 位浮点不作此判定。");
        Files.write(root.resolve("events.txt"),log,StandardCharsets.UTF_8,CREATE_NEW);
        Files.delete(incomplete);return root;
    }
}
