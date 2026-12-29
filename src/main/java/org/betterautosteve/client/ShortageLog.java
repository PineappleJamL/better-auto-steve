package org.betterautosteve.client;

import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 只记录当前调度器已经观察到的缺口。绝不为诊断额外读世界或还原标签。 */
final class ShortageLog {
    private final Consumer<String> log;
    private String run;
    private SerialRouteTiming.Source source;

    ShortageLog(Consumer<String> log){this.log=log;}
    void context(String id,int sequence){context(id,new SerialRouteTiming.Source(sequence,null,false));}
    void context(String id,SerialRouteTiming.Source origin){run=id;source=origin;}

    private static String token(String text){
        return text!=null&&text.matches("(?:nei-group:)?[A-Za-z0-9_-]{1,128}")?text:"unknown";
    }
    private static String material(String identity,boolean fluid){
        if(!fluid){return TreeCaptureDiagnostics.identity(identity);}
        String name=GameDisplayNames.fluidRegistryName(identity);
        if(name==null||!name.matches("[a-zA-Z0-9_./|:-]{1,120}")){
            return "identity-"+TreeCaptureDiagnostics.fingerprint(identity);
        }
        return identity.endsWith(":null")?name:name+"#nbt-"+TreeCaptureDiagnostics.fingerprint(identity);
    }
    private static String detail(int index,String identity,boolean fluid,long required,long missing){
        return " nodeIndex="+index+" material="+material(identity,fluid)+" unit="+(fluid?"mB":"item")
                +" required="+required+" missing="+missing;
    }
    static String blocked(String run,String scope,SerialRouteRun.Missing need){
        try{
            return " run="+token(run)+" scope="+token(scope)
                    +detail(need.nodeIndex,need.identity,need.fluid,need.remaining,need.amount)
                    +" missingRows="+need.reasonItems.size();
        }catch(RuntimeException|LinkageError ignored){return " shortageDetails=unknown";}
    }

    /** 只保存本次预检的数字。原位液仅可就地使用，整件占用和工具限制另计。 */
    static final class Stock {
        final int ordinal;
        final long physical,movable,shared,available;
        final boolean partial;
        Stock(int ordinal,long physical,long movable,long shared,long available,boolean partial){
            this.ordinal=ordinal;this.physical=physical;this.movable=movable;this.shared=shared;
            this.available=available;this.partial=partial;
        }
        String fields(){
            if(partial&&physical==0){return " coverage=partial physical=unknown reserved=unknown available=unknown";}
            return " coverage="+(partial?"partial":"complete")+" physical="+physical
                    +" reserved="+difference(movable,shared)+" available="+available
                    +" inPlace="+difference(physical,movable)+" restricted="+difference(shared,available);
        }
        private static String difference(long before,long after){
            return before>=after&&after>=0?Long.toString(before-after):"unknown";
        }
    }
    private static String observation(ChainPreflight.Need need){
        String position=need==null?"":" nodeIndex="+need.missing.nodeIndex;
        if(need==null||need.stock==null){
            return position+" coverage=unknown physical=unknown reserved=unknown available=unknown";
        }
        return position+" ordinal="+need.stock.ordinal+need.stock.fields();
    }
    private static String display(SupplyMaterial total,String fallback){
        try{
            String name=(total.fluid?GameDisplayNames.fluid(total.identity):GameDisplayNames.item(total.identity)).name;
            if(!name.isEmpty()&&name.length()<=128&&!name.startsWith("未知")){
                return name.replaceAll("[\\p{Cntrl}\\s=]+","_");
            }
        }catch(RuntimeException|LinkageError ignored){/* 无显示环境时保留可核对的注册名。 */}
        return fallback;
    }
    /** 只关联最终入选的净缺口。分支可见仓储可能重叠，绝不相加各分支的实物和预留。 */
    static void report(String run,ChainReport report,List<ChainPreflight.Need> selected,Consumer<String> log){
        try{
            Map<String,List<ChainPreflight.Need>> sources=new LinkedHashMap<>();
            for(ChainPreflight.Need need:selected){
                sources.computeIfAbsent(ChainReport.key(need.row),key->new ArrayList<>()).add(need);
            }
            for(SupplyMaterial total:report.totals){
                List<ChainPreflight.Need> rows=sources.get(ChainReport.key(total));
                String id=material(total.identity,total.fluid);
                String key=" run="+token(run)+" catalyst="+total.catalyst+" material="+id+" unit="+(total.fluid?"mB":"item");
                log.accept("event=chain_preflight_shortage"+key+" required="+total.required+" missing="+total.amount
                        +" sources="+rows.size()+observation(rows.size()==1?rows.get(0):null)+" name="+display(total,id));
                if(rows.size()>1){
                    for(ChainPreflight.Need need:rows){
                        log.accept("event=chain_preflight_stock"+key+" sourceRequired="+need.row.required
                                +" sourceMissing="+need.row.amount+observation(need));
                    }
                }
            }
        }catch(RuntimeException|LinkageError ignored){/* 诊断失败不改变任务结果。 */}
    }

    void record(String mode,String task,SerialRoute route,int index,String identity,boolean fluid,long required,
            long missing,long physical,long available,boolean partial){
        if(run==null){return;}
        try{
            SerialRecipeConfiguration.Group owner=index<0||index>=route.nodes.size()||route.recipes==null?null:
                    route.recipes.groupFor(route.nodes.get(index).id);
            String coverage=physical<0?"unknown":partial?"partial":"complete";
            // 此处旧字段是中途实物与可用量的差，含原位液、整件与工具限制，不等于最终链预留。
            String stock=physical<0||available<0||partial&&physical==0?" physical=unknown reserved=unknown available=unknown":
                    " physical="+physical+" reserved="+(available>physical?"unknown":Long.toString(physical-available))
                            +" available="+available+" reservedIncludesRestrictions=true";
            log.accept("event=serial_material_shortage run="+token(run)+source.fields
                    +" mode="+mode+" task="+token(task)+" recipe="+(owner==null?"unknown":owner.recipeNodeId)
                    +detail(index,identity,fluid,required,missing)+" coverage="+coverage+stock);
        }catch(RuntimeException|LinkageError ignored){/* 诊断失败不能改变已有缺料判断。 */}
    }
}
