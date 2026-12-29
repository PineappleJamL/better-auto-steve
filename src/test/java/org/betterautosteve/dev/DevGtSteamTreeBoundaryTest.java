package org.betterautosteve.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public final class DevGtSteamTreeBoundaryTest {
    private static int checks,cases;private static Path root;
    private static final String ATTEMPT=".gtnhwalking-gt-steam-tree-attempted";
    public static void main(String[] args)throws Exception {
        root=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/gt-steam-tree-author")),"tree-boundary-").toRealPath();
        Path instance=fresh();DevGtSteamFixtureBoundary.validateTreeSelection(instance);
        check(!Files.exists(instance.resolve(ATTEMPT)),"选中按钮之前只读预检不能烧TREE尝试");claimTree(instance);byte[] original=Files.readAllBytes(instance.resolve(ATTEMPT));
        check(new String(original,StandardCharsets.UTF_8).equals("gt-steam-tree-attempted-v1\n"),"精确持久TREE尝试");
        reject(instance,true);check(Arrays.equals(original,Files.readAllBytes(instance.resolve(ATTEMPT))),"重复保存不改尝试");
        DevGtSteamFixtureBoundary.claim(instance);check(Files.exists(instance.resolve(".gtnhwalking-gt-steam-fixture-attempted")),"TREE成功前缀允许后续设施claim");
        for(String relative:new String[]{".gtnhwalking-test-instance",".gtnhwalking-gt-steam-boundary",".gtnhwalking-gt-steam-world-attempted","saves/WalkingGtSteam/level.dat"}){
            instance=fresh();Files.delete(instance.resolve(relative));reject(instance,false);
        }
        for(String marker:new String[]{".gtnhwalking-gt-steam-boundary",".gtnhwalking-gt-steam-world-attempted"}){
            instance=fresh();write(instance.resolve(marker),"bad");reject(instance,false);
        }
        for(String old:new String[]{".gtnhwalking-gt-steam-fixture-attempted",".gtnhwalking-generic-storage-boundary",".gtnhwalking-furnace-chain-boundary","native-start-attempted.json"}){
            instance=fresh();write(instance.resolve(old),"old");reject(instance,false);
        }
        for(String save:new String[]{"WalkingGtSteam","NEI","Other"}){
            instance=fresh();Path wal=instance.resolve("saves/"+save+"/data/gtnhwalking/task-runtime.json");Files.createDirectories(wal.getParent());write(wal,"old");reject(instance,false);
        }
        instance=fresh();Path other=Files.createDirectories(instance.resolve("saves/Other"));write(other.resolve("level.dat_old"),"old");reject(instance,false);
        instance=fresh();write(instance.resolve(ATTEMPT),"bad");
        try{DevGtSteamFixtureBoundary.claim(instance);throw new AssertionError("损坏TREE不授设施claim");}catch(IOException expected){checks++;}
        final Path concurrent=fresh();final CountDownLatch start=new CountDownLatch(1);final AtomicInteger wins=new AtomicInteger();Thread[] threads=new Thread[4];
        for(int i=0;i<threads.length;i++){threads[i]=new Thread(()->{try{start.await();claimTree(concurrent);wins.incrementAndGet();}catch(IOException expected){/* 只允许CREATE_NEW赢家。 */}catch(InterruptedException stop){Thread.currentThread().interrupt();}});threads[i].start();}
        start.countDown();for(Thread thread:threads){thread.join(5000);check(!thread.isAlive(),"竞争有界退出");}check(wins.get()==1,"并发保存只能一个TREE claim");
        System.out.println("DevGtSteamTreeBoundaryTest: "+checks+" checks");
    }
    private static Path fresh()throws IOException {
        Path instance=Files.createDirectories(root.resolve("case-"+(++cases)).resolve("test-instance-8ffd7066"));
        write(instance.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(instance.resolve(".gtnhwalking-gt-steam-boundary"),"gt-steam-fixture-v1\nWalkingGtSteam\n");
        write(instance.resolve(".gtnhwalking-gt-steam-world-attempted"),"gt-steam-world-attempted-v1\n");
        Path world=Files.createDirectories(instance.resolve("saves/WalkingGtSteam"));write(world.resolve("level.dat"),"new");return instance;
    }
    private static void reject(Path instance,boolean existing)throws IOException {
        try{claimTree(instance);throw new AssertionError("TREE边界必须拒绝");}catch(IOException expected){checks++;}
        check(Files.exists(instance.resolve(ATTEMPT))==existing,"拒绝不创建新TREE尝试");
    }
    private static void claimTree(Path instance)throws IOException {
        try{DevGtSteamFixtureBoundary.class.getMethod("claimTreeSelection",Path.class).invoke(null,instance);}
        catch(java.lang.reflect.InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof IOException){throw (IOException)cause;}throw new AssertionError(cause);}
        catch(ReflectiveOperationException missing){throw new AssertionError("新GT场景缺少独立一次性TREE保存许可",missing);}
    }
    private static void write(Path path,String value)throws IOException{Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
