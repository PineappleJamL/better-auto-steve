package org.betterautosteve.dev;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;

/** 新双目标选树的独立文件边界，不改变旧一次性场景。 */
public final class DevFurnaceChainBoundary {
    interface AttributeAccess {void read(Path path)throws IOException;}
    private static final AttributeAccess FILE_ATTRIBUTES=new AttributeAccess(){
        @Override public void read(Path path)throws IOException {
            Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        }
    };
    private static final String PREFIX=".gtnhwalking-furnace-chain-tree-attempted-";
    private static final String MERGED=".gtnhwalking-furnace-chain-tree-merged";
    private DevFurnaceChainBoundary() {}
    public static void claim(Path instance,int ordinal)throws IOException {claim(instance,ordinal,FILE_ATTRIBUTES);}
    public static void claimMerge(Path instance)throws IOException {
        claimInternal(instance,0,FILE_ATTRIBUTES,true);
    }
    static void claim(Path instance,int ordinal,AttributeAccess attributes)throws IOException {
        claimInternal(instance,ordinal,attributes,false);
    }
    private static void claimInternal(Path instance,int ordinal,AttributeAccess attributes,boolean merge)throws IOException {
        if(instance==null||!merge&&(ordinal!=1&&ordinal!=2)){throw new IOException("仅允许两个明确的原生选树阶段");}
        Path root=instance.toAbsolutePath().normalize();
        if(root.getFileName()==null||!"test-instance-e9384149".equals(root.getFileName().toString())){
            throw new IOException("双目标选树仅允许新e9384149隔离实例");
        }
        directory(root);
        text(root.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1",true);
        text(root.resolve(".gtnhwalking-furnace-chain-boundary"),"furnace-chain-native-tree-v1\nWalkingFurnaceChain\n",false);
        // 不把其它场景留下的任何边界/尝试升级为新场景授权。
        int entries=0;
        try(DirectoryStream<Path> children=Files.newDirectoryStream(root)){
            for(Path child:children){
                if(++entries>128){throw new IOException("实例根目录枚举超限");}
                String name=child.getFileName().toString();
                if((name.startsWith(".gtnhwalking-")&&!name.equals(".gtnhwalking-test-instance")
                        &&!name.equals(".gtnhwalking-furnace-chain-boundary")
                        &&!name.equals(PREFIX+"1")&&!name.equals(PREFIX+"2")&&!(merge&&name.equals(MERGED)))
                        ||name.equals("native-start-attempted.json")){
                    throw new IOException("已有其它场景边界或尝试，拒绝选树");
                }
            }
        }
        Path first=root.resolve(PREFIX+"1"),second=root.resolve(PREFIX+"2");
        if(merge){
            if(present(root.resolve(MERGED),attributes)){throw new IOException("原生合组已尝试，禁止重发");}
            text(first,"furnace-chain-native-tree-attempted-v1\n1\n",false);
            text(second,"furnace-chain-native-tree-attempted-v1\n2\n",false);
        }else if(present(second,attributes)){throw new IOException("第二阶段已尝试，禁止重发或回退");}
        if(!merge&&ordinal==1){
            if(present(first,attributes)){throw new IOException("第一阶段已尝试，禁止重发");}
        }else if(!merge){
            text(first,"furnace-chain-native-tree-attempted-v1\n1\n",false);
        }
        Path saves=root.resolve("saves"),world=saves.resolve("WalkingFurnaceChain");
        directory(saves);directory(world);
        if(!Files.isRegularFile(world.resolve("level.dat"),LinkOption.NOFOLLOW_LINKS)){
            throw new IOException("专用世界须已正常保存");
        }
        entries=0;
        try(DirectoryStream<Path> children=Files.newDirectoryStream(saves)){
            for(Path child:children){
                if(++entries>16){throw new IOException("隔离存档目录枚举超限");}
                directory(child);
                if(!child.equals(world)&&(present(child.resolve("level.dat"),attributes)
                        ||present(child.resolve("level.dat_old"),attributes))){throw new IOException("不能含其它世界");}
                Path data=child.resolve("data"),walking=data.resolve("gtnhwalking");
                if(present(data,attributes)){directory(data);}
                if(present(walking,attributes)){directory(walking);}
                if(present(walking.resolve("task-runtime.json"),attributes)){throw new IOException("已有任务WAL，禁止选树");}
            }
        }
        // 标记在文件线程先CREATE_NEW并force；游戏端另核内存阶段，重启不补发第二次。
        try(FileChannel channel=FileChannel.open(root.resolve(merge?MERGED:PREFIX+ordinal),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
            ByteBuffer bytes=ByteBuffer.wrap((merge?"furnace-chain-native-tree-merged-v1\n":"furnace-chain-native-tree-attempted-v1\n"+ordinal+"\n").getBytes(StandardCharsets.UTF_8));
            while(bytes.hasRemaining()){channel.write(bytes);}channel.force(true);
        }
    }
    private static boolean present(Path path,AttributeAccess attributes)throws IOException {
        try{attributes.read(path);return true;}catch(NoSuchFileException absent){return false;}
    }
    private static void directory(Path path)throws IOException {
        if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)||!path.equals(path.toRealPath())){
            throw new IOException("目录缺失、链接或越界");
        }
    }
    private static void text(Path path,String expected,boolean trim)throws IOException {
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)){throw new IOException("缺少明确文件边界");}
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(InputStream input=Files.newInputStream(path)){
            for(int value;(value=input.read())!=-1;){if(bytes.size()>=128){throw new IOException("边界文件过长");}bytes.write(value);}
        }
        String value=new String(bytes.toByteArray(),StandardCharsets.UTF_8);
        if(!expected.equals(trim?value.trim():value)){throw new IOException("边界内容不符");}
    }
}
