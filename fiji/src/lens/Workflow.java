package lens;
import ij.ImagePlus;
import ij.gui.Roi;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;

/** Ordered, bounded image operations. Workflow files contain no code, paths or ROI coordinates. */
final class Workflow {
    static final String MAGIC="FijiPilot.flow.1";
    final String mode;final int channel,bits;
    final List<Step> steps=new ArrayList<>();
    static final int LIMIT=100,MAX=4*1024*1024;
    static final Map<String,String> names=new LinkedHashMap<>();
    static{
        String[] keys={"VISION","INSIDE","AUTO","MANUAL","FULL","BG","NOBG","THRESH","FILTER","WB","CHECK","MEASURE","open","close","fill","largest","shrink","expand","CELLS","SHAPE","ADVISE","TRIAGE","PAIR","UNPAIR","RANK","NUCDIFF"};
        String[] values={"视觉分割","限区视觉分割","逐图亮前景","手绘范围","整图范围","手绘背景","清除背景","荧光阈值","颗粒筛选","WB 布局","暂停核对","记录读数","开运算","闭运算","填充孔洞","保留最大区域","内缩 1 px","外扩 1 px","核引导整细胞","应用分合经验","逐处建议（0.7）","分级建议（停下复核）","双通道定量","取消双通道","按经验排序","核分歧对照（停下复核）"};
        for(int i=0;i<keys.length;i++)names.put(keys[i],values[i]);
    }
    static boolean morph(String k){return names.containsKey(k)&&Character.isLowerCase(k.charAt(0));}
    static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    static boolean bool(String v){
        require(v.equals("true")||v.equals("false"),"开关参数无效");return v.equals("true");
    }
    static int integer(String v){return Integer.parseInt(v);}
    static final class Step {
        final String key,line;
        final VisionRecipe vision;
        CellPlan cells; ShapeModel shape; PairPlan pair;
        final Params p=new Params();
        Step(String text){
            String[] word=text.split(" ",-1);line=text;key=word[0];
            require(names.containsKey(key),"未知流程步骤");
            int count=1;VisionRecipe model=null;
            switch(key){
                case "PAIR":
                    count=5;if(word.length==count)pair=new PairPlan(line.substring(5));break;
                case "CELLS":
                    count=word.length==6&&(CompactNuclei.method(word[5])||Arrays.asList("irregular","auto","auto-tissue","auto-tissue-check","broad",ProSpc.METHOD,ShoreCells.METHOD,ScaleCells.LARGE,MembraneCells.METHOD).contains(word[5]))?6:5;
                    if(word.length==count)cells=new CellPlan(integer(word[1]),integer(word[2]),bool(word[3]),integer(word[4]),count==6?word[5]:"classic");break;
                case "ADVISE":case "TRIAGE":case "NUCDIFF":
                    if(word.length==1)break;
                case "SHAPE":case "RANK":
                    count=4;if(word.length==count)shape=new ShapeModel(word[1],word[2],Base64.getDecoder().decode(word[3]),key.equals("RANK"));break;
                case "VISION":case "INSIDE":
                    count=2;if(word.length==count)model=VisionRecipe.decode(word[1]);break;
                case "AUTO":
                    count=2;if(word.length==count)p.structureChannel=integer(word[1]);break;
                case "THRESH":
                    require(word.length>1,"缺失阈值策略");p.threshold=word[1];
                    count=p.threshold.equals("fixed")?4:2;
                    if(word.length==4){p.low=Double.parseDouble(word[2]);p.high=Double.parseDouble(word[3]);}break;
                case "FILTER":
                    count=word.length==7?7:word.length==6?6:5;
                    if(word.length==count){
                        p.minArea=Double.parseDouble(word[1]);p.physical=bool(word[2]);p.watershed=bool(word[3]);p.excludeEdge=bool(word[4]);p.splitTouching=count>=6&&bool(word[5]);p.dense=count==7&&bool(word[6]);
                    }break;
                case "WB":
                    count=8;
                    if(word.length==count){
                        p.mode="WB";p.autoBands=bool(word[1]);p.lanes=integer(word[2]);p.rows=integer(word[3]);p.boxW=integer(word[4]);p.boxH=integer(word[5]);p.gap=integer(word[6]);p.dark=bool(word[7]);
                    }break;
            }
            require(word.length==count,"步骤参数数量不正确");p.validate();vision=model;
        }
        boolean isReview(){return "ADVISE".equals(key)||"TRIAGE".equals(key)||"NUCDIFF".equals(key);}
        boolean barrier(){return isReview()||key.equals("MANUAL")||key.equals("BG")||key.equals("CHECK")||key.equals("THRESH")&&p.threshold.equals("review");}
        String label(){
            String s=names.get(key);
            if(cells!=null)return cells.label();
            if(pair!=null)return pair.label();
            if(shape!=null)return ("NUCDIFF".equals(key)?"仅核分歧 · ":isReview()?"只建议 · ":"")+shape.label();
            if(vision!=null)return s+" · "+vision.describe();
            switch(key){
                case "WB":return s+" · "+(p.autoBands?"逐图估计":p.lanes+" 泳道 × "+p.rows+" 排 "+p.boxW+"×"+p.boxH+(p.dark?" 暗带":" 亮带"))+" · 间隔 "+p.gap;
                case "AUTO":return s+" · "+(p.structureChannel==0?"目标通道":"C"+p.structureChannel);
                case "THRESH":return s+" · "+Teacher.method(p.threshold)+(p.threshold.equals("fixed")?" "+Desk.num(p.low)+"–"+Desk.num(p.high):"");
                case "FILTER":return s+" · "+Teacher.area(p)+(p.dense?" · 密集核":p.splitTouching?" · 粘连核":p.watershed?" · 分水岭":"")+(p.excludeEdge?" · 排边缘":"");
                case "MANUAL":case "BG":case "CHECK":return s+" · 逐图确认";
                default:return s;
            }
        }
        public String toString(){return label();}
    }
    Workflow(String m,int c,int b){
        require((m.equals("IF")||m.equals("WB"))&&c>=1&&c<=1024&&(b==8||b==16||b==32),"流程通道或位深无效");
        mode=m;channel=c;bits=b;
    }
    Workflow copy(){
        Workflow copy=new Workflow(mode,channel,bits);copy.steps.addAll(steps);return copy;
    }
    boolean wb(){return mode.equals("WB");}
    void add(String line){
        require(steps.size()<LIMIT,"每个流程最多 100 步");Step s=new Step(line);
        require(s.key.equals("CHECK")||s.key.equals("MEASURE")||s.key.equals("WB")==wb(),"步骤与图像类型不匹配");
        if(s.pair!=null)s.pair.validate(channel,bits);
        require(s.vision==null||s.vision.bits==bits,"模型位深与流程不一致");
        if(s.key.equals("THRESH")&&s.p.threshold.equals("fixed")&&bits!=32)
            require(s.p.low>=0&&s.p.high<=(bits==8?255:65535),"固定阈值超出了位深");
        steps.add(s);
    }
    static String bands(Params p){return "WB "+p.autoBands+" "+p.lanes+" "+p.rows+" "+p.boxW+" "+p.boxH+" "+p.gap+" "+p.dark;}
    static String threshold(Params p){return "THRESH "+p.threshold+(p.threshold.equals("fixed")?" "+p.low+" "+p.high:"");}
    static String filter(Params p){return "FILTER "+p.minArea+" "+p.physical+" "+p.watershed+" "+p.excludeEdge+(p.splitTouching?" true":"")+(p.dense?" true":"");}
    static String region(Analysis a){
        if(a.vision!=null)return "VISION "+a.vision.code();
        if(a.p.region.equals("auto"))return "AUTO "+a.p.structureChannel;
        return a.p.region.equals("full")?"FULL":"MANUAL";
    }
    static Workflow start(Analysis a){
        Workflow f=new Workflow(a.p.mode,a.p.channel,a.p.expectedBits);
        if(a.wb())f.add(bands(a.p));
        else if(a.cellPlan!=null)f.add(a.cellPlan.code());
        else{
            if("fixed".equals(a.p.threshold))f.add(threshold(a.p));
            if(a.visionScoped)f.add("MANUAL");
            f.add(a.visionScoped&&a.vision!=null?"INSIDE "+a.vision.code():region(a));
            if(a.p.background)f.add("BG");
            if(!"fixed".equals(a.p.threshold))f.add(threshold(a.p));
            f.add(filter(a.p));
            if(a.vision!=null&&a.instanceModel==null)f.add("CHECK");
        }
        if(a.instanceModel!=null)f.add(a.instanceModel.code());
        if(!a.p.pair.isEmpty())f.add("PAIR "+a.p.pair);
        if(a.cellPlan!=null||a.instanceModel!=null||a.hasFeedback())f.add("CHECK");
        return f;
    }
    void validate(){
        require(!steps.isEmpty()&&steps.size()<=LIMIT,"请先录制流程");
        if(wb())require(steps.get(0).key.equals("WB"),"WB 第一步需要设置布局");
        boolean area=false,locked=false,needsCheck=false,modelSeen=false,rankSeen=false;
        for(int i=0;i<steps.size();i++){
            Step s=steps.get(i);
            if(s.cells!=null)require(i==0,"核引导需放在第一步");
            if(locked)require(s.shape!=null||s.isReview()||s.pair!=null||s.key.equals("UNPAIR")||s.key.equals("CHECK")||s.key.equals("MEASURE"),"实例分析后只支持分合经验、双通道、复核与记录读数");
            if("NUCDIFF".equals(s.key)){
                CellPlan first=steps.get(0).cells;
                require(!wb()&&first!=null&&first.compact&&CompactNuclei.radius(first.method)==0,"核分歧对照需从密集小核、切片亮核、DAPI 组织核或多尺度组织核的仅核步骤开始");
            }
            if(s.shape!=null||s.isReview()){
                // RANK may feed a single review barrier, using the same frozen snapshot.
                require(!modelSeen||rankSeen&&s.shape==null&&(s.key.equals("TRIAGE")||s.key.equals("NUCDIFF")),"一次流程只能应用一版分合经验");
                modelSeen=true;rankSeen=s.key.equals("RANK");
            }
            if(s.cells!=null||s.shape!=null){locked=true;needsCheck=true;}
            if(s.isReview()){locked=true;needsCheck=false;}
            if(s.key.equals("CHECK"))needsCheck=false;
            if(s.key.equals("MEASURE"))require(!needsCheck,"请在记录实例分析结果前加入暂停核对");
            if(morph(s.key)||s.key.equals("INSIDE"))require(area,"第 "+(i+1)+" 步需要先指定范围");
            if(Arrays.asList("VISION","INSIDE","MANUAL","AUTO").contains(s.key))area=true;
            if(s.key.equals("FULL"))area=false;
        }
        require(!needsCheck,"实例分析后需加入暂停核对");
    }
    String code(){
        validate();StringBuilder s=new StringBuilder(MAGIC+" "+mode+" "+channel+" "+bits+"\n");
        for(Step op:steps){s.append(op.line).append('\n');require(s.length()<=MAX,"流程包含太多模型副本，请精简流程");}
        return s.toString();
    }
    void save(Path path)throws IOException{Files.write(path,code().getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);}
    static Workflow load(Path path)throws IOException{
        String[] lines=VisionRecipe.read(path,MAX).replace("\r\n","\n").split("\n");
        require(lines.length>=2&&lines.length<=LIMIT+1,"流程文件为空或步骤过多");
        String[] h=lines[0].split(" ");require(h.length==4&&h[0].equals(MAGIC),"请选择 .fpflow 工作流文件");
        Workflow f=new Workflow(h[1],integer(h[2]),integer(h[3]));
        for(int i=1;i<lines.length;i++)f.add(lines[i]);f.validate();return f;
    }
    Params base(){
        validate();Params p=wb()?steps.get(0).p.copy():new Params();
        p.mode=mode;p.channel=channel;p.expectedBits=bits;p.review="all";
        if(steps.get(0).cells!=null){p.threshold="fixed";p.low=0;p.high=bits==8?255:65535;}
        return p;
    }
    Analysis begin(ImagePlus src,boolean single){
        Analysis a=new Analysis(src,base(),null);a.program=this;
        a.events.add("工作流 "+mode+" · "+steps.size()+" 步");
        advance(a,single);return a;
    }
    void advance(Analysis a,boolean single){
        require(a.program==this,"当前图片已换用其他工作流，请从头预览");
        if(a.position>0)a.requireReady();
        a.hold="";
        while(a.position<steps.size()){
            Segments.interrupted();
            Step s=steps.get(a.position);
            try{
                execute(a,s);
                a.events.add("流程 "+(++a.position)+"/"+steps.size()+"  "+s.label());
                if(s.barrier()||single){
                    a.hold=s.isReview()?"请逐处核对分合建议，再确认读数":s.key.equals("MANUAL")?"请手绘分析范围并取手绘区":s.key.equals("BG")?"请手绘背景并取背景":
                        s.key.equals("THRESH")&&s.barrier()?"请核对阈值":s.barrier()?"请复核当前结果":a.position<steps.size()?"可继续下一步":"";
                    break;
                }
            }catch(RuntimeException ex){throw new IllegalArgumentException("第 "+(a.position+1)+" 步「"+names.get(s.key)+"」"+Desk.message(ex),ex);}
        }
        a.needsReview=true;
    }
    static void execute(Analysis a,Step s){
        Params t=s.p,p=a.p;
        switch(s.key){
            case "ADVISE":case "TRIAGE":case "NUCDIFF":
                require(a.result.instances!=null,"逐处复核需要核引导、粘连核或密集核实例");
                require(s.shape==null||s.shape.kind.equals(ShapeModel.key(a)),"分合建议的通道、位深或任务不符");
                try{byte[] bank=s.shape!=null?s.shape.data:a.instanceModel!=null&&a.instanceModel.ordering?a.instanceModel.data:null;
                    a.nuclearDisagreement="NUCDIFF".equals(s.key);
                    a.advisory=a.nuclearDisagreement?NuclearPairs.review(a,bank):
                        "TRIAGE".equals(s.key)?BoundaryAdvisor.review(a,bank):BoundaryAdvisor.suggest(a,bank);}
                catch(IOException ex){throw new IllegalArgumentException(Desk.message(ex),ex);}
                a.events.add((a.nuclearDisagreement?ScaleContacts.active(a)?"核尺度分歧":"核分歧对照":"逐处复核")+" · 仅标记 "+a.advisory.size()+" 处，计数不变");
                a.needsReview=true;return;
            case "PAIR":PairPlan.set(a,s.line.substring(5),false);return;
            case "UNPAIR":PairPlan.set(a,"",false);return;
            case "CELLS":s.cells.run(a);return;
            case "SHAPE":case "RANK":s.shape.run(a);return;
            case "WB":
                if(a.position==0)return;
                p.autoBands=t.autoBands;p.lanes=t.lanes;p.rows=t.rows;p.boxW=t.boxW;p.boxH=t.boxH;p.gap=t.gap;p.dark=t.dark;
                a.locked.clear();a.rowMoved.clear();a.regions.clear();a.recognitionWarnings.clear();
                if(p.autoBands)a.estimate();else a.detect();a.compute();return;
            case "VISION":case "INSIDE":
                s.vision.run(a,s.key.equals("INSIDE"));return;
            case "AUTO":a.vision=null;a.visionScoped=false;p.structureChannel=t.structureChannel;a.propose();a.remeasure();return;
            case "FULL":case "MANUAL":{
                boolean manual=s.key.equals("MANUAL");
                Roi background=manual&&p.background&&a.regions.size()>1?a.regions.get(1):null;
                a.regions.clear();a.locked.clear();a.vision=null;a.visionScoped=false;p.background=background!=null;
                if(background!=null){
                    a.regions.add(new Roi(0,0,a.gray.getWidth(),a.gray.getHeight()));
                    a.regions.add(background);a.locked.add(1);
                }
                p.region=manual?"manual":"full";a.remeasure();return;
            }
            case "BG":case "NOBG":
                if(a.regions.size()>1)a.regions.remove(1);a.locked.remove(1);
                p.background=s.key.equals("BG");a.compute();return;
            case "THRESH":
                p.threshold=t.threshold;
                if(p.threshold.equals("fixed")){p.low=t.low;p.high=t.high;}
                a.remeasure();return;
            case "FILTER":
                p.minArea=t.minArea;p.physical=t.physical;p.watershed=t.watershed;p.splitTouching=t.splitTouching;p.dense=t.dense;p.excludeEdge=t.excludeEdge;a.compute();return;
            case "CHECK":return;
            case "MEASURE":
                a.requireReady();
                Map<String,String> m=new LinkedHashMap<>();
                Map<String,String> readout=CellAudit.report(a.result.summary);
                m.put("step",String.valueOf(a.position+1));m.putAll(readout);m.put("warnings",String.join(" / ",a.result.warnings));
                a.stages.add(m);a.result.stages=a.stages;
                a.events.add("流程读数 "+(a.position+1)+" "+readout);return;
            default:
                require(!a.regions.isEmpty(),"请先指定 ROI");
                Segments f=new Segments(a.gray.getWidth(),a.gray.getHeight());
                Roi r=f.contour(f.morph(f.pixels(a.regions.get(0)),s.key));
                r.setName("Refined");a.regions.set(0,r);a.locked.add(0);a.remeasure();
        }
    }
}
