import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.*;
import javax.tools.ToolProvider;

/** JDK 17 build utility. Never bundled into the Fiji assistant. */
public final class Build {
    private static final String JAR="FijiPilot_Assistant.jar";
    private static final LocalDateTime FIXED=LocalDateTime.of(2000,1,1,0,0);
    private static List<Path> files(Path root,String suffix)throws IOException{
        try(var walk=Files.walk(root)){
            return walk.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&f.toString().endsWith(suffix)).sorted().toList();
        }
    }
    private static void collect(Path root,String suffix,Map<String,Path> files)throws IOException{
        for(Path p:files(root,suffix)){
            String name=root.relativize(p).toString().replace('\\','/');
            if(files.put(name,p)!=null)throw new IOException("Duplicate JAR entry "+name);
        }
    }
    private static void put(Path dest,byte[] bytes)throws IOException{
        if(Files.exists(dest,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(dest,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Expected build output to be a regular file");
        Path stage=Files.createTempFile(dest.getParent(),".fp-build-",".tmp");
        try{
            Files.write(stage,bytes);
            Files.move(stage,dest,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(stage);}
    }
    public static void main(String[] args)throws Exception{
        if(args.length<1||args.length>3)throw new IllegalArgumentException("java fiji/Build.java /path/to/ij.jar [output directory] [scratch directory]");
        Path ij=Path.of(args[0]).toRealPath();
        Path src=Path.of("fiji").toRealPath();
        Path dest=Path.of(args.length>1?args[1]:"companion").toAbsolutePath().normalize();
        Path tmp=Path.of(args.length>2?args[2]:System.getProperty("java.io.tmpdir"));
        Files.createDirectories(dest);Files.createDirectories(tmp);
        Path classes=Files.createTempDirectory(tmp,"fijipilot-classes-");
        try{
            List<String> options=new ArrayList<>(List.of("--release","8","-proc:none","-encoding","UTF-8","-classpath",ij.toString(),"-d",classes.toString()));
            for(Path f:files(src.resolve("src"),".java"))options.add(f.toString());
            if(ToolProvider.getSystemJavaCompiler().run(null,null,null,options.toArray(String[]::new))!=0)
                throw new IOException("FijiPilot compilation failed");
            Map<String,Path> entries=new TreeMap<>();
            collect(classes,".class",entries);
            collect(src.resolve("resources"),".bin",entries);
            collect(src.resolve("resources"),".txt",entries);
            collect(src.resolve("resources"),".tsv",entries);
            entries.put("plugins.config",src.resolve("plugins.config"));
            if(!entries.containsKey("FijiPilot_Assistant.class")||!entries.containsKey("lens/research-NOTICE.txt"))
                throw new IOException("Missing FijiPilot classes or attributions");
            for(String key:List.of("brightnet.bin","nuclear-net.bin","whole-cell.bin","route-n.tsv","route-c.tsv",
                "lens/irregular-v1.bin","lens/irregular-v1-NOTICE.txt","lens/culture-1.bin","lens/culture-contact.bin",
                "lens/culture-direction.bin","lens/culture-point-check.bin","lens/culture-point.bin","lens/culture-review.bin",
                "lens/culture-support.bin","lens/tissue-2.bin","lens/prospc-1.bin","lens/prospc-order.bin","lens/tissue-contact.bin","lens/tissue-review.bin",
                "lens/nuc-pair-gain.bin","lens/nuc-pair-risk.bin","lens/preview-2-NOTICE.txt",
                "lens/tissue-box-1.bin","lens/section-nuclei-1.bin","lens/section-check-1.bin","lens/section-miss-1.bin",
                "lens/mosaic-1.bin","lens/mosaic-1-NOTICE.txt","lens/mosaic-counted-1.bin","lens/mosaic-outside-1.bin",
                "lens/mosaic-pair-benefit.bin","lens/mosaic-pair-risk.bin",
                "lens/preview-9-NOTICE.txt","lens/release-091-NOTICE.txt",
                "lens/prospc-2.bin","lens/prospc-quality-2.bin","lens/prospc-2-NOTICE.txt",
                "lens/compact-nuclei-1.bin","lens/compact-check-1.bin","lens/compact-miss-1.bin","lens/compact-nuclei-NOTICE.txt",
                "lens/tissue-point.bin","lens/tissue-point-check.bin","lens/tissue-rescue.bin","lens/tissue-rescue-review.bin")){
                if(!entries.containsKey(key)||Files.size(entries.get(key))==0)throw new IOException("Missing model or routing resource: "+key);
            }
            Map<String,String> models=Map.of(
                "lens/membrane-1.bin","a3d84908c515b968cdafd7ba33961c25310323e7b4c97c9a6c79a7b098e86d71",
                "lens/membrane-check-1.bin","785390b927d11c7368acce448a108e98258d3950419f7df7ae4308e59f9fc8ec",
                "lens/membrane-click-1.bin","c01783c3b01587c50bb6622d4aeefa8adacf50404d44174d74f94c7bda011d47",
                "lens/prospc-click-1.bin","55e7af7b7797b0be3247aa85acd7490853e3c7d76c90f50ad2c4fc3d052a8aa9",
                "lens/prospc-focus-1.bin","a8031bb793c91641f01bdfd04a2e11ad1a53e766ea744edf8cf5100bda7813ee",
                "lens/u2os-1.bin","4461c50f6c48a4f14c4b447bcb4c3bac2f7fc22bbffdf02546a4bf950ca35890",
                "lens/u2os-click-1.bin","aa05abab6285c2676b97a28c3945f37ef1ce56479cb7218d7741e31da11cbe8d",
                "lens/scales-1.bin","aad2f5e4e206d1103432d3607759077c58aad1fce3396f3bfcf4bf060a725110",
                "lens/scales-click-1.bin","5b7a86adc50bbb44677a8fb39cc1144bc2a110dcb607a8a960b4414fc6a834d6");
            for(var model:models.entrySet()){
                String key=model.getKey();Path file=entries.get(key);
                if(file==null||!model.getValue().equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)))))
                    throw new IOException("Unexpected model version or missing resource: "+key);
            }
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(var zip=new ZipOutputStream(bytes,StandardCharsets.UTF_8)){
                for(var entry:entries.entrySet()){
                    ZipEntry file=new ZipEntry(entry.getKey());
                    file.setTimeLocal(FIXED);
                    zip.putNextEntry(file);
                    Files.copy(entry.getValue(),zip);
                    zip.closeEntry();
                }
            }
            byte[] body=bytes.toByteArray();
            String sum=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body))+"  "+JAR+"\n";
            put(dest.resolve(JAR),body);
            if(args.length==1||dest.getFileName().toString().equals("companion"))put(dest.resolve("SHA256SUMS"),sum.getBytes(StandardCharsets.US_ASCII));
            System.out.print(sum);
        }finally{
            List<Path> staged;
            try(var walk=Files.walk(classes)){staged=walk.sorted(Comparator.reverseOrder()).toList();}
            for(Path f:staged)Files.deleteIfExists(f);
        }
    }
}
