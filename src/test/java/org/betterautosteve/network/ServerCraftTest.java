package org.betterautosteve.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.inventory.WorkbenchAdapterTest;
import org.betterautosteve.network.RemoteProtocol.Row;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Receipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 通过真实编码和单人原生槽夹具核对双端合成流程。 */
public final class ServerCraftTest {
    private static final Endpoint BENCH=Endpoint.block("world",0,1,2,3,"minecraft-workbench",1,0,-1);
    private static void check(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}}
    private static ServerCraft request(String center,String output,Map<String,Long> required){
        List<String> grid=Arrays.asList("slab","slab","slab","slab",center,"slab","slab","slab","slab");
        ServerCraft original=new ServerCraft(BENCH,"recipe",grid,output,1,required);
        original.session=42;original.id=13;
        ByteBuf data=Unpooled.buffer();
        try{
            original.toBytes(data);
            ServerCraft parsed=new ServerCraft();parsed.fromBytes(data);
            check(parsed.session==42&&parsed.id==13&&!data.isReadable(),"请求会话、序号和格式完整");
            return parsed;
        }finally{data.release();}
    }
    private static ServerCraft valid(){return request("chest","drawer",Collections.emptyMap());}
    private static void reject(ServerCraft request,ServerCraft.Permission permission,Path file)throws Exception {
        WorkbenchAdapter bench=WorkbenchAdapterTest.dedicatedFixture(false,false);
        long before=Files.size(file);
        try{request.execute(bench,permission,file);throw new AssertionError("错误的请求不能加工");}
        catch(IllegalStateException|ReflectiveOperationException expected){
            check(!bench.needsRescan()&&Files.size(file)==before&&bench.stationBackpack(BENCH).get(0).count==8,
                    "明确拒绝不扣料、不创建写入记录");
        }
    }
    private static void success(Path file,boolean station)throws Exception {
        WorkbenchAdapter bench=WorkbenchAdapterTest.dedicatedFixture(station,false);
        ServerCraft request=valid();
        Receipt receipt=request.execute(bench,(p,t)->p.x==1&&p.y==2&&p.z==3&&(t!=null)==station,file);
        check("drawer".equals(receipt.output.item)&&"drawer".equals(receipt.after.get(0).item),"原生产物进入背包");
        List<String> log=Files.readAllLines(file);
        check(log.size()==(station?4:2),"每个写入都有对应日志");
        if(station){
            check(log.get(0).contains("GRID_INTENT")&&log.get(1).contains("GRID_CONFIRMED")
                    &&"old".equals(receipt.after.get(2).item),"合成站原物先按原生权限退回并落盘");
        }
        check(log.get(log.size()-2).contains("CRAFT_INTENT")&&log.get(log.size()-1).contains("CRAFT_CONFIRMED"),
                "合成前后均写入凭据");
        List<Row> rows=new ArrayList<>();
        for(Stack stack:receipt.after){rows.add(new Row(rows.size(),stack.item,stack.count,stack.stackLimit,stack.slotLimit));}
        ServerCraft.verifyBag(receipt.after,rows);
        rows.get(0).item="wrong";
        try{ServerCraft.verifyBag(receipt.after,rows);throw new AssertionError("同步中背包变化不可确认");}
        catch(IllegalStateException expected){/* 写后异常不得重发。 */}
        try{request.execute(bench,(p,t)->true,file);throw new AssertionError("禁止重复执行");}
        catch(IllegalStateException expected){check(log.equals(Files.readAllLines(file)),"禁止追加重复请求");}
    }
    private static void capacity(Path file)throws Exception {
        for(int scenario=0;scenario<3;scenario++){
            // 原物放不下、原物刚好占满但成品放不下、普通工作台成品放不下。
            WorkbenchAdapter bench=WorkbenchAdapterTest.packedFixture(scenario!=2,scenario==1,false);
            ServerCraft request=valid();
            try{
                request.execute(bench,(p,t)->true,file);
                throw new AssertionError("工作台缺位不能开始退料或合成");
            }catch(WorkbenchAdapter.BackpackFullException full){
                check(Files.size(file)==0&&!bench.needsRescan(),"退料及合成联合预检不能留下部分写入");
                check(bench.stationBackpack(BENCH).get(0).count==9,"工作台预检不能扣料");
                List<Row> rows=rows(bench);
                RemoteProtocol.Snapshot space=request.rejection(full,rows);
                check(space.status==RemoteProtocol.NO_SPACE&&space.rows.size()==36&&!space.reason.isEmpty()
                        &&space.session==42&&space.requestId==13&&space.fluids.isEmpty()&&!space.nativeCleanup,
                        "只有完整背包和明确零写入可以请求腾位");
                rows.get(9).item="changed";
                try{request.rejection(full,rows);throw new AssertionError("不能使用变化的背包规划腾位");}
                catch(IllegalStateException expected){check(Files.size(file)==0,"变化回执不重发");}
            }
        }
    }
    private static List<Row> rows(WorkbenchAdapter adapter)throws Exception {
        List<Row> rows=new ArrayList<>();
        for(Stack stack:adapter.stationBackpack(BENCH)){
            rows.add(new Row(rows.size(),stack.item,stack.count,stack.stackLimit,stack.slotLimit));
        }
        return rows;
    }
    private static void mismatch(Path file)throws Exception {
        for(boolean station:new boolean[]{false,true}){
            WorkbenchAdapter bench=WorkbenchAdapterTest.dedicatedFixture(station,false);
            ServerCraft wrong=request("chest","wrong",Collections.emptyMap());
            try{wrong.execute(bench,(p,t)->true,file);throw new AssertionError("产物错误时禁止加工");}
            catch(WorkbenchAdapter.ResultMismatchException rejected){
                check(Files.size(file)==0&&!bench.needsRescan(),"原生错配必须发生在退料和扣料前");
                List<Row> rows=rows(bench);
                RemoteProtocol.Snapshot reply=wrong.rejection(rejected,rows);
                check(reply.status==RemoteProtocol.CRAFT_MISMATCH&&reply.rows.size()==36&&!reply.reason.isEmpty()
                        &&reply.session==42&&reply.requestId==13&&!reply.nativeCleanup&&reply.fluids.isEmpty(),
                        "错配须单独携带原动作身份和完整主背包");
                try{wrong.rejection(new WorkbenchAdapter.ResultMismatchException(),rows);throw new AssertionError("拒绝其它请求的错配");}
                catch(IllegalStateException expected){check(Files.size(file)==0,"不能通过异常类型伪造回执");}
                rows.get(0).count--;
                try{wrong.rejection(rejected,rows);throw new AssertionError("背包已变不能换摆法");}
                catch(IllegalStateException expected){check(Files.size(file)==0,"拒绝变化的背包");}
            }
        }
    }
    private static void changedAfterReturn(Path file)throws Exception {
        WorkbenchAdapter bench=WorkbenchAdapterTest.packedFixture(true,true,true);
        ServerCraft request=valid();
        try{request.execute(bench,(p,t)->true,file);throw new AssertionError("返还变化不能合成");}
        catch(WorkbenchAdapter.BackpackFullException full){
            List<String> log=Files.readAllLines(file);
            check(log.size()==2&&log.get(1).contains("GRID_CONFIRMED"),"已退回九格，合成前再验容量");
            try{request.rejection(full,rows(bench));throw new AssertionError("已有写入不能转成零写入腾位");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("已尝试"),"已有写入时禁止重发");}
        }
    }
    public static void main(String[] args)throws Exception {
        Path file=Files.createTempFile("server-craft",".jsonl");
        try{
            capacity(file);mismatch(file);
            WorkbenchAdapter revoked=WorkbenchAdapterTest.dedicatedFixture(true,false);
            int[] permissions={0};
            try{valid().execute(revoked,(p,t)->++permissions[0]==1,file);throw new AssertionError("预览期间撤权不能退料");}
            catch(IllegalStateException denied){check(Files.size(file)==0,"先重验原生权限再退料");}
            changedAfterReturn(file);
            Files.write(file,new byte[0]);
            reject(valid(),(p,t)->false,file);
            int[] checks={0};reject(valid(),(p,t)->++checks[0]==1,file);
            reject(request("other","drawer",Collections.emptyMap()),(p,t)->true,file);
            reject(request("chest","wrong",Collections.emptyMap()),(p,t)->true,file);
            reject(request("chest","drawer",Collections.singletonMap("bucket",1L)),(p,t)->true,file);
            success(file,false);
            Files.write(file,new byte[0]);
            success(file,true);
            Files.write(file,new byte[0]);
            WorkbenchAdapter broken=WorkbenchAdapterTest.dedicatedFixture(false,true);
            ServerCraft request=valid();
            try{request.execute(broken,(p,t)->true,file);throw new AssertionError("原生取出异常不能确认为成功");}
            catch(ReflectiveOperationException expected){
                check(broken.needsRescan()&&Files.readAllLines(file).size()==1,"原生扣料后失败只留下写前记录");
            }
            try{request.execute(WorkbenchAdapterTest.dedicatedFixture(false,false),(p,t)->true,file);
                throw new AssertionError("未知结果不能重新派发");}
            catch(IllegalStateException expected){check(Files.readAllLines(file).size()==1,"未知请求保持封存");}
        }finally{Files.deleteIfExists(file);}
        System.out.println("ServerCraftTest OK");
    }
}
