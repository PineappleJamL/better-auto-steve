package org.betterautosteve.client;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.*;
import org.betterautosteve.task.TaskConfiguration.*;
import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** 独立审查反例：旧范围不扩权，schema11不可篡改，异检测不能继承为SOURCE。 */
public final class OutputBindingsReviewTest {
 static int checks;static final String PLAYER="00000000-0000-0000-0000-000000000001";
 public static void main(String[] args)throws Exception {
  ExecutionPlan.Node a=new ExecutionPlan.Node(0,"ore-ingot","ingot",1,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
  ExecutionPlan.Node b=new ExecutionPlan.Node(1,"ingot-tool","tool",1,1,Collections.singletonMap("ingot",1L),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true);
  ExecutionPlan plan=ExecutionPlan.compile("review",Arrays.asList(a,b),Collections.singletonList(1));
  StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(endpoint(1,0),4,Arrays.asList(0,1,2,3));
  for(int i=0;i<2;i++){value=value.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,i),endpoint(7+i,2),4,Arrays.asList(0,1,2,3),MachineInputConfiguration.empty(plan,i).assign(0,i==0?"ore":"ingot"),Collections.singleton(2)).putReceivingConfiguration(i,endpoint(1,0),4,Arrays.asList(0,1,2,3),SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(3));}
  check(value.machineOutputRange(0).mode==SlotSelectionRange.Mode.FIXED&&value.machineOutputSlots(0).equals(Collections.singleton(2)),"legacy fixed preserved");
  TaskConfiguration normal=value.executionBindings().logisticsConfiguration();check(hasSource(normal,1,7),"normal producer supplies dependent");
  String identity="8:mod:gold:0:compound{3:key=i9;}";StationBindings changed=value.putMachineOutputSelection(0,identity,SlotSelectionRange.all());
  TaskConfiguration detected=changed.executionBindings().logisticsConfiguration();check(!hasSource(detected,1,7),"observer-only producer cannot become inherited SOURCE");
  check(detected.outputIdentity(0,"ingot").equals(identity)&&plan.steps.get(0).node.output.equals("ingot"),"full identity separate from NEI");
  Path dir=Files.createTempDirectory(Files.createDirectories(Paths.get("build/output-runtime-review")),"bindings-");Path file=StationBindings.write(dir,changed);
  StationBindings restored=read(file,plan);check(restored.machineOutputIdentity(0).equals(identity)&&restored.machineOutputSlots(0).equals(new TreeSet<Integer>(Arrays.asList(1,2,3))),"schema11 identity and range roundtrip");
  check(!hasSource(restored.executionBindings().logisticsConfiguration(),1,7),"roundtrip retains SOURCE filter");
  String saved=new String(Files.readAllBytes(file),StandardCharsets.UTF_8);
  JsonObject unknownNode=JsonParser.parseString(saved).getAsJsonObject();unknownNode.getAsJsonArray("outputSelections").get(0).getAsJsonObject().addProperty("stepNodeId",511);reject(file,plan,unknownNode);
  JsonObject inconsistent=JsonParser.parseString(saved).getAsJsonObject();JsonObject selection=inconsistent.getAsJsonArray("outputSelections").get(0).getAsJsonObject();selection.addProperty("mode","SPECIFIED");JsonArray limited=new JsonArray();limited.add(2);selection.add("selectedSlots",limited);reject(file,plan,inconsistent);
  JsonObject nested=JsonParser.parseString(saved).getAsJsonObject();nested.addProperty("outputBaseSchema",11);reject(file,plan,nested);
  JsonObject unknownField=JsonParser.parseString(saved).getAsJsonObject();unknownField.addProperty("grantExtraScope",true);reject(file,plan,unknownField);
  JsonObject duplicate=JsonParser.parseString(saved).getAsJsonObject();duplicate.getAsJsonArray("outputSelections").add(duplicate.getAsJsonArray("outputSelections").get(0).deepCopy());reject(file,plan,duplicate);
  JsonObject allWithSlots=JsonParser.parseString(saved).getAsJsonObject();JsonArray unapproved=new JsonArray();unapproved.add(2);allWithSlots.getAsJsonArray("outputSelections").get(0).getAsJsonObject().add("selectedSlots",unapproved);reject(file,plan,allWithSlots);
  System.out.println("OutputBindingsReviewTest: "+checks+" independent checks");
 }
 static void reject(Path file,ExecutionPlan plan,JsonObject corrupt)throws Exception {Files.write(file,corrupt.toString().getBytes(StandardCharsets.UTF_8));try{read(file,plan);throw new AssertionError("corrupt schema11 accepted");}catch(java.io.IOException|IllegalArgumentException expected){checks++;}}
 static Endpoint endpoint(int x,int side){return Endpoint.inventory("world",0,x,4,2,4,0,side);}
 static boolean hasSource(TaskConfiguration config,int node,int x){for(Endpoint e:config.bindingsFor(node,Role.SOURCE)){if(e.x==x){return true;}}return false;}
 static StationBindings read(Path file,ExecutionPlan plan)throws Exception{return StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),Arrays.asList(GenericMachineSelection.fromCapturedNode(plan,0),GenericMachineSelection.fromCapturedNode(plan,1)));}
 static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
