package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.awt.geom.Point2D;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** 仅在客户端复用 NEI 保存的合成树；实际路线和站点许可由任务端重新核对。 */
final class NeiSupplyCatalog {
    private static final Logger LOG=LogManager.getLogger(NeiSupplyCatalog.class);
    private static final String ADD_BOOKMARK="bookmark.add";
    private static final String NEI="codechicken.nei.";
    private static final String TREE=NEI+"bookmark.tree.";
    private static final Class<?>[] NONE={};
    private static final Class<?>[] XY={int.class,int.class};
    private static final Class<?>[] BOUNDS={int.class,int.class,int.class,int.class};
    private static final int MAX_NAMESPACES=64, MAX_ENTRIES=16384, MAX_GROUP_ITEMS=1024, FILE_BATCH=8;
    // 限制每行留存的原料快照，非标准的大配方沿用原生序列化。
    private static final int MAX_INDEXED_INGREDIENTS=16;
    private static final NeiBookmarkGroups BOOKMARK_GROUPS=new NeiBookmarkGroups();
    private static Map<Object,IndexedGroup> bookmarkIndex=new IdentityHashMap<>();
    private static final Map<String,Set<IndexedGroup>> outputGroups=new HashMap<>();
    private static long outputRevision;
    private static final Map<Object,BadgeRow> badgeRows=new IdentityHashMap<>();
    private static BookmarkFields bookmarkFields;

    private NeiSupplyCatalog() { }

    static void bindBookmarks(SaveBookmarkIndex index,java.util.concurrent.Executor queue){
        BOOKMARK_GROUPS.bind(index,queue);
    }

    interface OutputReader {
        String outputKey(Object entry,Object stack,boolean items,boolean fluids)throws ReflectiveOperationException;
    }

    private static final class IndexedOutput {
        final String key;
        final long revision=++outputRevision;
        IndexedOutput(String key,IndexedGroup group){
            this.key=key;
            outputGroups.computeIfAbsent(key,unused->new HashSet<>()).add(group);
        }
        void remove(IndexedGroup group){
            Set<IndexedGroup> bucket=outputGroups.get(key);
            if(bucket!=null&&bucket.remove(group)&&bucket.isEmpty()){outputGroups.remove(key);}
        }
    }

    /** 物品和流体各自按完整身份检索，一次扫描覆盖所有缺口及其候选。 */
    static final class OutputFilter {
        private final Set<String> items=new HashSet<>(),fluids=new HashSet<>();
        private final Set<String> keys=new HashSet<>();
        private final Set<IndexedGroup> hits=new HashSet<>();
        private final long revision=outputRevision;

        OutputFilter(Set<String> identities){
            if(identities==null||identities.isEmpty()){throw new IllegalArgumentException("缺少补料的完整资源身份");}
            for(String identity:identities){
                if(identity==null||identity.isEmpty()){throw new IllegalArgumentException("缺少补料的完整资源身份");}
                boolean fluid=GameDisplayNames.fluidRegistryName(identity)!=null;
                (fluid?fluids:items).add(identity);
                String key=(fluid?"f:":"i:")+identity;
                keys.add(key);
                Set<IndexedGroup> known=outputGroups.get(key);
                if(known!=null){hits.addAll(known);}
            }
        }

        boolean matches(ExecutionPlan plan){
            return matchingRoot(plan,items,fluids);
        }

        boolean matchesBookmark(OutputReader api,Object nativeGroup,int ordinal,Object entry,Object stack)throws ReflectiveOperationException {
            IndexedGroup group=bookmarkIndex.get(nativeGroup);
            IndexedRow row=group!=null&&ordinal<group.rows.size()?group.rows.get(ordinal):null;
            // 首次或组变化后在原有检索时间片内按需解析。快照不完整或刷新尚未跟上时直接读原生行。
            boolean classify=!fluids.isEmpty();
            if(row==null||!row.current(entry)){return keys.contains(api.outputKey(entry,stack,!items.isEmpty(),classify));}
            IndexedOutput output=classify?row.classifiedOutput:row.itemOutput;
            if(output==null){
                String key=api.outputKey(entry,stack,!items.isEmpty(),classify);
                if(key==null){return false;}
                output=new IndexedOutput(key,group);
                if(classify){row.classifiedOutput=output;}else{row.itemOutput=output;}
            }
            // 多个分帧检索可以交错。检索开始后才登记的行尚未进入本次反查结果。
            return (output.revision>revision||hits.contains(group))&&keys.contains(output.key);
        }
    }

    static final class Search {
        private final OutputFilter filter;
        private final Native api;
        private final Object storage;
        private final Object bookmarkFile;
        private final List<?> namespaceSource;
        private final Object[] namespaces;
        private final List<Candidate> candidates=new ArrayList<Candidate>();
        private final Set<Integer> relevantGroups=new HashSet<Integer>();
        private int namespaceIndex,itemIndex,nextGroup,verifyPage,verifyItem;
        private final List<PageIndex> pages=new ArrayList<>();
        private PageIndex page;
        private boolean finished;
        private List<Integer> groups=Collections.emptyList();
        private boolean readyGroups;
        private long totalItems;

        Search(String identity) throws ReflectiveOperationException {
            this(Collections.singleton(identity));
        }

        Search(Set<String> identities) throws ReflectiveOperationException {
            filter=new OutputFilter(identities);
            api=new Native();
            storage=storage();
            bookmarkFile=read(storage,"bookmarkFile");
            if(!(bookmarkFile instanceof java.io.File)){throw failure("当前世界的 NEI 书签尚未加载");}
            namespaceSource=list(read(storage,"namespaces"),MAX_NAMESPACES,"NEI 书签命名空间超限");
            namespaces=namespaceSource.toArray();
        }

