package org.betterautosteve.client;

import org.betterautosteve.task.ConfigurationParseCache;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 每位玩家在本存档、本维度的仓储和引用同文件发布。书签本身仍只保存独立仓储。 */
final class StorageProfiles {
    private static final String PREFIX="storage-profiles-";
    private static final Gson JSON=new GsonBuilder().serializeNulls().create();
    private static final ConfigurationParseCache<Record> CACHE=new ConfigurationParseCache<>();

    private final Path file;
    private final byte[] original,writer;
    private final StationBindings context;
    final Map<String,StationBindings> profiles;
    private final Map<String,Set<String>> links;

    private StorageProfiles(Path file,byte[] original,byte[] writer,StationBindings context,
            Map<String,StationBindings> profiles,Map<String,Set<String>> links){
        this.file=file;this.original=original;this.writer=writer;this.context=context;
        this.profiles=Collections.unmodifiableMap(new LinkedHashMap<>(profiles));
        this.links=links;
    }

    private static String filename(String player,int dimension){
        return PREFIX+player+"-"+dimension+".json";
    }

    private static Path path(Path stations,StationBindings context)throws IOException {
        Path folder=stations.toAbsolutePath().normalize();
        if(!Files.isDirectory(folder,LinkOption.NOFOLLOW_LINKS)||!folder.equals(folder.toRealPath())){
            throw new IOException("仓储配置目录已变化");
        }
        return folder.resolve(filename(context.playerUuid,context.dimension));
    }

    private static byte[] read(Path file)throws IOException {
        return Files.notExists(file,LinkOption.NOFOLLOW_LINKS)?null:StationBindings.stationBytes(file,null);
    }

    static StorageProfiles load(Path stations,StationBindings context)throws IOException {
        Path file=path(stations,context);
        byte[] writer=read(file.resolveSibling(".writer"));
        byte[] bytes=read(file);
        Map<String,StationBindings> profiles=new LinkedHashMap<>();
        if(bytes==null){return new StorageProfiles(file,null,writer,context,profiles,Collections.emptyMap());}
        try{
            Record record=record(file,bytes,context);
            for(Map.Entry<String,Map<String,Object>> entry:record.data.entrySet()){
                profiles.put(entry.getKey(),requireStorage(StationBindings.storageFromData(entry.getValue(),context)));
            }
            return new StorageProfiles(file,bytes,writer,context,profiles,record.links);
        }catch(IllegalArgumentException|IllegalStateException bad){throw new IOException("仓储配置无法核验，原文件保留",bad);}
    }

    /** 文件线程只为当前树解析实际引用的仓储，不复用玩家、计划、代次或库存。 */
    static StationBindings resolve(Path stations,String scope,StationBindings base)throws IOException {
        StationBindings.requireTreeScope(scope);
        Path file=path(stations,base);
        byte[] bytes=read(file);
        if(bytes==null){return base;}
        try{
            Record record=record(file,bytes,base);
            StationBindings result=base;
            for(String name:record.links.getOrDefault(scope,Collections.emptySet())){
                result=result.withStorageFrom(requireStorage(StationBindings.storageFromData(record.data.get(name),base)),true);
            }
            return result;
        }catch(IllegalArgumentException|IllegalStateException bad){throw new IOException("引用仓储无法核验，请检查共享配置",bad);}
    }

    private static Record record(Path file,byte[] bytes,StationBindings context)throws IOException {
        Record record=CACHE.parse(file,bytes,Record::new);
        if(!context.worldKey.equals(record.world)||!context.playerUuid.equals(record.player)||context.dimension!=record.dimension){
            throw new IOException("仓储配置不属于当前存档、玩家或维度");
        }
        return record;
    }

    Set<String> selected(String scope){
        StationBindings.requireTreeScope(scope);
        return links.getOrDefault(scope,Collections.emptySet());
    }

    int references(String name){return references(name,null);}
    int references(String name,Set<String> active){
        int count=0;
        for(Map.Entry<String,Set<String>> row:links.entrySet()){
            if((active==null||active.contains(row.getKey()))&&row.getValue().contains(name)){count++;}
        }
        return count;
    }

    private void requireContext(StationBindings value){
        if(!context.worldKey.equals(value.worldKey)||!context.playerUuid.equals(value.playerUuid)||context.dimension!=value.dimension){
            throw new IllegalArgumentException("仓储配置不属于当前存档、玩家或维度");
        }
    }

