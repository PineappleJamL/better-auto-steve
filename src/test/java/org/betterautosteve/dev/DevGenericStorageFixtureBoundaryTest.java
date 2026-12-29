package org.betterautosteve.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.nio.file.AccessDeniedException;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public final class DevGenericStorageFixtureBoundaryTest {
    private static int checks;
    private static Path root;
    private static int cases;
    private static final String ATTEMPT=".gtnhwalking-generic-storage-fixture-attempted";
    public static void main(String[] args)throws Exception {
        root=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/generic-live-fixture-author")),"boundary-").toRealPath();
        Path instance=fresh(true);DevGenericStorageFixtureBoundary.claim(instance);
        byte[] original=Files.readAllBytes(instance.resolve(ATTEMPT));
        check(Arrays.equals(original,"generic-storage-fixture-attempted-v1\n".getBytes(StandardCharsets.UTF_8)),"同一次prepare前持久claim精确尝试");
        reject(instance,true);check(Arrays.equals(original,Files.readAllBytes(instance.resolve(ATTEMPT))),"重复不改尝试字节");
        for(String marker:new String[]{".gtnhwalking-test-instance",".gtnhwalking-generic-storage-boundary"}){
            instance=fresh(true);Files.delete(instance.resolve(marker));reject(instance,false);
            instance=fresh(true);write(instance.resolve(marker),"bad");reject(instance,false);
        }
        for(String old:new String[]{".gtnhwalking-furnace-chain-boundary",".gtnhwalking-furnace-material-attempted","native-start-attempted.json",".gtnhwalking-unknown"}){
            instance=fresh(true);write(instance.resolve(old),"old");reject(instance,false);
        }
        for(String save:new String[]{"WalkingGenericStorage","NEI","Other"}){
            instance=fresh(true);Path wal=instance.resolve("saves/"+save+"/data/gtnhwalking/task-runtime.json");
            Files.createDirectories(wal.getParent());write(wal,"old");reject(instance,false);
        }
        instance=fresh(true);Path other=Files.createDirectories(instance.resolve("saves/Other"));write(other.resolve("level.dat_old"),"old");reject(instance,false);
        instance=fresh(true);Path bad=instance.resolveSibling("not-an-isolated-instance");Files.move(instance,bad);reject(bad,false);
        instance=fresh(false);DevGenericStorageFixtureBoundary.claimWorldCreation(instance);
        check(Files.exists(instance.resolve(".gtnhwalking-generic-storage-world-attempted")),"创建世界单独CREATE_NEW持久claim");
        try{DevGenericStorageFixtureBoundary.claimWorldCreation(instance);throw new AssertionError("重复建世界必须拒绝");}catch(IOException expected){checks++;}
        instance=fresh(true);try{DevGenericStorageFixtureBoundary.claimWorldCreation(instance);throw new AssertionError("已有世界必须拒绝");}catch(IOException expected){checks++;}
        for(String relative:new String[]{ATTEMPT,"saves/WalkingGenericStorage/data","saves/NEI/level.dat","saves/WalkingGenericStorage/data/gtnhwalking/task-runtime.json"}){
            final Path deniedInstance=fresh(true),denied=deniedInstance.resolve(relative);
            try{DevGenericStorageFixtureBoundary.claim(deniedInstance,path->{if(path.equals(denied)){throw new AccessDeniedException(path.toString());}return Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);});
                throw new AssertionError("未知文件属性必须拒绝");}catch(IOException expected){checks++;}
            check(!Files.exists(deniedInstance.resolve(ATTEMPT)),"未知不是明确不存在，不claim");
        }
        final Path concurrent=fresh(true);final CountDownLatch start=new CountDownLatch(1);final AtomicInteger wins=new AtomicInteger();
        Thread[] threads=new Thread[4];
        for(int i=0;i<threads.length;i++){threads[i]=new Thread(()->{try{start.await();DevGenericStorageFixtureBoundary.claim(concurrent);wins.incrementAndGet();}catch(IOException expected){/* 只允许CREATE_NEW赢家。 */}catch(InterruptedException stop){Thread.currentThread().interrupt();}});threads[i].start();}
        start.countDown();for(Thread thread:threads){thread.join(5000);check(!thread.isAlive(),"竞争有界退出");}
        check(wins.get()==1,"并发初始prepare只准一次");
        System.out.println("DevGenericStorageFixtureBoundaryTest: "+checks+" checks");
    }
    private static Path fresh(boolean world)throws IOException {
        Path path=Files.createDirectories(root.resolve("case-"+(++cases)).resolve("test-instance-4ad7b90c"));
        write(path.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(path.resolve(".gtnhwalking-generic-storage-boundary"),"generic-storage-fixture-v1\nWalkingGenericStorage\n");
        Files.createDirectories(path.resolve("saves/NEI"));
        if(world){Files.createDirectories(path.resolve("saves/WalkingGenericStorage"));write(path.resolve("saves/WalkingGenericStorage/level.dat"),"new");write(path.resolve(".gtnhwalking-generic-storage-world-attempted"),"generic-storage-world-attempted-v1\n");}
        return path;
    }
    private static void reject(Path instance,boolean existing)throws IOException {
        try{DevGenericStorageFixtureBoundary.claim(instance);throw new AssertionError("边界必须拒绝");}catch(IOException expected){checks++;}
        check(Files.exists(instance.resolve(ATTEMPT))==existing,"拒绝不创建新prepare尝试");
    }
    private static void write(Path path,String value)throws IOException{Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