        List<Candidate> poll() throws ReflectiveOperationException {
            requireContext();
            if(namespaceIndex>=namespaces.length){
                List<Candidate> tail=takeBatch(candidates,true);
                if(tail!=null){return tail;}
                // 文件线程可能已筛过前几批，发布结果前仍需核对整次检索的书签行。
                if(!verifyPages()){return null;}
                finished=true;
                return Collections.emptyList();
            }
            // 空页和无匹配页共用一次检索预算，原来每页都要单独等待两个客户端刻。
            long deadline=System.nanoTime()+3000000L;
            int remaining=512;
            while(!readyGroups){
                Object grid=namespaces[namespaceIndex];
                if(!api.gridType.isInstance(grid)){throw failure("NEI 书签网格格式不符");}
                if(page==null){
                    List<?> source=list(api.gridItems.get(grid),MAX_ENTRIES,"NEI 书签条目过多");
                    totalItems+=source.size();
                    if(totalItems>MAX_ENTRIES){throw failure("NEI 书签总数过多，无法完整检索补料任务");}
                    page=new PageIndex(source);pages.add(page);
                }
                page.verifyList(api,grid);
                int start=itemIndex;
                scanOutputItems(deadline,remaining);
                remaining-=itemIndex-start;
                if(itemIndex<page.items.length){return null;}
                if(!relevantGroups.isEmpty()){
                    groups=new ArrayList<Integer>(relevantGroups);
                    Collections.sort(groups);
                    readyGroups=true;
                    return null;
                }
                nextPage();
                if(namespaceIndex>=namespaces.length||remaining==0||System.nanoTime()>=deadline){return null;}
            }
            Object grid=namespaces[namespaceIndex];
            page.verifyList(api,grid);
            if(nextGroup<groups.size()){
                int groupId=groups.get(nextGroup++);
                List<Integer> positions=page.positions.get(groupId);
                page.groups.put(groupId,new GroupSnapshot(api,grid,groupId));
                if(positions.size()>MAX_GROUP_ITEMS){throw failure("补料合成树书签过多，无法完整检索");}
                for(int index:positions){page.verifyEntry(api,index);}
                List<Object> results=new ArrayList<>();
                // 被动观察不发布授权。普通组也必须证明原结果仍在，不能只认复用的组对象。
                for(int index:positions){if(page.types[index]==api.resultType){results.add(page.items[index]);}}
                String scope=BOOKMARK_GROUPS.supplyScope(namespaceSource,(java.io.File)bookmarkFile,page.groups.get(groupId).group,results);
                if(scope==null){return null;}
                try{
                    Object screen=api.detachedTree(grid,groupId,page.items,positions);
                    if(screen!=null){
                        NeiPlanAdapter.RouteSelections selections=new NeiPlanAdapter().captureLogisticsFields(screen,UUID.randomUUID().toString()).routes;
                        if(filter.matches(selections.plan)){
                            candidates.add(new Candidate(namespaceIndex+"/"+groupId,groupId,
                                    scope,selections,screen,api,grid));
                        }
                    }
                }catch(ReflectiveOperationException|RuntimeException unsupported){
                    // 缺少正规配置或无法重新认证的 NEI 树不进入候选，其他同产物树照常核验。
                    LOG.debug("event=supply_nei_candidate_rejected namespace="+namespaceIndex+" group="+groupId,unsupported);
                }
                requireContext();
                return takeBatch(candidates,false);
            }
            nextPage();
            return null;
        }

        private void nextPage(){
            namespaceIndex++;
            page=null;
            groups=Collections.emptyList();
            relevantGroups.clear();
            itemIndex=nextGroup=0;
            readyGroups=false;
        }

        private boolean verifyPages()throws ReflectiveOperationException {
            long deadline=System.nanoTime()+3000000L;
            int checked=0;
            while(verifyPage<pages.size()&&checked<512&&(checked==0||System.nanoTime()<deadline)){
                PageIndex snapshot=pages.get(verifyPage);
                snapshot.verifyList(api,namespaces[verifyPage]);
                if(verifyItem==snapshot.items.length){verifyItem=0;verifyPage++;continue;}
                snapshot.verifyEntry(api,verifyItem);
                int group=snapshot.groupIds[verifyItem];
                GroupSnapshot original=snapshot.groups.get(group);
                if(original!=null&&snapshot.positions.get(group).get(0)==verifyItem){original.verify(api,namespaces[verifyPage],group);}
                verifyItem++;checked++;
            }
            if(verifyPage<pages.size()){return false;}
            // 最后一刻只比较各页引用和行顺序；重型反射字段验证在前面的时间片完成。
            for(int i=0;i<pages.size();i++){
                PageIndex snapshot=pages.get(i);snapshot.verifyList(api,namespaces[i]);
                for(int j=0;j<snapshot.items.length;j++){
                    if(snapshot.source.get(j)!=snapshot.items[j]){throw failure("检索期间 NEI 书签变化");}
                }
            }
            return true;
        }

        boolean finished(){return finished;}

        private void scanOutputItems(long deadline,int limit) throws ReflectiveOperationException {
            for(int read=0;itemIndex<page.items.length&&read<limit&&(read==0||System.nanoTime()<deadline);read++){
                int index=itemIndex++;
                Object entry=page.items[index];
                if(page.source.get(index)!=entry){throw failure("检索期间 NEI 书签变化");}
                int group=api.itemGroup.getInt(entry);
                page.groupIds[index]=group;
                page.multipliers[index]=api.itemMultiplier.getLong(entry);
                page.stacks[index]=api.itemStack.get(entry);
                page.recipes[index]=api.itemRecipe.get(entry);
                page.types[index]=api.itemType.get(entry);
                List<Integer> positions=page.positions.computeIfAbsent(group,unused->new ArrayList<>());
                positions.add(index);
                if(relevantGroups.contains(group)||page.types[index]!=api.resultType){continue;}
                Object nativeGroup=((Map<?,?>)api.gridGroups.get(namespaces[namespaceIndex])).get(group);
                if(BOOKMARK_GROUPS.scope(nativeGroup)==null){continue;}
                try{
                    if(filter.matchesBookmark(api,nativeGroup,positions.size()-1,entry,page.stacks[index])){relevantGroups.add(group);}
                }catch(ReflectiveOperationException|RuntimeException unsupported){
                    // 此书签项可能是另一种资源，完整身份无法认证时不能匹配。
                }
            }
        }

        private void requireContext() throws ReflectiveOperationException {
            if(storage()!=storage||!bookmarkFile.equals(read(storage,"bookmarkFile"))
                    ||read(storage,"namespaces")!=namespaceSource||namespaceSource.size()!=namespaces.length){
                throw failure("检索期间 NEI 书签来源变化");
            }
            for(int index=0;index<namespaces.length;index++){
                if(namespaceSource.get(index)!=namespaces[index]){throw failure("检索期间 NEI 书签来源变化");}
            }
        }
    }

    static <T> List<T> takeBatch(List<T> candidates,boolean last){
        if(candidates.isEmpty()||!last&&candidates.size()<FILE_BATCH){return null;}
        List<T> batch=new ArrayList<>(candidates);
        candidates.clear();return batch;
    }

    static <T> List<T> compactChainRows(Map<Integer,T> absolute){
        // 让紧凑页重新经过 NEI 同一种映射后，仍会枚举出原页面相同的物品顺序。
        Map<Integer,Integer> compact=new HashMap<>();
        for(int i=0;i<absolute.size();i++){compact.put(i,i);}
        List<T> result=new ArrayList<>(Collections.nCopies(absolute.size(),null));
        java.util.Iterator<T> rows=absolute.values().iterator();
        for(int index:compact.values()){result.set(index,rows.next());}
        return result;
    }

    private static final class GroupSnapshot {
        final Object group,crafting,mode;
        final Set<?> collapsedRecipes;
        GroupSnapshot(Native api,Object grid,int id)throws ReflectiveOperationException {
            group=((Map<?,?>)api.gridGroups.get(grid)).get(id);
            crafting=group==null?null:read(group,"crafting");
            mode=group==null?null:read(group,"viewMode");
            collapsedRecipes=group==null?Collections.emptySet():new HashSet<>((Set<?>)read(group,"collapsedRecipes"));
        }
        void verify(Native api,Object grid,int id)throws ReflectiveOperationException {
            if(((Map<?,?>)api.gridGroups.get(grid)).get(id)!=group||group!=null&&
                    (read(group,"crafting")!=crafting||read(group,"viewMode")!=mode||!collapsedRecipes.equals(read(group,"collapsedRecipes")))){
                throw failure("检索期间 NEI 合成树分组变化");
            }
        }
    }

