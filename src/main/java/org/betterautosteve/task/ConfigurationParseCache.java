package org.betterautosteve.task;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;

/** 仅复用已读文件的纯解析结果。每次先按原权限和大小预算读全文件，命中也要重新绑定当前计划。 */
public final class ConfigurationParseCache<T> {
    public interface Parser<T> { T parse(byte[] bytes) throws IOException; }

    // 以源字节和条目开销共同约束常驻量。被淘汰的配置下次照常解析。
    private static final int BUDGET=8*1024*1024;
    private final LinkedHashMap<Path,Entry<T>> entries=new LinkedHashMap<>(16,0.75f,true);
    private int used;

    private static final class Entry<T> {
        final byte[] bytes;
        final T value;
        Entry(byte[] bytes,T value){this.bytes=bytes;this.value=value;}
        int cost(){return bytes.length+1024;}
    }

    public T parse(Path path,byte[] bytes,Parser<T> parser)throws IOException {
        synchronized(entries){
            Entry<T> prior=entries.get(path);
            if(prior!=null&&Arrays.equals(prior.bytes,bytes)){return prior.value;}
        }
        T value=parser.parse(bytes);
        if(bytes.length>BUDGET/4){return value;}
        Entry<T> next=new Entry<>(bytes.clone(),value);
        synchronized(entries){
            Entry<T> old=entries.put(path,next);
            used+=next.cost()-(old==null?0:old.cost());
            while(used>BUDGET){used-=entries.remove(entries.keySet().iterator().next()).cost();}
        }
        return value;
    }
}
