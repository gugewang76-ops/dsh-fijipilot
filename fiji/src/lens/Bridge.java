package lens;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.swing.SwingUtilities;

/** Local RPC. No script execution, file access, image uploads or unattended exports. */
final class Bridge {
    private HttpServer http;
    private final Desk desk;
    private Path file;
    private String token, host;
    Bridge(Desk desk){this.desk=desk;}
    boolean running(){return http!=null;}
    void start() throws IOException {
        if(running())return;
        Path dir=Paths.get(System.getProperty("user.home"),".imagelens");
        Files.createDirectories(dir);
        if(Files.isSymbolicLink(dir))throw new IOException("配对目录不能是符号链接");
        file=dir.resolve("bridge.properties");
        byte[] bytes=new byte[32]; new SecureRandom().nextBytes(bytes);
        StringBuilder b=new StringBuilder();
        for(byte v:bytes)b.append(String.format("%02x",v&255));
        token=b.toString();
        http=HttpServer.create(new InetSocketAddress("127.0.0.1",0),8);
        http.createContext("/",this::handle);
        host="127.0.0.1:"+http.getAddress().getPort();
        http.start();
        try{
            Path f=Files.createTempFile(dir,"pair-", ".tmp");
            try{
                if(Files.getFileStore(dir).supportsFileAttributeView("posix"))
                    Files.setPosixFilePermissions(f,PosixFilePermissions.fromString("rw-------"));
                Files.write(f,Arrays.asList("endpoint=http://"+host,"token="+token),StandardCharsets.US_ASCII);
                Files.move(f,file,StandardCopyOption.REPLACE_EXISTING);
            }finally{ Files.deleteIfExists(f); }
        }catch(Exception e){stop();throw e;}
    }
    void stop(){
        desk.advice.reset();
        if(http!=null)http.stop(0);
        http=null;
        try{
            if(file!=null&&Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&Files.size(file)<256&&
               Files.readAllLines(file,StandardCharsets.US_ASCII).contains("token="+token))Files.deleteIfExists(file);
        }catch(IOException ignored){}
    }
    private static Map<String,String> readForm(InputStream stream)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] block=new byte[1024];int n;
        while((n=stream.read(block))!=-1){
            if(bytes.size()+n>24576)throw new IOException("参数过长");
            bytes.write(block,0,n);
        }
        Map<String,String> p=new LinkedHashMap<>();
        for(String pair:bytes.toString("UTF-8").split("&")){
            int eq=pair.indexOf('=');
            if(eq<1||p.put(URLDecoder.decode(pair.substring(0,eq),"UTF-8"),
               URLDecoder.decode(pair.substring(eq+1),"UTF-8"))!=null)throw new IOException("参数格式无效");
        }
        return p;
    }
    static String json(Object value){
        if(value==null)return "null";
        if(value instanceof Boolean||value instanceof Number)return String.valueOf(value);
        if(value instanceof Map){
            StringJoiner j=new StringJoiner(",","{","}");
            ((Map<?,?>)value).forEach((k,v)->j.add(json(k.toString())+":"+json(v)));return j.toString();
        }
        if(value instanceof Iterable){
            StringJoiner j=new StringJoiner(",","[","]");
            for(Object s:(Iterable<?>)value)j.add(json(s));return j.toString();
        }
        StringBuilder s=new StringBuilder("\"");
        for(char c:String.valueOf(value).toCharArray()){
            if(c=='"'||c=='\\')s.append('\\').append(c);
            else if(c<32)s.append(String.format("\\u%04x",(int)c)); else s.append(c);
        }
        return s.append('"').toString();
    }
    private void handle(HttpExchange x)throws IOException{
        int code=200;String result;
        try{
            Headers h=x.getRequestHeaders();
            if(h.getFirst("Origin")!=null||!host.equals(h.getFirst("Host"))||
               !("Bearer "+token).equals(h.getFirst("Authorization")))throw new SecurityException("请在本机重新连接像析");
            String path=x.getRequestURI().getPath(),method=x.getRequestMethod();
            boolean write=(path.equals("/v1/action")||path.equals("/v1/advice/claim")||path.equals("/v1/advice/result"))&&"POST".equals(method);
            if(!write&&!(path.equals("/v1/status")&&"GET".equals(method)))throw new IOException("未知请求");
            final Map<String,String> form=write?readForm(x.getRequestBody()):null;
            FutureTask<String> job=new FutureTask<>(()->{
                if(!running()||!desk.isDisplayable())throw new IllegalStateException("已断开");
                if(path.equals("/v1/advice/claim"))return desk.advice.claim();
                if(path.equals("/v1/advice/result"))return desk.advice.receive(form);
                desk.acknowledged();
                return desk.remote(form);
            });
            SwingUtilities.invokeLater(job);
            try{result=job.get(45,TimeUnit.SECONDS);}catch(TimeoutException e){job.cancel(false);throw new IOException("Fiji 忙，请刷新后核对状态");}
        }catch(Exception e){
            Throwable cause=e instanceof ExecutionException?e.getCause():e;
            code=cause instanceof SecurityException?403:400;
            result="{\"ok\":false,\"error\":"+json(Desk.message(cause))+"}";
        }
        byte[] body=result.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control","no-store");
        x.sendResponseHeaders(code,body.length);
        try(OutputStream out=x.getResponseBody()){out.write(body);}finally{x.close();}
    }
}
