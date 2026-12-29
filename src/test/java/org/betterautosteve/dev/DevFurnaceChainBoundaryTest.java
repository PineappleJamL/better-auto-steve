package org.betterautosteve.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;

/** 只在本测试新建目录验证文件许可，不操作真实游戏实例。 */
public final class DevFurnaceChainBoundaryTest {
    private static int checks;
    private static Path root;
    private static int cases;
    private DevFurnaceChainBoundaryTest() {}

    public static void main(String[] args) throws Exception {
        root=Files.createTempDirectory(Paths.get("build"),"chain-save-boundary-").toRealPath();
        Path instance=fresh();
        DevFurnaceChainBoundary.claim(instance,1);
        Path first=instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-1");
        byte[] original=Files.readAllBytes(first);
        check(new String(original,StandardCharsets.UTF_8).equals("furnace-chain-native-tree-attempted-v1\n1\n"),"返回前持久保留第一尝试");
        reject(instance,1,"第一尝试不重发");
        DevFurnaceChainBoundary.claim(instance,2);
        check(Files.isRegularFile(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-2")),"第二尝试有独立标记");
        reject(instance,2,"第二尝试不重发");
        reject(instance,1,"第二之后不能回第一阶段");
        check(Arrays.equals(original,Files.readAllBytes(first)),"第一标记字节不变");
        DevFurnaceChainBoundary.claimMerge(instance);
        check(Files.isRegularFile(instance.resolve(".gtnhwalking-furnace-chain-tree-merged")),"原生合组也先独立落盘");
        try{DevFurnaceChainBoundary.claimMerge(instance);throw new AssertionError("合组不能重试");}catch(IOException expected){checks++;}
        try{DevFurnaceChainBoundary.claimMerge(fresh());throw new AssertionError("缺两阶段不得合组");}catch(IOException expected){checks++;}
        reject(fresh(),2,"不能跳过第一阶段");
        reject(fresh(),0,"ordinal零拒"); reject(fresh(),3,"第三阶段拒");
        instance=fresh(); write(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-2"),"partial");
        reject(instance,1,"孤立第二标记不能借第一重新开始");
        instance=fresh(); write(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-1"),"partial");
        reject(instance,2,"第一标记不完整不得升级第二阶段");
        for(String old:new String[]{".gtnhwalking-furnace-tree-boundary",".gtnhwalking-furnace-material-attempted",
                ".gtnhwalking-empty-furnace-boundary",".gtnhwalking-serial-workbench-attempted","native-start-attempted.json"}) {
            instance=fresh();write(instance.resolve(old),"old");reject(instance,1,"旧场景不扩权："+old);
        }
        for(String folder:new String[]{"WalkingFurnaceChain","NEI","Unknown"}) {
            instance=fresh();Path wal=instance.resolve("saves/"+folder+"/data/gtnhwalking/task-runtime.json");
            Files.createDirectories(wal.getParent());write(wal,"unknown");reject(instance,1,"任意save的WAL拒");
        }
        instance=fresh();Files.createDirectories(instance.resolve("saves/Other"));write(instance.resolve("saves/Other/level.dat_old"),"old");
        reject(instance,1,"其它世界旧level也拒");
        instance=fresh();Files.delete(instance.resolve("saves/WalkingFurnaceChain/level.dat"));reject(instance,1,"世界须已保存");
        instance=fresh();write(instance.resolve(".gtnhwalking-furnace-chain-boundary"),"wrong");reject(instance,1,"边界内容须精确");
        instance=fresh();Files.createDirectory(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-1"));
        reject(instance,1,"目录不能覆盖为尝试文件");
        instance=fresh();final Path denied=instance.resolve("saves/WalkingFurnaceChain/data");
        try {
            DevFurnaceChainBoundary.claim(instance,1,new DevFurnaceChainBoundary.AttributeAccess(){
                @Override public void read(Path path)throws IOException {
                    if(path.equals(denied)){throw new AccessDeniedException(path.toString());}
                    Files.readAttributes(path,BasicFileAttributes.class,java.nio.file.LinkOption.NOFOLLOW_LINKS);
                }
            });throw new AssertionError("未知属性不能当不存在");
        }catch(IOException expected){checks++;}
        check(!Files.exists(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-1")),"拒绝未知属性前不得claim");
        instance=fresh();Path wrong=instance.resolveSibling("test-instance-4580fd3b");Files.move(instance,wrong);
        reject(wrong,1,"旧完成实例名拒绝");
        System.out.println("DevFurnaceChainBoundaryTest: "+checks+" checks passed");
    }
    private static Path fresh()throws IOException {
        Path path=Files.createDirectories(root.resolve("case-"+(++cases)).resolve("test-instance-e9384149"));
        Files.createDirectories(path.resolve("saves/WalkingFurnaceChain"));
        write(path.resolve("saves/WalkingFurnaceChain/level.dat"),"saved");
        write(path.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(path.resolve(".gtnhwalking-furnace-chain-boundary"),"furnace-chain-native-tree-v1\nWalkingFurnaceChain\n");
        return path;
    }
    private static void write(Path path,String value)throws IOException {Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void reject(Path path,int ordinal,String reason)throws IOException {
        try{DevFurnaceChainBoundary.claim(path,ordinal);throw new AssertionError(reason);}catch(IOException expected){checks++;}
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
