package lens;

import java.util.*;
import java.util.regex.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;

/** A request is consumed at most once. No image, file identifier, template name, or log leaves this process. */
final class Advice {
    final Desk d;
    final Path marker=Paths.get(System.getProperty("user.home"),".imagelens","advice.pending");
    final Map<String,String> proposal=new LinkedHashMap<>();
    Map<String,Object> payload;
    String id, previous, nativeState;
    int version=-1;
    boolean claimed;
    long until;
    static final String[] IF={"threshold","low","high","minArea","physical","excludeEdge","watershed"};
    static final String[] WB={"lanes","rows","dark","boxW","boxH","gap"};
    static final Map<String,String> labels=new LinkedHashMap<>();
    static{
        String[] keys={"threshold","low","high","minArea","physical","excludeEdge","watershed","lanes","rows","dark","boxW","boxH","gap","suggest","foreground","undo","detect","preview"};
        String[] names={"阈值方法","下限","上限","最小面积","使用 μm²","排边缘","分水岭","泳道数","条带排数","暗带","框宽","框高","背景间距","自动分析","预选前景","撤销上一步","重找条带","更新预览"};
        for(int i=0;i<keys.length;i++)labels.put(keys[i],names[i]);
    }
    Advice(Desk d){this.d=d;}
    void append(String line){
        d.dialog.append((d.dialog.getText().isEmpty()?"":"\n\n")+line);
        d.dialog.setCaretPosition(d.dialog.getText().length());
    }
    void markerOff(){
        try{if(id!=null&&Files.isRegularFile(marker,LinkOption.NOFOLLOW_LINKS)&&Files.size(marker)<70&&
            id.equals(new String(Files.readAllBytes(marker),StandardCharsets.US_ASCII).trim()))Files.deleteIfExists(marker);}
        catch(IOException ignored){}
    }
    void reset(){
        markerOff();id=null;payload=null;claimed=false;version=-1;proposal.clear();
        d.buttons.get("applyAI").setEnabled(false);
        d.buttons.get("ask").setEnabled(true);
    }
    void remember(){
        version=d.revision;previous=Desk.fingerprint(d.work.getRoi());nativeState=d.nativeLevels();
    }
    boolean expired(){
        return version!=d.revision||d.work==null||d.work.getWindow()==null||
            !previous.equals(Desk.fingerprint(d.work.getRoi()))||!nativeState.equals(d.nativeLevels())||d.dirty();
    }
    void pulse(){
        if(id!=null&&System.currentTimeMillis()>until){
            String reason=claimed?"模型没有在限定时间内回复。未重发。":"尚无 DSH 接收请求。请确认同机插件已运行，或使用本地解析。";
            reset();append(reason);d.say(reason);
        }
        if(!proposal.isEmpty()&&expired()){reset();append("图像或参数已变动，旧建议已失效。");}
    }
    String question(){
        String q=d.question.getText().trim();
        if(q.isEmpty()||q.length()>600)throw new IllegalArgumentException("请输入 1–600 字的问题");
        return q;
    }
    void begin(String q)throws Exception{
        d.ready();
        if(d.pairs.dirty||d.vision.edited())throw new IllegalStateException("请先核对尚未采纳的双通道设置或视觉修正");
        if(d.dirty()||d.work.getRoi()!=null&&!Desk.fingerprint(d.work.getRoi()).equals(d.selectedBefore))
            throw new IllegalStateException("请先采纳或撤销尚未提交的修改");
        if(id!=null)throw new IllegalStateException("正等待回复，请先取消或等候");
        if(!d.bridge.running())throw new IllegalStateException("请先启用 DSH 连接");
        if(q.trim().isEmpty()||q.length()>600)throw new IllegalArgumentException("问题长度需在 1–600 字之间");
        reset();remember();id=UUID.randomUUID().toString();
        Map<String,Object> fields=new LinkedHashMap<>();
        Params p=d.a.p;
        for(String key:Arrays.asList("mode","expectedBits","channel","threshold","low","high","minArea","physical","excludeEdge","watershed","lanes","rows","dark","boxW","boxH","gap","region","review"))
            fields.put(key,Params.class.getField(key).get(p));
        if(d.a.cellPlan!=null)fields.put("cellInstances",true);
        payload=new LinkedHashMap<>();payload.put("id",id);payload.put("question",q);
        payload.put("params",fields);payload.put("summary",new LinkedHashMap<>(CellAudit.report(d.a.result.summary)));
        payload.put("warnings",new ArrayList<>(d.a.result.warnings.subList(0,Math.min(8,d.a.result.warnings.size()))));
        Path tmp=Files.createTempFile(marker.getParent(),"question-",".tmp");
        try{
            Files.write(tmp,id.getBytes(StandardCharsets.US_ASCII));
            Files.move(tmp,marker,StandardCopyOption.REPLACE_EXISTING);
        }catch(IOException ex){reset();throw ex;}finally{Files.deleteIfExists(tmp);}
        until=System.currentTimeMillis()+15500;
        append("你   "+q+"\n等待本机 DSH 接收。");
        d.buttons.get("ask").setEnabled(false);d.say("等待 DSH · 不会自动应用建议");
    }
    String claim(){
        if(id==null||claimed)return "{\"ok\":true,\"job\":null}";
        if(expired()||System.currentTimeMillis()>until){reset();append("当前请求已过期，未提交给模型。");return "{\"ok\":true,\"job\":null}";}
        claimed=true;until=System.currentTimeMillis()+110000;
        markerOff();d.say("DSH 正在处理 · 可继续手动操作");
        return "{\"ok\":true,\"job\":"+Bridge.json(payload)+"}";
    }
    String receive(Map<String,String> body){
        if(!claimed||id==null||!id.equals(body.get("id")))throw new IllegalStateException("请求已取消或已处理");
        String answer=body.get("answer");
        if(answer==null||answer.length()>1200||answer.trim().isEmpty())throw new IllegalArgumentException("回复无效");
        boolean stale=expired()||System.currentTimeMillis()>until;
        reset();append("DSH   "+answer.trim());
        if(stale){append("原始状态已变化，本次回复仅供查看。");}
        else{
            Map<String,String> actions=new LinkedHashMap<>(body);actions.remove("answer");actions.remove("id");
            if(!"none".equals(actions.get("action")))try{offer(actions);}catch(Exception e){append("未采纳不兼容指令 · "+Desk.message(e));}
            d.say("DSH 已回复 · 到助手查看");
        }
        return "{\"ok\":true}";
    }
    static String display(String key,String value){
        if(key.equals("threshold"))return Teacher.method(value);
        if(key.equals("region"))return Teacher.region(value);
        if(key.equals("review"))return value.equals("all")?"逐图确认":"异常时确认";
        if(value.equals("true")||value.equals("false"))return value.equals("true")?"开":"关";
        if(key.equals("structureChannel")&&value.equals("0"))return "目标通道";
        try{return Desk.num(Double.parseDouble(value));}catch(NumberFormatException ignore){return value;}
    }
    void offer(Map<String,String> act)throws Exception{
        String action=act.getOrDefault("action","none");
        boolean wb=d.a.wb();
        if(d.a.cellPlan!=null||d.a.hasFeedback()||d.a.instanceModel!=null)
            throw new IllegalArgumentException("当前有整细胞、人工复核或个人模型结果，请在 Fiji 直接复核");
        if(!Arrays.asList("undo","detect","suggest","foreground","preview").contains(action)||
           wb&&action.equals("foreground")||!wb&&action.equals("detect"))throw new IllegalArgumentException("操作与分析模式不符");
        if(!action.equals("preview")&&act.size()!=1)throw new IllegalArgumentException("不允许附带参数");
        if(action.equals("preview")&&act.size()==1)throw new IllegalArgumentException("未给出参数");
        Params check=d.a.p.copy();StringBuilder b=new StringBuilder("待采纳  ·  "+labels.get(action));
        for(Map.Entry<String,String> entry:act.entrySet()){
            String k=entry.getKey(),v=entry.getValue();
            if(k.equals("action"))continue;
            if(!Arrays.asList(wb?WB:IF).contains(k))throw new IllegalArgumentException("不支持该参数");
            java.lang.reflect.Field field=Params.class.getField(k);
            String old=String.valueOf(field.get(check));
            Desk.setField(check,k,v);
            b.append("\n").append(labels.get(k)).append("    ").append(display(k,old)).append("  →  ").append(display(k,v));
        }
        if(!check.watershed){check.splitTouching=false;check.dense=false;}
        check.validate();
        if((act.containsKey("low")||act.containsKey("high"))&&!check.threshold.equals("fixed"))
            throw new IllegalArgumentException("指定阈值请同时使用固定策略");
        if(act.containsKey("minArea")&&!act.containsKey("physical"))b.append(check.physical?" μm²":" px²");
        remember();proposal.clear();proposal.putAll(act);append(b.toString());d.buttons.get("applyAI").setEnabled(true);
    }
    void apply()throws Exception{
        d.ready();
        if(proposal.isEmpty()||expired()){reset();throw new IllegalStateException("建议已失效，请按当前图像重新提问");}
        Map<String,String> cmd=new LinkedHashMap<>(proposal);cmd.put("revision",""+version);
        String action=cmd.get("action");reset();
        d.applySuggestion(cmd);
        append("已在副本应用 · "+labels.get(action));d.tabs.setSelectedIndex(0);
    }
    void local(String q)throws Exception{
        d.ready();
        if(id!=null)throw new IllegalStateException("上个问题还在处理中，请等候或取消");
        if(d.dirty()||d.work.getRoi()!=null&&!Desk.fingerprint(d.work.getRoi()).equals(d.selectedBefore))throw new IllegalStateException("请先采纳刚才的调整");
        reset();append("你   "+q);String t=q.toLowerCase(Locale.ROOT).replaceAll("\\s+","").replace('μ','u').replace('µ','u');
        if(t.matches(".*(状态|解释|目前|结果|复用规则|帮助|多少|哪些).*")){
            append("当前规则\n"+d.describe(d.a.p)+"\n"+d.report.getText());return;
        }
        Map<String,String> m=new LinkedHashMap<>();m.put("action","preview");
        if(t.matches(".*(撤销|退回上一步).*"))m.put("action","undo");
        else if(t.matches(".*(前景|组织区域|组织区).*"))m.put("action","foreground");
        else if(t.matches(".*(比较|对比|推荐|自动估计|自动识别|估计泳道).*"))m.put("action","suggest");
        else if(d.a.wb()){
            number(t,"(\\d+)个?泳道|泳道(?:数)?(?:为|改为|设为)?(\\d+)","lanes",m);
            number(t,"(?:宽度|框宽|宽)(?:为|改为|设为)?(\\d+)","boxW",m);
            number(t,"(?:高度|框高|高)(?:为|改为|设为)?(\\d+)","boxH",m);
            number(t,"(?:间距|间隔)(?:为|改为|设为)?(\\d+)","gap",m);
            if(t.contains("暗带")||t.contains("黑带"))m.put("dark","true");
            if(t.contains("亮带")||t.contains("白带"))m.put("dark","false");
            if(t.contains("双排")||t.contains("两排"))m.put("rows","2");
            if(t.contains("单排")||t.contains("一排"))m.put("rows","1");
            if(m.size()==1&&t.contains("重新识别"))m.put("action","detect");
        }else{
            String num="(\\d+(?:\\.\\d+)?)";
            number(t,"(?:小于|最小面积|面积|过滤掉小于|小颗粒小于)(?:改为|为|设为|设成|改成|到|低于)?"+num,"minArea",m);
            if(m.containsKey("minArea")){
                if(t.matches(".*(um|微米).*"))m.put("physical","true");
                if(t.matches(".*(像素|px).*"))m.put("physical","false");
            }
            for(String name:new String[]{"otsu","triangle","li"})if(t.contains(name))m.put("threshold",name);
            number(t,"(?:阈值下限|下限|阈值)(?:改为|为|设为|设成|改成|到|固定为)?"+num,"low",m);
            number(t,"上限(?:改为|为|设为|设成|改成|到)?"+num,"high",m);
            if(m.containsKey("low")||m.containsKey("high"))m.put("threshold","fixed");
            if(t.contains("边缘"))m.put("excludeEdge",String.valueOf(!t.matches(".*(保留|不排除|包括)边缘.*")));
            if(t.contains("分水岭"))m.put("watershed",String.valueOf(!t.matches(".*(不用|关闭|禁用|取消)分水岭.*")));
        }
        if(m.size()==1&&"preview".equals(m.get("action"))){
            append("本地没有把握。可以试「最小面积 5 像素，排除边缘」或「8 个泳道，框宽 40」，也可请 DSH 分析。");return;
        }
        append("本地解析只会采用下列项目。请核对是否符合原意。");offer(m);
    }
    static void number(String s,String regex,String k,Map<String,String> m){
        Matcher match=Pattern.compile(regex).matcher(s);
        if(match.find())for(int i=1;i<=match.groupCount();i++)if(match.group(i)!=null){m.put(k,match.group(i));break;}
    }
}