    StationBindings apply(String scope,StationBindings base){
        requireContext(base);
        StationBindings result=base;
        for(String name:selected(scope)){result=result.withStorageFrom(profiles.get(name),true);}
        return result;
    }

    StorageProfiles toggle(String scope,String name){
        if(!profiles.containsKey(name)){throw new IllegalArgumentException("仓储配置不存在");}
        Set<String> chosen=new LinkedHashSet<>(selected(scope));
        if(!chosen.remove(name)){chosen.add(name);}
        Map<String,Set<String>> changed=new LinkedHashMap<>(links);
        if(chosen.isEmpty()){changed.remove(scope);}else{changed.put(scope,Collections.unmodifiableSet(chosen));}
        return new StorageProfiles(file,original,writer,context,profiles,changed);
    }

    StorageProfiles put(String oldName,String name,StationBindings storage){
        validateName(name);
        requireContext(storage);
        if(!name.equals(oldName)&&profiles.containsKey(name)){throw new IllegalArgumentException("已有同名仓储配置");}
        StationBindings members=oldName!=null&&profiles.get(oldName)==storage?storage:requireStorage(storage.storageOnly());
        return replace(oldName,name,members);
    }

    private static StationBindings requireStorage(StationBindings storage){
        if(storage.storageContainers.isEmpty()&&storage.fluidStores().isEmpty()){
            throw new IllegalArgumentException("仓储配置至少需要一个仓储");
        }
        return storage;
    }

    StorageProfiles delete(String name){
        if(name==null){throw new IllegalArgumentException("未选择仓储配置");}
        return replace(name,null,null);
    }

    private StorageProfiles replace(String oldName,String newName,StationBindings value){
        if(oldName!=null&&!profiles.containsKey(oldName)){throw new IllegalArgumentException("原仓储配置不存在");}
        Map<String,StationBindings> changed=new LinkedHashMap<>();
        profiles.forEach((name,old)->{
            if(!name.equals(oldName)){changed.put(name,old);}
            else if(newName!=null){changed.put(newName,value);}
        });
        if(oldName==null){changed.put(newName,value);}
        Map<String,Set<String>> next=links;
        if(oldName!=null&&!oldName.equals(newName)){
            next=new LinkedHashMap<>();
            for(Map.Entry<String,Set<String>> entry:links.entrySet()){
                Set<String> row=entry.getValue();
                if(row.contains(oldName)){
                    Set<String> updated=new LinkedHashSet<>();
                    for(String name:row){
                        if(!name.equals(oldName)){updated.add(name);}else if(newName!=null){updated.add(newName);}
                    }
                    row=Collections.unmodifiableSet(updated);
                }
                if(!row.isEmpty()){next.put(entry.getKey(),row);}
            }
        }
        return new StorageProfiles(file,original,writer,context,changed,next);
    }

    static void validateName(String name){
        if(name==null||name.isEmpty()||name.length()>32||!name.equals(name.trim())
                ||Character.isSpaceChar(name.charAt(0))||Character.isSpaceChar(name.charAt(name.length()-1))
                ||!StandardCharsets.UTF_8.newEncoder().canEncode(name)
                ||name.chars().anyMatch(c->Character.isISOControl(c)||c=='§')){
            throw new IllegalArgumentException("仓储名称须为 1 至 32 个字符，不能含首尾空格或格式符");
        }
    }

    StorageProfiles save(Path stations)throws IOException {
        Map<String,Object> root=new LinkedHashMap<>();
        root.put("schema",1);root.put("worldKey",context.worldKey);root.put("playerUuid",context.playerUuid);
        root.put("dimension",context.dimension);
        Map<String,Object> data=new LinkedHashMap<>();
        profiles.forEach((name,storage)->data.put(name,StationBindings.storageData(storage)));
        root.put("profiles",data);root.put("links",links);
        byte[] bytes=encoded(root);
        Record verified=new Record(bytes);
        for(Map<String,Object> raw:verified.data.values()){StationBindings.storageFromData(raw,context);}
        replaceFile(stations,bytes);
        return new StorageProfiles(file,bytes,writer,context,profiles,links);
    }

