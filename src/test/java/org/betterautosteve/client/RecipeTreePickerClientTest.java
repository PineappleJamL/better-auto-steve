package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;

/** 新选择页只给真实树留画布，选中值必须是具体配方编号而非列表下标。 */
public final class RecipeTreePickerClientTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node a=recipe(0,"first"),b=recipe(3,"second");
        ExecutionPlan plan=ExecutionPlan.compile("tree",Arrays.asList(a,b),Arrays.asList(0,3));
        for(int[] size:new int[][]{{320,180},{540,300},{960,540},{1920,1080}}){
            LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode",PLAYER,0));
            ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,size[0],size[1],1,true);
            ConfigurationGraphLayout.Rect canvas=ConfigurationGraphPanel.recipeTreeCanvasRect(layout);
            ConfigurationGraphLayout.Rect back=ConfigurationGraphPanel.recipeTreeReturnRect(layout);
            check(canvas.x>=0&&canvas.y>=50&&canvas.width>0&&canvas.height>0&&canvas.x+canvas.width<=size[0]
                    &&canvas.y+canvas.height<=size[1]-16,"原生画布与标题、图例和提示分开："+size[0]);
            check(!canvas.overlaps(back)&&back.contains(back.x+1,back.y+1),"返回按钮与树节点不争用命中");
        }
        ConfigurationClient client=allocate(ConfigurationClient.class);
        set(client,"bindings",StationBindings.empty(plan,"world","episode",PLAYER,0));
        set(client,"selectedSlots",new java.util.LinkedHashSet<Integer>());
        set(client,"serialRecipePicker",true);set(client,"serialRecipeId",-1);
        call(client,"selectSerialRecipeNode",3);
        check(((Number)get(client,"serialRecipeId")).intValue()==3&&!Boolean.TRUE.equals(get(client,"serialRecipePicker")),
                "真实节点3不是列表索引3，相同产物不同配方仍可独立进入");
        set(client,"serialRecipePicker",true);
        call(client,"selectSerialRecipeNode",1);
        check(Boolean.TRUE.equals(get(client,"serialRecipePicker"))&&((Number)get(client,"serialRecipeId")).intValue()==3,
                "原料或不存在的编号不能误选其它配方");
        System.out.println("RecipeTreePickerClientTest: "+checks+" checks passed");
    }
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static ExecutionPlan.Node recipe(int id,String key){return new ExecutionPlan.Node(id,key,"same-product",1,1,
            Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);}
    private static <T>T allocate(Class<T> type)throws Exception {
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type));
    }
    private static void set(Object owner,String name,Object value)throws Exception {Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);field.set(owner,value);}
    private static Object get(Object owner,String name)throws Exception {Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);}
    private static void call(Object owner,String name,int value)throws Exception {Method method=owner.getClass().getDeclaredMethod(name,int.class);method.setAccessible(true);method.invoke(owner,value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
