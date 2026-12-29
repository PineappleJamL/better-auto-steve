package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import com.google.gson.Gson;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.DirectoryStream;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static org.betterautosteve.task.TaskConfiguration.*;

/** 与计划配置同目录，每棵同结构的树只保存一份路线，滚轮数量变化沿用原路线。 */
public final class SerialRouteStore {
    private static final Gson JSON = new Gson();
    private static final ConfigurationParseCache<StoredGroup> GROUPS=new ConfigurationParseCache<>();

    private static final class StoredGroup {
        final Map<String,Object> data;
        final ExecutionPlan plan;
        final SerialRoute route;
        final String key;
        StoredGroup(Map<String,Object> data,ExecutionPlan plan,SerialRoute route,String key){
            this.data=data;this.plan=plan;this.route=route;this.key=key;
        }
    }
    private static final int MAX_SAVED_SLOT_CANDIDATES = 64;
    private static final Map<String,String> PENDING_LEGACY_CLAIMS=new LinkedHashMap<>();

    private SerialRouteStore() { }

    /** 只接受配置文件。书签 UUID 未明文保存在旧路线中，索引沿用来源摘要，端点必须属于新世界。 */
    public static Path copyForWorld(Path source,Path outputDirectory,String fromWorld,String toWorld)throws IOException {
        String name=source.getFileName().toString();
        if(!name.matches("serial-(bookmark-group-(v2-)?|recipes-|route-)[0-9a-f]{64}\\.json")
                ||!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)
                ||!Files.isDirectory(outputDirectory,LinkOption.NOFOLLOW_LINKS)){
            throw new IOException("不是可迁移的路线配置");
        }
        boolean scoped=name.startsWith("serial-bookmark-group-");
        String index=name.substring(name.lastIndexOf('-')+1,name.length()-".json".length());
        TaskSessionStore.Validator verify=value->{
            if(scoped){verifyScoped(value,index);}
            else{decode(value,index);}
        };
        Map<String,Object> stored=TaskSessionStore.readValidated(source,value->{
            Map<String,Object> route=scoped?map(value.get("route")):value;
            if(fromWorld.equals(string(route,"worldKey"))){verify.validate(value);}
        });
        Map<String,Object> route=scoped?map(stored.get("route")):stored;
        if(!fromWorld.equals(route.get("worldKey"))){return null;}
        Path target=outputDirectory.resolve(name);
        if(!Files.notExists(target,LinkOption.NOFOLLOW_LINKS)){throw new IOException("目标路线配置已存在");}
        if(fromWorld.equals(toWorld)){return Files.copy(source,target,LinkOption.NOFOLLOW_LINKS);}
        Map<String,Object> rebound=map(rebindWorld(route,fromWorld,toWorld));
        Map<String,Object> result=rebound;
        if(scoped){
            ExecutionPlan plan=ExecutionPlan.fromData(map(stored.get("plan")));
            rebound.put("key",key(plan,toWorld,string(route,"playerUuid"),integer(route,"dimension")));
            result=map(stored);
            result.put("route",rebound);
        }
        TaskSessionStore.writeValidated(target,result,TaskSessionStore.MAX_BYTES,verify);
        return target;
    }

    private static Object rebindWorld(Object value,String fromWorld,String toWorld)throws IOException {
        if(value instanceof List<?>){
            List<Object> copy=new ArrayList<>();
            for(Object member:(List<?>)value){copy.add(rebindWorld(member,fromWorld,toWorld));}
            return copy;
        }
        if(!(value instanceof Map<?,?>)){return value;}
        Map<String,Object> copy=map(value);
        // 仅替换已解码路线和物理端点的身份，不触碰物品、流体、配方或链接的字符串。
        if(copy.get("worldKey") instanceof String&&copy.get("dimension") instanceof Number){
            if(!fromWorld.equals(copy.get("worldKey"))){throw new IOException("路线端点不属于来源存档");}
            copy.put("worldKey",toWorld);
        }
        if(copy.containsKey("recipeNodeId")&&copy.get("capacities") instanceof Map<?,?>){
            Map<String,Object> capacities=new LinkedHashMap<>();
            String prefix=fromWorld.length()+":"+fromWorld+":";
            for(Map.Entry<String,Object> entry:map(copy.get("capacities")).entrySet()){
                String key=entry.getKey();
                int start=key.indexOf(':')+1;
                if(start>0&&key.startsWith(prefix,start)){
                    key=key.substring(0,start)+toWorld.length()+":"+toWorld+":"+key.substring(start+prefix.length());
                }
                if(capacities.put(key,entry.getValue())!=null){throw new IOException("复制存档后物理容量键冲突");}
            }
            copy.put("capacities",capacities);
        }
        for(Map.Entry<String,Object> entry:copy.entrySet()){
            entry.setValue(rebindWorld(entry.getValue(),fromWorld,toWorld));
        }
        return copy;
    }

    public static SerialRoute read(Path directory, ExecutionPlan plan, String worldKey, String playerUuid, int dimension)
            throws IOException {
        String key = key(plan, StableWorldIdentity.routeIndexWorld(directory,worldKey), playerUuid, dimension);
        Path source = recipeFile(directory,key);
        if(!Files.exists(source,LinkOption.NOFOLLOW_LINKS)){source=file(directory,key);}
        try {
            if (!Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile()) {
                throw new IOException("路线配置不是普通文件");
            }
        } catch (NoSuchFileException missing) {
            return null;
        }
        SerialRoute route = decode(TaskSessionStore.readValidated(source, value -> decode(value, key)), key);
        if (!worldKey.equals(route.worldKey) || !playerUuid.equals(route.playerUuid) || dimension != route.dimension) {
            throw new IOException("路线配置不属于当前玩家、世界或维度");
        }
        verifyCatalysts(plan,route);
        return route;
    }

    /** 一个书签组持有最新树和绑定。树改动后只把可唯一对应的配置移到当前节点。 */
    public static synchronized SerialRoute read(Path directory, ExecutionPlan plan, String worldKey, String playerUuid,
            int dimension, String treeScope) throws IOException {
        return readScoped(directory,plan,worldKey,playerUuid,dimension,treeScope,true,false);
    }

    /** 只有玩家打开正式配置时，才允许当前组认领旧版整树路线。 */
    public static synchronized SerialRoute openConfiguration(Path directory, ExecutionPlan plan, String worldKey, String playerUuid,
            int dimension, String treeScope, boolean legacyEligible) throws IOException {
        PENDING_LEGACY_CLAIMS.clear();
        return readScoped(directory,plan,worldKey,playerUuid,dimension,treeScope,false,legacyEligible);
    }

    /** 补料候选可沿用已保存绑定。候选的书签树可能已过期，读取时只生成内存结果。 */
    public static synchronized SerialRoute readForSupply(Path directory, ExecutionPlan plan, String worldKey,
            String playerUuid, int dimension, String treeScope) throws IOException {
        return readScoped(directory,plan,worldKey,playerUuid,dimension,treeScope,false,false);
    }

    private static SerialRoute readScoped(Path directory, ExecutionPlan plan, String worldKey, String playerUuid,
            int dimension, String treeScope, boolean saveBaseline, boolean claimLegacy) throws IOException {
        String indexWorld=StableWorldIdentity.routeIndexWorld(directory,worldKey);
        String scope=scopeKey(treeScope,indexWorld,playerUuid,dimension);
        StoredGroup stored=readScopedOrLegacy(directory,scope,treeScope,plan,worldKey,playerUuid,dimension);
        if(stored==null){
            if(!claimLegacy){return null;}
            SerialRoute legacy=read(directory,plan,worldKey,playerUuid,dimension);
            if(legacy==null||legacy.recipes==null){return null;}
            Path marker=directory.resolve("serial-legacy-claim-"+key(plan,indexWorld,playerUuid,dimension)+".json");
            String owner;
            try{
                if(!Files.readAttributes(marker,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS).isRegularFile()){
                    throw new IOException("旧路线认领记录不是普通文件");
                }
                owner=string(TaskSessionStore.readValidated(marker,SerialRouteStore::verifyClaim),"owner");
            }catch(NoSuchFileException unclaimed){
                PENDING_LEGACY_CLAIMS.put(claimKey(marker),scope);
                owner=scope;
            }
            if(!scope.equals(owner)&&!oldScopeKey(treeScope,plan,indexWorld,playerUuid,dimension).equals(owner)){return null;}
            // 旧整树键不含候选。首次认领也须按当前槽刷新，不能沿用已移除的候选或改写旧档。
            SerialRoute refreshed=refreshInputCandidates(plan,legacy);
            verifyCatalysts(plan,refreshed);
            return refreshed;
        }
        ExecutionPlan previous=stored.plan;
        String previousKey=stored.key;
        SerialRoute route=stored.route;
        if(!worldKey.equals(route.worldKey)||!playerUuid.equals(route.playerUuid)||dimension!=route.dimension){
            throw new IOException("书签组路线不属于当前玩家、世界或维度");
        }
        // 预览与补料只能生成本轮内存副本。部分不可解析的树也不能覆盖完整保存基线。
        if(!plan.unavailableRecipes.isEmpty()){saveBaseline=false;}
        // 从树上总量恢复单份用量只作用于本轮内存副本，保留旧投影供配置页读取。
        if(previous.configurationOnly&&!plan.configurationOnly){saveBaseline=false;}
        if(previousKey.equals(key(plan,worldKey,playerUuid,dimension))){
            SerialRoute refreshed=refreshInputCandidates(plan,route);
            verifyCatalysts(plan,refreshed);
            if(saveBaseline&&(!scope.equals(stored.data.get("scope"))||!encode(refreshed,previousKey).equals(encode(route,previousKey)))){
                writeScoped(scopedFile(directory,scope),scope,plan,refreshed);
            }
            return refreshed;
        }
        SerialRoute inherited=inherit(previous,plan,route);
        if(saveBaseline){writeScoped(scopedFile(directory,scope),scope,plan,inherited);}
        return inherited;
    }

    /** 补料选择只能更新原书签组的链接。用当前树重绑后比较运行快照，落盘仍保留原计划和原步骤。 */
    public static synchronized void saveSupplyLinks(Path folder,ExecutionPlan plan,SerialRoute expected,
            List<SupplyLink> links,String treeScope)throws IOException {
        saveSupplyLinks(folder,Collections.singletonList(plan),Collections.singletonList(expected),
                Collections.singletonList(links),Collections.singletonList(treeScope));
    }

    /** 全部来源通过快照与链接校验后才发布。文件系统只保证单文件原子替换。 */
    public static synchronized void saveSupplyLinks(Path folder,List<ExecutionPlan> plans,List<SerialRoute> expected,
            List<List<SupplyLink>> links,List<String> treeScopes)throws IOException {
        if(plans==null||expected==null||links==null||treeScopes==null||plans.size()!=expected.size()
                ||plans.size()!=links.size()||plans.size()!=treeScopes.size()||plans.size()>SupplyLink.MAX_LINKS){
            throw new IllegalArgumentException("补料链接保存批次无效");
        }
        Set<String> seen=new HashSet<>();
        List<SupplyLinkUpdate> updates=new ArrayList<>();
        for(int i=0;i<plans.size();i++){
            if(plans.get(i)==null||expected.get(i)==null||!seen.add(treeScopes.get(i))){
                throw new IllegalArgumentException("补料链接缺少任务信息或书签组重复");
            }
            SupplyLinkUpdate update=prepareSupplyLinks(folder,plans.get(i),expected.get(i),links.get(i),treeScopes.get(i));
            if(update!=null){updates.add(update);}
        }
        int written=0;
        try{
            for(SupplyLinkUpdate update:updates){update.publish();written++;}
        }catch(IOException|RuntimeException failure){
            while(written>0){
                try{updates.get(--written).rollback();}
                catch(IOException|RuntimeException rollback){failure.addSuppressed(rollback);}
            }
            throw failure;
        }
    }

    private static SupplyLinkUpdate prepareSupplyLinks(Path folder,ExecutionPlan plan,SerialRoute expected,
            List<SupplyLink> links,String treeScope)throws IOException {
        String indexWorld=StableWorldIdentity.routeIndexWorld(folder,expected.worldKey);
        String scope=scopeKey(treeScope,indexWorld,expected.playerUuid,expected.dimension);
        StoredGroup group=readScopedOrLegacy(folder,scope,treeScope,plan,expected.worldKey,expected.playerUuid,expected.dimension);
        if(group==null){throw new IOException("原书签组没有可核实的已保存路线");}
        Map<String,Object> stored=group.data;
        ExecutionPlan previous=group.plan;
        String savedKey=group.key;
        SerialRoute saved=group.route;
        if(!expected.worldKey.equals(saved.worldKey)||!expected.playerUuid.equals(saved.playerUuid)||expected.dimension!=saved.dimension){
            throw new IOException("原书签组路线与当前世界、玩家或维度不符");
        }
        String currentKey=key(plan,expected.worldKey,expected.playerUuid,expected.dimension);
        Map<String,Object> running=encode(expected,currentKey);
        if(!savedKey.equals(currentKey)||!encode(saved,savedKey).equals(running)){
            SerialRoute current=savedKey.equals(currentKey)?refreshInputCandidates(plan,saved):inherit(previous,plan,saved);
            if(!encode(current,currentKey).equals(running)){
                throw new IOException("补料期间原路线或任务链接已变化，请重新核对");
            }
        }
        SerialRoute updated=saved.withSupplyLinks(links);
        if(!scope.equals(stored.get("scope"))||!saved.supplyLinks.equals(updated.supplyLinks)){
            Map<String,Object> record=new LinkedHashMap<>(stored);
            record.put("scope",scope);
            record.put("route",encode(updated,savedKey));
            verifyScoped(record,scope);
            return new SupplyLinkUpdate(scopedFile(folder,scope),scope,stored,record);
        }
        return null;
    }

    private static final class SupplyLinkUpdate {
        final Path target;
        final String scope;
        final Map<String,Object> before;
        Map<String,Object> after;
        SupplyLinkUpdate(Path target,String scope,Map<String,Object> before,Map<String,Object> after){
            this.target=target;this.scope=scope;this.before=before;this.after=after;
        }
        void publish()throws IOException {replace(before,after);}
        void rollback()throws IOException {
            if(scope.equals(before.get("scope"))){replace(after,before);}
            else{requireCurrent(after);Files.delete(target);}
        }
        private void replace(Map<String,Object> expected,Map<String,Object> replacement)throws IOException {
            try{
                TaskSessionStore.writeValidated(target,replacement,TaskSessionStore.MAX_BYTES,value->{
                    verifyScoped(value,scope);
                    // 临时文件已写好，原子替换前再次核实，回滚也不能覆盖之后的外部编辑。
                    try{requireCurrent(expected);}catch(IOException changed){throw new UncheckedIOException(changed);}
                    // 复读数字统一为 Long。保留这一版本，以便回滚时逐字段比较。
                    if(replacement==after){after=value;}
                });
            }catch(UncheckedIOException changed){throw changed.getCause();}
        }
        private void requireCurrent(Map<String,Object> expected)throws IOException {
            Path source=target;
            String sourceScope=string(expected,"scope");
            if(!scope.equals(sourceScope)){
                if(!Files.notExists(target,LinkOption.NOFOLLOW_LINKS)){throw new IOException("旧路线迁移期间新书签组已变化");}
                source=target.resolveSibling("serial-bookmark-group-"+sourceScope+".json");
            }
            if(!expected.equals(readGroup(source,sourceScope).data)){
                throw new IOException("书签组已被修改，未覆盖后续变更："+target);
            }
        }
    }

    public static Path write(Path directory, ExecutionPlan plan, SerialRoute route) throws IOException {
        String key = key(plan, StableWorldIdentity.routeIndexWorld(directory,route.worldKey), route.playerUuid, route.dimension);
        Path target = route.recipes==null?file(directory,key):recipeFile(directory,key);
        verifyCatalysts(plan,route);
        TaskSessionStore.writeValidated(target,encode(route,key),TaskSessionStore.MAX_BYTES,stored->{
            SerialRoute decoded=decode(stored,key);
            verifyCatalysts(plan,decoded);
        });
        return target;
    }

    public static synchronized Path write(Path directory, ExecutionPlan plan, SerialRoute route, String treeScope) throws IOException {
        if(route.recipes==null){throw new IllegalArgumentException("书签组路线缺少配方分组");}
        String indexWorld=StableWorldIdentity.routeIndexWorld(directory,route.worldKey);
        String scope=scopeKey(treeScope,indexWorld,route.playerUuid,route.dimension);
        Path target=scopedFile(directory,scope);
        Path marker=directory.resolve("serial-legacy-claim-"+key(plan,indexWorld,route.playerUuid,route.dimension)+".json");
        String claimKey=claimKey(marker);
        boolean pendingClaim=scope.equals(PENDING_LEGACY_CLAIMS.get(claimKey));
        boolean createdMarker=false;
        if(pendingClaim){
            String owner=null;
            try{
                if(!Files.readAttributes(marker,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS).isRegularFile()){
                    throw new IOException("旧路线认领记录不是普通文件");
                }
                owner=string(TaskSessionStore.readValidated(marker,SerialRouteStore::verifyClaim),"owner");
            }catch(NoSuchFileException unclaimed){
                TaskSessionStore.writeValidated(marker,data("owner",scope),1024,SerialRouteStore::verifyClaim);
                createdMarker=true;
            }
            String oldOwner=oldScopeKey(treeScope,plan,indexWorld,route.playerUuid,route.dimension);
            if(owner!=null&&!scope.equals(owner)&&!oldOwner.equals(owner)){
                throw new IOException("旧路线已由另一个书签组认领");
            }
        }
        try{
            writeScoped(target,scope,plan,route);
            if(pendingClaim){PENDING_LEGACY_CLAIMS.remove(claimKey);}
        }catch(IOException|RuntimeException failure){
            if(createdMarker){Files.deleteIfExists(marker);}
            throw failure;
        }
        return target;
    }

    private static String claimKey(Path marker){return marker.toAbsolutePath().normalize().toString();}

    private static void verifyClaim(Map<String,Object> data){
        fields(data,"owner");
        if(!string(data,"owner").matches("[0-9a-f]{64}")){throw new IllegalArgumentException("旧路线认领记录无效");}
    }

    /** 仅在新版文件不存在时查找同一书签组的唯一旧记录，损坏或无权读取均不得回退。 */
    private static StoredGroup readScopedOrLegacy(Path directory,String scope,String treeScope,ExecutionPlan plan,
            String world,String player,int dimension)throws IOException {
        try{return readGroup(scopedFile(directory,scope),scope);}
        catch(NoSuchFileException missing){return findLegacyScoped(directory,treeScope,plan,world,player,dimension);}
    }

    /** 角标只查询已登记组的当前文件，不遍历旧索引，不创建或迁移路线。 */
    public static Set<String> configuredRecipes(Path directory,String world,String player,int dimension,String treeScope)throws IOException {
        String scope=scopeKey(treeScope,StableWorldIdentity.routeIndexWorld(directory,world),player,dimension);
        StoredGroup stored;
        try{stored=readGroup(scopedFile(directory,scope),scope);}
        catch(NoSuchFileException absent){return Collections.emptySet();}
        SerialRoute route=stored.route;
        if(!world.equals(route.worldKey)||!player.equals(route.playerUuid)||dimension!=route.dimension){
            throw new IOException("书签组路线不属于当前玩家、世界或维度");
        }
        route.recipes.verify(stored.plan,route);
        return configuredRecipes(stored.plan,route);
    }

    /** 组里任一步已配置，就只给完整 NEI 树的第一个配方根显示角标。 */
    public static Set<String> configuredRecipes(ExecutionPlan plan,SerialRoute saved){
        if(plan==null||saved==null||saved.recipes==null||saved.nodes.isEmpty()){return Collections.emptySet();}
        for(SerialRecipeConfiguration.Group group:saved.recipes.groups){
            if(group.nodeIds.isEmpty()){continue;}
            for(int id:plan.treeRoots){
                ExecutionPlan.Node root=SerialRecipeConfiguration.recipe(plan,id);
                if(root!=null){return Collections.singleton(root.recipeKey);}
            }
            break;
        }
        return Collections.emptySet();
    }

    private static StoredGroup readGroup(Path source,String scope)throws IOException {
        if(!Files.readAttributes(source,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS).isRegularFile()){
            throw new IOException("书签组路线配置不是普通文件");
        }
        StoredGroup group=GROUPS.parse(source,TaskSessionStore.readBytes(source),
                bytes->TaskSessionStore.parseValidated(bytes,value->verifyScoped(value,scope)));
        if(!scope.equals(group.data.get("scope"))){throw new IOException("书签组身份不符");}
        return group;
    }

    /** 只查询传入面的退件许可，不把其它面上的身份视为本面许可。 */
    public static Set<String> readSavedCatalysts(Path directory,String player,Endpoint slot,Set<String> trees)throws IOException {
        Set<String> identities=new HashSet<>();
        readSavedCatalystReturns(directory,player,slot,trees).forEach((identity,bound)->{
            if(slot.side==bound.side){identities.add(identity);}
        });
        return Collections.unmodifiableSet(identities);
    }

    /** 同一实槽的旧件必须从原授权面取出。不导入其它树的执行许可或借还记录。 */
    public static Map<String,Endpoint> readSavedCatalystReturns(Path directory,String player,Endpoint slot,Set<String> trees)throws IOException {
        if(trees.isEmpty()||!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)){return Collections.emptyMap();}
        Map<String,Endpoint> identities=new HashMap<>();
        Set<String> missing=new HashSet<>();
        String indexWorld=StableWorldIdentity.routeIndexWorld(directory,slot.worldKey);
        for(String tree:trees){
            String scope=scopeKey(tree,indexWorld,player,slot.dimension);
            try{
                StoredGroup group=readGroup(scopedFile(directory,scope),scope);
                collectCatalysts(group.plan,group.route,player,slot,identities);
            }catch(NoSuchFileException absent){missing.add(tree);}
            catch(IOException unreadable){
                // 当前文件损坏或无权读取时，不得回退到旧版许可。
            }
        }
        if(!missing.isEmpty()){
            Map<String,Map<String,Endpoint>> legacy=new HashMap<>();
            // 旧键包含根产物。相同根集合只为缺失的组计算一次归属，按本次查询释放。
            Map<List<String>,Map<String,String>> owners=new LinkedHashMap<>();
            visitLegacyScoped(directory,null,(candidate,group)->{
                ExecutionPlan plan=group.plan;
                SerialRoute route=group.route;
                if(!slot.worldKey.equals(route.worldKey)||!player.equals(route.playerUuid)||slot.dimension!=route.dimension){return;}
                List<String> roots=oldRoots(plan);
                Map<String,String> byKey=owners.get(roots);
                if(byKey==null){
                    if((owners.size()+1L)*missing.size()>16384){owners.clear();}
                    byKey=new HashMap<>();
                    for(String tree:missing){byKey.put(oldScopeKey(tree,roots,indexWorld,player,slot.dimension),tree);}
                    owners.put(roots,byKey);
                }
                String tree=byKey.get(candidate);
                if(tree==null){return;}
                if(legacy.containsKey(tree)){legacy.put(tree,Collections.emptyMap());return;}
                Map<String,Endpoint> found=new HashMap<>();
                collectCatalysts(plan,route,player,slot,found);
                legacy.put(tree,found);
            });
            for(Map<String,Endpoint> found:legacy.values()){
                found.forEach((id,bound)->recordCatalyst(identities,slot,id,bound));
            }
        }
        return Collections.unmodifiableMap(identities);
    }

    private static void recordCatalyst(Map<String,Endpoint> identities,Endpoint slot,String identity,Endpoint bound){
        identities.merge(identity,bound,(a,b)->a.side==slot.side||b.side!=slot.side&&a.side<b.side?a:b);
    }

    private static void collectCatalysts(ExecutionPlan plan,SerialRoute route,String player,Endpoint slot,Map<String,Endpoint> identities){
        if(!route.playerUuid.equals(player)||!route.worldKey.equals(slot.worldKey)||route.dimension!=slot.dimension){return;}
        for(CatalystRouteBindings.Binding binding:route.catalystBindings){
            if(plan.unavailableRecipes.containsKey(binding.recipeNodeId)){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,binding.recipeNodeId);
            for(Map.Entry<String,Endpoint> entry:binding.catalystSlots.entrySet()){
                Endpoint bound=entry.getValue();
                if(slot.sameInventorySlot(bound)){
                    for(String id:recipe.verifiedCatalystAlternatives.getOrDefault(entry.getKey(),Collections.singletonList(entry.getKey()))){
                        recordCatalyst(identities,slot,id,bound);
                    }
                }
            }
        }
    }

    /** 旧文件名包含根产物。用文件里的旧树和当前 UUID 反算归属，禁止按相似树认领。 */
    private static StoredGroup findLegacyScoped(Path directory,String treeScope,ExecutionPlan plan,String world,
            String player,int dimension)throws IOException {
        List<StoredGroup> matches=new ArrayList<>(1);
        String indexWorld=StableWorldIdentity.routeIndexWorld(directory,world);
        visitLegacyScoped(directory,oldScopeKey(treeScope,plan,indexWorld,player,dimension),(candidate,stored)->{
            SerialRoute route=stored.route;
            if(!world.equals(route.worldKey)||!player.equals(route.playerUuid)||dimension!=route.dimension
                    ||!candidate.equals(oldScopeKey(treeScope,stored.plan,indexWorld,player,dimension))){return;}
            if(!matches.isEmpty()){throw new IOException("同一书签组发现多个旧路线配置，无法确认当前绑定");}
            matches.add(stored);
        });
        return matches.isEmpty()?null:matches.get(0);
    }

    private interface LegacyVisitor {
        void accept(String candidate,StoredGroup group)throws IOException;
    }

    /** 一次读取每个旧文件，避免为各个未升级的书签组重复解析整个目录。 */
    private static void visitLegacyScoped(Path directory,String exact,LegacyVisitor visitor)throws IOException {
        String prefix="serial-bookmark-group-";
        // 旧版必须查完整个目录才能排除多重归属。限制累计读取量，不能截断后认领。
        long remaining=256L*1024*1024;
        try(DirectoryStream<Path> files=Files.newDirectoryStream(directory,prefix+"*.json")){
            for(Path path:files){
                String name=path.getFileName().toString();
                String candidate=name.substring(prefix.length(),name.length()-5);
                if(!candidate.matches("[0-9a-f]{64}")){continue;}
                if(Thread.currentThread().isInterrupted()){throw new IOException("旧书签组配置核验已中断");}
                StoredGroup group;
                try{
                    long size=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS).size();
                    remaining-=Math.max(1024L,Math.min(size,TaskSessionStore.MAX_BYTES));
                    if(remaining<0){throw new IOException("旧书签组配置累计读取超过安全预算，无法确认唯一归属");}
                    group=readGroup(path,candidate);
                }catch(IOException|IllegalArgumentException unreadable){
                    if(remaining<0||candidate.equals(exact)){throw unreadable;}
                    continue;
                }
                visitor.accept(candidate,group);
            }
        }catch(NoSuchFileException missing){
            // 尚未保存过配置。
        }
    }

    private static void writeScoped(Path target,String scope,ExecutionPlan plan,SerialRoute route)throws IOException {
        String key=key(plan,route.worldKey,route.playerUuid,route.dimension);
        TaskSessionStore.writeValidated(target,data("schema",1,"scope",scope,"plan",plan.toData(),"route",encode(route,key)),
                TaskSessionStore.MAX_BYTES,stored->verifyScoped(stored,scope));
    }

    private static StoredGroup verifyScoped(Map<String,Object> data,String scope){
        fields(data,"schema","scope","plan","route");
        if(number(data,"schema")!=1||!scope.equals(data.get("scope"))){throw new IllegalArgumentException("书签组路线配置格式或身份不符");}
        ExecutionPlan plan=ExecutionPlan.fromData(map(data.get("plan")));
        Map<String,Object> encoded=map(data.get("route"));
        String savedKey=key(plan,string(encoded,"worldKey"),string(encoded,"playerUuid"),integer(encoded,"dimension"));
        SerialRoute route=decode(encoded,savedKey);
        if(route.recipes==null){throw new IllegalArgumentException("书签组路线缺少配方分组");}
        verifyCatalysts(plan,route);
        return new StoredGroup(data,plan,route,savedKey);
    }

    /** 同轮预检与真正启动之间重新读取的完整路线必须相同。 */
    public static boolean sameRoute(SerialRoute expected,SerialRoute observed){
        return expected!=null&&observed!=null&&encode(expected,"compare").equals(encode(observed,"compare"));
    }
    private static Map<String,Object> encode(SerialRoute route,String key){
        List<Object> nodes = new ArrayList<Object>();
        if(!route.supplyLinks.isEmpty()&&route.recipes==null){throw new IllegalArgumentException("任务链接缺少配方分组");}
        int schema = !route.supplyLinks.isEmpty()?10:route.recipes!=null&&!route.recipes.slotCandidates.isEmpty()?9:
                route.catalystBindings.stream().anyMatch(CatalystRouteBindings.Binding::independent)?8:
                route.recipes!=null?7:route.nodes.stream().anyMatch(node->node.kind.catalyst())?6:
                !route.catalystBindings.isEmpty()?5:route.nodes.stream().anyMatch(node -> node.kind.craft()) ? 4
                : route.nodes.stream().anyMatch(node -> node.kind.collection()) ? 3
                : route.nodes.stream().anyMatch(node -> node.kind.circuit()) ? 2 : 1;
        for (SerialRoute.Node node : route.nodes) {
            Map<String,Object> encoded=new LinkedHashMap<>(data("id", node.id, "kind", node.kind.name(), "identity", node.identity, "amount", node.amount,
                    "item", node.item == null ? null : node.item.toData(), "fluid", node.fluid == null ? null : node.fluid.toData()));
            if(schema>=3){encoded.put("collection",collectionData(node.collection));}nodes.add(encoded);
        }
        // 仅含新节点的路线升级文件版本，旧路线继续按原格式读取。
        Map<String, Object> value = data("schema", schema, "key", key, "worldKey", route.worldKey,
                "playerUuid", route.playerUuid, "dimension", route.dimension, "nodes", nodes,
                "receiver", route.receiver == null ? null : route.receiver.toData(), "receivingSlots", route.receivingSlots);
        if(schema>=5){
            value=new LinkedHashMap<>(value);
            List<Object> catalysts=new ArrayList<>();
            for(CatalystRouteBindings.Binding binding:route.catalystBindings){
                Map<String,Object> row=new LinkedHashMap<>(binding.toData());
                if(schema==5){row.remove("setup");}
                catalysts.add(row);
            }
            value.put("catalysts",catalysts);
        }
        if(route.recipes!=null){
            List<Object> groups=new ArrayList<>();
            for(SerialRecipeConfiguration.Group group:route.recipes.groups){
                Map<String,Object> capacities=new LinkedHashMap<>();group.capacities.forEach((name,capacity)->capacities.put(name,capacity.toData()));
                groups.add(data("recipeNodeId",group.recipeNodeId,"recipeKey",group.recipeKey,"nodes",group.nodeIds,"capacities",capacities,
                        "itemOutputs",group.itemOutputs,"fluidOutputs",group.fluidOutputs));
            }
            value=new LinkedHashMap<>(value);value.put("recipes",groups);
            if(schema>=9){
                List<Object> slots=new ArrayList<>();
                for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){slots.add(slot.toData());}
                value.put("slotCandidates",slots);
            }
            if(schema>=10){
                List<Object> links=new ArrayList<>();
                for(SupplyLink link:route.supplyLinks){
                    links.add(data("fluid",link.fluid,"material",link.material,"output",link.output,
                            "treeScope",link.treeScope,"recipeKey",link.recipeKey));
                }
                value.put("supplyLinks",links);
            }
        }
        return value;
    }

    private static SerialRoute inherit(ExecutionPlan previous,ExecutionPlan current,SerialRoute base){
        boolean projected=previous.configurationOnly||current.configurationOnly;
        Map<Integer,String> oldSignatures=recipeSignatures(previous,projected);
        Map<Integer,String> newSignatures=recipeSignatures(current,projected);
        Map<Integer,Integer> mapping=matchUnique(oldSignatures,newSignatures);
        // 相同配方的多个实例只在完整上游消费路径可唯一对应时继承。
        matchUnique(branchSignatures(previous,oldSignatures),branchSignatures(current,newSignatures))
                .forEach(mapping::putIfAbsent);
        Map<String,Integer> retainedNodes=new HashMap<>();
        Map<String,SerialRoute.Node> configuredNodes=new HashMap<>();
        base.nodes.forEach(node->configuredNodes.put(node.id,node));
        Map<Integer,Integer> retainedRecipes=new HashMap<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        Set<String> projectedOutputs=new HashSet<>();
        for(SerialRecipeConfiguration.Group group:base.recipes.groups){
            Integer recipeId=mapping.get(group.recipeNodeId);
            if(recipeId==null||!compatibleRecipe(previous,current,group.recipeNodeId,recipeId)
                    ||group.nodeIds.stream().map(configuredNodes::get).anyMatch(node->
                    node.kind.craft()&&!Integer.valueOf(group.recipeNodeId).equals(node.craftRecipeNodeId()))){continue;}
            retainedRecipes.put(group.recipeNodeId,recipeId);
            groups.add(new SerialRecipeConfiguration.Group(recipeId,group.recipeKey,group.nodeIds,
                    group.capacities,group.itemOutputs,group.fluidOutputs));
            for(String id:group.nodeIds){
                retainedNodes.put(id,recipeId);
                SerialRoute.Node node=configuredNodes.get(id);
                if(previous.configurationOnly&&!current.configurationOnly&&node.identity!=null
                        &&!node.kind.input()&&!node.kind.craft()&&node.amount==SerialRecipeConfiguration.output(group,
                                SerialRecipeConfiguration.recipe(previous,group.recipeNodeId),node.identity,node.kind.fluid())){
                    projectedOutputs.add(id);
                }
            }
        }
        List<SerialRoute.Node> nodes=new ArrayList<>();
        for(SerialRoute.Node node:base.nodes){
            Integer recipeId=retainedNodes.get(node.id);
            if(recipeId==null){continue;}
            nodes.add(node.craftRecipeNodeId()==null?node:SerialRoute.Node.craft(node.id,recipeId,node.amount,node.item));
        }
        List<SerialRecipeConfiguration.SlotCandidates> slotCandidates=new ArrayList<>();
        for(SerialRecipeConfiguration.SlotCandidates slot:base.recipes.slotCandidates){
            Integer recipeId=retainedRecipes.get(slot.recipeNodeId);
            if(recipeId!=null&&retainedNodes.get(slot.routeNodeId)!=null){
                slotCandidates.add(new SerialRecipeConfiguration.SlotCandidates(recipeId,slot.routeNodeId,
                        slot.input,slot.fluid,slot.item,slot.fluidAddress,slot.candidates));
            }
        }
        List<CatalystRouteBindings.Binding> bindings=new ArrayList<>();
        for(CatalystRouteBindings.Binding binding:base.catalystBindings){
            Integer recipeId=retainedRecipes.get(binding.recipeNodeId);
            if(recipeId==null){continue;}
            bindings.add(binding.independent()?CatalystRouteBindings.Binding.forSlots(recipeId,binding.recipeKey,binding.catalystSlots,binding.setup)
                    :new CatalystRouteBindings.Binding(recipeId,binding.recipeKey,binding.catalystSlots,binding.inputs,binding.collection,binding.setup));
        }
        SerialRoute result=base.withNodes(nodes).withRecipes(new SerialRecipeConfiguration(groups,slotCandidates))
                .withCatalystBindings(bindings);
        result=refreshInputCandidates(current,result,projectedOutputs);
        result=inheritNewIdenticalGroups(current,result);
        verifyCatalysts(current,result);
        return result;
    }

    /**
     * 树新增同配方节点时，沿用当前树中已唯一恢复的同配方配置。
     * 只有一个非空来源、输入向量完全一致且目标节点没有现有配置时才复制。
     * 主动清空、链接和多个来源不会被自动选择。
     */
    private static SerialRoute inheritNewIdenticalGroups(ExecutionPlan plan,SerialRoute route){
        if(route.recipes==null||route.recipes.groups.isEmpty()){return route;}
        Map<Integer,SerialRecipeConfiguration.Group> groupsById=new HashMap<>();
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){groupsById.put(group.recipeNodeId,group);}
        Map<String,List<Integer>> sourcesByRecipe=new HashMap<>();
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){
            if(!group.nodeIds.isEmpty()){
                sourcesByRecipe.computeIfAbsent(group.recipeKey,ignored->new ArrayList<>()).add(group.recipeNodeId);
            }
        }
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>(route.recipes.groups);
        List<SerialRecipeConfiguration.SlotCandidates> candidates=new ArrayList<>(route.recipes.slotCandidates);
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        List<CatalystRouteBindings.Binding> catalystBindings=new ArrayList<>(route.catalystBindings);
        boolean changed=false;
        for(ExecutionPlan.Step step:plan.treeSteps){
            int targetId=step.node.id;
            if(groupsById.containsKey(targetId)){continue;}
            List<Integer> sources=sourcesByRecipe.getOrDefault(step.node.recipeKey,Collections.emptyList());
            if(sources.size()!=1){continue;}
            int sourceId=sources.get(0);
            ExecutionPlan.Node sourceRecipe=SerialRecipeConfiguration.recipe(plan,sourceId);
            if(sourceRecipe==null||!compatibleNodeShape(sourceRecipe,step.node)){continue;}
            if(hasSupplyLink(route,step.node)){continue;}
            SerialRecipeConfiguration.Group source=groupsById.get(sourceId);
            Map<String,String> remap=new LinkedHashMap<>();
            List<String> targetNodeIds=new ArrayList<>();
            List<SerialRoute.Node> copiedNodes=new ArrayList<>();
            for(String sourceNodeId:source.nodeIds){
                String targetNodeId;
                int marker=sourceNodeId.lastIndexOf("~slot");
                if(marker>0&&sourceNodeId.substring(marker+5).matches("[1-9][0-9]{0,2}")){
                    String head=sourceNodeId.substring(0,marker);
                    String mappedHead=remap.get(head);
                    if(mappedHead==null){mappedHead=stableInheritedId(targetId,head);remap.put(head,mappedHead);}
                    targetNodeId=mappedHead+sourceNodeId.substring(marker);
                }else{
                    targetNodeId=stableInheritedId(targetId,sourceNodeId);
                }
                remap.put(sourceNodeId,targetNodeId);targetNodeIds.add(targetNodeId);
                SerialRoute.Node original=null;
                for(SerialRoute.Node node:nodes){if(node.id.equals(sourceNodeId)){original=node;break;}}
                if(original==null){targetNodeIds.clear();copiedNodes.clear();break;}
                copiedNodes.add(copyNode(original,targetNodeId,targetId));
            }
            if(targetNodeIds.isEmpty()&& !source.nodeIds.isEmpty()){continue;}
            nodes.addAll(copiedNodes);
            groups.add(new SerialRecipeConfiguration.Group(targetId,step.node.recipeKey,targetNodeIds,
                    source.capacities,source.itemOutputs,source.fluidOutputs));
            for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
                if(slot.recipeNodeId==sourceId){
                    candidates.add(new SerialRecipeConfiguration.SlotCandidates(targetId,remap.get(slot.routeNodeId),
                            slot.input,slot.fluid,slot.item,slot.fluidAddress,slot.candidates));
                }
            }
            for(CatalystRouteBindings.Binding binding:route.catalystBindings){
                if(binding.recipeNodeId!=sourceId){continue;}
                Map<String,TaskConfiguration.Endpoint> slots=new LinkedHashMap<>(binding.catalystSlots);
                if(binding.independent()){
                    catalystBindings.add(CatalystRouteBindings.Binding.forSlots(targetId,step.node.recipeKey,slots,remap.get(binding.setup)));
                }else{
                    List<String> inputs=new ArrayList<>();
                    for(String id:binding.inputs){inputs.add(remap.get(id));}
                    catalystBindings.add(new CatalystRouteBindings.Binding(targetId,step.node.recipeKey,slots,inputs,
                            remap.get(binding.collection),binding.setup==null?null:remap.get(binding.setup)));
                }
            }
            groupsById.put(targetId,groups.get(groups.size()-1));
            changed=true;
        }
        if(!changed){return route;}
        return route.withNodes(nodes).withRecipes(new SerialRecipeConfiguration(groups,candidates))
                .withCatalystBindings(catalystBindings);
    }

    private static boolean compatibleNodeShape(ExecutionPlan.Node source,ExecutionPlan.Node target){
        return source.recipeKey.equals(target.recipeKey)
                &&source.output.equals(target.output)
                &&source.outputKind==target.outputKind
                &&source.inputsPerRun.equals(target.inputsPerRun)
                &&source.fluidInputsMbPerRun.equals(target.fluidInputsMbPerRun)
                &&source.catalysts.equals(target.catalysts)
                &&source.verifiedItemAlternatives.equals(target.verifiedItemAlternatives)
                &&source.verifiedAlternativeAmounts.equals(target.verifiedAlternativeAmounts)
                &&source.verifiedFluidAlternatives.equals(target.verifiedFluidAlternatives)
                &&source.verifiedFluidAlternativeAmounts.equals(target.verifiedFluidAlternativeAmounts)
                &&source.verifiedCatalystAlternatives.equals(target.verifiedCatalystAlternatives)
                &&source.verifiedOutputAlternatives.equals(target.verifiedOutputAlternatives);
    }

    private static boolean hasSupplyLink(SerialRoute route,ExecutionPlan.Node node){
        for(SupplyLink link:route.supplyLinks){
            if(link.recipeKey.equals(node.recipeKey)
                    &&(node.inputsPerRun.containsKey(link.output)||node.fluidInputsMbPerRun.containsKey(link.output))){return true;}
        }
        return false;
    }

    private static SerialRoute.Node copyNode(SerialRoute.Node node,String id,int recipeId){
        if(node.kind.collection()){return SerialRoute.Node.collection(id,node.collection);}
        if(node.kind.craft()){return SerialRoute.Node.craft(id,recipeId,node.amount,node.item);}
        return new SerialRoute.Node(id,node.kind,node.identity,node.amount,node.item,node.fluid);
    }

    private static String stableInheritedId(int targetRecipeId,String sourceNodeId){
        return UUID.nameUUIDFromBytes(("serial-inherit-v1|"+targetRecipeId+"|"+sourceNodeId)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** 先按配方、产物和消费路径找到唯一位置，再核同槽候选。投影含分支总量，余产抵扣时可缺项。 */
    private static boolean compatibleRecipe(ExecutionPlan previous,ExecutionPlan current,int oldId,int currentId){
        ExecutionPlan.Node old=SerialRecipeConfiguration.recipe(previous,oldId),now=SerialRecipeConfiguration.recipe(current,currentId);
        if(current.unavailableRecipes.containsKey(currentId)){return oldId==currentId&&old.dependencies.equals(now.dependencies);}
        if(!old.outputItemsPerRun.isEmpty()&&!old.outputItemsPerRun.equals(now.outputItemsPerRun)
                ||!old.outputFluidsMbPerRun.isEmpty()&&!old.outputFluidsMbPerRun.equals(now.outputFluidsMbPerRun)){
            return false;
        }
        return compatibleInputs(old,now,false,previous.configurationOnly,current.configurationOnly)
                &&compatibleInputs(old,now,true,previous.configurationOnly,current.configurationOnly);
    }

    private static boolean compatibleInputs(ExecutionPlan.Node old,ExecutionPlan.Node now,boolean fluid,
            boolean oldProjection,boolean newProjection){
        Map<String,Long> before=fluid?old.fluidInputsMbPerRun:old.inputsPerRun;
        Map<String,Long> after=fluid?now.fluidInputsMbPerRun:now.inputsPerRun;
        Map<String,List<String>> candidates=fluid?now.verifiedFluidAlternatives:now.verifiedItemAlternatives;
        Set<String> used=new HashSet<>();
        for(Map.Entry<String,Long> entry:before.entrySet()){
            String identity=entry.getKey();
            String bound=selectedInput(identity,after,candidates);
            if(bound==null){
                // 仅展示树可能因库存抵扣缺项，不能拿未知材料推断另一输入。
                if(newProjection&&!after.containsKey(identity)){continue;}
                return false;
            }
            if(!used.add(bound)){return false;}
            if(!oldProjection&&!newProjection&&entry.getValue()!=(fluid?now.alternativeFluidAmount(bound,identity)
                    :now.alternativeItemAmount(bound,identity))){return false;}
        }
        return oldProjection&&!newProjection||used.size()==after.size();
    }

    private static String selectedInput(String identity,Map<String,Long> amounts,Map<String,List<String>> alternatives){
        if(amounts.containsKey(identity)){return identity;}
        String selected=null;
        for(Map.Entry<String,List<String>> entry:alternatives.entrySet()){
            if(!entry.getValue().contains(identity)){continue;}
            if(selected!=null){return null;}
            selected=entry.getKey();
        }
        return selected;
    }

    /** 旧输入数量一律按当前树重算。输出保留原有检测语义，只有已核实的投影产率占位需更新。 */
    private static SerialRoute currentAmounts(ExecutionPlan plan,SerialRoute saved,Set<String> projectedOutputs){
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        Map<String,SerialRoute.Node> nodes=new HashMap<>();
        for(SerialRoute.Node node:saved.nodes){nodes.put(node.id,node);}
        for(SerialRecipeConfiguration.Group group:saved.recipes.groups){
            if(plan.unavailableRecipes.containsKey(group.recipeNodeId)){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            groups.add(group);
            for(String id:group.nodeIds){
                SerialRoute.Node node=nodes.get(id);
                if(!node.kind.input()||node.identity==null){continue;}
                boolean fluid=node.kind.fluid();
                String bound=selectedInput(node.identity,fluid?recipe.fluidInputsMbPerRun:recipe.inputsPerRun,
                        fluid?recipe.verifiedFluidAlternatives:recipe.verifiedItemAlternatives);
                if(bound!=null&&!bound.equals(node.identity)){
                    nodes.put(id,new SerialRoute.Node(id,node.kind,bound,node.amount,node.item,node.fluid));
                }
            }
        }
        List<SerialRoute.Node> result=new ArrayList<>();
        for(SerialRoute.Node node:saved.nodes){result.add(nodes.get(node.id));}
        SerialRoute selected=saved.withNodes(result).withRecipes(new SerialRecipeConfiguration(groups));
        List<SerialRoute.Node> verified=SerialRecipeConfiguration.normalize(plan,selected).nodes;
        for(int i=0;i<result.size();i++){
            SerialRoute.Node node=result.get(i),replacement=verified.get(i);
            if(node.kind.input()||projectedOutputs.contains(node.id)&&replacement.amount>0){
                result.set(i,replacement);
            }
        }
        return saved.withNodes(result);
    }

    /** 只保留当前捕获的同槽候选，旧端点、配方分组和其它授权保持原样。 */
    private static SerialRoute refreshInputCandidates(ExecutionPlan plan,SerialRoute route){
        return refreshInputCandidates(plan,route,Collections.emptySet());
    }

    private static SerialRoute refreshInputCandidates(ExecutionPlan plan,SerialRoute route,Set<String> projectedOutputs){
        if(route.recipes==null){return route;}
        route=currentAmounts(plan,route,projectedOutputs);
        Map<String,SerialRoute.Node> nodes=new HashMap<>();
        for(SerialRoute.Node node:route.nodes){nodes.put(node.id,node);}
        Set<Integer> splitInputs=new HashSet<>();
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){
            if(plan.unavailableRecipes.containsKey(group.recipeNodeId)){continue;}
            Set<String> materials=new HashSet<>();
            for(String id:group.nodeIds){
                SerialRoute.Node node=nodes.get(id);
                if(node.kind.input()&&node.identity!=null&&!materials.add(node.kind+":"+node.identity)){
                    splitInputs.add(group.recipeNodeId);break;
                }
            }
        }
        Set<String> explicitInputs=new HashSet<>();
        List<SerialRecipeConfiguration.SlotCandidates> refreshed=new ArrayList<>();
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(!slot.input||plan.unavailableRecipes.containsKey(slot.recipeNodeId)){refreshed.add(slot);continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,slot.recipeNodeId);
            SerialRoute.Node input=nodes.get(slot.routeNodeId);
            if(recipe==null||input==null){continue;}
            String hint=slot.candidates.isEmpty()?input.identity:slot.candidates.get(0).identity;
            CandidateFamily family=candidateFamily(recipe,input,hint);
            if(family==null){throw new IllegalArgumentException("已保存的输入槽不属于当前 NEI 配方候选");}
            SerialRecipeConfiguration.SlotCandidates current=refreshInputCandidate(family,input,slot);
            if(splitInputs.contains(slot.recipeNodeId)&&!sameInputs(slot,current)){splitInputs.remove(slot.recipeNodeId);}
            refreshed.add(current);
            explicitInputs.add(input.id);
            // 书签首选可能与上游产物不同。路线与容量仍绑定上游身份，只按候选顺序分配现货。
            if(!family.bound.equals(input.identity)){
                nodes.put(input.id,new SerialRoute.Node(input.id,input.kind,family.bound,family.amount(family.bound),input.item,input.fluid));
            }
        }
        // 相同材料的多个端点共用一份原生需求。仅当旧逐槽表与当前候选完全相同，才交给整批容量分配。
        refreshed.removeIf(slot->slot.input&&splitInputs.contains(slot.recipeNodeId));
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            if(recipe==null||plan.unavailableRecipes.containsKey(recipe.id)||splitInputs.contains(recipe.id)){continue;}
            refreshed.addAll(automaticInputSlots(recipe,group,nodes,explicitInputs));
        }
        List<SerialRoute.Node> reboundNodes=new ArrayList<>();
        for(SerialRoute.Node node:route.nodes){reboundNodes.add(nodes.get(node.id));}
        return route.withNodes(reboundNodes).withRecipes(route.recipes.withSlotCandidates(refreshed));
    }

    private static boolean sameInputs(SerialRecipeConfiguration.SlotCandidates old,SerialRecipeConfiguration.SlotCandidates current){
        if(old.candidates.size()!=current.candidates.size()){return false;}
        for(SerialRecipeConfiguration.Candidate prior:old.candidates){
            if(!prior.consumed||current.candidates.stream().noneMatch(value->
                    value.identity.equals(prior.identity)&&value.amount==prior.amount)){return false;}
        }
        return true;
    }

    /** 仅在执行端能冻结逐槽批次时补全绑定。其余旧路线仍走原容量与候选分配，显式绑定由调用方保留。 */
    private static List<SerialRecipeConfiguration.SlotCandidates> automaticInputSlots(ExecutionPlan.Node recipe,
            SerialRecipeConfiguration.Group group,Map<String,SerialRoute.Node> nodes,Set<String> explicitInputs){
        if(recipe.verifiedItemAlternatives.isEmpty()&&Collections.disjoint(group.nodeIds,explicitInputs)
                ||recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||recipe.verifiedOutputAlternatives.size()!=1
                ||recipe.verifiedChanceOutput||!recipe.returnsPerRun.isEmpty()||!recipe.fluidInputsMbPerRun.isEmpty()
                ||!recipe.catalysts.isEmpty()){return Collections.emptyList();}
        List<SerialRecipeConfiguration.SlotCandidates> slots=new ArrayList<>();
        Set<String> materials=new HashSet<>(),endpoints=new HashSet<>();
        for(String nodeId:group.nodeIds){
            SerialRoute.Node input=nodes.get(nodeId);
            if(input==null||input.kind.craft()||input.kind==SerialRoute.Kind.FLUID_INPUT){return Collections.emptyList();}
            if(!input.kind.input()){continue;}
            if(!input.ready()||!Long.valueOf(input.amount).equals(recipe.inputsPerRun.get(input.identity))
                    ||!materials.add(input.identity)||!endpoints.add(input.item.physicalSlotId())){
                return Collections.emptyList();
            }
            if(explicitInputs.contains(input.id)){continue;}
            if(recipe.verifiedItemAlternatives.getOrDefault(input.identity,Collections.emptyList()).size()>MAX_SAVED_SLOT_CANDIDATES){
                return Collections.emptyList();
            }
            CandidateFamily family=family(input.identity,recipe,false,recipe.inputsPerRun,recipe.verifiedItemAlternatives);
            slots.add(refreshInputCandidate(family,input,null));
        }
        return materials.equals(recipe.inputsPerRun.keySet())?slots:Collections.emptyList();
    }

    private static SerialRecipeConfiguration.SlotCandidates refreshInputCandidate(CandidateFamily family,
            SerialRoute.Node input,SerialRecipeConfiguration.SlotCandidates previous){
        List<String> ordered=new ArrayList<>(family.identities);
        if(previous!=null&&ordered.size()>MAX_SAVED_SLOT_CANDIDATES){
            // 大候选集不可截断，也不能丢掉已配置的物理槽限制后走另一条分配路径。
            Set<String> saved=new HashSet<>();
            for(SerialRecipeConfiguration.Candidate candidate:previous.candidates){
                if(candidate.consumed){saved.add(candidate.identity);}
            }
            ordered.retainAll(saved);
            if(!ordered.contains(family.bound)){throw new IllegalArgumentException("已保存的输入槽缺少当前 NEI 首选身份");}
        }
        List<SerialRecipeConfiguration.Candidate> candidates=new ArrayList<>();
        for(String identity:ordered){
            long amount=family.amount(identity);
            candidates.add(new SerialRecipeConfiguration.Candidate(input.kind.fluid(),identity,amount,"NEI",true));
        }
        return new SerialRecipeConfiguration.SlotCandidates(family.recipe.id,input.id,true,input.kind.fluid(),input.item,input.fluid,candidates);
    }

    private static final class CandidateFamily {
        final String bound;
        final ExecutionPlan.Node recipe;
        final boolean fluid;
        final List<String> identities;
        CandidateFamily(String bound,ExecutionPlan.Node recipe,boolean fluid,List<String> identities){
            this.bound=bound;this.recipe=recipe;this.fluid=fluid;this.identities=identities;
        }
        long amount(String identity){
            if(fluid){return recipe.verifiedFluidAlternativeAmounts.getOrDefault(bound,Collections.emptyMap())
                    .getOrDefault(identity,recipe.fluidInputsMbPerRun.get(bound));}
            return recipe.verifiedAlternativeAmounts.getOrDefault(bound,Collections.emptyMap())
                    .getOrDefault(identity,recipe.inputsPerRun.get(bound));
        }
    }

    private static CandidateFamily candidateFamily(ExecutionPlan.Node recipe,SerialRoute.Node input,String hint){
        if(input==null||!input.kind.input()){return null;}
        boolean fluid=input.kind.fluid();
        Map<String,Long> amounts=fluid?recipe.fluidInputsMbPerRun:recipe.inputsPerRun;
        Map<String,List<String>> alternatives=fluid?recipe.verifiedFluidAlternatives:recipe.verifiedItemAlternatives;
        Set<String> exact=new java.util.LinkedHashSet<>();
        if(input.identity!=null&&amounts.containsKey(input.identity)){exact.add(input.identity);}
        if(hint!=null&&amounts.containsKey(hint)){exact.add(hint);}
        if(exact.size()>1){
            if(input.identity!=null&&exact.contains(input.identity)){exact.retainAll(Collections.singleton(input.identity));}
        }
        if(exact.size()==1){return family(exact.iterator().next(),recipe,fluid,amounts,alternatives);}
        Set<String> matches=new java.util.LinkedHashSet<>();
        for(Map.Entry<String,List<String>> entry:alternatives.entrySet()){
            if(input.identity!=null&&entry.getValue().contains(input.identity)
                    ||hint!=null&&(entry.getKey().equals(hint)||entry.getValue().contains(hint))){matches.add(entry.getKey());}
        }
        if(matches.size()!=1){return null;}
        return family(matches.iterator().next(),recipe,fluid,amounts,alternatives);
    }

    private static CandidateFamily family(String bound,ExecutionPlan.Node recipe,boolean fluid,
            Map<String,Long> amounts,Map<String,List<String>> alternatives){
        List<String> identities=alternatives.get(bound);
        if(identities==null){identities=Collections.singletonList(bound);}
        if(identities.isEmpty()||!identities.contains(bound)){throw new IllegalArgumentException("当前 NEI 输入候选缺少绑定身份");}
        for(String identity:identities){
            Long amount=fluid?recipe.verifiedFluidAlternativeAmounts.getOrDefault(bound,Collections.emptyMap()).getOrDefault(identity,amounts.get(bound))
                    :recipe.verifiedAlternativeAmounts.getOrDefault(bound,Collections.emptyMap()).getOrDefault(identity,amounts.get(bound));
            if(amount==null||amount<1||amount>Integer.MAX_VALUE){throw new IllegalArgumentException("当前 NEI 输入候选原生数量无效");}
        }
        return new CandidateFamily(bound,recipe,fluid,identities);
    }

    private static Map<Integer,String> recipeSignatures(ExecutionPlan plan,boolean projected){
        Map<Integer,String> result=new HashMap<>();
        for(Object entry:(List<?>)plan.toData().get("nodes")){
            Map<String,Object> node=configurationNode(entry);
            int id=integer(node,"id");
            node.remove("id");
            node.remove("dependencies");
            // 选择可变，不作为区分两个同配方分支的依据，避免切换后端点互串。
            node.remove("inputs");
            node.remove("fluidInputsMb");
            if(projected){
                node.keySet().retainAll(java.util.Arrays.asList("recipeKey","output","outputKind","catalysts"));
            }
            result.put(id,digest(node));
        }
        return result;
    }

    private static Map<Integer,String> branchSignatures(ExecutionPlan plan,Map<Integer,String> signatures){
        Map<Integer,List<String>> parents=new HashMap<>();
        Map<Integer,String> result=new HashMap<>();
        for(int index=plan.treeSteps.size()-1;index>=0;index--){
            ExecutionPlan.Node node=plan.treeSteps.get(index).node;
            List<String> ancestors=parents.getOrDefault(node.id,Collections.emptyList());
            Collections.sort(ancestors);
            String branch=digest(data("recipe",signatures.get(node.id),"parents",ancestors,"root",plan.treeRoots.contains(node.id)));
            result.put(node.id,branch);
            for(Integer dependency:node.dependencies){
                parents.computeIfAbsent(dependency,ignored->new ArrayList<>()).add(branch);
            }
        }
        return result;
    }

    private static Map<Integer,Integer> matchUnique(Map<Integer,String> oldSignatures,Map<Integer,String> newSignatures){
        Map<String,Integer> oldIds=uniqueIds(oldSignatures),newIds=uniqueIds(newSignatures);
        Map<Integer,Integer> matches=new HashMap<>();
        oldIds.forEach((signature,oldId)->{
            Integer newId=newIds.get(signature);
            if(oldId>=0&&newId!=null&&newId>=0){matches.put(oldId,newId);}
        });
        return matches;
    }

    private static Map<String,Integer> uniqueIds(Map<Integer,String> signatures){
        Map<String,Integer> result=new HashMap<>();
        signatures.forEach((id,signature)->result.merge(signature,id,(first,second)->-1));
        return result;
    }

    private static SerialRoute decode(Map<String, Object> value, String key) {
        long schema=number(value,"schema");
        if(schema==10){fields(value,"schema","key","worldKey","playerUuid","dimension","nodes","receiver","receivingSlots","catalysts","recipes","slotCandidates","supplyLinks");}
        else if(schema==9){fields(value,"schema","key","worldKey","playerUuid","dimension","nodes","receiver","receivingSlots","catalysts","recipes","slotCandidates");}
        else if(schema>=7){fields(value,"schema","key","worldKey","playerUuid","dimension","nodes","receiver","receivingSlots","catalysts","recipes");}
        else if(schema>=5){fields(value,"schema","key","worldKey","playerUuid","dimension","nodes","receiver","receivingSlots","catalysts");}
        else{fields(value,"schema","key","worldKey","playerUuid","dimension","nodes","receiver","receivingSlots");}
        if (schema < 1 || schema > 10 || !key.equals(value.get("key")) || !(value.get("nodes") instanceof List<?>)) {
            throw new IllegalArgumentException("路线配置版本或身份不符");
        }
        List<?> entries = (List<?>) value.get("nodes");
        if (entries.size() > SerialRoute.MAX_NODES) { throw new IllegalArgumentException("路线节点过多"); }
        List<SerialRoute.Node> nodes = new ArrayList<SerialRoute.Node>();
        for (Object entry : entries) {
            Map<String, Object> node = map(entry);
            if(schema>=3){fields(node,"id","kind","identity","amount","item","fluid","collection");}
            else{fields(node, "id", "kind", "identity", "amount", "item", "fluid");}
            if(schema==1&&"SET_CIRCUIT".equals(node.get("kind"))){throw new IllegalArgumentException("电路路线需使用独立新版本");}
            if("COLLECT_OUTPUT".equals(node.get("kind"))){
                if(schema<3||node.get("identity")!=null||number(node,"amount")!=0||node.get("item")!=null||node.get("fluid")!=null||node.get("collection")==null){throw new IllegalArgumentException("共用收货节点字段或版本不符");}
                nodes.add(SerialRoute.Node.collection(string(node,"id"),readCollection(map(node.get("collection")))));continue;
            }
            if(node.get("collection")!=null){throw new IllegalArgumentException("普通节点不能附带共用收货范围");}
            if (schema < 4 && "CRAFT".equals(node.get("kind"))) { throw new IllegalArgumentException("合成节点版本不符"); }
            if(schema<6&&"BIND_CATALYST".equals(node.get("kind"))){throw new IllegalArgumentException("催化剂节点版本不符");}
            nodes.add(new SerialRoute.Node(string(node, "id"), enumeration(SerialRoute.Kind.class, node, "kind"),
                    nullableString(node, "identity"), number(node, "amount"),
                    node.get("item") == null ? null : Endpoint.fromData(map(node.get("item"))),
                    node.get("fluid") == null ? null : GenericFluidPort.Address.fromData(map(node.get("fluid")))));
        }
        Object rawSlots = value.get("receivingSlots");
        if (!(rawSlots instanceof List<?>) || ((List<?>) rawSlots).size() > 4096) { throw new IllegalArgumentException("成品接收范围无效"); }
        List<Integer> slots = new ArrayList<Integer>();
        for (Object slot : (List<?>) rawSlots) { slots.add(integer(data("slot", slot), "slot")); }
        SerialRoute route=new SerialRoute(string(value,"worldKey"),string(value,"playerUuid"),integer(value,"dimension"),nodes)
                .withReceiver(value.get("receiver") == null ? null : Endpoint.fromData(map(value.get("receiver"))), slots);
        if(schema<5){return route;}
        List<CatalystRouteBindings.Binding> bindings=new ArrayList<>();
        for(Object entry:collectionList(value,"catalysts",SerialRoute.MAX_NODES)){
            Map<String,Object> row=map(entry);
            boolean independent=schema>=8&&!row.containsKey("inputs")&&!row.containsKey("collection");
            if(independent){fields(row,"recipeNodeId","recipeKey","slots","setup");}
            else if(schema>=6){fields(row,"recipeNodeId","recipeKey","slots","inputs","collection","setup");}
            else{fields(row,"recipeNodeId","recipeKey","slots","inputs","collection");}
            Map<String,Object> raw=map(row.get("slots"));
            if(raw.size()>64){throw new IllegalArgumentException("催化剂槽数量超限");}
            Map<String,Endpoint> catalysts=new LinkedHashMap<>();
            raw.forEach((identity,endpoint)->catalysts.put(identity,Endpoint.fromData(map(endpoint))));
            if(independent){
                bindings.add(CatalystRouteBindings.Binding.forSlots(integer(row,"recipeNodeId"),string(row,"recipeKey"),catalysts,string(row,"setup")));
                continue;
            }
            List<String> inputs=new ArrayList<>();
            for(Object input:collectionList(row,"inputs",SerialRoute.MAX_NODES)){inputs.add(string(data("node",input),"node"));}
            bindings.add(new CatalystRouteBindings.Binding(integer(row,"recipeNodeId"),string(row,"recipeKey"),catalysts,
                    inputs,string(row,"collection"),schema>=6?nullableString(row,"setup"):null));
        }
        if(schema<7&&bindings.isEmpty()||schema==8&&bindings.stream().noneMatch(CatalystRouteBindings.Binding::independent)){
            throw new IllegalArgumentException("路线版本缺少对应的催化剂绑定");
        }
        route=route.withCatalystBindings(bindings);
        if(schema>=7){
            List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
            for(Object entry:collectionList(value,"recipes",512)){
                Map<String,Object> row=map(entry);fields(row,"recipeNodeId","recipeKey","nodes","capacities","itemOutputs","fluidOutputs");
                List<String> ids=new ArrayList<>();for(Object id:collectionList(row,"nodes",512)){ids.add(string(data("id",id),"id"));}
                Map<String,Object> raw=map(row.get("capacities"));if(raw.size()>4096){throw new IllegalArgumentException("绑定容量数量超限");}
                Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
                raw.forEach((name,capacity)->capacities.put(name,SerialRecipeConfiguration.Capacity.fromData(map(capacity))));
                groups.add(new SerialRecipeConfiguration.Group(integer(row,"recipeNodeId"),string(row,"recipeKey"),ids,capacities,
                        readQuantities(map(row.get("itemOutputs"))),readQuantities(map(row.get("fluidOutputs")))));
            }
            List<SerialRecipeConfiguration.SlotCandidates> candidates=new ArrayList<>();
            if(schema>=9){
                for(Object entry:collectionList(value,"slotCandidates",4096)){
                    candidates.add(SerialRecipeConfiguration.SlotCandidates.fromData(map(entry)));
                }
            }
            route=route.withRecipes(new SerialRecipeConfiguration(groups,candidates));
        }
        if(schema>=10){
            List<SupplyLink> links=new ArrayList<>();
            for(Object entry:collectionList(value,"supplyLinks",SupplyLink.MAX_LINKS)){
                Map<String,Object> link=map(entry);
                fields(link,"fluid","material","output","treeScope","recipeKey");
                if(!(link.get("fluid") instanceof Boolean)){throw new IllegalArgumentException("任务链接资源类型无效");}
                links.add(new SupplyLink((Boolean)link.get("fluid"),string(link,"material"),string(link,"output"),
                        string(link,"treeScope"),string(link,"recipeKey")));
            }
            route=route.withSupplyLinks(links);
        }
        return route;
    }

    private static void verifyCatalysts(ExecutionPlan plan,SerialRoute route){
        SerialRecipeConfiguration.verifyCatalystConfiguration(plan,route);
    }
    private static Map<String,Long> readQuantities(Map<String,Object> values){
        Map<String,Long> result=new LinkedHashMap<>();values.forEach((identity,count)->result.put(identity,number(data("count",count),"count")));return result;
    }
    private static Object collectionData(SerialRoute.CollectionOutput group){
        if(group==null){return null;}
        List<Object> resources=new ArrayList<>(),slots=new ArrayList<>(),ports=new ArrayList<>();
        for(SerialRoute.Resource resource:group.resources){resources.add(data("fluid",resource.fluid,"identity",resource.identity,"amount",resource.amount));}
        for(Endpoint endpoint:group.itemSlots){slots.add(endpoint.toData());}
        for(GenericFluidPort.Address endpoint:group.fluidPorts){ports.add(endpoint.toData());}
        return data("resources",resources,"itemSlots",slots,"fluidPorts",ports);
    }
    private static List<?> collectionList(Map<String,Object> group,String field,int maximum){
        Object value=group.get(field);if(!(value instanceof List<?>)||((List<?>)value).size()>maximum){throw new IllegalArgumentException("共用收货列表规模无效");}return (List<?>)value;
    }
    private static SerialRoute.CollectionOutput readCollection(Map<String,Object> group){
        fields(group,"resources","itemSlots","fluidPorts");
        List<SerialRoute.Resource> resources=new ArrayList<>();List<Endpoint> slots=new ArrayList<>();List<GenericFluidPort.Address> ports=new ArrayList<>();
        for(Object entry:collectionList(group,"resources",32)){
            Map<String,Object> resource=map(entry);fields(resource,"fluid","identity","amount");
            if(!(resource.get("fluid") instanceof Boolean)){throw new IllegalArgumentException("收货资源种类须为布尔值");}
            resources.add(new SerialRoute.Resource((Boolean)resource.get("fluid"),string(resource,"identity"),number(resource,"amount")));
        }
        for(Object entry:collectionList(group,"itemSlots",64)){slots.add(Endpoint.fromData(map(entry)));}
        for(Object entry:collectionList(group,"fluidPorts",64)){ports.add(GenericFluidPort.Address.fromData(map(entry)));}
        return new SerialRoute.CollectionOutput(resources,slots,ports);
    }

    private static Path file(Path directory, String key) throws IOException {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("路线配置目录无效");
        }
        return directory.resolve("serial-route-" + key + ".json");
    }

    private static Path recipeFile(Path directory,String key)throws IOException {
        file(directory,key);
        return directory.resolve("serial-recipes-"+key+".json");
    }

    private static Path scopedFile(Path directory,String scope)throws IOException {
        file(directory,scope);
        return directory.resolve("serial-bookmark-group-v2-"+scope+".json");
    }

    static void requireTreeScope(String treeScope){
        if(treeScope==null||!treeScope.matches("nei-group:[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")){
            throw new IllegalArgumentException("无法确认 NEI 书签组身份");
        }
    }

    private static String scopeKey(String treeScope,String world,String player,int dimension){
        requireTreeScope(treeScope);
        return digest(data("treeScope",treeScope,"worldKey",world,"playerUuid",player,"dimension",dimension));
    }

    private static String oldScopeKey(String treeScope,ExecutionPlan plan,String world,String player,int dimension){
        return oldScopeKey(treeScope,oldRoots(plan),world,player,dimension);
    }

    private static List<String> oldRoots(ExecutionPlan plan){
        List<String> roots=new ArrayList<>();
        for(Integer id:plan.treeRoots){
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
            roots.add(recipe==null?"ITEM_COUNT:"+plan.stockOnlyNodes.get(id):recipe.outputKind.name()+":"+recipe.output);
        }
        Collections.sort(roots);
        return roots;
    }

    private static String oldScopeKey(String treeScope,List<String> roots,String world,String player,int dimension){
        return digest(data("treeScope",treeScope,"worldKey",world,"playerUuid",player,"dimension",dimension,"roots",roots));
    }

    private static Map<String,Object> configurationNode(Object entry){
        Map<String,Object> node=new LinkedHashMap<>(map(entry));
        node.remove("target");
        node.remove("verifiedItemAlternatives");
        node.remove("verifiedFluidAlternatives");
        node.remove("verifiedFluidAlternativeAmounts");
        node.remove("verifiedAlternativeAmounts");
        node.remove("verifiedCatalystAlternatives");
        // 概率副产物不改变原有绑定身份。每次执行以当前捕获的证明为准。
        node.remove("optionalItemsPerRun");
        node.put("returns",WorkbenchTransaction.configurationReturns(node.get("recipeKey"),node.get("returns")));
        return node;
    }

    private static String key(ExecutionPlan plan, String world, String player, int dimension) {
        List<Object> nodes = new ArrayList<Object>();
        for (Object entry : (List<?>) plan.toData().get("nodes")) {nodes.add(configurationNode(entry));}
        Map<String,Object> shape=data("worldKey", world, "playerUuid", player, "dimension", dimension,
                "roots", plan.treeRoots, "nodes", nodes);
        if(!plan.stockOnlyNodes.isEmpty()){
            shape=new LinkedHashMap<>(shape);shape.put("stockOnlyNodes",plan.stockOnlyData());
        }
        return digest(shape);
    }

    private static String digest(Object shape){
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(JSON.toJson(canonical(shape)).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte part : hash) { hex.append(Character.forDigit((part & 255) >>> 4, 16)).append(Character.forDigit(part & 15, 16)); }
            return hex.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("无法计算路线配置身份", error);
        }
    }

    private static Object canonical(Object value) {
        if (value instanceof Map<?, ?>) {
            Map<String, Object> ordered = new TreeMap<String, Object>();
            for (Map.Entry<String, Object> entry : map(value).entrySet()) { ordered.put(entry.getKey(), canonical(entry.getValue())); }
            return ordered;
        }
        if (value instanceof List<?>) {
            List<Object> entries = new ArrayList<Object>();
            for (Object entry : (List<?>) value) { entries.add(canonical(entry)); }
            return entries;
        }
        return value;
    }
}