    /** 转换第二步失败时仅撤销本次提交，保留原始字节或原先无文件的状态。 */
    void restore(Path stations,StorageProfiles previous)throws IOException {
        if(!file.equals(previous.file)||!Arrays.equals(writer,previous.writer)){throw new IOException("无法核对转换前的存档");}
        replaceFile(stations,previous.original);
    }
    private void requireUnchanged()throws IOException {
        if(!Arrays.equals(writer,read(file.resolveSibling(".writer")))||!Arrays.equals(original,read(file))){
            throw new IOException("存档或仓储配置已变化，请重新打开后再编辑");
        }
    }
    private void replaceFile(Path stations,byte[] bytes)throws IOException {
        synchronized(SaveBookmarkIndex.class){
            if(!path(stations,context).equals(file)){throw new IOException("仓储配置的存档已切换");}
            if(bytes==null){requireUnchanged();Files.delete(file);return;}
            Path temp=Files.createTempFile(file.getParent(),".profiles-",".tmp");
            try{
                try(FileChannel channel=FileChannel.open(temp,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                    ByteBuffer buffer=ByteBuffer.wrap(bytes);
                    while(buffer.hasRemaining()){channel.write(buffer);}
                    channel.force(true);
                }
                requireUnchanged();
                Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                temp=null;
            }finally{if(temp!=null){Files.deleteIfExists(temp);}}
        }
    }

    private static byte[] encoded(Map<String,Object> root)throws IOException {
        byte[] bytes=JSON.toJson(root).getBytes(StandardCharsets.UTF_8);
        if(bytes.length>2*1024*1024){throw new IOException("共享仓储配置超过 2 MiB 读取预算");}
        return bytes;
    }

    private static final class Record {
        final String world,player;
        final int dimension;
        final Map<String,Object> root;
        final Map<String,Map<String,Object>> data=new LinkedHashMap<>();
        final Map<String,Set<String>> links=new LinkedHashMap<>();

        Record(byte[] bytes)throws IOException {
            root=StationBindings.stationData(bytes);
            if(root.size()!=6||!Long.valueOf(1).equals(root.get("schema"))||!(root.get("worldKey") instanceof String)
                    ||!(root.get("playerUuid") instanceof String)||!(root.get("dimension") instanceof Long)){
                throw new IOException("共享仓储文件结构无效");
            }
            world=(String)root.get("worldKey");
            player=(String)root.get("playerUuid");
            long dim=(Long)root.get("dimension");
            dimension=(int)dim;
            if(dim!=dimension||!UUID.fromString(player).toString().equals(player)){throw new IOException("共享仓储所属身份无效");}
            for(Map.Entry<String,Object> row:map(root.get("profiles")).entrySet()){
                validateName(row.getKey());
                data.put(row.getKey(),map(row.getValue()));
            }
            for(Map.Entry<String,Object> row:map(root.get("links")).entrySet()){
                StationBindings.requireTreeScope(row.getKey());
                if(!(row.getValue() instanceof java.util.List<?>)){throw new IOException("仓储引用列表无效");}
                Set<String> values=new LinkedHashSet<>();
                for(Object name:(java.util.List<?>)row.getValue()){
                    if(!data.containsKey(name)||!values.add((String)name)){throw new IOException("仓储引用重复或目标不存在");}
                }
                if(values.isEmpty()){throw new IOException("仓储引用列表为空");}
                links.put(row.getKey(),Collections.unmodifiableSet(values));
            }
        }

        // 严格 JSON 读取器只生成字符串键。
        @SuppressWarnings("unchecked")
        private static Map<String,Object> map(Object raw)throws IOException {
            if(!(raw instanceof Map<?,?>)){throw new IOException("仓储字段须为对象");}
            return (Map<String,Object>)raw;
        }
    }

    /** 仅用于存档副本首次迁移，保留玩家、维度和书签 UUID，不复制旧任务。 */
    static void copyForWorld(Path source,Path destination,String from,String to)throws IOException {
        try{
            Record old=new Record(StationBindings.stationBytes(source,null));
            String name=filename(old.player,old.dimension);
            if(!name.equals(source.getFileName().toString())||!old.world.equals(from)){
                throw new IOException("原存档仓储配置归属不符");
            }
            old.root.put("worldKey",to);
            for(Map<String,Object> data:old.data.values()){
                StationBindings.rebindStorageWorld(data,from,to,old.dimension,old.player);
            }
            Files.write(destination.resolve(name),encoded(old.root),StandardOpenOption.CREATE_NEW);
        }catch(IllegalArgumentException|IllegalStateException invalid){throw new IOException("无法核实原存档的共享仓储",invalid);}
    }
}
