package org.betterautosteve.client;

import org.betterautosteve.task.StableWorldIdentity;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/** 旧存档首次复制时，在原实例的 NEI 本地配置中只读查找助手的书签组索引。 */
final class LegacyBookmarkIndex {
    private static final String KEY="gtnhwalkingBookmarkGroups";
    private static final int MAX_FILE=1024*1024;
    private final DataInputStream input;
    private int tags;
    private String index="";

    private LegacyBookmarkIndex(byte[] nbt){input=new DataInputStream(new ByteArrayInputStream(nbt));}

    static String read(Path instance,String oldWorldKey)throws IOException{
        Path saves=instance.toRealPath().resolve("saves"),local=saves.resolve("NEI/local");
        if(!directory(saves)||!directory(local.getParent())||!directory(local)){return "";}
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(local)){
            int count=0;
            for(Path entry:entries){
                if(++count>512){throw new IOException("旧 NEI 本地目录超过查找上限");}
                Path original=saves.resolve(entry.getFileName());
                if(!StableWorldIdentity.matchesSavePath(original,oldWorldKey)){continue;}
                // 移动后的旧存档目录已不存在时，不能只凭路径哈希认领另一个 NEI 目录。
                if(!directory(original)){return "";}
                if(!directory(entry)){return "";}
                Path file=entry.resolve("NEI.dat");
                if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS)){return "";}
                if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||!file.toRealPath().equals(file)||Files.size(file)>MAX_FILE){
                    throw new IOException("旧 NEI.dat 路径或大小无效");
                }
                try(InputStream in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS);
                        GZIPInputStream gzip=new GZIPInputStream(new ByteArrayInputStream(bounded(in,MAX_FILE)))){
                    return new LegacyBookmarkIndex(bounded(gzip,2*MAX_FILE)).parse();
                }
            }
        }catch(DirectoryIteratorException error){throw error.getCause();}
        return "";
    }

    private static boolean directory(Path path)throws IOException{
        if(Files.notExists(path,LinkOption.NOFOLLOW_LINKS)){return false;}
        if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)||!path.toRealPath().equals(path)){
            throw new IOException("旧 NEI 书签组目录不可信");
        }
        return true;
    }

    private static byte[] bounded(InputStream input,int limit)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] buffer=new byte[8192];
        for(int n;(n=input.read(buffer))!=-1;){
            if(n>limit-bytes.size()){throw new IOException("旧 NEI.dat 超过读取上限");}
            bytes.write(buffer,0,n);
        }
        return bytes.toByteArray();
    }

    private String parse()throws IOException{
        if(input.readUnsignedByte()!=10){throw new IOException("旧 NEI.dat 根标签无效");}
        input.readUTF();
        tag(10,0);
        if(input.read()!=-1){throw new IOException("旧 NEI.dat 根标签后有多余内容");}
        return index;
    }

    // Minecraft 1.7.10 的 NBT 标签只到 TAG_Int_Array。完整检查根对象，忽略嵌套的同名字符串。
    private void tag(int type,int depth)throws IOException{
        if(depth>32||++tags>65536){throw new IOException("旧 NEI.dat 标签过多或嵌套过深");}
        switch(type){
            case 1:input.readByte();break;
            case 2:input.readShort();break;
            case 3:case 5:input.readInt();break;
            case 4:case 6:input.readLong();break;
            case 7:case 11:{
                int length=input.readInt(),width=type==7?1:4;
                if(length<0||length>input.available()/width||input.skipBytes(length*width)!=length*width){
                    throw new IOException("旧 NEI.dat 数组长度无效");
                }
                break;
            }
            case 8:input.readUTF();break;
            case 9:{
                int element=input.readUnsignedByte(),length=input.readInt();
                if(length<0||length>32768||element>11||element==0&&length!=0){throw new IOException("旧 NEI.dat 列表无效");}
                for(int i=0;i<length;i++){tag(element,depth+1);}
                break;
            }
            case 10:{
                Set<String> names=new HashSet<>();
                for(int child;(child=input.readUnsignedByte())!=0;){
                    String key=input.readUTF();
                    if(!names.add(key)){throw new IOException("旧 NEI.dat 标签重复");}
                    if(depth==0&&KEY.equals(key)){
                        if(child!=8){throw new IOException("旧书签组索引不是字符串");}
                        index=input.readUTF();
                    }else{tag(child,depth+1);}
                }
                break;
            }
            default:throw new IOException("旧 NEI.dat 标签类型未知");
        }
    }
}
