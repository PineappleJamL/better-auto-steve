package org.betterautosteve.client;

import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.StableWorldIdentity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** 仅在旧存档升级或完整副本首次载入时执行。原配置、历史和运行记录均不改写。 */
final class SaveConfigurationImport implements StableWorldIdentity.ConfigurationImport {
    private static final long MAX_DIGEST_BYTES = 16L * 1024L * 1024L;
    private final Path instance;
    private int inspected;
    private boolean hasBookmarks;

    SaveConfigurationImport(Path instance) {
        this.instance=instance;
    }

    @Override public void prepare(Path source,Path destination,String from,String to)throws IOException {
        inspected=0;
        hasBookmarks=false;
        if(destination==null||destination.getFileName()==null||!"stations".equals(destination.getFileName().toString())){
            throw new IOException("存档配置目标路径无效");
        }
        Path parent=destination.getParent();
        if(parent==null||!directory(parent)){throw new IOException("存档配置父目录无效");}
        // 只从已验证的目标身份推导备份路径，不接受磁盘记录指定的任意文件名。
        Path backup=parent.resolve("stations-backup-"+java.util.UUID.fromString(to.substring(0,to.indexOf(':'))));
        boolean backedUp=source!=null&&!Files.notExists(backup,LinkOption.NOFOLLOW_LINKS);
        if(source!=null&&!source.equals(destination)){throw new IOException("存档内配置路径不一致");}
        if(backedUp&&!directory(backup)){throw new IOException("原配置备份无效");}
        boolean exists=!Files.notExists(destination,LinkOption.NOFOLLOW_LINKS);
        if(exists&&!directory(destination)){throw new IOException("配置目标目录无效");}
        if((source==null||backedUp)&&exists){
            if(isPublished(destination,from,to)){return;}
            throw new IOException("已有存档配置归属不明或迁移不完整，未覆盖");
        }
        Path input=source==null?instance.toRealPath().resolve("config/gtnhwalking/stations"):backedUp?backup:source;
        if(source!=null&&!directory(input)){throw new IOException("配置来源目录缺失");}
        String origin=source==null?from:StableWorldIdentity.routeIndexWorld(input,from);
        Path stage=Files.createTempDirectory(parent,".stations-");
        try{
            if(!Files.notExists(input,LinkOption.NOFOLLOW_LINKS)){
                if(!directory(input)){throw new IOException("配置来源目录已改变");}
                copy(input,stage,from,to,false,source!=null);
                if(source!=null){SaveBookmarkIndex.copy(input,stage);}
                Path groups=input.resolve("bookmark-groups");
                if(!Files.notExists(groups,LinkOption.NOFOLLOW_LINKS)){
                    Path targetGroups=Files.createDirectory(stage.resolve("bookmark-groups"));
                    copy(groups,targetGroups,from,to,true,false);
                }
            }else if(source!=null){
                throw new IOException("配置来源目录缺失");
            }
            if(source==null&&hasBookmarks){
                String prior=LegacyBookmarkIndex.read(instance,from);
                if(!prior.isEmpty()){SaveBookmarkIndex.seed(stage,prior);}
            }
            if(!origin.equals(to)){
                Files.write(stage.resolve(".route-origin"),Arrays.asList(to,origin),StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW);
            }
            String digest=digest(stage);
            Files.write(stage.resolve(".imported"),Arrays.asList(to,from,digest,from.equals(to)?"":origin),StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW);
            if(source!=null&&!backedUp){moveDirectory(destination,backup);}
            moveDirectory(stage,destination);
        }catch(IOException|RuntimeException failure){
            if(stage!=null){try{discardTree(stage);}catch(IOException cleanup){failure.addSuppressed(cleanup);}}
            throw failure;
        }
    }

