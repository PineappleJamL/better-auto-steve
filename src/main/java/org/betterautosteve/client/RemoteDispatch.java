package org.betterautosteve.client;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Future;

/** 一条联机动作只有一个窗口调用者。写前、回执任一落盘失败都不会重派。 */
final class RemoteDispatch {
    interface IO {
        Future<?> record(String state,long moved);
        RemoteOp.Result poll()throws Exception;
        boolean dispatched();
    }
    private static final Gson JSON=new Gson();
    private final RemoteOp op;
    private final IO io;
    private Future<?> pending;
    private RemoteOp.Result confirmed;
    private boolean intentDurable,confirmedDurable;
    private boolean ended;

    RemoteDispatch(RemoteOp op,IO io){this.op=op;this.io=io;}
    /** 已收到服务器结果但 CONFIRMED 记录尚未持久化时，动作仍是未知。 */
    boolean uncertain(){return op.write()&&io.dispatched()&&!confirmedDurable;}
    RemoteOp.Result tick()throws Exception {
        if(ended){throw new IllegalStateException("联机动作已终止，禁止重发");}
        try{
            if(op.write()&&!intentDurable&&pending==null){pending=io.record("INTENT",0);return null;}
            if(pending!=null){
                if(!pending.isDone()){return null;}
                pending.get();
                if(confirmed!=null){confirmedDurable=true;pending=null;ended=true;return confirmed;}
                intentDurable=true;pending=null;
            }
            RemoteOp.Result result=io.poll();
            if(result==null){return null;}
            if(!op.write()){ended=true;return result;}
            if(result.unavailable!=null){throw new IllegalStateException(result.unavailable);}
            confirmed=result;
            pending=io.record(state(result),result.moved);
            return null;
        }catch(Exception|LinkageError failure){ended=true;throw failure;}
    }
    private String state(RemoteOp.Result result){
        if(result.need!=null){return "NEED_CARRIER";}
        if(result.exchangeBefore!=null){return "EXCHANGED";}
        if(result.borrowRejected){return "BORROW_REJECTED";}
        if(op.kind==RemoteOp.Kind.CRAFT&&op.craft!=null&&op.craft.mismatch(result)){return "CRAFT_MISMATCH";}
        return result.noSpace?"NO_SPACE":"CONFIRMED";
    }
    static void append(Path file,RemoteOp op,int id,String state,long moved)throws IOException {
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("id",id);row.put("state",state);row.put("action",op.kind);
        row.put("dimension",op.dimension());row.put("x",op.x());row.put("y",op.y());row.put("z",op.z());
        row.put("side",op.item==null?op.fluid.side:op.item.side);
        if(op.item!=null){row.put("slot",op.item.slot);}
        if(op.recipe!=null){row.put("recipe",op.recipe.recipeKey);}
        if(op.craft!=null){row.put("grid",op.craft.grid);}
        if(op.kind==RemoteOp.Kind.INSTALL){row.put("installed",op.installed);}
        if(op.cleanupCapacity!=0){row.put("cleanupCapacity",op.cleanupCapacity);}
        if(op.kind==RemoteOp.Kind.STOW){row.put("bagSlot",op.bagSlot);row.put("bagCount",op.bagCount);row.put("bagTotal",op.bagTotal);}
        row.put("identity",op.identity);row.put("requested",op.amount);row.put("moved",moved);
        ByteBuffer data=StandardCharsets.UTF_8.encode(JSON.toJson(row)+"\n");
        try(FileChannel out=FileChannel.open(file,StandardOpenOption.CREATE,StandardOpenOption.WRITE,
                StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS)){
            while(data.hasRemaining()){out.write(data);}
            out.force(true);
        }
    }
}
