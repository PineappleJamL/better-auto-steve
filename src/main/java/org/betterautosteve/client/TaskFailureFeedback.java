package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 终止弹窗只显示玩家可处理的原因，完整运行诊断独立写入日志。 */
final class TaskFailureFeedback {
    private static final String LEGACY_FLUID_INPUT="背包内流体足量，但载体不能按当前数量投料";
    private static final String ITEM_SOURCE_BLOCKED="来源有材料，但当前无法取到背包";
    private static final String CIRCUIT_BEFORE_WRITE="编程电路写入前复核失败，未写入";
    private static final String PRE_WRITE_LIMIT="写入前背包或候选槽持续变化，复核三次仍未稳定，本次动作未执行";
    private static final String RETURN_LIMIT="取回模具前背包持续变化，复核三次仍未稳定，尚未取回模具";
    private static final String BACKPACK_CHANGED="主背包内容已变化，需要重新检索";
    private static final Pattern RECIPE_NODE=Pattern.compile("^配方节点 ([0-9]{1,3})：");
    private static final Pattern OCCUPIED_INPUT=Pattern.compile("(输入液格|输入槽) ([0-9]{1,9}) (?:仍有|已有不同物品)");
    private static final Pattern SLOT_EVIDENCE=Pattern.compile(
            "；((?:催化剂槽|输入槽) [0-9]{1,9}(?: 已空| 现有 [A-Za-z0-9_./|:-]{1,120}(?:@-?[0-9]{1,10})?"
            +"(?:#nbt-[a-f0-9]{16})?(?: ×[0-9]{1,10})?)?)$");
    private static final Pattern LABELED_ITEM=Pattern.compile(
            "([A-Za-z0-9_./|:-]+:[A-Za-z0-9_./|:-]+)@([0-9]{1,10})(#nbt-[a-f0-9]+)?\\s*×([0-9]{1,18})");

    final String reason;
    final List<Item> items;
    final List<String> lines;