    private static final class PageIndex {
        final List<?> source;
        final Object[] items;
        final int[] groupIds;
        final long[] multipliers;
        final Object[] stacks,recipes,types;
        final Map<Integer,GroupSnapshot> groups=new HashMap<>();
        final Map<Integer,List<Integer>> positions=new HashMap<>();
        PageIndex(List<?> source){
            this.source=source;items=source.toArray();groupIds=new int[items.length];
            multipliers=new long[items.length];stacks=new Object[items.length];recipes=new Object[items.length];types=new Object[items.length];
        }
        void verifyList(Native api,Object grid)throws ReflectiveOperationException {
            if(api.gridItems.get(grid)!=source||source.size()!=items.length){throw failure("检索期间 NEI 书签变化");}
        }
        void verifyEntry(Native api,int index)throws ReflectiveOperationException {
            Object item=items[index];
            if(source.get(index)!=item||api.itemGroup.getInt(item)!=groupIds[index]||api.itemMultiplier.getLong(item)!=multipliers[index]
                    ||api.itemStack.get(item)!=stacks[index]||api.itemRecipe.get(item)!=recipes[index]||api.itemType.get(item)!=types[index]){
                throw failure("检索期间 NEI 书签变化");
            }
        }
    }

    static boolean matchingRoot(ExecutionPlan plan,String identity,boolean fluid){
        return matchingRoot(plan,fluid?Collections.emptySet():Collections.singleton(identity),
                fluid?Collections.singleton(identity):Collections.emptySet());
    }

    private static boolean matchingRoot(ExecutionPlan plan,Set<String> items,Set<String> fluids){
        for(ExecutionPlan.Step step:plan.treeSteps){
            if(plan.treeRoots.contains(step.node.id)&&step.node.target>0
                    &&(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB?fluids:items).contains(step.node.output)){
                return true;
            }
        }
        return false;
    }

    static final class Candidate {
        final String id;
        final String treeScope;
        final ExecutionPlan plan;
        final NeiPlanAdapter.RouteSelections selections;
        private final Native api;
        private final int groupId;
        private final Object grid;
        private final Object sourceGrid;
        private final java.lang.ref.WeakReference<Object> captured;
        private Preview preview;

        Candidate(String id,int groupId,String treeScope,NeiPlanAdapter.RouteSelections selections,Object screen,Native api,Object sourceGrid)throws ReflectiveOperationException {
            this.sourceGrid=sourceGrid;
            this.id=id;this.groupId=groupId;this.treeScope=treeScope;this.selections=selections;plan=selections.plan;this.api=api;
            grid=api.treeGrid.get(screen);captured=new java.lang.ref.WeakReference<>(screen);
        }

        Object reviewScreen()throws ReflectiveOperationException {
            // 补料预览用的是独立副本，配置必须重新核实原书签页和原组。
            if(!refreshBookmarkGroups(false)||!treeScope.equals(BOOKMARK_GROUPS.scope(((Map<?,?>)api.gridGroups.get(sourceGrid)).get(groupId)))){
                throw failure("补料书签组已变化");
            }
            Object screen=api.treeCtor.newInstance(null,sourceGrid,groupId);
            if(!treeScope.equals(knownTreeScope(screen))){throw failure("无法核实原补料书签组");}
            return screen;
        }

        private Preview preview()throws ReflectiveOperationException {
            if(preview==null){
                // 核配置必须重建原生配方树；未展示的卡只需保留独立的组数据，允许释放核验用的画布。
                Object screen=captured.get();
                preview=new Preview(screen==null?api.screen(grid,groupId):screen,api);
            }
            return preview;
        }
        void draw(int x,int y,int width,int height,int mx,int my)throws ReflectiveOperationException {
            preview().draw(x,y,width,height,mx,my);
        }
        void drawTooltip(int mx,int my)throws ReflectiveOperationException {preview().drawTooltip(mx,my);}
        boolean scrollStats(int x,int y,int wheel)throws ReflectiveOperationException {
            return preview!=null&&preview.scrollStats(x,y,wheel);
        }
        Object sample(String identity)throws ReflectiveOperationException {return NeiSupplyCatalog.sample(preview().screen,identity);}
        boolean bookmark(String identity,int eventKey,Object fallbackTree)throws ReflectiveOperationException {
            return bookmarkFromTrees(identity,eventKey,preview().screen,fallbackTree);
        }
    }

    private static final class Preview {
        private final Object screen, canvas, stats, state, camera;
        private final Native api;
        private int layoutX=-1, layoutY=-1, layoutWidth=-1, layoutHeight=-1;
        private int tooltipX=-1, tooltipY=-1;

        private Preview(Object screen,Native api) throws ReflectiveOperationException {
            this.screen=screen;
            this.api=api;
            canvas=api.treeCanvas.get(screen);
            stats=api.treeStats.get(screen);
            state=api.treeState.get(screen);
            camera=api.stateCamera.get(state);
        }

        void draw(int x,int y,int width,int height,int mouseX,int mouseY) throws ReflectiveOperationException {
            tooltipX=tooltipY=-1;
            if(width<48||height<52){throw failure("卡片空间不足，无法显示 NEI 合成树");}
            if(x!=layoutX||y!=layoutY||width!=layoutWidth||height!=layoutHeight){layout(x,y,width,height);}
            boolean inside=mouseX>=x&&mouseX<x+width&&mouseY>=y&&mouseY<y+height;
            if(inside){tooltipX=mouseX;tooltipY=mouseY;}
            Point2D point=new Point2D.Double(mouseX,mouseY);
            int mx=inside?mouseX:-1,my=inside?mouseY:-1;
            boolean statsVisible=api.treeStatsVisible.getBoolean(screen);
            boolean treeHover=inside&&Boolean.TRUE.equals(api.canvasContains.invoke(canvas,mx,my))
                    &&(!statsVisible||api.statsStack.invoke(stats,mx,my)==null);
            Object badge=treeHover?api.canvasBadge.invoke(canvas,point):null;
            Object node=treeHover&&badge==null?api.canvasNode.invoke(canvas,point):null;
            api.treeHoveredBadge.set(screen,badge);
            api.treeHoveredNode.set(screen,node);
            // 调 NEI 原生边框、树画布与统计栏，鼠标坐标与原生组件一致，不提交任何输入。
            api.drawBackground.invoke(api.background,x,y,width,height);
            api.canvasDraw.invoke(canvas,point,api.stateCollapsed.get(state),null,false,node,badge);
            if(statsVisible){api.statsDraw.invoke(stats,mx,my);}
        }

        private void layout(int x,int y,int width,int height) throws ReflectiveOperationException {
            int innerWidth=width-16,innerHeight=height-30;
            api.statsRebuild.invoke(stats,api.treeMath.get(screen),api.canvasGraph.get(canvas),false,api.stateSections.get(state),
                    x+8,y+22,innerWidth,innerHeight);
            int statsHeight=api.statsHeight.getInt(stats);
            // 两个原生悬停入口都先检查所属屏幕的统计栏状态；卡片重排绕过了原整屏重排方法。
            api.treeStatsVisible.setBoolean(screen,statsHeight>0);
            int treeHeight=Math.max(1,innerHeight-statsHeight);
            api.canvasViewport.invoke(canvas,x+8,y+22,innerWidth,treeHeight);
            int contentsWidth=Math.max(1,api.canvasWidth.getInt(canvas));
            int contentsHeight=Math.max(1,api.canvasHeight.getInt(canvas));
            float zoom=Math.min(1f,Math.min(Math.max(1,innerWidth-8)/(float)contentsWidth,Math.max(1,treeHeight-8)/(float)contentsHeight));
            api.cameraZoom.setFloat(camera,zoom);
            api.cameraX.setFloat(camera,(contentsWidth-innerWidth/zoom)/2);
            api.cameraY.setFloat(camera,(contentsHeight-treeHeight/zoom)/2);
            layoutX=x;layoutY=y;layoutWidth=width;layoutHeight=height;
        }

