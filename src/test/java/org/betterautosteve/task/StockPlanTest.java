package org.betterautosteve.task;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.*;
public final class StockPlanTest {
 public static void main(String[] args){
  ExecutionPlan.Node a=new ExecutionPlan.Node(0,"smelt","ingot",3,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
  ExecutionPlan.Node b=new ExecutionPlan.Node(1,"craft","pickaxe",1,1,new LinkedHashMap<String,Long>(){{put("ingot",3L);put("stick",2L);}},Collections.<String,Long>emptyMap(),Collections.singletonList(0),true);
  ExecutionPlan p=ExecutionPlan.compile("tree",Arrays.asList(a,b),Collections.singletonList(1)).selectConfiguredNodes(Arrays.asList(0,1));
  List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>();List<TaskRuntime.Slot> facts=new ArrayList<TaskRuntime.Slot>();
  for(int slot=0;slot<3;slot++){TaskConfiguration.Endpoint e=TaskConfiguration.Endpoint.block("world",0,1,4,1,"minecraft-chest",1,slot,-1);for(int node=0;node<2;node++){bindings.add(new TaskConfiguration.Binding(node,TaskConfiguration.Role.SOURCE,e));}facts.add(new TaskRuntime.Slot(e,slot==0?"ingot":slot==1?"stick":null,slot==0?3:slot==1?2:0,64,64));}
  StockPlan result=StockPlan.compile(p,new TaskConfiguration("world",1,bindings),Collections.<MachineInputConfiguration>emptyList(),facts);
  if(result.targets.get(0)!=0||result.targets.get(1)!=1){throw new AssertionError("现成铁锭应直接用于铁镐，不重复炼铁");}
  TaskSession session=TaskSession.mixedLogistics(p,"task","world",Collections.<MachineInputConfiguration>emptyList(),new HashSet<Integer>(Arrays.asList(0,1)));
  session.start();session.applyStockPlan(result);
  if(session.stepIndex()!=1){throw new AssertionError("零生产目标上游应直接跳过，不生成回执");}
  if(!TaskSession.restore(session.checkpoint(),"world").stockPlan().toData().equals(result.toData())){throw new AssertionError("现货决定应独立持久往返");}
  List<TaskRuntime.Slot> empty=new ArrayList<TaskRuntime.Slot>();for(TaskRuntime.Slot fact:facts){empty.add(new TaskRuntime.Slot(fact.endpoint,null,0,64,64));}
  TaskSession noStock=TaskSession.mixedLogistics(p,"empty-task","world",Collections.<MachineInputConfiguration>emptyList(),new HashSet<Integer>(Arrays.asList(0,1)));
  noStock.start();noStock.applyStockPlan(StockPlan.compile(p,result.configuration,Collections.<MachineInputConfiguration>emptyList(),empty));
  Map<String,Object> missing=new LinkedHashMap<String,Object>(noStock.checkpoint());missing.remove("stockPlan");
  try{TaskSession.restore(missing,"world");throw new AssertionError("schema8缺少库存决定不能降级恢复");}catch(IllegalArgumentException|IllegalStateException expected){}
  List<TaskRuntime.Slot> changed=new ArrayList<TaskRuntime.Slot>(facts);TaskRuntime.Slot old=facts.get(0);TaskConfiguration.Endpoint side=TaskConfiguration.Endpoint.block("world",0,1,4,1,"minecraft-chest",1,0,1);
  changed.set(0,new TaskRuntime.Slot(side,old.item,old.count,64,64));
  try{StockPlan.compile(p,result.configuration,Collections.<MachineInputConfiguration>emptyList(),changed);throw new AssertionError("物理槽相同但访问面不同不属于原扫描");}catch(IllegalArgumentException expected){}
  Map<String,Object> changedTarget=new LinkedHashMap<String,Object>(result.toData());List<Object> targets=new ArrayList<Object>((List<?>)changedTarget.get("targets"));Map<String,Object> target=new LinkedHashMap<String,Object>(TaskConfiguration.map(targets.get(1)));target.put("target",0L);targets.set(1,target);changedTarget.put("targets",targets);
  try{StockPlan.fromData(p,Collections.<MachineInputConfiguration>emptyList(),changedTarget);throw new AssertionError("不能篡改库存缺口决定跳过未满足目标");}catch(IllegalArgumentException expected){}
  ExecutionPlan.Node second=new ExecutionPlan.Node(2,"second-smelt","ingot",2,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
  ExecutionPlan shared=ExecutionPlan.compile("shared",Arrays.asList(a,second),Arrays.asList(0,2)).selectConfiguredNodes(Arrays.asList(0,2));
  List<TaskConfiguration.Binding> sharedBindings=new ArrayList<TaskConfiguration.Binding>();for(TaskRuntime.Slot fact:facts){for(int id:new int[]{0,2}){sharedBindings.add(new TaskConfiguration.Binding(id,TaskConfiguration.Role.SOURCE,fact.endpoint));}}
  StockPlan sharedResult=StockPlan.compile(shared,new TaskConfiguration("world",1,sharedBindings),Collections.<MachineInputConfiguration>emptyList(),facts);
  if(sharedResult.targets.get(0)+sharedResult.targets.get(2)!=2||sharedResult.goalReserved.get(facts.get(0).endpoint.physicalSlotId())!=3){throw new AssertionError("多个终端共享同一库存仅分配一次，目标总5现货3只缺2");}
  ExecutionPlan.Node producerA=new ExecutionPlan.Node(0,"a","ingot",3,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
  ExecutionPlan.Node producerB=new ExecutionPlan.Node(1,"b","ingot",3,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
  ExecutionPlan.Node consumer=new ExecutionPlan.Node(2,"c","tool",1,1,Collections.singletonMap("ingot",6L),Collections.<String,Long>emptyMap(),Arrays.asList(0,1),true);
  ExecutionPlan multiple=ExecutionPlan.compile("multiple",Arrays.asList(producerA,producerB,consumer),Collections.singletonList(2)).selectConfiguredNodes(Arrays.asList(0,1,2));
  List<TaskConfiguration.Binding> multipleBindings=new ArrayList<TaskConfiguration.Binding>();for(TaskRuntime.Slot fact:empty){for(int id=0;id<3;id++){multipleBindings.add(new TaskConfiguration.Binding(id,TaskConfiguration.Role.SOURCE,fact.endpoint));}}
  StockPlan distributed=StockPlan.compile(multiple,new TaskConfiguration("world",1,multipleBindings),Collections.<MachineInputConfiguration>emptyList(),empty);
  if(distributed.targets.get(0)!=3||distributed.targets.get(1)!=3||distributed.targets.get(2)!=1){throw new AssertionError("同料缺口6应按两个已配生产者各原目标3分配，不能首个cap后丢失其余需求");}
  Map<String,Object> decimal=new LinkedHashMap<String,Object>(result.toData());List<Object> decimalTargets=new ArrayList<Object>((List<?>)decimal.get("targets"));Map<String,Object> decimalTarget=new LinkedHashMap<String,Object>(TaskConfiguration.map(decimalTargets.get(1)));decimalTarget.put("target",1.0d);decimalTargets.set(1,decimalTarget);decimal.put("targets",decimalTargets);
  try{StockPlan.fromData(p,Collections.<MachineInputConfiguration>emptyList(),decimal);throw new AssertionError("库存决定必须精确整数，不能以浮点数归一化放宽");}catch(IllegalArgumentException expected){}
  TaskConfiguration.Endpoint bagSlot=TaskConfiguration.Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,0);
  List<TaskConfiguration.Binding> backpackBindings=new ArrayList<TaskConfiguration.Binding>();
  for(int id:new int[]{0,1}){backpackBindings.add(new TaskConfiguration.Binding(id,TaskConfiguration.Role.BACKPACK,bagSlot));}
  TaskConfiguration backpack=TaskConfiguration.fromData(new TaskConfiguration("world",1,backpackBindings).withBackpackOutput().toData());
  StockPlan carried=StockPlan.compile(p,backpack,Collections.<MachineInputConfiguration>emptyList(),
          Collections.singletonList(new TaskRuntime.Slot(bagSlot,"ingot",3,64,64)));
  if(!backpack.backpackOutput||carried.targets.get(0)!=0||carried.targets.get(1)!=1){throw new AssertionError("背包里的现货应抵扣上游计划");}
  ExecutionPlan.Node oldOutput=new ExecutionPlan.Node(2,"old-output","old-product",1,1,Collections.emptyMap(),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
  ExecutionPlan.Node currentOutput=new ExecutionPlan.Node(3,"current-output","current-product",1,1,Collections.emptyMap(),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
  ExecutionPlan sharedOutputPlan=ExecutionPlan.compile("shared-output",Arrays.asList(oldOutput,currentOutput),Arrays.asList(2,3))
          .selectConfiguredNodes(Arrays.asList(2,3));
  TaskConfiguration.Endpoint sharedOutput=TaskConfiguration.Endpoint.block("world",0,9,4,9,"minecraft-chest",1,0,-1);
  List<TaskConfiguration.Binding> outputBindings=Arrays.asList(new TaskConfiguration.Binding(2,TaskConfiguration.Role.OUTPUT,sharedOutput),
          new TaskConfiguration.Binding(3,TaskConfiguration.Role.OUTPUT,sharedOutput));
  StockPlan sharedOutputStock=StockPlan.compile(sharedOutputPlan,new TaskConfiguration("world",1,outputBindings),
          Collections.<MachineInputConfiguration>emptyList(),Collections.singletonList(new TaskRuntime.Slot(sharedOutput,"old-product",1,64,64)));
  if(sharedOutputStock.targets.get(2)!=0||sharedOutputStock.targets.get(3)!=1){
      throw new AssertionError("旧输出先按当前授权产物抵扣；同物理槽重复绑定不覆盖或重复计数");
  }
  System.out.println("StockPlanTest: 11 checks passed");
 }
}
