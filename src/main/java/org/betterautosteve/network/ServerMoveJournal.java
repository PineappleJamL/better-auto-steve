package org.betterautosteve.network;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import org.betterautosteve.network.RemoteProtocol.Move;

/** 专服只追加审计记录，不据此恢复执行。文件名和根目录均由服务端确定。 */
final class ServerMoveJournal {
    private static final Gson JSON=new Gson();
    private final Path file;
    private final Move request;
    private org.betterautosteve.task.TransferIntent intent;
    ServerMoveJournal(Object player,Move request)throws IOException {
        this(Paths.get("config","gtnhwalking","server-moves"),(UUID)player,request);
    }
    ServerMoveJournal(Path directory,UUID player,Move request)throws IOException {
        file=file(directory,player);this.request=request;
        append("INTENT",null);
    }
    static Path file(Path directory,UUID player)throws IOException {
        Files.createDirectories(directory);
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)){throw new IOException("搬运记录目录不可用");}
        return directory.resolve(player+".jsonl");
    }
    boolean hasItemIntent(){return intent!=null;}
    void beforeItem(org.betterautosteve.task.TransferIntent transfer){
        if(intent!=null||transfer==null||request.target.kind!=0){throw new IllegalStateException("物品写前记录重复或类型错误");}
        intent=transfer;
        try{append("ITEM_INTENT",null);}
        catch(IOException failure){throw new java.io.UncheckedIOException(failure);}
    }
    void confirm(long moved)throws IOException {append("CONFIRMED",moved);}
    private void append(String state,Long moved)throws IOException {
        java.util.Map<String,Object> row=new java.util.LinkedHashMap<>();
        row.put("state",state);row.put("request",request);row.put("moved",moved);
        if(intent!=null){row.put("transfer",intent.toData());}
        append(file,row);
    }
    static void append(Path file,java.util.Map<String,Object> row)throws IOException {
        ByteBuffer data=StandardCharsets.UTF_8.encode(JSON.toJson(row)+"\n");
        try(FileChannel out=FileChannel.open(file,StandardOpenOption.CREATE,StandardOpenOption.WRITE,
                StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS)){
            while(data.hasRemaining()){out.write(data);}
            out.force(true);
        }
    }
}
