package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 仅在原生输出子页按需检索NEI物品表；不扫描世界，不重建或简化NBT身份。 */
final class NativeOutputItemPicker {
    interface Source {
        int size()throws ReflectiveOperationException;
        default String language(){return "";}
        String name(int index)throws ReflectiveOperationException;
        Object copy(int index)throws ReflectiveOperationException;
        String identity(Object copy)throws ReflectiveOperationException;
    }
    static final class Entry {
        final int index;final String name;final Object stack;
        boolean iconFailed;
        Entry(int index,String name,Object stack){this.index=index;this.name=name;this.stack=stack;}
    }
    private final Source source;
    private final int size;
    private List<Integer> matches=new ArrayList<Integer>();
    private List<Integer> searchWithin;
    private String[] normalizedNames;
    private int cachedCharacters;
    private static final int MAX_CACHED_CHARACTERS=2*1024*1024;
    private final Map<Integer,String> names=new LinkedHashMap<Integer,String>(512,.75f,true);
    private final Map<Integer,Entry> entries=new LinkedHashMap<Integer,Entry>(16,.75f,true);
    private int scanned,page;
    private String query="",search="",language;
    NativeOutputItemPicker(Source source)throws ReflectiveOperationException {
        if(source==null){throw new IllegalArgumentException("物品列表未就绪");}
        this.source=source;size=source.size();language=source.language();
        if(size<0||size>262144){throw new IllegalArgumentException("NEI物品列表超出262144项上限");}
    }
    static NativeOutputItemPicker open()throws ReflectiveOperationException {return new NativeOutputItemPicker(new NeiSource());}
    String query(){return query;}
    void query(String value){
        if(value==null){throw new IllegalArgumentException("缺少搜索文本");}
        String next=value.substring(0,Math.min(128,value.length()));if(next.equals(query)){return;}
        String normalized=normalize(next);
        query=next;
        if(normalized.equals(search)){return;}
        // 只有已扫完的结果才覆盖全部可能候选；输入很快时重新查全表，复用已读名称。
        searchWithin=complete()&&!search.isEmpty()&&normalized.startsWith(search)?matches:null;
        search=normalized;scanned=0;page=0;matches=new ArrayList<Integer>();
    }
    /** 合作预算不抢占模组方法；每帧最多128条、2ms，下一帧继续同一次搜索。 */
    void scan()throws ReflectiveOperationException {
        valid();long start=System.nanoTime();int count=0;
        while(!complete()&&count<128&&(count==0||System.nanoTime()-start<2000000L)){
            int index=searchWithin==null?scanned:searchWithin.get(scanned);scanned++;count++;
            if(search.isEmpty()||normalizedName(index).contains(search)){matches.add(index);}
        }
    }
    int scanned(){return searchWithin==null?scanned:size-searchWithin.size()+scanned;}
    int size(){return size;}
    int matches(){return matches.size();}
    boolean complete(){return scanned==(searchWithin==null?size:searchWithin.size());}
    int page(){return page;}
    int pages(){return Math.max(1,(matches.size()+7)/8);}
    void page(int value){page=Math.max(0,Math.min(pages()-1,value));}
    Entry row(int cell)throws ReflectiveOperationException {
        valid();if(cell<0||cell>=8||page*8+cell>=matches.size()){return null;}
        int index=matches.get(page*8+cell);Entry entry=entries.get(index);
        if(entry==null){
            Object copy=source.copy(index);if(copy==null){throw new IllegalStateException("候选物品无法安全复制");}
            entry=new Entry(index,name(index),copy);if(entries.size()>=16){entries.remove(entries.keySet().iterator().next());}entries.put(index,entry);
        }
        return entry;
    }
    String choose(int cell)throws ReflectiveOperationException {
        Entry entry=row(cell);if(entry==null){return null;}
        // 渲染器拿到的展示副本不作为保存依据；按原候选重新复制后取完整身份。
        Object selected=source.copy(entry.index);if(selected==null){throw new IllegalStateException("候选物品无法安全复制");}
        String identity=source.identity(selected);valid();
        if(identity==null||identity.isEmpty()||identity.length()>65536){throw new IllegalArgumentException("候选物品完整身份无法保存");}
        return identity;
    }
    /** 返回true仅关闭当前列表；不保存、不取消原生槽页，也不选择任何候选。 */
    boolean key(int key,char character){
        if(key==1){return true;}
        query(editQuery(query,key,character));
        return false;
    }
    static String editQuery(String text,int key,char character){
        if(key==14){return text.isEmpty()?"":text.substring(0,text.offsetByCodePoints(text.length(),-1));}
        if(key==211){return "";}
        if(text.length()<128&&character>=32&&character!=127&&!Character.isSurrogate(character)){return text+character;}
        return text;
    }
    private String normalizedName(int index)throws ReflectiveOperationException {
        if(normalizedNames==null){normalizedNames=new String[size];}
        String text=normalizedNames[index];
        if(text==null){
            text=normalize(name(index));
            // 限制第三方超长名称对堆的占用，未缓存的候选仍可搜索和选择。
            if(text.length()<=MAX_CACHED_CHARACTERS-cachedCharacters){
                normalizedNames[index]=text;cachedCharacters+=text.length();
            }
        }
        return text;
    }
    private String name(int index)throws ReflectiveOperationException {
        String value=names.get(index);if(value!=null){return value;}
        value=source.name(index);if(value==null||value.isEmpty()||value.length()>1024){throw new IllegalArgumentException("候选物品名称缺失或超长");}
        if(names.size()>=512){names.remove(names.keySet().iterator().next());}names.put(index,value);return value;
    }
    private void valid()throws ReflectiveOperationException {
        if(source.size()!=size){throw new IllegalStateException("NEI物品列表已更新，请关闭列表后重新打开");}
        String current=source.language();
        if(!java.util.Objects.equals(language,current)){
            language=current;names.clear();entries.clear();normalizedNames=null;cachedCharacters=0;
            searchWithin=null;matches.clear();scanned=0;page=0;
        }
    }
    private static String normalize(String value){
        StringBuilder text=new StringBuilder(value.length());
        for(int i=0;i<value.length();i++){char character=value.charAt(i);if(character=='\u00a7'&&i+1<value.length()){i++;}else{text.append(character);}}
        return text.toString().toLowerCase(Locale.ROOT);
    }
    private static final class NeiSource implements Source {
        private final Field itemsField,finishedField;
        private final List<?> items;
        private final int count;
        private final Class<?> stackType;
        NeiSource()throws ReflectiveOperationException {
            // 本地NotEnoughItems-2.8.175-GTNH：public static volatile List<ItemStack> items。
            Class<?> catalog=Class.forName("codechicken.nei.ItemList");itemsField=catalog.getField("items");finishedField=catalog.getField("loadFinished");
            Object value=itemsField.get(null);
            if(!finishedField.getBoolean(null)||!(value instanceof List<?>)){throw new IllegalStateException("NEI物品列表尚未加载完成");}
            items=(List<?>)value;count=items.size();stackType=Class.forName("net.minecraft.item.ItemStack");
        }
        @Override public String language(){return cpw.mods.fml.common.FMLCommonHandler.instance().getCurrentLanguage();}
        @Override public int size()throws ReflectiveOperationException {
            if(itemsField.get(null)!=items||items.size()!=count||!finishedField.getBoolean(null)){
                throw new IllegalStateException("NEI物品列表已更新，请关闭列表后重新打开");
            }
            return count;
        }
        private Object stack(int index)throws ReflectiveOperationException {
            size();if(index<0||index>=count){throw new IllegalArgumentException("物品索引越界");}
            Object value=items.get(index);if(!stackType.isInstance(value)){throw new IllegalStateException("NEI候选物品类型不符");}return value;
        }
        @Override public String name(int index)throws ReflectiveOperationException {
            return GameDisplayNames.stack(stack(index)).name;
        }
        @Override public Object copy(int index)throws ReflectiveOperationException {return NeiPlanAdapter.copySingleStack(stack(index));}
        @Override public String identity(Object copy)throws ReflectiveOperationException {
            size();Object identity=new PlayerInventoryReader().captureStack(copy).get("identity");
            if(!(identity instanceof String)){throw new IllegalStateException("候选物品完整身份缺失");}return (String)identity;
        }
    }
}
