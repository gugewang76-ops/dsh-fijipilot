package lens;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.channels.*;
import java.time.Instant;
import java.util.*;
import java.util.zip.CRC32;

/** Per-user, explicit experiment selection. Immutable versions and guarded atomic head updates. */
final class PersonalLibrary {
    static final int LIMIT=4*1024*1024;
    final Path root;
    private String active="";
    PersonalLibrary(){this(Paths.get(System.getProperty("user.home"),".fijipilot","library-v1"));}
    PersonalLibrary(Path root){this.root=root;}
    synchronized String name(){return active;}
    private static void require(boolean ok,String m)throws IOException{if(!ok)throw new IOException(m);}
    private static String id(String name){
        // Encoded folder names avoid traversal and Windows reserved filenames.
        StringBuilder b=new StringBuilder("exp-");
        for(byte v:name.getBytes(StandardCharsets.UTF_8))b.append(String.format(Locale.ROOT,"%02x",v&255));
        return b.toString();
    }
    synchronized void select(String name)throws IOException{
        name=name.trim();
        if(name.isEmpty()){active="";return;}
        require(!name.matches(".*[\\p{Cntrl}].*")&&!name.contains("\n")&&!name.contains("\r")&&
             name.getBytes(StandardCharsets.UTF_8).length<=70,"实验名含控制字符或超过 70 字节，建议使用 20 个汉字以内");
        Path dir=root.resolve(id(name));Files.createDirectories(dir);
        Path file=dir.resolve("name");
        if(!Files.exists(file))Files.write(file,name.getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
        require(Files.size(file)<100&&name.equals(new String(Files.readAllBytes(file),StandardCharsets.UTF_8)),"实验目录标识不一致");
        active=name;
    }
    synchronized List<String> names()throws IOException{
        List<String> out=new ArrayList<>();
        if(Files.isDirectory(root))try(DirectoryStream<Path> ds=Files.newDirectoryStream(root,"exp-*")){
            for(Path dir:ds){
                Path file=dir.resolve("name");
                if(Files.isRegularFile(file)&&Files.size(file)<100){
                    String name=new String(Files.readAllBytes(file),StandardCharsets.UTF_8);
                    if(id(name).equals(dir.getFileName().toString()))out.add(name);
                }
            }
        }
        Collections.sort(out);return out;
    }
    private Path dir(String kind)throws IOException{
        require(!active.isEmpty(),"请先在「个人模型」选择实验");
        require(kind.matches("[a-z][a-z0-9_-]{0,70}"),"无效模型类型");
        return root.resolve(id(active)).resolve(kind);
    }
    static final class Entry {
        final String kind,version,parent,time,note;
        final byte[] data;
        Entry(String k,String v,String p,String t,String n,byte[] d){kind=k;version=v;parent=p;time=t;note=n;data=d;}
        public String toString(){return kind+"  ·  "+time.substring(0,10)+"  ·  "+note;}
    }
    private static String head(Path dir)throws IOException{
        Path h=dir.resolve("current");
        if(!Files.exists(h))return "";
        require(Files.size(h)<=36,"模型索引异常");
        return new String(Files.readAllBytes(h),StandardCharsets.US_ASCII);
    }
    private static long crc(byte[] data){CRC32 c=new CRC32();c.update(data);return c.getValue();}
    private static Entry load(Path dir,String version)throws IOException{
        if(version.isEmpty())return null;
        require(version.matches("[a-f0-9-]{36}"),"版本编号错误");
        Path p=dir.resolve(version+".fpl");
        require(Files.size(p)<LIMIT+2048,"模型异常或太大");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(p)))){
            require(in.readInt()==0x46504c31&&in.readUTF().equals(dir.getParent().getFileName().toString())&&
                    in.readUTF().equals(dir.getFileName().toString())&&in.readUTF().equals(version),"实验、版本或模型类型不符");
            String parent=in.readUTF(),time=in.readUTF(),note=in.readUTF();int n=in.readInt();
            require(time.length()>=10&&n>0&&n<=LIMIT,"模型记录异常");
            byte[] data=new byte[n];in.readFully(data);
            require(crc(data)==in.readLong()&&in.read()==-1,"模型校验失败，请恢复备份");
            return new Entry(dir.getFileName().toString(),version,parent,time,note,data);
        }
    }
    synchronized Entry current(String kind)throws IOException{Path d=dir(kind);return load(d,head(d));}
    synchronized byte[] read(String kind)throws IOException{Entry e=current(kind);return e==null?null:e.data;}
    synchronized List<Entry> entries()throws IOException{
        List<Entry> list=new ArrayList<>();
        if(active.isEmpty())return list;
        try(DirectoryStream<Path> ds=Files.newDirectoryStream(root.resolve(id(active)))){
            for(Path d:ds)if(Files.isDirectory(d)){
                Entry e=current(d.getFileName().toString());if(e!=null)list.add(e);
            }
        }
        list.sort(Comparator.comparing(e->e.kind));return list;
    }
    private static void point(Path dir,String version)throws IOException{
        Path tmp=Files.createTempFile(dir,"head-",".tmp");
        try{
            Files.write(tmp,version.getBytes(StandardCharsets.US_ASCII));
            try{Files.move(tmp,dir.resolve("current"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(tmp,dir.resolve("current"),StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
    synchronized void save(String kind,byte[] previous,byte[] next,String note)throws IOException{
        require(next!=null&&next.length>0&&next.length<=LIMIT&&note!=null&&note.length()<=300,"模型大小或说明异常");
        Path dir=dir(kind);Files.createDirectories(dir);
        try(FileChannel lock=FileChannel.open(dir.resolve("writing"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);FileLock token=lock.lock()){
            Entry old=current(kind);
            require(Arrays.equals(previous,old==null?null:old.data),"模型已被更新，请重新载入后再学习");
            require(!Arrays.equals(next,previous),"未发现新的纠错样本，本次没有写入");
            String key=UUID.randomUUID().toString();
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(dir.resolve(key+".fpl"),StandardOpenOption.CREATE_NEW)))){
                out.writeInt(0x46504c31);out.writeUTF(id(active));out.writeUTF(kind);out.writeUTF(key);
                out.writeUTF(old==null?"":old.version);out.writeUTF(Instant.now().toString());out.writeUTF(note);
                out.writeInt(next.length);out.write(next);out.writeLong(crc(next));
            }
            load(dir,key);point(dir,key);
        }
    }
    synchronized void rollback(String kind)throws IOException{rollback(kind,null);}
    synchronized void rollback(String kind,String expected)throws IOException{
        Path dir=dir(kind);require(Files.isDirectory(dir),"当前尚无此模型");
        try(FileChannel lock=FileChannel.open(dir.resolve("writing"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);FileLock token=lock.lock()){
            Entry old=current(kind);require(old!=null,"没有可退回的版本");
            require(expected==null||expected.equals(old.version),"模型已变更，请刷新");
            load(dir,old.parent);point(dir,old.parent);
        }
    }
}
