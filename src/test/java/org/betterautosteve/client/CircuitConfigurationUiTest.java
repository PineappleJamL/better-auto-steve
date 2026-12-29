package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 电路节点编辑只保存目标配置，不取物品样本或打开库存槽页。 */
public final class CircuitConfigurationUiTest {
    private static int checks;
    private CircuitConfigurationUiTest() { }
    public static void main(String[] args)throws Exception {
        SerialRoute.Kind circuit=SerialRoute.Kind.valueOf("SET_CIRCUIT");
        check(ConfigurationGraphPanel.kind(LogisticsConfigurationGraph.Kind.valueOf("SET_CIRCUIT")).equals("设置编程电路"),"新增和卡片使用明确电路用途");
        Class<?> unsafeType=Class.forName("sun.misc.Unsafe");Field singleton=unsafeType.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        ConfigurationClient client=(ConfigurationClient)unsafeType.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),ConfigurationClient.class);
        Field route=ConfigurationClient.class.getDeclaredField("serialRoute");
        route.setAccessible(true);
        route.set(client,new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.emptyList()));
        Field selected=ConfigurationClient.class.getDeclaredField("graphSelected");
        selected.setAccessible(true);
        selected.set(client,"operation:circuit");
        Field saveError=ConfigurationClient.class.getDeclaredField("serialSaveError");saveError.setAccessible(true);saveError.set(client,"");
        SerialRoute.Node empty=new SerialRoute.Node("circuit",circuit,null,-1,null,null);
        Field draft=ConfigurationClient.class.getDeclaredField("serialDraft"),amount=ConfigurationClient.class.getDeclaredField("serialAmountText");draft.setAccessible(true);amount.setAccessible(true);
        draft.set(client,empty);amount.set(client,"");
        Method controls=ConfigurationClient.class.getDeclaredMethod("serialControls",List.class,Map.class,List.class,boolean.class,String.class);controls.setAccessible(true);
        Method validation=ConfigurationClient.class.getDeclaredMethod("serialNodeSaveProblem");validation.setAccessible(true);
        List<String> lines=new ArrayList<>();List<ConfigurationGraphPanel.Control> actions=new ArrayList<>();
        controls.invoke(client,lines,new LinkedHashMap<Integer,String>(),actions,true,validation.invoke(client));
        check(actions.stream().anyMatch(action->action.label.equals("选择功能方块")),"只选择功能方块，不要求选物品槽");
        check(actions.stream().noneMatch(action->action.resourceIdentity!=null||action.label.contains("选择资源")||action.label.contains("流体")),"电路编辑不显示物流资源取样");
        check(lines.stream().anyMatch(line->line.contains("电路编号")),"显示手填电路编号而非件数或收取门槛");
        check(actions.stream().anyMatch(action->action.field&&action.label.isEmpty()),"无明确配方编号时留空");
        check(actions.stream().anyMatch(action->action.label.equals("保存节点")&&!action.enabled),"未填写编号或绑定时不能保存");
        Method quantity=ConfigurationClient.class.getDeclaredMethod("serialQuantityText",SerialRoute.Node.class);quantity.setAccessible(true);
        check(quantity.invoke(null,empty).equals(""),"未填编号重新打开仍空白");
        Endpoint target=Endpoint.block("world",0,1,4,2,"gt-virtual-circuit",1,0,-1);
        SerialRoute.Node saved=new SerialRoute.Node("circuit",circuit,null,0,target,null);
        check(quantity.invoke(null,saved).equals("0"),"编号0为可保存值，不当成未填");
        draft.set(client,saved);amount.set(client,"0");lines.clear();actions.clear();
        controls.invoke(client,lines,new LinkedHashMap<Integer,String>(),actions,true,validation.invoke(client));
        check(actions.stream().anyMatch(action->action.label.equals("更换功能方块"))&&
                actions.stream().anyMatch(action->action.field&&action.label.equals("0")),"已选方块可更换，手填编号重新展示");
        check(actions.stream().anyMatch(action->action.label.equals("保存节点")&&action.enabled),"绑定完成的零编号允许保存");
        check(lines.stream().noneMatch(line->line.contains("槽 ")||line.contains("库存接口")),"功能方块坐标不带物品槽或侧面误导");
        Method action=ConfigurationClient.class.getDeclaredMethod("serialAction",int.class);action.setAccessible(true);
        Field done=ConfigurationClient.class.getDeclaredField("SERIAL_DONE"),notice=ConfigurationClient.class.getDeclaredField("serialSaveError");done.setAccessible(true);notice.setAccessible(true);
        amount.set(client,Long.toString(SerialRoute.MAX_CIRCUIT_SETTING+1L));
        action.invoke(client,done.getInt(null));
        check(((String)notice.get(client)).contains("电路编号须为"),"越界编号拒绝保存，不进入物品堆叠上限读取");
        draft.set(client,empty);amount.set(client,"0");action.invoke(client,done.getInt(null));
        check(((String)notice.get(client)).contains("请先选择功能方块"),"合法零编号仍要求已选功能方块");
        amount.set(client,"");action.invoke(client,done.getInt(null));
        check(((String)notice.get(client)).startsWith("未保存："),"空白编号不能默认为零并保存");
        Map<String,Object> status=new LinkedHashMap<>();status.put("phase","NODE");status.put("nodeKind","SET_CIRCUIT");status.put("nodeIdentity",null);status.put("index",1);status.put("nodeCount",4);status.put("nodeAmount",0L);status.put("reason","正在设置编程电路");
        List<String> details=SerialRouteStatus.lines(status);
        check(details.get(0).contains("第 2/4 个节点 · 设置编程电路")&&details.get(1).equals("电路编号：0"),"运行反馈展示电路编号不虚构物品和最低收货量");
        System.out.println("CircuitConfigurationUiTest: "+checks+" checks passed");
    }

    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
