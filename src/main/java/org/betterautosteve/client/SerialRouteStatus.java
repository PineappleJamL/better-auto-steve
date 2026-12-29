package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 两处运行反馈共用当前节点快照，显示名称不参与物流判断。 */
final class SerialRouteStatus {
    interface Width { int measure(String text) throws ReflectiveOperationException; }
    private SerialRouteStatus() { }

    static List<String> lines(Map<?, ?> route) {
        List<String> result = new ArrayList<String>();
        Object kindValue = route.get("nodeKind"), identity = route.get("nodeIdentity");
        boolean reviewing=!Boolean.TRUE.equals(route.get("running"))&&route.get("reviewNodeKind") instanceof String;
        if(reviewing){kindValue=route.get("reviewNodeKind");identity=route.get("reviewNodeIdentity");}
        Object amount=route.get(reviewing?"reviewNodeAmount":"nodeAmount");
        if (("NODE".equals(route.get("phase"))||reviewing) && kindValue instanceof String) {
            SerialRoute.Kind kind = SerialRoute.Kind.valueOf((String) kindValue);
            if(kind.catalyst()){
                int step=((Number)route.get(reviewing?"reviewIndex":"index")).intValue()+1;
                result.add("第 "+step+"/"+route.get("nodeCount")+" 个节点 · 绑定催化剂");
                result.add(String.valueOf(route.get("reason")));
                return Collections.unmodifiableList(result);
            }
            if(kind.collection()){
                result.add("第 "+(((Number)route.get(reviewing?"reviewIndex":"index")).intValue()+1)+"/"+route.get("nodeCount")+" 个节点 · 共用收货");
                Object progress=route.get("collectionProgress");
                if(progress instanceof List<?>){for(Object raw:(List<?>)progress){if(raw instanceof Map<?,?>){
                    Map<?,?> row=(Map<?,?>)raw;Object resource=row.get("identity"),target=row.get("amount"),collected=row.get("collected");
                    if(!(resource instanceof String)||!(target instanceof Number)||!(collected instanceof Number)){continue;}
                    boolean fluid=Boolean.TRUE.equals(row.get("fluid"));
                    String name=fluid?GameDisplayNames.fluid((String)resource).name:GameDisplayNames.item((String)resource).name;
                    long goal=((Number)target).longValue(),done=((Number)collected).longValue();
                    result.add("目标："+name+"，"+done+" / "+goal+(fluid?" mB":" 件")+(done<goal?" · 缺 "+(goal-done):" · 已齐"));
                }}}
                result.add(reviewing?String.valueOf(route.get("reason")):Boolean.TRUE.equals(route.get("waiting"))?"等待缺项；全部收齐后进入下一步":"正在按精确数量收货");
                return Collections.unmodifiableList(result);
            }
            if (kind.craft()) {
                int index = ((Number) route.get(reviewing ? "reviewIndex" : "index")).intValue();
                result.add("第 "+(index+1)+"/"+route.get("nodeCount")+" 个节点 · 合成");
                Object remaining=route.get("remaining");
                if (!reviewing && amount instanceof Number && remaining instanceof Number) {
                    long total=((Number) amount).longValue(), left=((Number) remaining).longValue();
                    result.add("合成次数：已确认 "+(total-left)+" / "+total);
                } else {
                    result.add("合成次数："+amount);
                }
                String reason=String.valueOf(route.get("reason"));
                if(!reviewing||!addCraftShortages(result,reason)){result.add(reason);}
                return Collections.unmodifiableList(result);
            }
            String type = kind.circuit() ? "设置编程电路" : (kind.fluid() ? "流体" : "物品") + (kind.input() ? "输入" : "输出");
            if (kind.circuit() || identity instanceof String) {
                result.add("第 " + (((Number) route.get(reviewing?"reviewIndex":"index")).intValue() + 1) + "/" + route.get("nodeCount") + " 个节点 · " + type);
                if (kind.circuit()) {
                    result.add("电路编号：" + amount);
                } else {
                    String name = kind.fluid() ? GameDisplayNames.fluid((String) identity).name : GameDisplayNames.item((String) identity).name;
                    if (name.codePointCount(0, name.length()) > 64) { name = name.substring(0, name.offsetByCodePoints(0, 64)) + "…"; }
                    result.add("目标：" + name + (kind.input() ? "，" : "，至少 ") + amount + (kind.fluid() ? " mB" : " 件"));
                    if (!reviewing&&Boolean.TRUE.equals(route.get("waiting")) && !kind.input()) {
                        result.add(kind.fluid() ? "等待所选流体接口出料" : "等待所选输出槽出料");
                        return Collections.unmodifiableList(result);
                    }
                }
            }
        }
        Object reason = route.get("reason");
        if (reason instanceof String && !((String) reason).isEmpty()) { result.add((String) reason); }
        return Collections.unmodifiableList(result);
    }

    private static boolean addCraftShortages(List<String> lines,String reason){
        String prefix="工作台合成缺料：";
        int start=reason.indexOf(prefix);
        if(start<0){return false;}
        String shortage=reason.substring(start+prefix.length());
        int note=shortage.indexOf('。');
        String quantities=note<0?shortage:shortage.substring(0,note);
        for(String entry:quantities.split("；")){lines.add("缺料 "+entry);}
        if(note>=0){lines.add(shortage.substring(note+1));}
        return true;
    }

    static String fitTarget(String text, int available, Width width) throws ReflectiveOperationException {
        if (!text.startsWith("目标：") || width.measure(text) <= available) { return text; }
        int separator = text.lastIndexOf('，');
        if (separator < 3) { return text; }
        String name = text.substring(3, separator), suffix = text.substring(separator);
        // 缩略名称而保留收取门槛，避免长名称把数量挤出面板。
        while (!name.isEmpty() && width.measure("目标：" + name + "…" + suffix) > available) {
            name = name.substring(0, name.offsetByCodePoints(name.length(), -1));
        }
        return "目标：" + name + "…" + suffix;
    }
    static String fitQuantity(String text,int available,Width width)throws ReflectiveOperationException {
        if(width.measure(text)<=available){return text;}
        if(text.startsWith("目标：")&&text.lastIndexOf('，')>=3){return fitTarget(text,available,width);}
        int separator=text.lastIndexOf('×');
        if(separator<0){return text;}
        if(text.startsWith("缺料 ")){
            int variant=text.lastIndexOf('@',separator);
            if(variant>=0&&width.measure("… "+text.substring(variant))<=available){separator=variant;}
        }
        String name=text.substring(0,separator),suffix=text.substring(separator);
        while(!name.isEmpty()&&width.measure(name+"… "+suffix)>available){
            name=name.substring(0,name.offsetByCodePoints(name.length(),-1));
        }
        return name+"… "+suffix;
    }
}
