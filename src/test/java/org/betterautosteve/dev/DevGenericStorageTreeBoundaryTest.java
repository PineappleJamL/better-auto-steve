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

public final class DevGenericStorageTreeBoundaryTest {
    private static int checks,cases;private static Path root;
    private static final String ATTEMPT=".gtnhwalking-generic-storage-tree-attempted";
    public static void main(String[] args)throws Exception {
        root=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/generic-live-fixture-author")),"tree-boundary-").toRealPath();
        Path instance=fresh();DevGenericStorageFixtureBoundary.claimTreeSelection(instance);byte[] original=Files.readAllBytes(instance.resolve(ATTEMPT));
        check(new String(original,StandardCharsets.UTF_8).equals("generic-storage-tree-attempted-v1\n"),"精确持久TREE尝试");
        reject(instance,true);check(Arrays.equals(original,Files.readAllBytes(instance.resolve(ATTEMPT))),"重复保存不改尝试");
        DevGenericStorageFixtureBoundary.claim(instance);check(Files.exists(instance.resolve(".gtnhwalking-generic-storage-fixture-attempted")),"TREE成功前缀允许后续设施claim");
        for(String relative:new String[]{".gtnhwalking-test-instance",".gtnhwalking-generic-storage-boundary",".gtnhwalking-generic-storage-world-attempted","saves/WalkingGenericStorage/level.dat"}){
            instance=fresh();Files.delete(instance.resolve(relative));reject(instance,false);
        }
        for(String marker:new String[]{".gtnhwalking-generic-storage-boundary",".gtnhwalking-generic-storage-world-attempted"}){
            instance=fresh();write(instance.resolve(marker),"bad");reject(instance,false);
        }
        for(String old:new String[]{".gtnhwalking-generic-storage-fixture-attempted",".gtnhwalking-gt-steam-boundary",".gtnhwalking-furnace-chain-boundary","native-start-attempted.json"}){
            instance=fresh();write(instance.resolve(old),"old");reject(instance,false);
        }
        for(String save:new String[]{"WalkingGenericStorage","NEI","Other"}){
            instance=fresh();Path wal=instance.resolve("saves/"+save+"/data/gtnhwalking/task-runtime.json");Files.createDirectories(wal.getParent());write(wal,"old");reject(instance,false);
        }
        instance=fresh();Path other=Files.createDirectories(instance.resolve("saves/Other"));write(other.resolve("level.dat_old"),"old");reject(instance,false);
        instance=fresh();write(instance.resolve(ATTEMPT),"bad");
        try{DevGenericStorageFixtureBoundary.claim(instance);throw new AssertionError("损坏TREE不授设施claim");}catch(IOException expected){checks++;}
        final Path deniedInstance=fresh(),denied=deniedInstance.resolve(ATTEMPT);
        try{DevGenericStorageFixtureBoundary.claimTreeSelection(deniedInstance,path->{if(path.equals(denied)){throw new AccessDeniedException(path.toString());}return Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);});throw new AssertionError("未知属性必须拒绝");}catch(IOException expected){checks++;}
        check(!Files.exists(denied),"未知不是不存在，不创建TREE");
        final Path concurrent=fresh();final CountDownLatch start=new CountDownLatch(1);final AtomicInteger wins=new AtomicInteger();Thread[] threads=new Thread[4];
        for(int i=0;i<threads.length;i++){threads[i]=new Thread(()->{try{start.await();DevGenericStorageFixtureBoundary.claimTreeSelection(concurrent);wins.incrementAndGet();}catch(IOException expected){/* 只允许CREATE_NEW赢家。 */}catch(InterruptedException stop){Thread.currentThread().interrupt();}});threads[i].start();}
        start.countDown();for(Thread thread:threads){thread.join(5000);check(!thread.isAlive(),"竞争有界退出");}check(wins.get()==1,"并发保存只能一个TREE claim");
        System.out.println("DevGenericStorageTreeBoundaryTest: "+checks+" checks");
    }
    private static Path fresh()throws IOException {
        Path instance=Files.createDirectories(root.resolve("case-"+(++cases)).resolve("test-instance-abcdef12"));
        write(instance.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(instance.resolve(".gtnhwalking-generic-storage-boundary"),"generic-storage-fixture-v1\nWalkingGenericStorage\n");
        write(instance.resolve(".gtnhwalking-generic-storage-world-attempted"),"generic-storage-world-attempted-v1\n");
        Path world=Files.createDirectories(instance.resolve("saves/WalkingGenericStorage"));write(world.resolve("level.dat"),"new");return instance;
    }
    private static void reject(Path instance,boolean existing)throws IOException {
        try{DevGenericStorageFixtureBoundary.claimTreeSelection(instance);throw new AssertionError("TREE边界必须拒绝");}catch(IOException expected){checks++;}
        check(Files.exists(instance.resolve(ATTEMPT))==existing,"拒绝不创建新TREE尝试");
    }
    private static void write(Path path,String value)throws IOException{Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