        @SuppressWarnings("unchecked")
        List<String> tooltip(int mouseX,int mouseY) throws ReflectiveOperationException {
            if(tooltipX<0||mouseX!=tooltipX||mouseY!=tooltipY){return Collections.emptyList();}
            List<String> lines=(List<String>)api.treeTooltip.invoke(screen,screen,mouseX,mouseY,new ArrayList<String>());
            if(!lines.isEmpty()){return lines;}
            Object stack=api.treeHoverStack.invoke(screen,mouseX,mouseY);
            if(stack==null){return lines;}
            lines=(List<String>)api.itemTooltip.invoke(null,stack,screen,true);
            if(lines.isEmpty()){return lines;}
            api.itemCountTooltip.invoke(null,lines,stack);
            return (List<String>)api.treeItemTooltip.invoke(screen,screen,stack,mouseX,mouseY,lines);
        }

        void drawTooltip(int mouseX,int mouseY) throws ReflectiveOperationException {
            List<String> lines=tooltip(mouseX,mouseY);
            if(!lines.isEmpty()){
                Object stack=api.treeHoverStack.invoke(screen,mouseX,mouseY);
                Object font=stack==null?api.clientFont.get(api.client()):api.itemFont.invoke(null,stack);
                api.drawTooltip.invoke(null,font,mouseX+12,mouseY-12,lines);
            }
        }

        boolean scrollStats(int mouseX,int mouseY,int rawWheel) throws ReflectiveOperationException {
            if(rawWheel==0||layoutWidth<0||!api.treeStatsVisible.getBoolean(screen)
                    ||!Boolean.TRUE.equals(api.statsCanScroll.invoke(stats))
                    ||!Boolean.TRUE.equals(api.statsContains.invoke(stats,mouseX,mouseY))){
                return false;
            }
            return Boolean.TRUE.equals(api.statsWheel.invoke(stats,Integer.signum(rawWheel),mouseX,mouseY));
        }

    }

    static boolean bookmark(String identity,int eventKey) throws ReflectiveOperationException {
        return bookmark(identity,eventKey,null);
    }

    static boolean bookmark(String identity,int eventKey,Object sourceTree) throws ReflectiveOperationException {
        return bookmarkFromTrees(identity,eventKey,sourceTree,null);
    }

    static Object sample(Object tree,String identity) throws ReflectiveOperationException {
        return treeSample(tree,identity,GameDisplayNames.fluidRegistryName(identity)!=null);
    }

    private static boolean bookmarkFromTrees(String identity,int eventKey,Object sourceTree,Object fallbackTree) throws ReflectiveOperationException {
        Class<?> config=type(NEI+"NEIClientConfig");
        int binding=(Integer)method(config,"getKeyBinding",String.class).invoke(null,ADD_BOOKMARK);
        if(binding==0){return false;}
        if(binding>0){
            binding=(Integer)method(type(NEI+"util.NEIKeyboardUtils"),"unhash",int.class).invoke(null,binding);
        }
        if(binding!=eventKey||!Boolean.TRUE.equals(method(config,"isKeyHashDown",String.class).invoke(null,ADD_BOOKMARK))){
            return false;
        }
        boolean fluid=GameDisplayNames.fluidRegistryName(identity)!=null;
        Object stack=fluid?fluidBookmark(identity):GameDisplayNames.item(identity).stack;
        if(!matchesStack(stack,identity,fluid)){
            stack=treeSample(sourceTree,identity,fluid);
            if(stack==null&&fallbackTree!=sourceTree){stack=treeSample(fallbackTree,identity,fluid);}
        }
        if(stack==null){throw failure("找不到该材料的完整 NEI 样本，无法收藏");}
        Object panel=panel();
        Object store=read(panel,"storage");
        if(read(store,"bookmarkFile")==null){throw failure("当前世界的 NEI 书签尚未加载");}
        if(method(panel.getClass(),"getGrid").invoke(panel)!=method(store.getClass(),"getActiveGrid").invoke(store)){
            throw failure("NEI 当前书签页尚未同步");
        }
        method(panel.getClass(),"addOrRemoveItem",type("net.minecraft.item.ItemStack")).invoke(panel,stack);
        return true;
    }

    private static Object fluidBookmark(String identity) throws ReflectiveOperationException {
        if(!identity.endsWith(":null")){return null;}
        Class<?> fluids=type("net.minecraftforge.fluids.FluidRegistry");
        Object value=method(fluids,"getFluidStack",String.class,int.class)
                .invoke(null,GameDisplayNames.fluidRegistryName(identity),1000);
        return value==null?null:method(type(NEI+"item.ItemFluidDisplay"),"createStack",type("net.minecraftforge.fluids.FluidStack"))
                .invoke(null,value);
    }

    private static Object treeSample(Object tree,String identity,boolean fluid) throws ReflectiveOperationException {
        if(!NeiTreeBridge.isTreeScreen(tree)){return null;}
        if(!fluid){return NeiPlanAdapter.configurationSample(tree,identity);}
        for(Object node:list(read(read(tree,"math"),"items"),512,"NEI 树节点过多")){
            for(String item:new String[]{"ingrItem","prefItem"}){
                Object bookmark=read(node,item);
                if(bookmark==null){continue;}
                Object sample=read(bookmark,"itemStack");
                if(matchesStack(sample,identity,fluid)){return NeiPlanAdapter.copySingleStack(sample);}
            }
        }
        return null;
    }

    private static String stackIdentity(Object stack,boolean fluid) throws ReflectiveOperationException {
        if(stack==null){return null;}
        if(fluid){return NeiPlanAdapter.displayedFluidIdentity(stack);}
        return (String)new PlayerInventoryReader().captureStack(NeiPlanAdapter.copySingleStack(stack)).get("identity");
    }

    private static boolean matchesStack(Object stack,String identity,boolean fluid) {
        try{return identity.equals(stackIdentity(stack,fluid));}
        catch(ReflectiveOperationException|RuntimeException unsupported){return false;}
    }

    private static Object panel() throws ReflectiveOperationException {
        Object value=field(type(NEI+"ItemPanels"),"bookmarkPanel").get(null);
        if(value==null||value.getClass()!=type(NEI+"BookmarkPanel")){throw failure("NEI 书签不可用");}
        return value;
    }

    private static Object storage() throws ReflectiveOperationException {
        Object value=read(panel(),"storage");
        if(value==null||value.getClass()!=type(NEI+"bookmark.BookmarkStorage")){throw failure("NEI 书签存储不可用");}
        return value;
    }

    /** 普通界面只分片检查变化。跨刻观察不能发布身份或作为许可，实际使用前仍走完整核验。 */
    static final class BookmarkObserver {
        private Object screen;
        private boolean dirty=true,settled;
        private int delay=2,page,row,complete;
        private Map<Object,IndexedGroup> baseline;
        private Map<Object,Integer> ordinals;

        private void restart(){
            page=row=complete=0;
            ordinals=null;
        }

