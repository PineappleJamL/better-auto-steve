package org.betterautosteve.client;

import java.io.File;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** 复现书签页频繁重排但只有少数组实际变化。隔离原生类，直接调用正式身份刷新入口。 */
public final class NeiBookmarkIncrementalTest {
    private NeiBookmarkIncrementalTest(){ }
    public static void main(String[] args)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"bookmark-refresh-");
        List<String> options=new ArrayList<>(java.util.Arrays.asList("-proc:none","-d",folder.toString()));
        String[][] sources={
            {"ItemPanels","package codechicken.nei; public class ItemPanels {static BookmarkPanel bookmarkPanel=new BookmarkPanel();"
                +"public Object nbt=this; public String getString(String key){return \"\";} public void setString(String key,String value){}}"
                +"class BookmarkPanel {Object storage=new codechicken.nei.bookmark.BookmarkStorage();}"
                +"class NEIClientConfig {static Object world=new ItemPanels();}"},
            {"BookmarkStorage","package codechicken.nei.bookmark; import java.util.*; public class BookmarkStorage {"
                +"public static int writes,reads; public static List<BookmarkGrid> namespaces=new ArrayList<>();"
                +"public static Object bookmarkFile=new java.io.File(\"a.ini\");"
                +"public BookmarkStorage(){for(int i=0;i<11;i++)namespaces.add(new BookmarkGrid(i==10?74:78));}}"
                +"class BookmarkGrid {BookmarkGrid gridGenerator=this; Object gridMask=new Object();boolean isDirty;"
                +"Map<Integer,Object> groups=new LinkedHashMap<>();List<BookmarkItem> bookmarkItems=new AbstractList<BookmarkItem>(){"
                +"final List<BookmarkItem> data=new ArrayList<>();public int size(){return data.size();}"
                +"public BookmarkItem get(int i){BookmarkStorage.reads++;return data.get(i);}"
                +"public void add(int i,BookmarkItem v){data.add(i,v);}public BookmarkItem remove(int i){return data.remove(i);}"
                +"public BookmarkItem set(int i,BookmarkItem v){return data.set(i,v);}};"
                +"BookmarkGrid(int n){for(int i=0;i<n;i++){int id=i/13+1;groups.computeIfAbsent(id,k->new Object());bookmarkItems.add(new BookmarkItem(id,i));}}}"
                +"class BookmarkItem {enum Type{RESULT} Type type=Type.RESULT;int groupId;long multiplier=1;"
                +"net.minecraft.item.ItemStack itemStack=new net.minecraft.item.ItemStack();RecipeId recipeId=new RecipeId();"
                +"int index;BookmarkItem(int id,int i){groupId=id;index=i;} com.google.gson.JsonObject toJsonObject(){BookmarkStorage.writes++;"
                +"com.google.gson.JsonObject o=new com.google.gson.JsonObject();o.addProperty(\"multiplier\",multiplier);"
                +"if(index==13)o.addProperty(\"factor\",0);if(index==14)o.addProperty(\"chance\",0);"
                +"com.google.gson.JsonObject key=new com.google.gson.JsonObject();key.addProperty(\"handlerName\",recipeId.ingredients.get(0).itemDamage==0?\"machine\":\"changed\");o.add(\"recipeId\",key);"
                +"o.addProperty(\"damage\",itemStack.itemDamage);o.addProperty(\"ingredient\",recipeId.ingredients.get(0).itemDamage);return o;}}"
                +"class RecipeId {final net.minecraft.item.ItemStack result=new net.minecraft.item.ItemStack();"
                +"final List<net.minecraft.item.ItemStack> ingredients=Collections.singletonList(new net.minecraft.item.ItemStack());}"},
            {"Item","package net.minecraft.item; public class Item {}"},
            {"ItemStack","package net.minecraft.item; public class ItemStack {private Item item=new Item();"
                +"private cpw.mods.fml.common.registry.RegistryDelegate delegate=new cpw.mods.fml.common.registry.RegistryDelegate.Delegate(item);"
                +"public int itemDamage,stackSize=1;public net.minecraft.nbt.NBTTagCompound stackTagCompound;}"},
            {"NBTTagCompound","package net.minecraft.nbt; public class NBTTagCompound {"
                +"public java.util.Map<String,Object> tagMap=new java.util.HashMap<>();"
                +"public void change(){tagMap.put(\"changed\",new NBTTagCompound());}"
                +"public Object copy(){NBTTagCompound dup=new NBTTagCompound();dup.tagMap.putAll(tagMap);return dup;}"
                +"public int hashCode(){return tagMap.hashCode();} public boolean equals(Object x){return x instanceof NBTTagCompound"
                +"&&tagMap.equals(((NBTTagCompound)x).tagMap);}}"},
            {"RegistryDelegate","package cpw.mods.fml.common.registry; public interface RegistryDelegate {"
                +"final class Delegate implements RegistryDelegate {Object referant;String name=\"mod:item\";Class<?> type=net.minecraft.item.Item.class;"
                +"public Delegate(Object item){referant=item;}}}"}
        };
        for(String[] source:sources){
            Path file=folder.resolve(source[0]+".java");Files.write(file,source[1].getBytes(StandardCharsets.UTF_8));options.add(file.toString());
        }
        if(javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,options.toArray(new String[0]))!=0){
            throw new AssertionError("书签结构夹具编译失败");
        }
        List<URL> urls=new ArrayList<>();urls.add(folder.toUri().toURL());
        for(String entry:System.getProperty("java.class.path").split(File.pathSeparator)){urls.add(new File(entry).toURI().toURL());}
        try(URLClassLoader loader=new URLClassLoader(urls.toArray(new URL[0]),NeiBookmarkIncrementalTest.class.getClassLoader().getParent())){
            loader.loadClass(NeiBookmarkIncrementalTest.class.getName()).getMethod("run").invoke(null);
        }
    }

    public static void run()throws Exception {
        Class<?> book=Class.forName("codechicken.nei.bookmark.BookmarkStorage");
        Field writes=book.getField("writes");
        NeiSupplyCatalog.BookmarkObserver observer=new NeiSupplyCatalog.BookmarkObserver();
        Object inventory=new Object();
        for(int i=0;i<12;i++){observer.tick(inventory);}
        check(writes.getInt(null)==0,"无初始缓存时打开背包也不能构建整本索引");
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==854,"首次应完整读取所有行");
        Object page=((List<?>)book.getField("namespaces").get(null)).get(0);
        List<?> rows=(List<?>)field(page,"bookmarkItems").get(page);
        Object item=rows.get(0);
        Field groups=NeiSupplyCatalog.class.getDeclaredField("BOOKMARK_GROUPS");groups.setAccessible(true);
        Field index=NeiSupplyCatalog.class.getDeclaredField("bookmarkIndex");index.setAccessible(true);
        Object nativeGroup=((java.util.Map<?,?>)field(page,"groups").get(page)).get(1);
        Object indexed=((java.util.Map<?,?>)index.get(null)).get(nativeGroup);
        String scope=((NeiBookmarkGroups)groups.get(null)).enroll((NeiBookmarkGroups.Group)field(indexed,"group").get(indexed));
        BookmarkBadges badges=new BookmarkBadges();
        badges.tick(book,"episode","world","player",0,null,inventory,Runnable::run);
        java.lang.reflect.Method remember=BookmarkBadges.class.getDeclaredMethod("remember",String.class,java.util.Set.class);
        remember.setAccessible(true);
        remember.invoke(badges,scope,java.util.Collections.singleton("{\"handlerName\":\"machine\"}"));
        check(NeiSupplyCatalog.configured(item,badges)&&!NeiSupplyCatalog.configured(rows.get(13),badges),
                "仅已登记组内对应结果行显示角标");
        for(int i=1;i<13;i++){
            check(!NeiSupplyCatalog.configured(rows.get(i),badges),"同组重复结果与副产物不能再次显示角标");
        }
        Object otherGroup=((java.util.Map<?,?>)field(page,"groups").get(page)).get(2);
        Object other=((java.util.Map<?,?>)index.get(null)).get(otherGroup);
        String otherScope=((NeiBookmarkGroups)groups.get(null)).enroll((NeiBookmarkGroups.Group)field(other,"group").get(other));
        remember.invoke(badges,otherScope,java.util.Collections.singleton("{\"handlerName\":\"machine\"}"));
        check(!NeiSupplyCatalog.configured(rows.get(13),badges)&&!NeiSupplyCatalog.configured(rows.get(14),badges)
                &&NeiSupplyCatalog.configured(rows.get(15),badges)&&!NeiSupplyCatalog.configured(rows.get(16),badges),
                "首个有效结果跳过零数量、零概率产物");
        Field mask=field(page,"gridMask");
        long began=System.nanoTime();
        for(int i=0;i<20;i++){
            mask.set(page,new Object());
            field(page,"isDirty").setBoolean(page,i%2==0);
            NeiSupplyCatalog.refreshBookmarkGroups(false);
        }
        System.out.println("854 rows, 20 layout changes: serialized="+(writes.getInt(null)-854)+" elapsedNs="+(System.nanoTime()-began));
        check(writes.getInt(null)==854,"仅界面重排不应重做整本书签摘要");
        field(item,"multiplier").setLong(item,2);
        check(NeiSupplyCatalog.configured(item,badges),"倍率变化不影响已保存配方");
        badges.tick(book,"episode","world","player",0,null,inventory,Runnable::run);
        badges.tick(book,"episode","world","player",0,null,inventory,Runnable::run);
        check(NeiSupplyCatalog.configured(item,badges),"分帧核对不把倍率当作配方身份");
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==867,"只更新倍率变化的13行组");
        Object stack=field(item,"itemStack").get(item);
        field(stack,"itemDamage").setInt(stack,2);
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==880,"原位改物品损伤值应重算该组");
        Object recipe=field(item,"recipeId").get(item);
        Object ingredient=((List<?>)field(recipe,"ingredients").get(recipe)).get(0);
        field(ingredient,"itemDamage").setInt(ingredient,2);
        for(int frame=0;frame<1000;frame++){
            check(NeiSupplyCatalog.configured(item,badges),"绘制仅查已核对结果，不遍历原料或 NBT");
        }
        for(int tick=0;tick<3;tick++){badges.tick(book,"episode","world","player",0,null,inventory,Runnable::run);}
        check(!NeiSupplyCatalog.configured(item,badges),"分帧核对发现原料改变后旧角标失效");
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==893,"原位改原料身份应重算该组");
        field(item,"groupId").setInt(item,2);
        check(!NeiSupplyCatalog.configured(item,badges),"重组后不复用旧角标");
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==919,"重新分组应同时更新两组");
        rows.remove(0);NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==932,"删除条目只更新原组");
        book.getField("bookmarkFile").set(null,new File("b.ini"));
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==932+853,"切换书签文件不共享旧索引");
        Object retained=rows.get(0);
        Object retainedStack=field(retained,"itemStack").get(retained);
        Field tag=field(retainedStack,"stackTagCompound");
        Object compound=tag.getType().getDeclaredConstructor().newInstance();
        tag.set(retainedStack,compound);
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        int tagged=writes.getInt(null);
        check(tagged==932+853+12,"新增物品标签应重新读取整个所在组");
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==tagged,"未变动的原生标签应可复用");
        compound.getClass().getMethod("change").invoke(compound);
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==tagged+12,"同一标签对象原地变化不可复用");
        java.util.Collections.swap(rows,0,1);
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(writes.getInt(null)==tagged+24,"组内顺序变化须重读原生行");
        retained=rows.get(0);
        Object hugeRecipe=field(retained,"recipeId").get(retained);
        field(retained,"multiplier").setLong(retained,3);
        Object part=((List<?>)field(hugeRecipe,"ingredients").get(hugeRecipe)).get(0);
        field(hugeRecipe,"ingredients").set(hugeRecipe,java.util.Collections.nCopies(17,part));
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        Object fresh=((java.util.Map<?,?>)index.get(null)).get(nativeGroup);
        String freshScope=((NeiBookmarkGroups)groups.get(null)).enroll((NeiBookmarkGroups.Group)field(fresh,"group").get(fresh));
        remember.invoke(badges,freshScope,java.util.Collections.singleton("{\"handlerName\":\"machine\"}"));
        int before=writes.getInt(null);
        for(int frame=0;frame<1000;frame++){
            check(NeiSupplyCatalog.configured(retained,badges),"大配方绘制复用已核对结果");
        }
        check(writes.getInt(null)==before,"大配方绘制不能做序列化");
        field(part,"itemDamage").setInt(part,7);
        for(int tick=0;tick<3&&writes.getInt(null)==before;tick++){
            badges.tick(book,"episode","world","player",0,null,inventory,Runnable::run);
        }
        check(writes.getInt(null)==before+1&&!NeiSupplyCatalog.configured(retained,badges),"大配方每刻限一行并拒绝已修改原料");
        for(int size:new int[]{100,500,1000}){outputIndex(book,size);}
        System.out.println("NeiBookmarkIncrementalTest: native rows and reverse lookup passed");
    }

    private static void outputIndex(Class<?> book,int size)throws Exception {
        List<?> pages=(List<?>)book.getField("namespaces").get(null);
        java.lang.reflect.Constructor<?> constructor=pages.get(0).getClass().getDeclaredConstructor(int.class);
        constructor.setAccessible(true);
        Object grid=constructor.newInstance(size*13);
        book.getField("namespaces").set(null,java.util.Collections.singletonList(grid));
        List<?> rows=(List<?>)field(grid,"bookmarkItems").get(grid);
        java.util.Map<?,?> groups=(java.util.Map<?,?>)field(grid,"groups").get(grid);
        Field stack=field(rows.get(0),"itemStack"),damage=field(stack.get(rows.get(0)),"itemDamage");
        for(int i=0;i<size;i++){damage.setInt(stack.get(rows.get(i*13)),i);}
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        browse(book,rows,size);
        int[] reads={0};
        NeiSupplyCatalog.OutputReader reader=(entry,value,items,fluids)->{
            reads[0]++;
            if(fluids){return "f:5:water:null";}
            return "i:8:mod:wire:"+damage.getInt(value)+":null";
        };
        java.util.Set<String> target=java.util.Collections.singleton("8:mod:wire:1:null");
        NeiSupplyCatalog.OutputFilter pending=new NeiSupplyCatalog.OutputFilter(target);
        for(int pass=0;pass<3;pass++){
            NeiSupplyCatalog.OutputFilter filter=pass==1?pending:new NeiSupplyCatalog.OutputFilter(target);
            for(int i=0;i<size;i++){
                Object row=rows.get(i*13);
                check(filter.matchesBookmark(reader,groups.get(i+1),0,row,stack.get(row))==(i==1),"反向检索漏组或错组");
            }
        }
        check(reads[0]==size,"重复查询不应再次解析原生身份");
        Object first=rows.get(0);
        damage.setInt(stack.get(first),1);
        check(pending.matchesBookmark(reader,groups.get(1),0,first,stack.get(first)),"刷新前原位改栈需立即回退核验");
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        reads[0]=0;
        for(int pass=0;pass<2;pass++){
            NeiSupplyCatalog.OutputFilter filter=new NeiSupplyCatalog.OutputFilter(target);
            for(int i=0;i<size;i++){
                Object row=rows.get(i*13);
                check(filter.matchesBookmark(reader,groups.get(i+1),0,row,stack.get(row))==(i<2),"同产物多个书签组应同时命中");
            }
        }
        check(reads[0]==1,"单组改动只重新解析受影响的组");
        System.out.println("output index groups="+size+" warm identity reads=0, changed="+reads[0]);
        Object second=rows.get(1);
        for(int pass=0;pass<2;pass++){
            NeiSupplyCatalog.OutputFilter items=new NeiSupplyCatalog.OutputFilter(target);
            check(!items.matchesBookmark(reader,groups.get(1),1,second,stack.get(second)),"命中整组时不能误认不同的结果行");
            NeiSupplyCatalog.OutputFilter fluid=new NeiSupplyCatalog.OutputFilter(java.util.Collections.singleton("5:water:null"));
            check(fluid.matchesBookmark(reader,groups.get(1),0,first,stack.get(first)),"流体分类不得沿用纯物品查询身份");
            check(items.matchesBookmark(reader,groups.get(1),0,first,stack.get(first)),"混合分类不能覆盖纯物品记录");
        }
        check(reads[0]==3,"双路径应分别缓存且不能相互覆盖");
        Field index=NeiSupplyCatalog.class.getDeclaredField("outputGroups");index.setAccessible(true);
        java.util.Map<?,?> outputs=(java.util.Map<?,?>)index.get(null);
        rows.subList(0,13).clear();
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(!outputs.containsKey("f:5:water:null")&&((java.util.Set<?>)outputs.get("i:8:mod:wire:1:null")).size()==1,
                "移除组需同时撤销两种索引且保留同产物其他组");
        book.getField("bookmarkFile").set(null,new File("world-"+size+".ini"));
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        check(outputs.isEmpty(),"切换书签来源不能留存反向索引");
    }

    private static void browse(Class<?> book,List<?> rows,int size)throws Exception {
        Field writes=book.getField("writes");
        int baseline=writes.getInt(null);
        NeiSupplyCatalog.BookmarkObserver observer=new NeiSupplyCatalog.BookmarkObserver();
        Field reads=book.getField("reads");
        reads.setInt(null,0);
        long start=System.nanoTime();
        for(int i=0;i<100;i++){
            check(observer.tick(new Object())==0,"切换任意普通界面的首刻不得遍历书签");
        }
        long opening=System.nanoTime()-start;
        check(reads.getInt(null)==0,"打开当刻不得访问原生书签行");
        Object screen=new Object();
        observer.tick(screen);
        int max=0,checked=0;
        for(int i=0;i<1000&&checked<rows.size();i++){
            int count=observer.tick(screen);
            max=Math.max(max,count);checked+=count;
        }
        check(checked>=rows.size()&&max<=64,"浏览核对必须分片且不能漏尾页");
        Object item=rows.get(0);
        Field amount=field(item,"multiplier");
        amount.setLong(item,3);
        for(int i=0;i<12;i++){observer.tick(screen);}
        check(writes.getInt(null)==baseline,"浏览中不能同步重建变化的组");
        check(observer.tick(null)==0&&writes.getInt(null)==baseline,"关闭当刻不能把整本核对转移到第一帧");
        for(int i=0;i<1000&&writes.getInt(null)==baseline;i++){observer.tick(null);}
        check(writes.getInt(null)==baseline+13,"离开后仅变化的一组需要更新");
        for(int i=0;i<20;i++){check(observer.tick(null)==0,"空闲不巡扫");}
        Object recipe=field(item,"recipeId").get(item);
        Field ingredients=field(recipe,"ingredients");
        Object first=((List<?>)ingredients.get(recipe)).get(0);
        ingredients.set(recipe,java.util.Collections.nCopies(17,first));
        amount.setLong(item,4);
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        int previous=writes.getInt(null);
        observer.tick(screen);
        for(int i=0;i<10;i++){observer.tick(screen);}
        observer.tick(null);
        int maxSerialized=0;
        for(int i=0;i<rows.size()/16+50;i++){
            int count=writes.getInt(null);
            observer.tick(null);
            maxSerialized=Math.max(maxSerialized,writes.getInt(null)-count);
        }
        check(writes.getInt(null)-previous==13&&maxSerialized<=1,"不支持快照的组应逐行核对，不能触发同步重建");
        ingredients.set(recipe,java.util.Collections.singletonList(first));
        NeiSupplyCatalog.refreshBookmarkGroups(false);
        System.out.println("browse groups="+size+" opens=100 openRows=0 totalOpenNs="+opening+" maxSliceRows="+max);
    }

    private static Field field(Object owner,String name)throws ReflectiveOperationException{
        Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f;
    }
    private static void check(boolean value,String why){if(!value){throw new AssertionError(why);}}
}
