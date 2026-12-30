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

/** 新明确流体现场与选树/预置互不重发，旧通用场景许可不扩权。 */
public final class DevFluidLogisticsFixtureBoundaryTest {
    private static final String ATTEMPT=".gtnhwalking-fluid-logistics-fixture-attempted",TREE=".gtnhwalking-fluid-logistics-tree-attempted";
    private static Path root;private static int cases,checks;
    private DevFluidLogisticsFixtureBoundaryTest() { }
    public static void main(String[] args)throws Exception {
        root=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/fluid-live-research")),"boundary-").toRealPath();
        Path instance=fresh();DevFluidLogisticsFixtureBoundary.claim(instance);
        byte[] bytes=Files.readAllBytes(instance.resolve(ATTEMPT));
        check(Arrays.equals(bytes,"fluid-logistics-fixture-attempted-v1\n".getBytes(StandardCharsets.UTF_8)),"预置前精确CREATE_NEW尝试");
        reject(instance,true);check(Arrays.equals(bytes,Files.readAllBytes(instance.resolve(ATTEMPT))),"重复不改尝试");
        DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);
        try{DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);throw new AssertionError("选树不能重发");}catch(IOException expected){checks++;}
        instance=fresh();DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);DevFluidLogisticsFixtureBoundary.claim(instance);checks++;
        for(String marker:new String[]{".gtnhwalking-test-instance",".gtnhwalking-generic-storage-boundary",".gtnhwalking-generic-storage-world-attempted",".gtnhwalking-fluid-logistics-boundary"}) {
            instance=fresh();Files.delete(instance.resolve(marker));reject(instance,false);
            instance=fresh();write(instance.resolve(marker),"wrong");reject(instance,false);
        }
        for(String old:new String[]{".gtnhwalking-generic-storage-fixture-attempted",".gtnhwalking-gt-steam-boundary",".gtnhwalking-generic-storage-tree-attempted","native-start-attempted.json",".gtnhwalking-unknown"}){
            instance=fresh();write(instance.resolve(old),"old");reject(instance,false);
        }
        instance=fresh();Path old=instance.resolveSibling("test-instance-8ffd7066");moveFixture(instance,old);reject(old,false);
        for(String save:new String[]{"WalkingGenericStorage","NEI","Other"}){
            instance=fresh();Path wal=instance.resolve("saves/"+save+"/data/gtnhwalking/task-runtime.json");Files.createDirectories(wal.getParent());write(wal,"old");reject(instance,false);
        }
        instance=fresh();Path other=Files.createDirectories(instance.resolve("saves/Other"));write(other.resolve("level.dat_old"),"old");reject(instance,false);
        final Path denied=fresh();final Path unknown=denied.resolve("saves/WalkingGenericStorage/data");
        try{DevFluidLogisticsFixtureBoundary.claim(denied,path->{if(path.equals(unknown)){throw new AccessDeniedException(path.toString());}return Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);});throw new AssertionError("未知不是不存在");}catch(IOException expected){checks++;}
        check(!Files.exists(denied.resolve(ATTEMPT)),"属性未知零claim");
        final Path concurrent=fresh();final CountDownLatch start=new CountDownLatch(1);final AtomicInteger wins=new AtomicInteger();Thread[] workers=new Thread[4];
        for(int i=0;i<workers.length;i++){workers[i]=new Thread(()->{try{start.await();DevFluidLogisticsFixtureBoundary.claim(concurrent);wins.incrementAndGet();}catch(IOException expected){/* CREATE_NEW仅一名赢家。 */}catch(InterruptedException stop){Thread.currentThread().interrupt();}});workers[i].start();}
        start.countDown();for(Thread worker:workers){worker.join(5000);check(!worker.isAlive(),"竞争有界退出");}check(wins.get()==1,"新流体现场只有一次claim");
        rejectedPreviousScene();
        aim();
        treeChoice();
        System.out.println("DevFluidLogisticsFixtureBoundaryTest: "+checks+" checks");
    }
    // Windows 可能短暂占用刚写入的临时夹具。只重试测试目录改名，不重发任何现场操作。
    private static void moveFixture(Path from,Path to)throws IOException,InterruptedException {
        for(int attempt=0;;attempt++){
            try{Files.move(from,to);return;}
            catch(AccessDeniedException error){
                if(attempt>=5||java.io.File.separatorChar!='\\'){throw error;}
                Thread.sleep(20L<<attempt);
            }
        }
    }
    private static void rejectedPreviousScene()throws Exception {
        check(DevFluidLogisticsFixtureBoundary.freshInstanceName("test-instance-d3fefdfa"),"仅d3新场景仍有准备资格");
        for(String name:new String[]{null,"test-instance-6b522d50","test-instance-af5ace2a","test-instance-23b2ddfa","test-instance-6a686f9b","test-instance-f92aa89a","test-instance-8ffd7066","test-instance-d3fefdfa-old","test-instance-D3FEFDFA","test-instance-12345678"}){
            check(!DevFluidLogisticsFixtureBoundary.freshInstanceName(name),"旧场景/未知名不继承准备资格："+name);
        }
        Path instance=fresh(),previous=instance.resolveSibling("test-instance-f92aa89a");moveFixture(instance,previous);
        java.util.Map<String,String> before=snapshot(previous);
        reject(previous,false);
        try{DevFluidLogisticsFixtureBoundary.claimTreeSelection(previous);throw new AssertionError("旧f92树许可必须拒绝");}catch(IOException expected){checks++;}
        rejectAim(previous);check(before.equals(snapshot(previous)),"旧f92三入口拒绝均零文件写");
        // 模拟已发生的失败准备：保留原attempt及树attempt，不靠重命名或删标记恢复资格。
        write(previous.resolve(ATTEMPT),"fluid-logistics-fixture-attempted-v1\n");write(previous.resolve(TREE),"fluid-logistics-tree-attempted-v1\n");
        before=snapshot(previous);reject(previous,true);
        try{DevFluidLogisticsFixtureBoundary.claimTreeSelection(previous);throw new AssertionError("已尝试f92不得新选树");}catch(IOException expected){checks++;}
        rejectAim(previous);check(before.equals(snapshot(previous)),"已封存f92的attempt和完整文件hash保持");
    }
    private static void treeChoice()throws Exception {
        Path instance=fresh();rejectChoice(instance);
        DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);
        java.util.Map<String,String> before=snapshot(instance);
        // 原aim门明确拒绝未prepare；新候选门只读接受既有树，不能借此重获prepare缓存。
        rejectAim(instance);DevFluidLogisticsFixtureBoundary.validateTreeChoice(instance);
        DevFluidLogisticsFixtureBoundary.validateTreeChoice(instance);
        check(before.equals(snapshot(instance)),"候选门重复只读且不创建fixture尝试");
        DevFluidLogisticsFixtureBoundary.claim(instance);rejectChoice(instance);
        for(String name:new String[]{".gtnhwalking-test-instance",".gtnhwalking-generic-storage-boundary",".gtnhwalking-generic-storage-world-attempted",".gtnhwalking-fluid-logistics-boundary",TREE}){
            instance=fresh();DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);write(instance.resolve(name),"wrong");rejectChoice(instance);
        }
        for(String name:new String[]{"native-start-attempted.json",".gtnhwalking-other",ATTEMPT}){
            instance=fresh();DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);write(instance.resolve(name),"unknown");rejectChoice(instance);
        }
        for(String old:new String[]{"test-instance-6b522d50","test-instance-af5ace2a","test-instance-23b2ddfa","test-instance-6a686f9b","test-instance-8ffd7066"}){
            instance=fresh();DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);Path moved=instance.resolveSibling(old);moveFixture(instance,moved);rejectChoice(moved);
        }
        instance=fresh();DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);
        Path wal=instance.resolve("saves/WalkingGenericStorage/data/gtnhwalking/task-runtime.json");Files.createDirectories(wal.getParent());write(wal,"old");rejectChoice(instance);
        instance=fresh();DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);
        Path other=Files.createDirectories(instance.resolve("saves/Other"));write(other.resolve("level.dat"),"old");rejectChoice(instance);
        final Path unknown=fresh();DevFluidLogisticsFixtureBoundary.claimTreeSelection(unknown);before=snapshot(unknown);
        final Path denied=unknown.resolve(ATTEMPT);
        try{DevFluidLogisticsFixtureBoundary.validateTreeChoice(unknown,path->{if(path.equals(denied)){throw new AccessDeniedException(path.toString());}return Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);});throw new AssertionError("未知fixture属性不得当作不存在");}
        catch(IOException expected){checks++;}
        final Path target=unknown.resolve("saves/WalkingGenericStorage/level.dat");
        try{DevFluidLogisticsFixtureBoundary.validateTreeChoice(unknown,path->{
            final BasicFileAttributes value=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!path.equals(target)){return value;}
            return (BasicFileAttributes)java.lang.reflect.Proxy.newProxyInstance(BasicFileAttributes.class.getClassLoader(),new Class<?>[]{BasicFileAttributes.class},
                    (proxy,method,args)->"isSymbolicLink".equals(method.getName())?Boolean.TRUE:method.invoke(value,args));
        });throw new AssertionError("候选门链接必须拒绝");}catch(IOException expected){checks++;}
        check(before.equals(snapshot(unknown)),"候选门未知/链接属性拒绝零写");
    }
    private static void rejectChoice(Path instance)throws Exception {
        java.util.Map<String,String> before=snapshot(instance);
        try{DevFluidLogisticsFixtureBoundary.validateTreeChoice(instance);throw new AssertionError("候选门应拒绝");}catch(IOException expected){checks++;}
        check(before.equals(snapshot(instance)),"候选门拒绝零文件效果");
    }
    private static void aim()throws Exception {
        Path instance=fresh();rejectAim(instance);check(!Files.exists(instance.resolve(ATTEMPT)),"点选不创建预置许可");
        DevFluidLogisticsFixtureBoundary.claim(instance);
        Path configuration=instance.resolve("saves/WalkingGenericStorage/data/gtnhwalking/task-configuration.json");
        Files.createDirectories(configuration.getParent());write(configuration,"station configuration");
        java.util.Map<String,String> before=snapshot(instance);
        DevFluidLogisticsFixtureBoundary.validateAim(instance);DevFluidLogisticsFixtureBoundary.validateAim(instance);
        check(before.equals(snapshot(instance)),"点选边界重复只读，文件路径和内容hash完全不变");
        DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);before=snapshot(instance);
        DevFluidLogisticsFixtureBoundary.validateAim(instance);check(before.equals(snapshot(instance)),"已有选树attempt也不重写");
        reject(instance,true);
        for(String marker:new String[]{".gtnhwalking-test-instance",".gtnhwalking-generic-storage-boundary",".gtnhwalking-generic-storage-world-attempted",".gtnhwalking-fluid-logistics-boundary",ATTEMPT,TREE}){
            instance=fresh();DevFluidLogisticsFixtureBoundary.claim(instance);DevFluidLogisticsFixtureBoundary.claimTreeSelection(instance);
            write(instance.resolve(marker),"wrong");rejectAim(instance);
            instance=fresh();DevFluidLogisticsFixtureBoundary.claim(instance);
            if(!TREE.equals(marker)){Files.delete(instance.resolve(marker));rejectAim(instance);}
        }
        for(String marker:new String[]{".gtnhwalking-generic-storage-fixture-attempted",".gtnhwalking-gt-steam-boundary","native-start-attempted.json",".gtnhwalking-unknown"}){
            instance=fresh();DevFluidLogisticsFixtureBoundary.claim(instance);write(instance.resolve(marker),"old");rejectAim(instance);
        }
        instance=fresh();DevFluidLogisticsFixtureBoundary.claim(instance);Path old=instance.resolveSibling("test-instance-8ffd7066");moveFixture(instance,old);rejectAim(old);
        instance=fresh();DevFluidLogisticsFixtureBoundary.claim(instance);Path other=Files.createDirectories(instance.resolve("saves/Other"));write(other.resolve("level.dat"),"old");rejectAim(instance);
        instance=fresh();DevFluidLogisticsFixtureBoundary.claim(instance);Path wal=instance.resolve("saves/WalkingGenericStorage/data/gtnhwalking/task-runtime.json");Files.createDirectories(wal.getParent());write(wal,"old");rejectAim(instance);
        final Path linked=fresh();DevFluidLogisticsFixtureBoundary.claim(linked);
        final Path target=linked.resolve("saves/WalkingGenericStorage/level.dat");before=snapshot(linked);
        try{DevFluidLogisticsFixtureBoundary.validateAim(linked,path->{
            final BasicFileAttributes value=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!path.equals(target)){return value;}
            return (BasicFileAttributes)java.lang.reflect.Proxy.newProxyInstance(BasicFileAttributes.class.getClassLoader(),new Class<?>[]{BasicFileAttributes.class},
                    (proxy,method,args)->"isSymbolicLink".equals(method.getName())?Boolean.TRUE:method.invoke(value,args));
        });throw new AssertionError("链接必须拒绝");}catch(IOException expected){checks++;}
        check(before.equals(snapshot(linked)),"链接拒绝零文件效果");
        final Path denied=linked.resolve("saves/WalkingGenericStorage/data");
        try{DevFluidLogisticsFixtureBoundary.validateAim(linked,path->{if(path.equals(denied)){throw new AccessDeniedException(path.toString());}return Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);});throw new AssertionError("点选未知属性必须拒绝");}
        catch(IOException expected){checks++;}
    }
    private static java.util.Map<String,String> snapshot(Path instance)throws Exception {
        java.util.Map<String,String> result=new java.util.TreeMap<String,String>();
        try(java.util.stream.Stream<Path> paths=Files.walk(instance)){
            for(java.util.Iterator<Path> iterator=paths.iterator();iterator.hasNext();){Path path=iterator.next();if(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)){
                result.put(instance.relativize(path).toString(),Arrays.toString(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            }}
        }return result;
    }
    private static void rejectAim(Path path)throws Exception {
        java.util.Map<String,String> before=snapshot(path);
        try{DevFluidLogisticsFixtureBoundary.validateAim(path);throw new AssertionError("点选边界应拒绝");}catch(IOException expected){checks++;}
        check(before.equals(snapshot(path)),"拒绝点选也不写文件");
    }
    private static Path fresh()throws IOException {
        Path path=Files.createDirectories(root.resolve("case-"+(++cases)).resolve("test-instance-d3fefdfa"));
        write(path.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(path.resolve(".gtnhwalking-generic-storage-boundary"),"generic-storage-fixture-v1\nWalkingGenericStorage\n");
        write(path.resolve(".gtnhwalking-generic-storage-world-attempted"),"generic-storage-world-attempted-v1\n");
        write(path.resolve(".gtnhwalking-fluid-logistics-boundary"),"fluid-logistics-fixture-v1\nWalkingGenericStorage\n");
        Path world=Files.createDirectories(path.resolve("saves/WalkingGenericStorage"));Files.createDirectories(path.resolve("saves/NEI"));write(world.resolve("level.dat"),"new");return path;
    }
    private static void reject(Path path,boolean exists)throws IOException {
        try{DevFluidLogisticsFixtureBoundary.claim(path);throw new AssertionError("边界应拒绝");}catch(IOException expected){checks++;}check(Files.exists(path.resolve(ATTEMPT))==exists,"拒绝不写新尝试");
    }
    private static void write(Path path,String value)throws IOException{Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