    private TaskFailureFeedback(String reason,List<Item> items,Map<?,?> route,Function<String,String> translate,String raw){
        this.reason=reason;
        this.items=Collections.unmodifiableList(items);
        int index=nonnegativeIndex(route.get("reviewIndex")),recipe=nonnegativeIndex(route.get("failureRecipe"));
        String product=text(route,"failureProduct");
        if(product.isEmpty()&&recipe>=0){
            String kind=text(route,"reviewNodeKind"),identity=text(route,"reviewNodeIdentity");
            if(!identity.isEmpty()&&("ITEM_OUTPUT".equals(kind)||"FLUID_OUTPUT".equals(kind))){
                product=GameDisplayNames.resource(identity).name;
                if("未知物品".equals(product)||"未知流体".equals(product)){
                    product=TreeCaptureDiagnostics.identity(identity);
                }
            }
        }
        String tree=text(route,"failureTree");
        boolean supply=Boolean.TRUE.equals(route.get("supplyFailure"));
        if(tree.isEmpty()){tree=supply?"补料树":recipe>=0||index>=0?"主树":"整轮任务";}
        String location=tree+(recipe>=0?" · 配方 "+(recipe+1L):"")+(product.isEmpty()?"":" · "+product);
        String stage=text(route,"failureStage"),action=text(route,"failureAction");
        String step=index>=0?"第 "+(index+1L)+" 步"+(stage.isEmpty()?"":" · "+stage):
                stage.isEmpty()?(action.isEmpty()?"未记录":action):stage;
        String machine=text(route,"failureMachine");
        if(!machine.isEmpty()){
            String name=translate.apply(machine);
            if(name!=null&&!name.trim().isEmpty()&&!machine.equals(name)){step+=" · "+name.trim();}
        }
        boolean unknown=Boolean.TRUE.equals(route.get("unknown"));
        String operation=action;
        if("已收货，正在取回模具".equals(operation)){operation="取回模具";}
        String target=text(route,"failureTarget"),slot=text(route,"failureSlot");
        if(raw.contains(CIRCUIT_BEFORE_WRITE)||circuitReceiptBlock(raw)){
            operation=raw.contains("旧编程电路未清空")?"自动清空编程电路":"设置编程电路";
        }
        // 旧记录和来源扫描失败可能留下上一站的坐标。槽号也只能和同一位置一起使用。
        if(raw.contains(LEGACY_FLUID_INPUT)){operation="核对流体投料";}
        else if(raw.contains(ITEM_SOURCE_BLOCKED)){operation=operation.contains("取模具")?"取模具到背包":"取料到背包";}
        else if(!target.isEmpty()){
            operation+=(operation.isEmpty()?"":" ")+target+(slot.isEmpty()?"":" · "+slot);
        }
        if(supply&&!operation.isEmpty()){operation="补料·"+operation;}
        // 只拆分已翻译的提示，原始异常和物品身份仍留给日志。
        int split=reason.indexOf("，请");
        String cause=split<0?reason:reason.substring(0,split);
        String advice=split<0?"请检查现场和步骤配置。":reason.substring(split+1);
        Object feed=route.get("feedState"),batch=route.get("batchFeedState");
        // 旧版在收货后清空了批次，归还期的 NONE 无法证明这批没有投料。
        if("取回模具".equals(action)&&"NONE".equals(batch)){batch=null;}
        // 联机结果未知时，没有收到投料回执不能用来证明本批尚未投料。
        if(unknown){
            if(feed==null){feed="UNKNOWN";}
            cause+=" · 已暂停整轮，不自动重发";
            // 即使动作属于取料或收货，已确认未投料也不能作为重发许可。
            if(!knownReceiptAdvice(advice)){advice="请先核对当前动作涉及的背包、机器或仓储。";}
        }
        boolean collected="COLLECTED".equals(batch);
        boolean mixed="UNKNOWN".equals(feed)&&("true".equals(route.get("feedConfirmed"))
                ||Boolean.TRUE.equals(route.get("feedConfirmed")));
        boolean none="NONE".equals(feed)&&(batch==null||"NONE".equals(batch));
        String state=mixed?"本轮已确认投料，仍有回执待核实":
                "CONFIRMED".equals(feed)?"本轮已确认投料":none?"本轮尚未投料":"本轮投料结果待核对";
        boolean knownReceiptBlock=unknownReceiptBlock(raw)||fluidReceiptBlock(raw)||circuitReceiptBlock(raw)
                ||catalystReceiptBlock(raw)||backpackReceiptAction(raw)!=null;
        if(mixed||"CONFIRMED".equals(feed)||"CONFIRMED".equals(batch)){
            // 保留疏通等针对性建议，去掉可能再次派料的重启提示。
            advice=advice.replace("后重试。","。").replace("再试。","。");
            if(split<0||advice.contains("重新启动")||advice.contains("重试")){advice="";}
            advice+="请核对已投材料，避免重复投料。";
        }else if(!none&&!knownReceiptBlock&&!collected){
            advice="请先核对背包和机器内的材料。";
        }
        if(collected){
            // 收货和归还是两笔动作。归还尚无回执时不能宣称模具仍在原槽。
            String mold=knownReceiptBlock||unknown?"模具归还结果待核实":"模具待取回";
            state="本批已收货，"+mold+("CONFIRMED".equals(feed)||"UNKNOWN".equals(feed)?" · "+state:"");
        }else if(batch!=null){
            String current="CONFIRMED".equals(batch)?"本批已投料":"NONE".equals(batch)?"本批尚未投料":"本批投料结果待核实";
            state=!mixed&&batch.equals(feed)?current:current+" · "+state;
        }
        List<String> summary=new ArrayList<>();
        summary.add("定位："+location);
        summary.add((index>=0?"当前步骤：":"当前阶段：")+step);
        summary.add("当前动作："+(operation.isEmpty()?"未记录":operation));
        summary.add("失败原因："+cause);
        summary.add("投料状态："+state);
        summary.add("处理建议："+advice);
        if(!unknown&&route.get("dependency") instanceof Map<?,?>){
            String amounts=dependencyAmounts((Map<?,?>)route.get("dependency"));
            if(!amounts.isEmpty()){summary.add(amounts);}
        }
        Object unverified=route.get("unverifiedStorage");
        if(!unknown&&unverified instanceof String&&materialShortage(raw)){
            summary.add((String)unverified);
        }
        if(!items.isEmpty()&&route.get("materialLabel") instanceof String){summary.add((String)route.get("materialLabel"));}
        lines=Collections.unmodifiableList(summary);
    }

    private static boolean knownReceiptAdvice(String advice){
        return (advice.startsWith("请核对")||advice.startsWith("请先核对"))
                &&!advice.contains("重试")&&!advice.contains("再试")&&!advice.contains("重新开始")
                &&!advice.contains("重新启动")&&!advice.contains("继续")&&!advice.contains("补料");
    }

    private static int nonnegativeIndex(Object value){
        if(!(value instanceof Number)){return -1;}
        long number=((Number)value).longValue();
        return number>=0&&number<=Integer.MAX_VALUE?(int)number:-1;
    }

    private static String text(Map<?,?> route,String key){
        Object value=route.get(key);
        return value instanceof String?((String)value).trim():"";
    }

    static String rawReason(Map<?,?> route){
        String detail=text(route,"failureReason");
        return detail.isEmpty()?text(route,"reason"):detail;
    }

    List<String> wrap(int available,SerialRouteStatus.Width width)throws ReflectiveOperationException {
        return wrapLines(lines,available,width);
    }

    /** 联机只展示服务器同步后能够确认的事实，不能从单人批次状态推断是否投料。 */
    static List<String> remoteLines(Map<?,?> route){
        List<String> lines=new ArrayList<>();
        Object reason=route.get("reason");
        if(reason instanceof String&&!((String)reason).isEmpty()){lines.add((String)reason);}
        if(Boolean.TRUE.equals(route.get("unknown"))){lines.add("结果待核实，已暂停整轮，不自动重发。");}
        return lines;
    }

