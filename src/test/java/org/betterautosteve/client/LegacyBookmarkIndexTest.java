package org.betterautosteve.client;

import org.betterautosteve.task.StableWorldIdentity;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

public final class LegacyBookmarkIndexTest {
    private static final String KEY="gtnhwalkingBookmarkGroups";
    private LegacyBookmarkIndexTest(){}

    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory(Paths.get("build"),"legacy-NEI-").toRealPath();
        String world=StableWorldIdentity.loadOrCreate(Files.createDirectories(root.resolve("saves/原世界")));
        assert LegacyBookmarkIndex.read(root,world).isEmpty();
        Path local=Files.createDirectories(root.resolve("saves/NEI/local"));
        Files.write(Files.createDirectory(local.resolve("无关")).resolve("NEI.dat"),new byte[]{1});
        assert LegacyBookmarkIndex.read(root,world).isEmpty();
        Path file=Files.createDirectory(local.resolve("原世界")).resolve("NEI.dat");
        write(file,out->{header(out,10,"book");string(out,"nested");out.writeByte(0);});
        assert LegacyBookmarkIndex.read(root,world).isEmpty();
        String index="{\"book\":\"此存档\",\"groups\":[]}";
        write(file,out->{
            header(out,9,"hiddenItems");out.writeByte(0);out.writeInt(0);
            header(out,9,"list");out.writeByte(10);out.writeInt(1);
            header(out,11,"ids");out.writeInt(1);out.writeInt(-1);out.writeByte(0);
            string(out,index);
            header(out,7,"tail");out.writeInt(3);out.write(new byte[3]);
        });
        byte[] before=Files.readAllBytes(file);
        assert index.equals(LegacyBookmarkIndex.read(root,world));
        assert Arrays.equals(before,Files.readAllBytes(file));
        before[before.length-6]^=1;
        Files.write(file,before);reject(root,world);
        write(file,out->{string(out,"first");string(out,"second");});reject(root,world);
        write(file,out->{header(out,3,KEY);out.writeInt(2);});reject(root,world);
        write(file,out->{header(out,9,"list");out.writeByte(3);out.writeInt(Integer.MAX_VALUE);});reject(root,world);
        write(file,out->{for(int i=0;i<40;i++){header(out,10,"x");}out.write(new byte[40]);});reject(root,world);
        write(file,out->{header(out,7,"data");out.writeInt(3*1024*1024);out.write(new byte[3*1024*1024]);});reject(root,world);
        Files.write(file,new byte[2*1024*1024]);reject(root,world);
        System.out.println("LegacyBookmarkIndexTest passed");
    }

    private interface Writer {void write(DataOutputStream out)throws IOException;}
    private static void write(Path file,Writer writer)throws IOException{
        try(DataOutputStream out=new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(file)))){
            header(out,10,"");writer.write(out);out.writeByte(0);
        }
    }
    private static void string(DataOutputStream out,String value)throws IOException{
        header(out,8,KEY);out.writeUTF(value);
    }
    private static void header(DataOutputStream out,int type,String name)throws IOException{
        out.writeByte(type);out.writeUTF(name);
    }
    private static void reject(Path root,String key)throws IOException{
        try{LegacyBookmarkIndex.read(root,key);throw new AssertionError("拒绝损坏或超限的旧索引");}
        catch(IOException expected){ /* 不在不明来源上创建书签关联 */ }
    }
}