        boolean needsRefresh(){return dirty||baseline!=bookmarkIndex;}

        int tick(Object current)throws ReflectiveOperationException {
            if(current!=screen){
                screen=current;
                delay=2;settled=false;restart();
                return 0;
            }
            if(settled){return 0;}
            if(delay>0){delay--;return 0;}
            // 主动打开树等路径已重新核实的索引可直接接替观察基线。
            if(baseline!=bookmarkIndex){
                baseline=bookmarkIndex;dirty=bookmarkFields==null;restart();
            }
            if(dirty){
                if(current==null){
                    delay=4;
                    if(refreshBookmarkGroups(false)){
                        baseline=bookmarkIndex;settled=true;dirty=false;restart();
                    }
                }
                return 0;
            }
            long deadline=System.nanoTime()+1000000L;
            Object store=storage();
            Object file=read(store,"bookmarkFile");
            List<?> pages=list(read(store,"namespaces"),MAX_NAMESPACES,"NEI 书签命名空间超限");
            Object settings=field(type(NEI+"NEIClientConfig"),"world").get(null);
            if(!(file instanceof java.io.File)||settings==null
                    ||!BOOKMARK_GROUPS.sameBook(pages,read(settings,"nbt"),(java.io.File)file)){
                dirty=true;return 0;
            }
            if(ordinals==null){ordinals=new IdentityHashMap<>();}
            int checked=0;
            while(page<pages.size()&&checked<64&&(checked==0||System.nanoTime()<deadline)){
                Object grid=pages.get(page);
                List<?> items=list(bookmarkFields.items.get(grid),MAX_ENTRIES,"NEI 书签条目过多");
                if(row>=items.size()){page++;row=0;continue;}
                Object item=items.get(row++);
                int id=bookmarkFields.itemGroup.getInt(item);
                Object group=((Map<?,?>)bookmarkFields.groups.get(grid)).get(id);
                IndexedGroup saved=baseline.get(group);
                int ordinal=ordinals.getOrDefault(group,0);
                checked++;
                if(saved==null||saved.grid!=grid||saved.group.page!=page||saved.group.id!=id
                        ||!saved.observe(ordinal,item,current==null)){
                    dirty=true;break;
                }
                ordinals.put(group,ordinal+1);
                if(ordinal+1==saved.size()){complete++;}
                // 原生回退可能调用第三方序列化，一刻最多核一行，浏览时只比较原生对象。
                if(saved.fallback!=null&&current==null){break;}
            }
            if(page>=pages.size()){
                dirty=complete!=baseline.size();
                settled=!dirty&&current==null;
                delay=4;restart();
            }
            return checked;
        }
    }

    static boolean refreshBookmarkGroups(boolean changed)throws ReflectiveOperationException {
        Object bookmarkStorage=storage();
        Object originalFile=read(bookmarkStorage,"bookmarkFile");
        List<?> pages=list(read(bookmarkStorage,"namespaces"),MAX_NAMESPACES,"NEI 书签命名空间超限");
        Object settings=field(type(NEI+"NEIClientConfig"),"world").get(null);
        if(!(originalFile instanceof java.io.File)||settings==null){return false;}
        Object config=read(settings,"nbt");
        if(config==null){return false;}
        if(bookmarkFields==null){bookmarkFields=new BookmarkFields();}
        BookmarkFields fields=bookmarkFields;
        BOOKMARK_GROUPS.checkStorage();
        boolean sameBook=BOOKMARK_GROUPS.sameBook(pages,config,(java.io.File)originalFile);
        if(!sameBook){bookmarkIndex.clear();outputGroups.clear();badgeRows.clear();}
        Map<Object,IndexedGroup> next=new IdentityHashMap<>();
        List<NeiBookmarkGroups.Group> groups=new ArrayList<>();
        int total=0;
        for(int page=0;page<pages.size();page++){
            Object grid=pages.get(page);
            List<?> items=list(fields.items.get(grid),MAX_ENTRIES,"NEI 书签条目过多");
            total+=items.size();
            if(total>MAX_ENTRIES){throw failure("NEI 书签总数过多，无法核对组身份");}
            Map<Integer,List<Object>> rows=new LinkedHashMap<>();
            for(Object item:items){rows.computeIfAbsent(fields.itemGroup.getInt(item),unused->new ArrayList<>()).add(item);}
            Map<?,?> nativeGroups=(Map<?,?>)fields.groups.get(grid);
            for(Map.Entry<Integer,List<Object>> entry:rows.entrySet()){
                Object group=nativeGroups.get(entry.getKey());
                if(group==null){continue;}
                IndexedGroup cached=bookmarkIndex.get(group);
                if(cached==null||!cached.matches(grid,page,entry.getKey(),entry.getValue())){
                    cached=new IndexedGroup(grid,group,page,entry.getKey(),entry.getValue());
                    changed=true;
                }
                if(next.put(group,cached)!=null){throw failure("NEI 书签组出现在多个位置");}
                groups.add(cached.group);
            }
        }
        if(!sameBook||changed||next.size()!=bookmarkIndex.size()){
            BOOKMARK_GROUPS.refresh(pages,config,(java.io.File)originalFile,groups);
            for(IndexedGroup old:bookmarkIndex.values()){
                if(next.get(old.group.nativeGroup)!=old){old.removeOutputs();}
            }
            for(IndexedGroup current:next.values()){
                if(bookmarkIndex.get(current.group.nativeGroup)!=current){badgeRows.putAll(current.badges);}
            }
            bookmarkIndex=next;
        }
        return true;
    }

    // 原生组编号可复用。仅凭已核实的原生对象和完整配方键匹配，不反查同名物品。
    static final class BadgeRow {
        final IndexedGroup owner;
        final int ordinal;
        final String key;
        final Object recipe;
        boolean valid=true;
        BadgeRow(IndexedGroup owner,int ordinal,String key,Object recipe){
            this.owner=owner;this.ordinal=ordinal;this.key=key;this.recipe=recipe;
        }
        boolean fallback(){return owner.fallback!=null;}
        void check(){
            valid=false;
            if(bookmarkIndex.get(owner.group.nativeGroup)!=owner){return;}
            try{
                if(owner.fallback==null){
                    IndexedRow row=owner.rows.get(ordinal);
                    valid=row.sameRecipe(row.row);
                }else{
                    Object item=owner.originals.get(ordinal);
                    com.google.gson.JsonObject encoded=(com.google.gson.JsonObject)bookmarkFields.itemJson.invoke(item);
                    valid=encoded.has("recipeId")&&key.equals(encoded.get("recipeId").toString());
                }
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){valid=false;}
        }
    }

    static boolean configured(Object item,BookmarkBadges badges){
        BadgeRow saved=badgeRows.get(item);
        if(saved==null){return false;}
        IndexedGroup indexed=saved.owner;
        NeiBookmarkGroups.Group group=indexed.group;
        try{
            return bookmarkFields.itemGroup.getInt(item)==group.id
                    &&((Map<?,?>)bookmarkFields.groups.get(indexed.grid)).get(group.id)==group.nativeGroup
                    &&bookmarkFields.recipe.get(item)==saved.recipe
                    &&"RESULT".equals(((Enum<?>)bookmarkFields.itemType.get(item)).name())
                    &&badges.configured(BOOKMARK_GROUPS.scope(group.nativeGroup),saved.key)
                    &&badges.visible(saved);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){return false;}
    }