    static List<String> wrapLines(List<String> lines,int available,SerialRouteStatus.Width width)throws ReflectiveOperationException {
        List<String> rows=new ArrayList<>();
        for(String line:lines){
            if(width.measure(line)<=available){rows.add(line);continue;}
            int start=0;
            while(start<line.length()){
                int end=line.offsetByCodePoints(start,1);
                while(end<line.length()){
                    int next=line.offsetByCodePoints(end,1);
                    if(width.measure(line.substring(start,next))>available){break;}
                    end=next;
                }
                int coordinate=line.lastIndexOf(" (");
                if(coordinate>start&&coordinate<end&&end<line.length()
                        &&width.measure(line.substring(coordinate))<=available){end=coordinate;}
                rows.add(line.substring(start,end));
                start=end;
            }
        }
        return rows;
    }

    static TaskFailureFeedback from(Map<?,?> route){
        return from(route,TaskFailureFeedback::translateMachine);
    }

    static String translateMachine(String key){
        try{
            Object translated=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.util.StatCollector"),
                    new Class<?>[]{String.class},"translateToLocal","func_74838_a").invoke(null,key);
            return translated instanceof String?(String)translated:null;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            return null;
        }
    }

    static TaskFailureFeedback from(Map<?,?> route,Function<String,String> translate){
        String raw=rawReason(route);
        boolean unknown=Boolean.TRUE.equals(route.get("unknown"));
        List<Item> items=new ArrayList<>();
        String transferReason=null;
        Object reported=unknown?null:route.get("reasonItems");
        if(reported instanceof List<?>){
            for(Object entry:(List<?>)reported){
                if(!(entry instanceof Map<?,?>)){continue;}
                Map<?,?> row=(Map<?,?>)entry;
                Object identity=row.get("identity"), amount=row.get("amount");
                if(identity instanceof String&&amount instanceof Number&&((Number)amount).longValue()>0){
                    String resource=(String)identity;
                    boolean fluid=Boolean.TRUE.equals(row.get("fluid"))||GameDisplayNames.fluidRegistryName(resource)!=null;
                    items.add(new Item(resource,((Number)amount).longValue(),fluid));
                    if(fluid&&row.get("fluidInput") instanceof String){
                        transferReason=fluidInputReason(row,resource,((Number)amount).longValue());
                    }else if(row.get("occupancyCause") instanceof String&&row.get("outputSlot") instanceof Number){
                        transferReason="输出槽 "+row.get("outputSlot")+" 被 "+GameDisplayNames.resource(resource).name
                                +" × "+amount+" 占用，"+row.get("occupancyCause")+"。";
                    }else if(row.get("outputMissing") instanceof Number&&row.get("denied") instanceof Boolean){
                        long missing=((Number)row.get("outputMissing")).longValue();
                        boolean denied=Boolean.TRUE.equals(row.get("denied"));
                        String cause=denied?"输出位置拒绝取出":fluid?"流体容器或背包空间不足":"背包空间不足";
                        if(!fluid&&row.get("outputSlot") instanceof Number){
                            cause="输出槽 "+row.get("outputSlot")+(denied?" 拒绝取出":" 无法收取，背包空间不足");
                        }
                        String advice=denied?"核对输出位置和取出权限":fluid?"准备兼容容器或腾出背包空间":"腾出背包空间";
                        String unit=fluid?" mB":" 件";
                        transferReason=cause+"，该处剩余 "+((Number)amount).longValue()+unit+"，还缺 "+missing+unit+"，请"+advice+"。";
                    }
                }
            }
        }
        if(!unknown&&items.isEmpty()){
            // 兼容旧节点的纯文本原因；带 NBT 摘要的身份必须用结构化原值。
            Matcher matcher=LABELED_ITEM.matcher(raw);
            while(matcher.find()){
                if(matcher.group(3)!=null){continue;}
                String name=matcher.group(1);
                items.add(new Item(name.length()+":"+name+":"+matcher.group(2)+":null",Long.parseLong(matcher.group(4)),false));
            }
        }
        if(!unknown&&route.get("dependency") instanceof Map<?,?>){
            transferReason=dependencyReason((Map<?,?>)route.get("dependency"));
        }
        Object action=route.get("failureAction");
        String actionText=action instanceof String?(String)action:"";
        String cause=unknown&&materialShortage(raw)?"当前动作回执未确认":transferReason==null?reason(raw,actionText):transferReason;
        return new TaskFailureFeedback(cause,items,route,translate,raw);
    }

    private static String fluidInputReason(Map<?,?> row,String identity,long required){
        String cause,advice;
        switch((String)row.get("fluidInput")){
            case "SPACE":cause="返还容器或余液放不下";advice="腾出背包空位";break;
            case "SOURCE":cause="取液容量不足";advice="准备兼容的空容器并腾出背包空间";break;
            case "QUANTITY":cause="现有容器无法按量投液";advice="检查容器单次排液量";break;
            case "LIMIT":cause="容器组合核对达到上限";advice="保留本轮日志并反馈";break;
            default:cause="无法确认容器能否按量投液";advice="核对容器排液能力和返还空间";break;
        }
        String amounts=GameDisplayNames.fluid(identity).name+"需 "+required+" mB";
        if(row.get("available") instanceof Number){amounts+="，可用 "+row.get("available")+" mB";}
        if(row.get("emptySlots") instanceof Number){amounts+="，背包空位 "+row.get("emptySlots")+" 格";}
        return cause+"，"+amounts+"，请"+advice+"。";
    }

    static String fluidInputLog(Object detail){
        if(!(detail instanceof List<?>)){return "";}
        for(Object entry:(List<?>)detail){
            if(!(entry instanceof Map<?,?>)){continue;}
            Map<?,?> row=(Map<?,?>)entry;
            if(!(row.get("fluidInput") instanceof String)){continue;}
            return " fluidInput="+row.get("fluidInput")+" material="+logMaterial(row)
                    +" required="+row.get("amount")+" available="+row.get("available")+" emptySlots="+row.get("emptySlots");
        }
        return "";
    }

    static String dependencyReason(Map<?,?> proof){
        return Boolean.TRUE.equals(proof.get("searchLimited"))
                ?"配方执行顺序核对达到上限，请保留日志并反馈配方树。"
                :"未能确定可执行的配方顺序，请核对首批原料和上游产物，返还材料须先收取才能使用。";
    }

    static String dependencyAmounts(Map<?,?> proof){
        Object required=proof.get("required"),available=proof.get("available");
        if(!(proof.get("identity") instanceof String)||!(required instanceof Number)||!(available instanceof Number)
                ||((Number)required).longValue()<=0){return "";}
        String unit=Boolean.TRUE.equals(proof.get("fluid"))?" mB":" 件";
        return "该步需 "+required+unit+" · 排序时可用 "+available+unit;
    }

    static String dependencyLog(Object detail){
        if(!(detail instanceof Map<?,?>)){return "";}
        Map<?,?> proof=(Map<?,?>)detail;
        return " dependencyRecipe="+proof.get("recipeId")+" material="+logMaterial(proof)+" fluid="+proof.get("fluid")
                +" required="+proof.get("required")+" available="+proof.get("available")+" searchLimited="+proof.get("searchLimited");
    }

    private static String logMaterial(Map<?,?> proof){
        String identity=proof.get("identity") instanceof String?(String)proof.get("identity"):null;
        String fluid=Boolean.TRUE.equals(proof.get("fluid"))?GameDisplayNames.fluidRegistryName(identity):null;
        return fluid!=null&&fluid.matches("[a-zA-Z0-9_./|:-]{1,120}")?fluid:TreeCaptureDiagnostics.identity(identity);
    }

    static boolean internalFailure(String raw){
        return raw.contains("逐槽候选批次尚未接入")||raw.contains("逐槽批次缺少冻结候选分配")
                ||raw.contains("逐槽批次缺少已冻结候选身份")||raw.contains("执行检查点缺少已冻结的配方批次")
                ||raw.contains("冻结批次数量超出已保存容量或缺少保底收货上限")
                ||raw.contains("冻结批次的步骤与配方和容量不符")||raw.contains("检查点不属于冻结批次");
    }

    static boolean materialShortage(String raw){
        return raw.contains("仅从现货供应，缺少")||raw.contains("工作台合成缺料")||raw.contains("上游步骤需要独立配置")
                ||raw.contains("缺少材料，")||raw.endsWith("缺少材料")||raw.contains("缺少合成材料")||raw.endsWith("缺少催化剂");
    }


    private static String backpackReceiptAction(String raw){
        if(raw.contains("背包换装结果未知")){return "背包换装";}
        if(raw.contains("空载体合堆结果未知")){return "空载体合堆";}
        if(raw.contains("工作台加工已经尝试，结果待核对")||raw.contains("工作台上次加工结果未知")){return "工作台加工";}
        return null;
    }

    private static String reason(String raw,String action){
        // 写后异常可能附带背包读取失败原因，不能将其误报为尚可重查的写前变化。
        String attempted=backpackReceiptAction(raw);
        if(attempted!=null){return attempted+"结果待核实，禁止重发，请核对背包和相关物品。";}
        if(raw.contains("无法退回合成站九宫格全部物品")){return "背包空间不足，九宫格原物已保留，请腾出背包空间。";}
        if(raw.contains("合成站退回结果未知")){return "合成站退回结果未知，禁止重发，请核对九宫格和背包。";}
        if(raw.contains("九宫格")||raw.contains("合成站已更换")){return "合成站或九宫格状态已改变，请检查合成站及操作权限。";}
        if(circuitReceiptBlock(raw)){
            String cause=raw.contains("旧编程电路未清空")?"旧编程电路未清空，电路回执未确认":"编程电路回执未确认";
            return cause+"，禁止重发，请核对机器的虚拟电路槽。";
        }
        if(raw.contains(CIRCUIT_BEFORE_WRITE)){
            String cause=raw.contains("权限")?"，访问权限无法确认":
                    raw.contains("背包")&&raw.contains("变化")?"，背包物品或槽位发生变化":"";
            return CIRCUIT_BEFORE_WRITE+cause+"，请核对机器的虚拟电路槽。";
        }
        if(raw.contains("旧编程电路未清空")||raw.contains("留有编程电路，本配方未配置切换")
                ||raw.contains("留有编程电路，不允许自动清空")||raw.contains("清空期间发现新增或重新设置的编程电路")){
            String condition=raw.contains("实体物品")?"，电路槽中有实体物品或未核实的配置":
                    raw.contains("新增或重新设置")?"，电路已重新设置":
                    raw.contains("权限")?"，机器或电路槽的访问权限无法确认":
                    raw.contains("归属")?"，机器归属变化或与在途配方冲突":
                    raw.contains("仅收货机器")?"，该端口仅用于收货":
                    raw.contains("机器正在加工")?"，机器仍在加工或等待出料":
                    "，未能确认安全清空";
            return "旧编程电路未清空"+condition+"，请核对机器的虚拟电路槽。";
        }
        if(raw.contains("服务端未确认本轮盘点范围")){return "服务端未确认本轮盘点范围，请核对已配置仓储和端口。";}
        if(raw.contains("机器或端口已失效")){return "机器或端口已失效，请核对本树的机器和端口配置。";}
        if(raw.contains("无法核实")&&(raw.contains("仓库")||raw.contains("仓储")||raw.contains("库存"))){
            return "无法核实仓储库存，请核对已配置仓储及其访问权限。";
        }
        if(raw.contains("机器正在加工")){
            return "机器仍在加工或等待出料，请核对机器与输出仓。";
        }
        if(unknownReceiptBlock(raw)){
            if(action.contains("收货")||action.contains("输出")){
                return "收货回执未确认，禁止回滚或重发，请核对机器输出槽和背包。";
            }
            if(action.contains("取料")||action.contains("仓储")||action.contains("来源")){
                return "取料回执未确认，禁止回滚或重发，请核对仓储和背包。";
            }
            if(action.contains("投料")||action.contains("输入")||action.contains("补料")){
                return "投料回执未确认，禁止回滚或重发，请核对机器输入槽和背包。";
            }
            return "投料回执未确认，禁止回滚或重发，请核对机器输入槽和背包。";
        }
        if(raw.contains("流体动作结果待核对")||raw.contains("本轮流体动作结果待核对")){
            return "流体动作回执未确认，保留原请求，请核对流体容器和机器接口。";
        }
        if(raw.contains(RETURN_LIMIT)){return RETURN_LIMIT+"，请检查背包和模具槽。";}
        if(raw.contains(PRE_WRITE_LIMIT)){return PRE_WRITE_LIMIT+"，请检查背包和相关槽位。";}
        if(raw.contains("分片库存回调改变原始物品")||raw.contains("分片库存终读回调改变原栈")
                ||raw.contains("分片库存物品描述改变原栈")){
            return "读取库存期间，原始物品发生变化。";
        }
        if(raw.contains("输出槽发现未配置物品")){return raw;}
        if(raw.contains(LEGACY_FLUID_INPUT)){
            return "背包内流体足量，未找到可按量投料的组合，请核对容器排液量和返还空间。";
        }
        if(raw.contains("来源有流体，但当前载体无法取出")){return "现有容器无法取液，请准备兼容的空容器。";}
        if(raw.contains(ITEM_SOURCE_BLOCKED)){return "来源有材料，但无法取到背包，请检查来源槽是否允许取出，可将材料移到可取的共享仓。";}
        if(raw.contains("流体入口容量不足")){return "流体入口容量不足，请检查输入罐的剩余容量。";}
        if(raw.contains("流体容器")&&raw.contains("超过核对预算")){return "容器组合核对达到上限，请保留本轮日志并反馈。";}
        if(raw.contains("已规划配方之间的实物依赖")||raw.contains("未能确定可执行的配方顺序")){
            return dependencyReason(Collections.emptyMap());
        }
        if(raw.contains("仅从现货供应，缺少")){return "现货不足，请核对已授权仓储并补充材料。";}
        if(internalFailure(raw)){
            String issue=raw.contains("逐槽候选批次尚未接入")?"未按逐槽选材校验本批次":
                    raw.contains("逐槽")?"逐槽选材记录不完整":"批次记录与配方步骤不一致";
            return "模组异常，"+issue+"，请保留本轮日志并反馈。";
        }
        if(raw.contains("逐槽投入进度缺少")||raw.contains("逐槽投料请求与冻结")){
            return "逐槽投料记录待核对，请核对背包和机器输入槽。";
        }
        if(raw.contains("缺少已核实容量")){return "尚未核实该位置的容量，请核对该步骤的槽位或流体接口。";}
        if(raw.contains("逐槽候选缺少该物理端点的容量授权")||raw.contains("逐槽投入身份或容量不在")
                ||raw.contains("已绑定入口缺少一份候选容量")){
            return "候选材料与输入槽不匹配，请核对该材料的输入槽和容量。";
        }
        if(raw.contains("逐槽正向批次")){
            return "该配方暂不支持逐槽选材，请核对物品输入和配方类型。";
        }
        Matcher recipe=RECIPE_NODE.matcher(raw);
        if(recipe.find()){
            String label="配方节点 "+recipe.group(1);
            if(raw.contains("输入")||raw.contains("候选")){return label+" 无法确认输入材料或用量，请检查该配方。";}
            if(raw.contains("产物")||raw.contains("产率")){return label+" 无法确认产物或产量，请检查该配方。";}
            return label+" 无法解析，现货不足，请检查该配方。";
        }
        if(raw.contains("导航许可属于其它物理站点")||raw.contains("导航目标冲突")){
            return "导航目标冲突，请重新启动任务。";
        }
        if(raw.contains("导航世界代次变化")){return "导航所在世界已切换，请回到原世界。";}
        if(raw.contains("到达报告不符合服务端真实距离")){return "到站后服务器仍判定距离过远，请核对位置和网络连接。";}
        if(raw.contains("原生输入槽结果未知")){return "原生输入槽结果未知，禁止重发，请核对机器和背包。";}
        if(catalystReceiptBlock(raw)){
            String cause=raw.contains("物品回执未确认")?"催化剂配方的物品回执未确认":"催化剂操作结果待核对";
            return cause+"，禁止重发，请核对机器和背包。";
        }
        if(raw.contains(BACKPACK_CHANGED)){return BACKPACK_CHANGED+"，请核对背包物品和空位。";}
        Matcher observed=SLOT_EVIDENCE.matcher(raw);
        if(observed.find()){
            String slot=observed.group(1);
            if(raw.contains("切换配方前须清理已配置输入并复核")){
                return "切换配方前仍有占用，"+slot+"，请核对该槽的材料和绑定。";
            }
            if(raw.contains("输入槽中有未授权材料")){return "催化剂保留原位，"+slot+"，请核对绑定输入槽。";}
            if(raw.contains("未授权取出")){return "不能自动取回，"+slot+"，请核对催化剂槽的取出授权。";}
            if(raw.contains("催化剂")&&(raw.contains("已变化")||raw.contains("已改变"))){
                return "催化剂已变化，"+slot+"，请核对催化剂槽和背包。";
            }
        }
        if(raw.contains("切换配方前须清理已配置输入并复核")){
            return "切换配方前，已配置输入仍有占用，请核对机器输入槽、输入罐和催化剂槽。";
        }
        if(raw.contains("机器存在未授权清理的残留输入")){
            return "机器内的残留输入不能自动清理，请核对输入位置和清理授权。";
        }
        if(raw.contains("机器归属发生变化或与在途配方冲突")){
            return "机器归属变化或与执行中的配方冲突，请核对共用端口和并行任务。";
        }
        if(raw.contains("机器或关联接口区块尚未加载")){
            return "机器或关联接口的区块尚未加载，请等待相关区块加载。";
        }
        if(raw.contains("当前玩家无权使用催化剂机器")){
            return "当前玩家无权使用催化剂机器，请核对机器的访问权限。";
        }
        if(raw.contains("无权检查机器或关联接口")){
            return "无权检查机器或关联接口，请核对机器和端口的访问权限。";
        }
        if(raw.contains(MachineIsolation.UNSTABLE)||raw.contains(MachineIsolation.UNBOUND)){
            String cause=raw.contains(MachineIsolation.UNSTABLE)?MachineIsolation.UNSTABLE:MachineIsolation.UNBOUND;
            return cause+"，请核对多方块控制器及其关联接口。";
        }
        if(raw.contains("普通机器无法确认可安全切换配方")){
            return "无法确认普通机器可安全切换配方，请核对多个配方是否共用同一机器。";
        }
        if(raw.contains("已核对的输入罐流体或数量发生变化")||raw.contains("输入罐预装液量已改变")
                ||raw.contains("输入罐现货已变化")
                ||raw.contains("待取回的输入罐余量已变化")||raw.contains("待取回的输入罐存量已变化")){
            return "输入罐流体或数量已变化，请核对输入罐内的流体和用量。";
        }
        if(raw.contains("输入罐预留量或容量已变化")){return "输入罐预留量或容量已变化，请核对输入罐和并行任务。";}
        if(raw.contains("催化剂身份、数量、背包容量或原生取出权限不符")){
            return "催化剂未能通过搬运复核，请检查实物、件数、背包容量和取出权限。";
        }
        if(raw.contains("原生目标槽拒绝该催化剂")){return "原生槽拒绝放入催化剂，请核对催化剂和槽位。";}
        if(raw.contains("无法确认本配方是否需要编程电路")){
            return "无法确认是否需要编程电路，已保留原设置，请核对配方的电路要求。";
        }
        if(raw.contains("本配方需要编程电路，另有输入仓残留电路")){
            return "另有输入仓留有编程电路，请核对各输入仓的电路设置。";
        }
        if(raw.contains("本配方需要编程电路")){
            return "本配方需要编程电路，请在首次投入前配置「设置编程电路」及编号。";
        }
        if(raw.contains("输入罐异液已被其它配方预留")){
            return "输入罐内的其他流体已被其他配方预留，请核对共用输入罐和预留用量。";
        }
        if(raw.contains("催化剂节点没有有效绑定")||raw.contains("催化剂槽缺少本轮配方绑定")||raw.contains("未绑定的实体催化剂")){
            return "催化剂槽绑定不完整，请检查该配方的催化剂槽绑定。";
        }
        if(raw.contains("缺少催化剂原生槽授权")){return "催化剂槽未授权，请检查该步骤配置。";}
        if(raw.contains("缺少催化剂")){return "缺少催化剂，请检查仓储和背包。";}
        if(raw.contains("催化剂无法放入机器")){return "无法装入催化剂，请检查机器的催化剂槽。";}
        if(raw.contains("催化剂槽里有未授权取出的物品")||raw.contains("催化剂槽物品没有本轮归还记录")){
            return "催化剂槽内物品不能自动取回，请核对槽内物品和当前配方。";
        }
        if(raw.contains("催化剂")&&(raw.contains("已变化")||raw.contains("已改变"))){
            return "催化剂或槽位已变化，请核对催化剂槽和背包。";
        }
        if(raw.contains("步行起点未加载或不安全")||raw.contains("起点未落地")||raw.contains("角色尚未落地")){
            return "脚下无法安全步行，请站到平地再试。";
        }
        if(raw.contains("输入释放失败")||raw.contains("自动输入已释放确认")){
            return "未能确认移动按键已释放，请检查游戏按键。";
        }
        if(raw.contains("玩家手动改变视角")){return "检测到手动转动视角，自动步行已停止。";}
        if(raw.contains("真实步行停止")&&(raw.contains("失焦")||raw.contains("手动接管"))){
            return "自动步行已暂停，请回到游戏后重试。";
        }
        if(raw.contains("电梯未确认到达")){return "电梯未到目标楼层，请检查电梯。";}
        if(raw.contains("巡回站点超出有效楼层范围")){return "绑定站点高度无效，请检查站点的 Y 坐标是否在 1–253 之间。";}
        if(raw.contains("前方区块尚未加载")){return "前方区块尚未加载，请等待区块加载完成。";}
        if(raw.contains("自动开关门需要空手")){return "自动开关门需要空手，请空手并关闭背包界面后再试。";}
        if(raw.contains("门口有实体")||raw.contains("门口仍被占用")||raw.contains("不能安全关闭")){
            return "门口被占用，请清空门口后重试。";
        }
        if(raw.contains("门需手动打开")||raw.contains("不支持原生自动开门")||raw.contains("通道门未确认打开")){
            return "门挡住了通路，请手动打开。";
        }
        if(raw.contains("服务器保护该门")||raw.contains("没有开关该门的权限")){
            return "没有开关这扇门的权限。";
        }
        if(raw.contains("门不在玩家的实际触及范围")){
            return "碰不到通路上的门，请检查门前是否有阻挡。";
        }
        if(raw.contains("安全通路")||raw.contains("共同操作区")||raw.contains("站立目标未加载")
                ||raw.contains("通路已改变")||raw.contains("缺少安全实体空间")||raw.contains("未接近下一站点")){
            return "走不到绑定位置，请检查通路。";
        }
        if(raw.contains("未知")||raw.contains("待核对")||raw.contains("不重发")||raw.contains("结果未确认")){return "结果待核对，请检查现场物品。";}
        Matcher occupied=OCCUPIED_INPUT.matcher(raw);
        if(occupied.find()){
            String slot=occupied.group(1)+" "+occupied.group(2);
            if("输入液格".equals(occupied.group(1))){
                return slot+(raw.contains("流体标签不同")?" 内的流体标签不同":" 内有其他流体")+"，请核对并取回旧液。";
            }
            return slot+" 已有不同物品，请核对并取回原物品。";
        }
        if(raw.contains("流体容器不足")&&raw.contains("输入罐")){return "无法取回输入罐里的旧液，请准备兼容的空流体容器。";}
        if(raw.contains("无法确认可取回的已绑定输入罐")||raw.contains("无法确认独立")||raw.contains("输入罐与收货罐的物理身份不明确")){
            return "无法确认要抽取的输入罐，请手动清理旧液。";
        }
        if(raw.contains("同一物品槽同时绑定输入和收货")){return "同一槽绑定了投料和收货，请分开设置。";}
        if(raw.contains("输入槽中有未授权材料")){return "输入槽中有未授权材料，请检查输入槽内的物品。";}
        if(raw.contains("原生清槽请求已失去授权")){return "清槽授权已失效，请核对输入槽和访问权限。";}
        if(raw.contains("退还原催化剂需一个背包槽")){return "退还催化剂需要空位，请腾出一个能放下原催化剂的背包槽。";}
        if(raw.contains("上一组没有确认同机收货")||raw.contains("补料需要使用尚未收货的机器")){
            return "上一组尚未收货，请核对原机器的输出槽和收货配置。";
        }
        if(raw.contains("输入槽拒绝取出物品")){return "无法取回输入槽里的旧料，请手动清理。";}
        if(raw.contains("指定流体入口拒绝")){return "流体入口拒绝当前材料，请确认入口允许注入该流体。";}
        if(raw.contains("指定输入槽拒绝")){return "输入槽拒绝当前材料，请确认该槽允许放入此物品。";}
        if(raw.contains("绑定输出位置拒绝")){return "输出位置拒绝取出产物，请核对输出位置和取出权限。";}
        if(raw.contains("指定端口不可抽取")){return "端口拒绝抽取流体，请核对流体输出端口。";}
        if(raw.contains("装液容器无法取出")){return "装液容器无法取出，请检查仓储权限和背包空间。";}
        if(raw.contains("未收流体留在机器")||raw.contains("流体容器不足，未收产物留在机器")){
            return "背包或流体容器容量不足，剩余产物留在机器。";
        }
        if(raw.contains("背包空间不足，未收产物留在机器")){return "背包空间不足，剩余产物留在机器。";}
        if(raw.contains("背包")&&(raw.contains("空间")||raw.contains("物品栏不足")||raw.contains("容量")||raw.contains("放不下"))){return "背包空间不足，请腾出空位。";}
        if(raw.contains("链接未全部保存")){return "链接未全部保存，请重新核对已保存的补料链接。";}
        if(raw.contains("任务链未核实")){return "任务链未核实，请核对任务配置和补料链接。";}
        if(raw.contains("共享仓储更新失败")){return "共享仓储更新失败，请核对共享仓储的配置和状态。";}
        if(raw.contains("目标材料没有增加")){return "补料后没有收到所需材料。";}
        if(raw.contains("没有可执行的流体收取组合")){return "现有容器无法收取所需流体。";}
        if(raw.contains("禁止")||raw.contains("权限")||raw.contains("访问面")||raw.contains("拒绝")||raw.contains("未授权")){return "无法操作绑定位置，请检查访问权限。";}
        if(raw.contains("上游步骤需要独立配置")){return "缺少材料，请补料或配置上游步骤。";}
        if(raw.contains("无法核实缺料候选")){return "无法核实缺料候选，请核对补料任务和材料链接。";}
        if(materialShortage(raw)){return "缺少材料，请补料后重试。";}
        if(raw.contains("输出槽因未配置物阻塞")){return "输出槽内有未配置的物品，请检查保留的槽内物品。";}
        if(raw.contains("未绑定原生输出槽")){return "未绑定输出槽，请在收货位置指定输出槽。";}
        if(raw.contains("收货步骤尚未配置完整")||raw.contains("没有对应的收取节点")){return "收货步骤不完整，请检查收货位置和目标产物。";}
        if(raw.contains("找不到已绑定的流体输入")){return "缺少流体输入，请检查该配方的流体入口绑定。";}
        if(raw.contains("重新绑定")||raw.contains("未绑定")||raw.contains("未配置")||raw.contains("缺少配置")||raw.contains("没有执行节点")){
            return "绑定不完整，请检查该步骤配置。";
        }
        if(raw.contains("返还")&&raw.contains("不符")){return "容器返还不符，请检查配方。";}
        if(raw.contains("工作台工具已损坏")){
            return "工作台工具已损坏，未找到符合剩余用量的摆法，请检查可用工具和其他任务的预留。";
        }
        if(raw.contains("材料变体")||raw.contains("材料摆法")||raw.contains("结果与冻结")||raw.contains("产物不符")){
            return "现有材料无法做出符合配方的产物。";
        }
        if(raw.contains("变化")||raw.contains("已改变")){return "现场已变化，请检查后重试。";}
        if(raw.contains("距离")||raw.contains("行走")||raw.contains("到达")||raw.contains("无法到站")){
            return "无法到达绑定位置，请检查通路。";
        }
        if(raw.contains("容量")){return "绑定位置空间不足，请检查槽位。";}
        return "暂时无法确定受阻原因，请保留本轮日志并反馈。";
    }

    private static boolean unknownReceiptBlock(String raw){
        return raw.contains("通用物流已尝试")||raw.contains("物流动作已尝试")
                ||raw.contains("熔炉投料已尝试")||raw.contains("真实转移结果待核对")
                ||raw.contains("转移结果未确认")||raw.contains("不得回滚或重发")
                ||raw.contains("不得重发或盲回滚");
    }

    private static boolean fluidReceiptBlock(String raw){
        return raw.contains("流体动作结果待核对")||raw.contains("本轮流体动作结果待核对");
    }
    private static boolean catalystReceiptBlock(String raw){
        return raw.contains("催化剂操作结果未确认")||raw.contains("催化剂路线的物品回执未确认")
                ||raw.contains("催化剂搬运结果待核对")||raw.contains("原生输入槽结果未知");
    }
    private static boolean circuitReceiptBlock(String raw){
        return raw.contains("编程电路结果未确认")
                ||raw.contains("旧编程电路未清空")&&raw.contains("动作效果待核对");
    }

    static final class Item {
        final String identity;
        final long amount;
        final boolean fluid;

        Item(String identity,long amount,boolean fluid){
            this.identity=identity;this.amount=amount;this.fluid=fluid;
        }
    }
}
