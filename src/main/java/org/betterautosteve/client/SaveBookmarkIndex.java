package org.betterautosteve.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executor;

/** 仅保存助手分配的组身份。NEI 的书签、界面和配方文件不参与复制。 */
final class SaveBookmarkIndex {
    private static final String FILE="bookmark-index.json";
    // JSON 解析时同时存在文件、字符串、树和锚点。按当前堆预算拒绝异常大文件，不限制组数。
    private static final long INDEX_BUDGET=Math.min(Integer.MAX_VALUE-8L,Runtime.getRuntime().maxMemory()/64);
    private final Path path;
    private final boolean allowLegacy;
    private final Path marker;
    private final String generation=java.util.UUID.randomUUID().toString();
    private volatile String current;
    private volatile IOException failure;
    private boolean scheduled;

    private SaveBookmarkIndex(Path file,String initial,boolean legacy)throws IOException {
        path=file;current=initial;allowLegacy=legacy;
        marker=path.resolveSibling(".writer");
        // Windows 上 fileKey 可能为空。每次世界加载发放独立写入代次，目录替换或重载即撤销旧代次。
        publish(marker,generation);
    }

    void requireCurrent()throws IOException {
        if(!Files.isRegularFile(marker,LinkOption.NOFOLLOW_LINKS)||!marker.toRealPath().equals(marker.toAbsolutePath())
                ||Files.size(marker)!=36||!generation.equals(new String(Files.readAllBytes(marker),StandardCharsets.UTF_8))){
            throw new IOException("存档配置目录已被替换，本次写入已取消");
        }
    }

    private void publish(Path target,String value)throws IOException {
        synchronized(SaveBookmarkIndex.class){
            if(!target.equals(marker)){requireCurrent();}
            Path temp=Files.createTempFile(path.getParent(),".bookmark-",".tmp");
            try{
                Files.write(temp,value.getBytes(StandardCharsets.UTF_8));
                Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }finally{Files.deleteIfExists(temp);}
        }
    }

    static void seed(Path directory,String value)throws IOException {
        Files.write(directory.resolve(FILE),value.getBytes(StandardCharsets.UTF_8),java.nio.file.StandardOpenOption.CREATE_NEW);
    }

    static synchronized SaveBookmarkIndex load(Path stations)throws IOException {
        if(!stations.toRealPath().equals(stations.toAbsolutePath())){throw new IOException("存档配置目录已变化");}
        Path file=stations.resolve(FILE);
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS)){
            return new SaveBookmarkIndex(file,null,Files.isRegularFile(stations.resolve(".imported"),LinkOption.NOFOLLOW_LINKS)
                    &&Files.notExists(stations.resolve(".route-origin"),LinkOption.NOFOLLOW_LINKS));
        }
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>INDEX_BUDGET){
            throw new IOException("存档书签组索引无效");
        }
        return new SaveBookmarkIndex(file,new String(Files.readAllBytes(file),StandardCharsets.UTF_8),false);
    }

    static void copy(Path source,Path destination)throws IOException {
        Path original=source.resolve(FILE);
        if(Files.notExists(original,LinkOption.NOFOLLOW_LINKS)){return;}
        if(!Files.isRegularFile(original,LinkOption.NOFOLLOW_LINKS)||Files.size(original)>INDEX_BUDGET){
            throw new IOException("原存档书签组索引无效");
        }
        Files.copy(original,destination.resolve(FILE));
    }

    String initial(Object config,String key,Executor files)throws ReflectiveOperationException {
        if(current==null){
            String seed=allowLegacy?(String)ConfigurationClient.NativeUi.method(config.getClass(),new Class<?>[]{String.class},
                    "getString","func_74779_i").invoke(config,key):"";
            if(!seed.isEmpty()){save(seed,files);}
            return seed;
        }
        return current;
    }

    void preserve(String old,Executor files){
        files.execute(()->{
            try{requireCurrent();publish(path.resolveSibling("bookmark-index.previous"),old);}
            catch(IOException error){failure=error;}
        });
    }

    synchronized void save(String value,Executor files){
        if(value.length()>INDEX_BUDGET/3 && value.getBytes(StandardCharsets.UTF_8).length>INDEX_BUDGET){
            throw new IllegalArgumentException("书签组索引超过当前内存预算");
        }
        if(scheduled){current=value;return;}
        String prior=current;
        current=value;scheduled=true;
        try{files.execute(this::flush);}
        catch(RuntimeException rejected){current=prior;scheduled=false;throw rejected;}
    }

    void check()throws ReflectiveOperationException {
        if(failure!=null){throw new ReflectiveOperationException("书签组身份未能写入当前存档",failure);}
    }

    private void flush(){
        try{
            while(true){
                requireCurrent();
                if(failure!=null){throw failure;}
                String value=current;
                publish(path,value);
                synchronized(this){
                    if(value.equals(current)){scheduled=false;return;}
                }
            }
        }catch(IOException|RuntimeException error){
            synchronized(this){failure=new IOException("保存书签索引失败",error);scheduled=false;}
        }
    }
}