    // 网格遮罩与布局会随界面反复重建。按组核验原生行及可变栈，只有变化组需要重新序列化。
    private static final class IndexedGroup {
        final Object grid;
        final NeiBookmarkGroups.Group group;
        final List<IndexedRow> rows=new ArrayList<>();
        final Map<Object,BadgeRow> badges=new IdentityHashMap<>();
        List<String> fallback;
        List<Object> originals;

        IndexedGroup(Object grid,Object nativeGroup,int page,int id,List<Object> items)throws ReflectiveOperationException {
            this.grid=grid;
            List<String> encoded=new ArrayList<>();
            group=bookmarkGroup(nativeGroup,page,id,items,encoded,this);
            try{
                for(Object item:items){rows.add(new IndexedRow(item));}
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){
                // 未适配的第三方栈仍按 NEI 原生格式重读，不能用不完整的快照确认相同。
                rows.clear();
                fallback=encoded;
                originals=new ArrayList<>(items);
            }
        }
        int size(){return fallback==null?rows.size():fallback.size();}
        boolean observe(int ordinal,Object item,boolean verify)throws ReflectiveOperationException {
            if(ordinal>=size()){return false;}
            if(fallback==null){return rows.get(ordinal).current(item);}
            if(originals.get(ordinal)!=item){return false;}
            if(!verify){return true;}
            com.google.gson.JsonObject encoded=(com.google.gson.JsonObject)bookmarkFields.itemJson.invoke(item);
            encoded.remove("groupId");
            return fallback.get(ordinal).equals(encoded.toString());
        }
        void removeOutputs(){
            for(Object item:badges.keySet()){badgeRows.remove(item);}
            for(IndexedRow row:rows){
                if(row.itemOutput!=null){row.itemOutput.remove(this);}
                if(row.classifiedOutput!=null){row.classifiedOutput.remove(this);}
            }
        }
        boolean matches(Object current,int page,int id,List<Object> items){
            if(grid!=current||group.page!=page||group.id!=id||rows.size()!=items.size()){return false;}
            try{
                for(int i=0;i<rows.size();i++){
                    if(!rows.get(i).matches(items.get(i))){return false;}
                }
                return true;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){return false;}
        }
    }

    private static final class IndexedRow {
        IndexedOutput itemOutput,classifiedOutput;
        final Object row,type,stack,recipe;
        final long multiplier;
        final List<?> ingredients;
        final Object[] inputs;
        final List<NeiPlanAdapter.RawStack> stacks=new ArrayList<>();

