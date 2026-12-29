package org.betterautosteve.client;

import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.WorkbenchTransaction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 历史事务的只读展示DTO，不提供清除或重发入口。 */
final class SerialRouteReview {
    private SerialRouteReview() { }

    static Map<String,Object> summarize(Map<String,Object> record,String file,long time) {
        Map<?,?> receipt=map(record.get("receipt"));
        Map<?,?> action=map(record.get("action"));
        boolean pending=record.get("action")!=null;
        if(action.isEmpty()){action=map(receipt.get("request"));}
        if(action.isEmpty()){action=map(receipt.get("intent"));}
        if(action.isEmpty()){action=receipt;}
        boolean workbench=action.containsKey("recipeKey")||action.containsKey("station")&&action.containsKey("grid")
                ||receipt.containsKey("resultSlotClass")||receipt.containsKey("gridAfter");
        WorkbenchTransaction.Receipt crafted=null;
        boolean notApplied=false;
        if(workbench&&!pending){
            try{
                notApplied=SerialRuntimeJournal.workbenchNotApplied(record);
                if(!notApplied){crafted=SerialRuntimeJournal.confirmedWorkbench(record);}
            }
            catch(IllegalArgumentException invalid){/* 损坏回执仍按结果待核对显示。 */}
        }else if(!workbench){
            notApplied="NOT_APPLIED".equals(receipt.get("status"))&&!map(receipt.get("request")).isEmpty();
        }
        boolean legacy=Boolean.TRUE.equals(record.get("fed"))||record.get("cargo") instanceof List<?>&&!((List<?>)record.get("cargo")).isEmpty();
        Map<?,?> chanceStation=map(record.get("chanceStation"));
        boolean chancePending=!chanceStation.isEmpty();
        // 只有已知的正向确认才能显示为确定结果。工作台还要复查完整守恒和轮次。
        boolean unknown=pending||legacy||!receipt.isEmpty()&&!notApplied&&(workbench?crafted==null:!confirmed(receipt));
        List<String> lines=new ArrayList<String>();
        String zeroResult=workbench?"已确认未执行（零合成）":"已确认未执行（零搬运）";
        lines.add((unknown?"结果待核对":notApplied?zeroResult:receipt.isEmpty()?"没有搬运回执":"已确认记录")+" · 轮次 "+record.get("task"));
        lines.add("节点："+String.valueOf(record.get("node"))+" · "+new java.util.Date(time));
        if(chancePending){lines.add("本批产物尚未确认收齐："+position(chanceStation));}
        Object identity=workbench?action.get("output"):action.containsKey("fluidIdentity")?action.get("fluidIdentity"):action.get("item");
        Object amount=workbench?(crafted==null?action.get("outputCount"):crafted.output.count)
                :action.containsKey("amountMb")?action.get("amountMb"):action.get("count");
        if(!unknown&&notApplied){amount=0;}
        else if(!unknown&&receipt.get("actualMb") instanceof Number&&((Number)receipt.get("actualMb")).longValue()>=0){amount=receipt.get("actualMb");}
        if(identity!=null){lines.add("资源："+identity);}
        if(amount!=null){
            String label=workbench?(unknown?"预计产物：":"实际合成："):(unknown?"请求量：":"实际搬运：");
            lines.add(label+amount+(action.containsKey("amountMb")?" mB":" 件")+(unknown?"；实际结果未知":""));
        }
        if(unknown&&"UNKNOWN".equals(receipt.get("status"))&&action.containsKey("amountMb")){
            Object reported=receipt.get("actualMb");
            if(reported instanceof Number&&((Number)reported).longValue()>=0){
                lines.add("原生接口回报："+reported+" mB，最终转移未确认");
            }
            Object detail=receipt.get("reason");
            if(detail instanceof String&&!((String)detail).isEmpty()){lines.add("核对原因："+detail);}
        }
        if(action.get("source")!=null){lines.add("来源："+endpoint(map(action.get("source"))));}
        if(action.get("target")!=null){lines.add("去向："+endpoint(map(action.get("target"))));}
        if(action.get("address")!=null){lines.add("流体端点："+endpoint(map(action.get("address")))+" · "+action.get("direction"));}
        if(action.get("endpoint")!=null){lines.add("功能方块："+endpoint(map(action.get("endpoint"))));}
        if(action.get("station")!=null){
            Map<?,?> station=map(action.get("station"));
            lines.add(workbench?"工作台："+position(station):"功能方块："+endpoint(station));
        }
        if(lines.size()==2){lines.add("旧格式缺少资源或端点细节，请保留原记录核对");}
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("file",file);result.put("time",time);result.put("task",record.get("task"));result.put("nodeId",record.get("node"));
        result.put("unknown",unknown||chancePending);result.put("lines",Collections.unmodifiableList(lines));
        if(chancePending){result.put("chanceStation",chanceStation);}
        result.put("resourceIdentity",identity);result.put("fluid",action.containsKey("fluidIdentity"));
        return Collections.unmodifiableMap(result);
    }

    private static boolean confirmed(Map<?,?> receipt){
        Map<?,?> request=map(receipt.get("request"));
        if(receipt.get("status")!=null){
            Object actual=receipt.get("actualMb"),amount=request.get("amountMb");
            return "CONFIRMED".equals(receipt.get("status"))&&request.get("fluidIdentity") instanceof String
                    &&actual instanceof Number&&amount instanceof Number&&((Number)actual).longValue()>0
                    &&((Number)actual).longValue()==((Number)amount).longValue();
        }
        if(receipt.containsKey("confirmed")){
            if(!Boolean.TRUE.equals(receipt.get("confirmed"))){return false;}
            Object kind=request.get("kind");
            if("GT_VIRTUAL_CIRCUIT".equals(kind)){
                return receipt.get("before") instanceof Map<?,?>&&receipt.get("after") instanceof Map<?,?>;
            }
            if("EMPTY_FLUID_CARRIER_MERGE".equals(kind)){
                return receipt.get("before") instanceof List<?>&&receipt.get("after") instanceof List<?>;
            }
            return false;
        }
        if(receipt.get("intent") instanceof Map<?,?>){
            Map<String,Object> typed=new LinkedHashMap<String,Object>();
            for(Map.Entry<?,?> entry:receipt.entrySet()){
                if(!(entry.getKey() instanceof String)){return false;}typed.put((String)entry.getKey(),entry.getValue());
            }
            try{org.betterautosteve.task.TransferReceipt.fromData(typed);return true;}
            catch(IllegalArgumentException|ClassCastException invalid){return false;}
        }
        return false;
    }

    static Map<String,Object> unreadable(String file,String reason) {
        Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("file",file);result.put("unknown",true);
        result.put("lines",Collections.singletonList("旧轮记录无法核对："+file+" · "+reason));return Collections.unmodifiableMap(result);
    }

    static String endpoint(Map<?,?> value) {
        if(value.get("playerUuid")!=null){return "玩家背包 · 槽"+value.get("slot");}
        return position(value)
                +(value.get("slot")==null?"":" · 槽"+value.get("slot"))
                +(value.get("side")==null?"":" · 面"+value.get("side"));
    }
    private static String position(Map<?,?> value) {
        return "维度"+value.get("dimension")+" ("+value.get("x")+","+value.get("y")+","+value.get("z")+")";
    }
    private static Map<?,?> map(Object value){return value instanceof Map<?,?>?(Map<?,?>)value:Collections.emptyMap();}
}