    private static void moveDirectory(Path source,Path destination)throws IOException{
        for(int attempt=0;;attempt++){
            if(!Files.notExists(destination,LinkOption.NOFOLLOW_LINKS)){throw new IOException("配置目录已存在");}
            try{Files.move(source,destination,StandardCopyOption.ATOMIC_MOVE);return;}
            catch(AccessDeniedException busy){
                if(attempt>=3){throw busy;}
                try{Thread.sleep(25L);}
                catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw busy;}
            }
        }
    }

    private boolean isPublished(Path destination,String from,String to)throws IOException{
        Path marker=destination.resolve(".imported");
        if(!directory(destination)||!Files.isRegularFile(marker,LinkOption.NOFOLLOW_LINKS)||Files.size(marker)>1024){return false;}
        List<String> lines=Files.readAllLines(marker,StandardCharsets.UTF_8);
        if(lines.size()!=4||!to.equals(lines.get(0))||!from.equals(lines.get(1))){return false;}
        if(!digest(destination).equals(lines.get(2))){return false;}
        String origin=lines.get(3);
        if(origin.isEmpty()){return Files.notExists(destination.resolve(".route-origin"),LinkOption.NOFOLLOW_LINKS);}
        return origin.equals(StableWorldIdentity.routeIndexWorld(destination,to));
    }

    private static String digest(Path directory)throws IOException{
        List<Path> files=new ArrayList<>();collect(directory,directory,files);
        files.sort(Comparator.comparing(path->directory.relativize(path).toString()));
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            long total=0;
            for(Path file:files){
                String name=directory.relativize(file).toString().replace('\\','/');
                digest.update(name.getBytes(StandardCharsets.UTF_8));digest.update((byte)0);
                long size=Files.size(file);
                if(size<0||size>MAX_DIGEST_BYTES-total){throw new IOException("存档配置摘要超过大小上限");}
                total+=size;
                byte[] content=Files.readAllBytes(file);digest.update(content);digest.update((byte)0);
            }
            StringBuilder result=new StringBuilder();
            for(byte value:digest.digest()){result.append(String.format(java.util.Locale.ROOT,"%02x",value&255));}
            return result.toString();
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }

    private static void collect(Path root,Path directory,List<Path> files)throws IOException{
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(directory)){
            for(Path file:entries){
                if(Files.isSymbolicLink(file)){throw new IOException("配置目录含符号链接");}
                if(Files.isDirectory(file,LinkOption.NOFOLLOW_LINKS)){
                    if(!directory.equals(root)||!"bookmark-groups".equals(file.getFileName().toString())||!directory(file)){
                        throw new IOException("配置子目录无效");
                    }
                    collect(root,file,files);
                }
                else if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)
                        &&!file.getFileName().toString().equals(".imported")){files.add(file);}
            }
        }
        if(files.size()>16384){throw new IOException("存档配置文件过多");}
    }

    // 只复制白名单配置，不能跟随目录链接或触碰运行记录。
    private void copy(Path source,Path output,String from,String to,boolean groups,boolean localProfiles)throws IOException {
        if(!directory(source)){throw new IOException("配置来源目录已改变");}
        try(DirectoryStream<Path> files=Files.newDirectoryStream(source,"*.json")){
            for(Path file:files){
                if(++inspected>16384){throw new IOException("存档配置文件过多，未发布部分配置");}
                String name=file.getFileName().toString();
                if(localProfiles&&name.startsWith("storage-profiles-")){
                    StorageProfiles.copyForWorld(file,output,from,to);
                    continue;
                }
                boolean station=name.matches((groups?"station-group-":"station-")+"(latest-[0-9a-f]{64}|bindings-[0-9a-f-]{36})\\.json");
                boolean route=!groups&&name.matches("serial-(bookmark-group-(v2-)?|route-|recipes-)[0-9a-f]{64}\\.json");
                if(!station&&!route){continue;}
                if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){throw new IOException("配置文件不是普通文件："+name);}
                Path result=station?StationBindings.copyForWorld(file,output,from,to):SerialRouteStore.copyForWorld(file,output,from,to);
                if(result==null){continue;}
                if(groups||name.startsWith("serial-bookmark-group-")){hasBookmarks=true;}
                if(name.startsWith("serial-recipes-")){
                    Path claim=file.resolveSibling(name.replace("serial-recipes-","serial-legacy-claim-"));
                    if(!Files.notExists(claim,LinkOption.NOFOLLOW_LINKS)){
                        if(!Files.isRegularFile(claim,LinkOption.NOFOLLOW_LINKS)||Files.size(claim)>1024){
                            throw new IOException("旧路线认领记录无效");
                        }
                        Files.copy(claim,output.resolve(claim.getFileName()));
                    }
                }
            }
        }
    }

    private static boolean directory(Path path)throws IOException {
        return Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(path)&&path.toRealPath().equals(path);
    }

    private static void discardTree(Path directory)throws IOException {
        if(!directory(directory)){return;}
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(directory)){
            for(Path file:entries){
                if(Files.isDirectory(file,LinkOption.NOFOLLOW_LINKS)){discardTree(file);}
                else if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){Files.delete(file);}
                else{throw new IOException("阶段配置文件无效");}
            }
        }
        Files.delete(directory);
    }
}