        IndexedRow(Object item)throws ReflectiveOperationException {
            row=item;type=bookmarkFields.itemType.get(item);
            multiplier=bookmarkFields.multiplier.getLong(item);
            stack=bookmarkFields.stack.get(item);
            freeze(stack);
            recipe=bookmarkFields.recipe.get(item);
            if(recipe==null){ingredients=Collections.emptyList();inputs=NONE;return;}
            freeze(read(recipe,"result"));
            ingredients=list(read(recipe,"ingredients"),MAX_INDEXED_INGREDIENTS,"该配方按原生书签重新核对");
            inputs=ingredients.toArray();
            for(Object input:inputs){freeze(input);}
        }
        private void freeze(Object value)throws ReflectiveOperationException {
            if(value==null){return;}
            ClassLoader loader=value.getClass().getClassLoader();
            stacks.add(new NeiPlanAdapter.RawStack(value,Class.forName("net.minecraft.item.ItemStack",false,loader),
                    Class.forName("net.minecraft.item.Item",false,loader),Class.forName("net.minecraft.nbt.NBTTagCompound",false,loader),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate",false,loader),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate",false,loader),true,true,true));
        }
        boolean current(Object item){
            try{return matches(item);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){return false;}
        }
        boolean matches(Object item)throws ReflectiveOperationException {
            return multiplier==bookmarkFields.multiplier.getLong(item)&&sameRecipe(item);
        }
        boolean sameRecipe(Object item)throws ReflectiveOperationException {
            if(item!=row||type!=bookmarkFields.itemType.get(item)||stack!=bookmarkFields.stack.get(item)
                    ||recipe!=bookmarkFields.recipe.get(item)
                    ||ingredients.size()!=inputs.length){return false;}
            // NEI 2.8.175 的 RecipeId.result 和 ingredients 字段为 final，列表元素及原生栈仍可原位修改。
            for(int i=0;i<inputs.length;i++){if(inputs[i]!=ingredients.get(i)){return false;}}
            for(NeiPlanAdapter.RawStack value:stacks){if(!value.unchanged()){return false;}}
            return true;
        }
    }

    private static NeiBookmarkGroups.Group bookmarkGroup(Object group,int page,int id,List<?> items)throws ReflectiveOperationException {
        return bookmarkGroup(group,page,id,items,new ArrayList<>(),null);
    }

    private static NeiBookmarkGroups.Group bookmarkGroup(Object group,int page,int id,List<?> items,List<String> rows,IndexedGroup indexed)
            throws ReflectiveOperationException {
        List<Object> results=new ArrayList<>();
        List<String> recipeRows=new ArrayList<>();
        List<String> resultKeys=new ArrayList<>();
        Set<String> badgeRecipes=new HashSet<>();
        for(Object item:items){
            com.google.gson.JsonObject serialized=(com.google.gson.JsonObject)bookmarkFields.itemJson.invoke(item);
            serialized.remove("groupId");
            rows.add(serialized.toString());
            serialized.remove("multiplier");
            recipeRows.add(serialized.toString());
            if("RESULT".equals(((Enum<?>)bookmarkFields.itemType.get(item)).name())){
                results.add(item);
                resultKeys.add(NeiBookmarkGroups.digest(Collections.singletonList(serialized.toString())));
                // 按 NEI 计算顺序只保留每个配方的首个有效结果，翻页不把角标转移给副产物。
                if(indexed!=null&&serialized.has("recipeId")&&serialized.get("recipeId").isJsonObject()
                        &&(!serialized.has("factor")||serialized.get("factor").getAsLong()>0)
                        &&(!serialized.has("chance")||serialized.get("chance").getAsLong()>0)){
                    String key=serialized.get("recipeId").toString();
                    if(badgeRecipes.add(key)){
                        indexed.badges.put(item,new BadgeRow(indexed,rows.size()-1,key,bookmarkFields.recipe.get(item)));
                    }
                }
            }
        }
        return new NeiBookmarkGroups.Group(group,page,id,NeiBookmarkGroups.digest(rows),NeiBookmarkGroups.digest(recipeRows),results,resultKeys);
    }

    /** 只接受当前原生书签存储中的真实组，分离预览的来源由检索捕获。 */
    static Object nativeTreeGroup(Object screen)throws ReflectiveOperationException {
        Object bookmarkStorage=storage();
        if(!(read(bookmarkStorage,"bookmarkFile") instanceof java.io.File)){throw failure("NEI 书签尚未加载");}
        Object grid=read(screen,"grid");
        int group=field(screen.getClass(),"groupId").getInt(screen);
        List<?> pages=list(read(bookmarkStorage,"namespaces"),MAX_NAMESPACES,"NEI 书签命名空间超限");
        int found=-1;
        for(int page=0;page<pages.size();page++){
            if(pages.get(page)==grid){
                if(found>=0){throw failure("NEI 书签页身份重复");}
                found=page;
            }
        }
        if(found<0||grid==null||group<0){throw failure("当前合成树无法确认 NEI 书签页");}
        Object nativeGroup=((Map<?,?>)read(grid,"groups")).get(group);
        if(nativeGroup==null){throw failure("当前合成树无法确认 NEI 书签组");}
        Map<?,?> states=(Map<?,?>)field(type(TREE+"CraftingTreeState"),"GROUP_STATES").get(null);
        if(states.get(nativeGroup)!=read(screen,"uiState")){throw failure("当前合成树的 NEI 书签组已变化");}
        return nativeGroup;
    }

    static Set<String> activeScopes(String current){
        if(current==null){return Collections.emptySet();}
        Set<String> scopes=BOOKMARK_GROUPS.activeScopes();
        return scopes.contains(current)?scopes:Collections.emptySet();
    }

    static String treeScope(Object screen)throws ReflectiveOperationException {
        if(!refreshBookmarkGroups(false)){throw failure("NEI 书签尚未加载");}
        Object nativeGroup=nativeTreeGroup(screen);
        return BOOKMARK_GROUPS.scope(nativeGroup);
    }

    /** 只读取已跟踪的组身份，避免配置交接凭证重复刷新整本书签。 */
    static String knownTreeScope(Object screen)throws ReflectiveOperationException {
        return BOOKMARK_GROUPS.scope(nativeTreeGroup(screen));
    }

    static OpenGroup openGroup(Object screen)throws ReflectiveOperationException {
        if(!refreshBookmarkGroups(true)){throw failure("NEI 书签尚未加载");}
        Object nativeGroup=nativeTreeGroup(screen);
        Object grid=read(screen,"grid");
        int id=field(screen.getClass(),"groupId").getInt(screen);
        List<?> pages=(List<?>)read(storage(),"namespaces");
        int page=0;
        while(pages.get(page)!=grid){page++;}
        List<Object> rows=new ArrayList<>();
        for(Object row:(List<?>)read(grid,"bookmarkItems")){
            if(((Integer)read(row,"groupId")).intValue()==id){rows.add(row);}
        }
        NeiBookmarkGroups.Group group=bookmarkGroup(nativeGroup,page,id,rows);
        boolean legacy=BOOKMARK_GROUPS.legacyEligible(group);
        return new OpenGroup(BOOKMARK_GROUPS.enroll(group),legacy);
    }

    static final class OpenGroup {
        final String scope;
        final boolean legacyEligible;
        OpenGroup(String scope,boolean legacyEligible){this.scope=scope;this.legacyEligible=legacyEligible;}
    }

    private static final class BookmarkFields {
        private final Class<?> grid=type(NEI+"bookmark.BookmarkGrid"), item=type(NEI+"bookmark.BookmarkItem");
        final Field items=field(grid,"bookmarkItems"), groups=field(grid,"groups");
        final Field itemGroup=field(item,"groupId"), itemType=field(item,"type"), stack=field(item,"itemStack");
        final Field recipe=field(item,"recipeId"), multiplier=field(item,"multiplier");
        final Method itemJson=method(item,"toJsonObject");

        BookmarkFields()throws ReflectiveOperationException { }
    }

    private static List<?> list(Object value,int cap,String reason) throws ReflectiveOperationException {
        if(!(value instanceof List<?>)||((List<?>)value).size()>cap){throw failure(reason);}
        return (List<?>)value;
    }

    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
    private static Class<?> type(String className) throws ClassNotFoundException {return Class.forName(className);}
    private static Object read(Object target,String name) throws ReflectiveOperationException {return field(target.getClass(),name).get(target);}
    private static Field field(Class<?> owner,String... names) throws NoSuchFieldException {
        return ConfigurationClient.NativeUi.field(owner,names);
    }
    private static Method method(Class<?> owner,String name,Class<?>... args) throws NoSuchMethodException {
        for(Class<?> parent=owner;parent!=null;parent=parent.getSuperclass()){
            try {
                Method value=parent.getDeclaredMethod(name,args);
                value.setAccessible(true);
                return value;
            }catch(NoSuchMethodException absent){/* 本版有些接口定义在原生父类。 */}
        }
        throw new NoSuchMethodException(owner.getName()+"."+name);
    }

    private static final class Native implements OutputReader {
        private final Class<?> gridType=type(NEI+"bookmark.BookmarkGrid");
        private final Class<?> groupType=type(NEI+"bookmark.BookmarkGroup");
        private final Class<?> itemTypeClass=type(NEI+"bookmark.BookmarkItem");
        private final Class<?> itemTypeEnum=type(NEI+"bookmark.BookmarkItem$BookmarkItemType");
        private final Class<?> recipeType=type(NEI+"recipe.Recipe$RecipeId");
        private final Class<?> stackType=type("net.minecraft.item.ItemStack");
        private final Class<?> screenType=type("net.minecraft.client.gui.GuiScreen");
        private final Class<?> containerType=type("net.minecraft.client.gui.inventory.GuiContainer");
        private final Class<?> treeType=type(TREE+"GuiCraftingTree");
        private final Class<?> treeSlot=type(TREE+"ItemTreeSlot");
        private final Class<?> statsType=type(TREE+"StatsPanel");
        private final Class<?> canvasType=type(TREE+"CraftingTreeCanvas");
        private final Class<?> stateType=type(TREE+"CraftingTreeState");
        private final Class<?> cameraType=type(TREE+"Camera");
        private final Class<?> minecraftType=type("net.minecraft.client.Minecraft");
        private final Class<?> fontType=type("net.minecraft.client.gui.FontRenderer");
        private final Class<?> tooltips=type(NEI+"guihook.GuiContainerManager");

        private final Constructor<?> treeCtor=constructor(treeType,screenType,gridType,int.class);
        private final Constructor<?> groupCtor=constructor(groupType,type(NEI+"BookmarkPanel$BookmarkViewMode"),boolean.class);
        private final Constructor<?> itemCtor=constructor(itemTypeClass,int.class,long.class,long.class,long.class,stackType,Map.class,recipeType,itemTypeEnum);
        private final Constructor<?> recipeCtor=constructor(recipeType,stackType,String.class,List.class);
        private final Method getClient=ConfigurationClient.NativeUi.method(minecraftType,NONE,"getMinecraft","func_71410_x");
        private final Method stackCopy=ConfigurationClient.NativeUi.method(stackType,NONE,"copy","func_77946_l");
        private final Method isFluidDisplay=method(type(NEI+"recipe.StackInfo"),"isFluidDisplayItem",stackType);
        private final Field clientFont=field(minecraftType,"fontRenderer","field_71466_p");
        private final Field screenClient=field(screenType,"mc","field_146297_k");
        private final Field screenWidth=field(screenType,"width","field_146294_l");
        private final Field screenHeight=field(screenType,"height","field_146295_m");
        private final Field gridItems=field(gridType,"bookmarkItems"), gridGroups=field(gridType,"groups");
        private final Field itemGroup=field(itemTypeClass,"groupId"), itemType=field(itemTypeClass,"type"), itemStack=field(itemTypeClass,"itemStack");
        private final Field itemMultiplier=field(itemTypeClass,"multiplier"),itemRecipe=field(itemTypeClass,"recipeId");
        private final Object resultType=field(itemTypeEnum,"RESULT").get(null);
        private final Method rebuild=method(treeType,"rebuildTree",treeSlot), treeHoverStack=method(treeType,"getItemStackMouseOver",XY);
        private final Field treeGrid=field(treeType,"grid");
        private final Field treeCanvas=field(treeType,"canvas"), treeStats=field(treeType,"statsPanel"), treeState=field(treeType,"uiState");
        private final Field treeStatsVisible=field(treeType,"statsPanelVisible");
        private final Field treeMath=field(treeType,"math"), treeHoveredNode=field(treeType,"hoveredNode"), treeHoveredBadge=field(treeType,"hoveredBadgeHandler");
        private final Field stateCamera=field(stateType,"camera"), stateCollapsed=field(stateType,"collapsedItems"), stateSections=field(stateType,"visibleStatsSections");
        private final Field canvasGraph=field(canvasType,"graph"), canvasWidth=field(canvasType,"treeWidth"), canvasHeight=field(canvasType,"treeHeight");
        private final Field cameraZoom=field(cameraType,"zoomLevel"), cameraX=field(cameraType,"scrollX"), cameraY=field(cameraType,"scrollY");
        private final Field statsHeight=field(statsType,"h");
        private final Object background=field(treeType,"BG_TEXTURE").get(null);
        private final Method drawBackground=method(background.getClass(),"draw",BOUNDS), canvasViewport=method(canvasType,"setViewport",BOUNDS);
        private final Method canvasContains=method(canvasType,"isInWidget",XY), canvasNode=method(canvasType,"getNodeMouseOver",Point2D.class);
        private final Method canvasBadge=method(canvasType,"getHandlerBadgeMouseOver",Point2D.class), statsStack=method(statsType,"getStackMouseOver",XY);
        private final Method canvasDraw=method(canvasType,"draw",Point2D.class,Set.class,type(TREE+"SearchResult"),boolean.class,treeSlot,treeSlot);
        private final Method statsRebuild=method(statsType,"rebuild",type(NEI+"recipe.chain.RecipeChainMath"),type(TREE+"CraftingTreeGraph"),boolean.class,
                Set.class,int.class,int.class,int.class,int.class);
        private final Method statsDraw=method(statsType,"draw",XY);
        private final Method statsCanScroll=method(statsType,"canScrollHorizontal");
        private final Method statsContains=method(statsType,"contains",XY);
        private final Method statsWheel=method(statsType,"onMouseWheel",int.class,int.class,int.class);
        private final Method treeTooltip=method(treeType,"handleTooltip",containerType,int.class,int.class,List.class);
        private final Method treeItemTooltip=method(treeType,"handleItemTooltip",containerType,stackType,int.class,int.class,List.class);
        private final Method itemTooltip=method(tooltips,"itemDisplayNameMultiline",stackType,containerType,boolean.class);
        private final Method itemCountTooltip=method(tooltips,"applyItemCountDetails",List.class,stackType);
        private final Method itemFont=method(tooltips,"getFontRenderer",stackType);
        private final Method drawTooltip=method(type("codechicken.lib.gui.GuiDraw"),"drawMultilineTip",fontType,int.class,int.class,List.class);

        Native() throws ReflectiveOperationException { }

        @Override public String outputKey(Object entry,Object stack,boolean items,boolean fluids)throws ReflectiveOperationException {
            // 纯物品检索保持原生物品路径。混合查询先分类，纯流体检索不解析普通物品身份。
            boolean fluid=fluids&&Boolean.TRUE.equals(isFluidDisplay.invoke(null,stack));
            if(!fluid&&!items){return null;}
            String identity=fluid?NeiPlanAdapter.bookmarkFluidIdentity(entry):NeiPlanAdapter.recipeItemIdentity(stack);
            return identity==null?null:(fluid?"f:":"i:")+identity;
        }

        Object client() throws ReflectiveOperationException {return getClient.invoke(null);}

        @SuppressWarnings("unchecked")
        Object detachedTree(Object grid,int groupId,Object[] source,List<Integer> positions) throws ReflectiveOperationException {
            Object original=((Map<?,?>)gridGroups.get(grid)).get(groupId);
            if(original==null||read(original,"crafting")==null){return null;}
            Object group=groupCtor.newInstance(read(original,"viewMode"),true);
            Map<Object,Object> recipes=new IdentityHashMap<Object,Object>();
            Set<Object> collapsed=new HashSet<Object>();
            for(Object value:(Set<?>)read(original,"collapsedRecipes")){collapsed.add(copyRecipe(value,recipes));}
            field(groupType,"collapsedRecipes").set(group,collapsed);
            Object privateGrid=gridType.getConstructor().newInstance();
            ((Map<Integer,Object>)gridGroups.get(privateGrid)).put(groupId,group);
            // 本版 createChainItems 按原绝对索引放入 HashMap，rebuildTree 消费 values 的顺序。
            Map<Integer,Object> absolute=new HashMap<>();
            for(int index:positions){
                absolute.put(index,copyItem(source[index],groupId,recipes));
            }
            gridItems.set(privateGrid,compactChainRows(absolute));
            return screen(privateGrid,groupId);
        }

        Object screen(Object privateGrid,int groupId)throws ReflectiveOperationException {
            Object screen=treeCtor.newInstance(null,privateGrid,groupId);
            screenClient.set(screen,client());
            // 只调用原生的树重建层，避免 initGui 注册真实容器或切换顶层界面。
            screenWidth.setInt(screen,320);
            screenHeight.setInt(screen,240);
            rebuild.invoke(screen,new Object[]{null});
            return screen;
        }

        private Object copyItem(Object value,int groupId,Map<Object,Object> recipes) throws ReflectiveOperationException {
            Map<?,?> source=(Map<?,?>)read(value,"permutations");
            if(source!=null&&source.size()>4096){throw failure("补料树物品候选超限");}
            Map<Object,Object> perm=source==null?null:new LinkedHashMap<Object,Object>();
            if(source!=null){
                for(Map.Entry<?,?> entry:source.entrySet()){perm.put(entry.getKey(),copyStack(entry.getValue()));}
            }
            return itemCtor.newInstance(groupId,read(value,"multiplier"),read(value,"factor"),read(value,"chance"),
                    copyStack(itemStack.get(value)),perm,copyRecipe(read(value,"recipeId"),recipes),itemType.get(value));
        }

        private Object copyRecipe(Object recipe,Map<Object,Object> recipes) throws ReflectiveOperationException {
            if(recipe==null||recipes.containsKey(recipe)){return recipes.get(recipe);}
            List<Object> ingredients=new ArrayList<Object>();
            for(Object stack:list(read(recipe,"ingredients"),4096,"补料树配方原料超限")){
                ingredients.add(copyStack(stack));
            }
            Object copy=recipeCtor.newInstance(copyStack(read(recipe,"result")),read(recipe,"handlerName"),ingredients);
            recipes.put(recipe,copy);
            return copy;
        }

        private Object copyStack(Object stack) throws ReflectiveOperationException {
            if(stack==null){return null;}
            return stackCopy.invoke(stack);
        }

        private static Constructor<?> constructor(Class<?> owner,Class<?>... args) throws NoSuchMethodException {
            Constructor<?> value=owner.getDeclaredConstructor(args);
            value.setAccessible(true);
            return value;
        }
    }
}
