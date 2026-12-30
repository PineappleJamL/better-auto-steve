package org.betterautosteve.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

/** 地址只用于本地分区，不把地址原文用作路径或写入运行记录。 */
final class RemoteContext {
    private RemoteContext(){}
    static String key(String address,String player){
        if(address==null||address.trim().isEmpty()){throw new IllegalArgumentException("无法识别服务器地址");}
        String server=address.trim().toLowerCase(Locale.ROOT);
        if(server.indexOf(':')<0||server.endsWith("]")){server+=":25565";}
        return UUID.nameUUIDFromBytes(("better-auto-steve/remote/"+server+"/"+UUID.fromString(player))
                .getBytes(StandardCharsets.UTF_8)).toString();
    }
    static Path directory(Path instance,String key)throws IOException {
        Path path=instance;
        for(String part:new String[]{"config","gtnhwalking","servers",UUID.fromString(key).toString()}){
            path=path.resolve(part);
            if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS)){Files.createDirectory(path);}
            if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)||!path.toRealPath().equals(path)){
                throw new IOException("联机配置目录不是本实例的独立目录");
            }
        }
        return path;
    }
}
