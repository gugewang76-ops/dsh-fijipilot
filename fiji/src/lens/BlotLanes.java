package lens;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static lens.WholeBlot.check;

/** Explicit per-image lane map. The reusable TSV contains roles only. Neither
 * lane identity nor exclusion is inferred from a peak or from previous data. */
final class BlotLanes {
    enum Role {
        SAMPLE("待测样本","测"), EMPTY("空道","空"), MARKER("Marker","M"),
        DISPLAY("混样 · 仅展示","展"), QUALITY("质控排除","质"), EXCLUDED("其他排除","×");
        final String title,mark;
        Role(String title,String mark){this.title=title;this.mark=mark;}
        public String toString(){return title;}
        String code(){return name().toLowerCase(Locale.ROOT);}
        static Role parse(String s){
            for(Role r:values())if(r.code().equals(s)||r.title.equals(s))return r;
            throw new IllegalArgumentException("未知泳道用途。请使用上样模板中的名称");
        }
    }
    private final Role[] roles;
    private final String[] codes;
    final int n;
    BlotLanes(Role[] roles,String[] codes){
        n=roles.length;check(n>=2&&n<=128&&codes.length==n,"上样表须有 2–128 道");
        this.roles=roles.clone();this.codes=codes.clone();
        int kept=0;
        for(int i=0;i<n;i++){
            Role r=roles[i];String s=codes[i];
            check(r!=null&&s!=null&&s.length()<=32&&(s.isEmpty()||s.matches("[\\p{L}0-9][\\p{L}0-9_.-]*")),
                "第 "+(i+1)+" 道的代号须以文字或数字开头，最多 32 字符，可含 . - _");
            check(r==Role.SAMPLE||s.isEmpty(),"排除道请清空代号。第 "+(i+1)+" 道仍有代号");
            if(r==Role.SAMPLE)kept++;
        }
        check(kept>0,"至少保留一个可复核泳道");
    }
    Role role(int d){return roles[d-1];}
    String code(int d){return codes[d-1];}
    boolean omit(int d){return role(d)!=Role.SAMPLE;}
    BitSet omitted(){
        BitSet mask=new BitSet();
        for(int d=1;d<=n;d++)if(omit(d))mask.set(d);
        return mask;
    }
    String numbers(){return omitted().toString().replaceAll("[{} ]","");}
    String summary(){
        StringJoiner line=new StringJoiner("，");
        for(Role r:Role.values()){
            int total=0;for(Role v:roles)if(v==r)total++;
            if(total>0)line.add(r.title+" "+total);
        }
        return line.toString();
    }
    static BlotLanes simple(int n,String spec){
        check(n>=2&&n<=128,"请核对泳道总数，允许 2–128 道");
        Role[] a=new Role[n];Arrays.fill(a,Role.SAMPLE);
        if(!spec.trim().isEmpty())for(String p:spec.trim().split("[,，、\\s]+",-1)){
            check(p.matches("[0-9]{1,3}"),"排除道请用逗号分隔，如 1,7");
            int d=Integer.parseInt(p);
            check(d>0&&d<=n,"排除道超出总道数");a[d-1]=Role.EXCLUDED;
        }
        return from(a);
    }
    private static BlotLanes from(Role[] a){
        String[] b=new String[a.length];Arrays.fill(b,"");
        return new BlotLanes(a,b);
    }
    /** Re-entry for the same selected row only. Never carry codes through
     * changes to the physical lane count, or silently drop named samples. */
    static BlotLanes reconcile(BlotLanes before,int n,String excluded){
        BlotLanes simple=simple(n,excluded);
        if(before==null)return simple;
        check(before.n==n,"原排已有上样表。道数改变后请打开「上样与目标」重新核对");
        Role[] roles=before.roles.clone();
        for(int d=1;d<=n;d++)if(before.omit(d)!=simple.omit(d))roles[d-1]=simple.role(d);
        return new BlotLanes(roles,before.codes);
    }
    static final String HEADER="lane\trole";
    String template(){
        StringBuilder b=new StringBuilder(HEADER).append('\n');
        for(int d=1;d<=n;d++)b.append(d).append('\t').append(role(d).code()).append('\n');
        return b.toString();
    }
    void write(Path path)throws IOException{
        Files.write(path,template().getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
    }
    static BlotLanes parse(String data,int n){
        check(n>=2&&n<=128&&data.length()<=8192,"上样表过大或道数超限");
        if(data.startsWith("\ufeff"))data=data.substring(1);
        data=data.replace("\r\n","\n");
        if(data.endsWith("\n"))data=data.substring(0,data.length()-1);
        String[] lines=data.split("\n",-1);
        check(lines.length==n+1&&HEADER.equals(lines[0]),"请选择同道数的上样模板，首行应为 lane 和 role 两列，用制表符分开");
        Role[] roles=new Role[n];
        for(int i=1;i<=n;i++){
            String[] v=lines[i].split("\t",-1);
            check(v.length==2&&Integer.toString(i).equals(v[0]),"泳道编号须从 1 连续递增。请核对第 "+(i+1)+" 行");
            roles[i-1]=Role.parse(v[1]);
        }
        return from(roles);
    }
    static BlotLanes read(Path p,int n)throws IOException{
        check(Files.isRegularFile(p)&&Files.size(p)<=8192,"请选择不超过 8 KB 的上样模板文件");
        try(Reader r=Files.newBufferedReader(p,StandardCharsets.UTF_8)){
            char[] text=new char[8193];int len=0;
            while(len<text.length){
                int m=r.read(text,len,text.length-len);
                if(m<0)break;len+=m;
            }
            return parse(new String(text,0,len),n);
        }
    }
}
