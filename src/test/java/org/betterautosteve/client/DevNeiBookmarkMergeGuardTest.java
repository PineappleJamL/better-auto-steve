package org.betterautosteve.client;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 四个书签直接字段守卫的纯对象测试，不伪造原生类或操作NEI。 */
public final class DevNeiBookmarkMergeGuardTest {
    private static int checks;
    private DevNeiBookmarkMergeGuardTest() {}
    public static void main(String[] args) throws Exception {
        Bookmark[] items=fresh();Object guard=capture(items);verify(guard,false);check(true,"原四书签未变可复核");
        for(Bookmark b:items){b.groupId=1;}verify(guard,true);check(true,"合组仅改groupId为1可复核");
        rejectVerify(guard,false,"合组后不能冒充原组");
        items=fresh();guard=capture(items);items[2].groupId=3;rejectVerify(guard,true,"合组只允许目标1");
        for(int n=0;n<33;n++){
            items=fresh();guard=capture(items);mutate(items,n);rejectVerify(guard,false,"字段或深层栈变化拒绝"+n);
        }
        items=fresh();items[1]=items[0];rejectCapture(items,"重复书签对象拒绝");
        rejectCapture(new Bookmark[3],"不是四项拒绝");
        items=fresh();items[0].groupId=2;rejectCapture(items,"原组须各二项");
        items=fresh();items[0].itemStack.stackTagCompound=new Tag();rejectCapture(items,"非空NBT拒绝");
        items=fresh();items[0].recipeId.ingredients=new HostileList();rejectCapture(items,"未知列表不调用size或get");
        items=fresh();items[0].permutations=new HostileMap();rejectCapture(items,"未知映射不调用size或entrySet");
        items=fresh();for(int n=0;n<17;n++){items[0].permutations.put("p"+n,new Stack());}rejectCapture(items,"permutations超过16拒绝");
        items=fresh();items[0].recipeId.ingredients=new ArrayList<Stack>();for(int n=0;n<17;n++){items[0].recipeId.ingredients.add(new Stack());}rejectCapture(items,"ingredients超过16拒绝");
        items=fresh();items[0].permutations=null;guard=capture(items);verify(guard,false);items[0].permutations=new HashMap<String,Stack>();rejectVerify(guard,false,"null映射不能换空映射");
        items=fresh();items[0].recipeId.result.stackSize=0;guard=capture(items);verify(guard,false);check(true,"配方键Count0仅冻结不误当产率");
        System.out.println("DevNeiBookmarkMergeGuardTest: "+checks+" checks passed");
    }
    private static void mutate(Bookmark[] a,int n){
        Bookmark b=a[0];
        switch(n){
            case 0:b.itemStack=new Stack();break;
            case 1:b.itemStack.stackSize++;break;
            case 2:b.itemStack.itemDamage++;break;
            case 3:b.itemStack.delegate=new Delegate(new Object());break;
            case 4:((Delegate)b.itemStack.delegate).referant=new Object();break;
            case 5:b.recipeId=new Recipe();break;
            case 6:b.recipeId.handlerName="other";break;
            case 7:b.recipeId.ingredients=new ArrayList<Stack>(b.recipeId.ingredients);break;
            case 8:b.recipeId.ingredients.set(0,new Stack());break;
            case 9:b.recipeId.ingredients.get(0).stackSize++;break;
            case 10:b.recipeId.result.stackSize++;break;
            case 11:b.recipeId.result=new Stack();break;
            case 12:b.type=Kind.INGREDIENT;break;
            case 13:b.multiplier++;break;
            case 14:b.factor++;break;
            case 15:b.fluidCellAmount++;break;
            case 16:b.chance++;break;
            case 17:b.permutations.put("first",new Stack());break;
            case 18:b.permutations.get("first").stackSize++;break;
            case 19:b.permutations=new LinkedHashMap<String,Stack>(b.permutations);break;
            case 20:b.permutations.clear();b.permutations.put(new String("first"),b.itemStack);break;
            case 21:b.recipeId.ingredients.add(new Stack());break;
            case 22:b.itemStack.stackTagCompound=new Tag();break;
            case 23:((Delegate)b.recipeId.ingredients.get(0).delegate).name="changed";break;
            case 24:((Delegate)b.recipeId.result.delegate).type=Stack.class;break;
            case 25:b.permutations.get("first").stackTagCompound=new Tag();break;
            case 26:b.recipeId.ingredients.get(0).stackTagCompound=new Tag();break;
            case 27:b.itemStack.item=new Object();break;
            case 28:((Delegate)b.itemStack.delegate).name=new String("test:item");break;
            case 29:b.permutations.clear();break;
            case 30:b.recipeId.ingredients.get(0).itemDamage++;break;
            case 31:((Delegate)b.recipeId.result.delegate).referant=new Object();break;
            case 32:b.recipeId.handlerName=new String(b.recipeId.handlerName);break;
            default:throw new AssertionError();
        }
    }
    private static Bookmark[] fresh(){return new Bookmark[]{new Bookmark(1),new Bookmark(1),new Bookmark(2),new Bookmark(2)};}
    private static Object capture(Bookmark[] items)throws Exception{
        Class<?> guard;
        try{guard=Class.forName("org.betterautosteve.client.DevNeiBookmarkMergeGuard");}
        catch(ClassNotFoundException missing){throw new AssertionError("缺少四书签直接字段守卫",missing);}
        Method method=guard.getDeclaredMethod("captureFields",Object[].class,Class.class,Class.class,Class.class,Class.class,Class.class,Class.class,Class.class,Class.class);
        method.setAccessible(true);
        try{return method.invoke(null,items,Bookmark.class,Recipe.class,Kind.class,Stack.class,Object.class,Tag.class,DelegateType.class,Delegate.class);}
        catch(InvocationTargetException wrapped){throw cause(wrapped);}
    }
    private static void verify(Object guard,boolean merged)throws Exception{
        Method method=guard.getClass().getDeclaredMethod("requireUnchanged",boolean.class);method.setAccessible(true);
        try{method.invoke(guard,merged);}catch(InvocationTargetException wrapped){throw cause(wrapped);}
    }
    private static Exception cause(InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof Exception){return (Exception)cause;}throw (Error)cause;}
    private static void rejectCapture(Bookmark[] items,String reason)throws Exception{try{capture(items);throw new AssertionError(reason);}catch(ReflectiveOperationException expected){checks++;}}
    private static void rejectVerify(Object guard,boolean merged,String reason)throws Exception{try{verify(guard,merged);throw new AssertionError(reason);}catch(ReflectiveOperationException expected){checks++;}}
    private static void check(boolean condition,String reason){if(!condition){throw new AssertionError(reason);}checks++;}
    private enum Kind{RESULT,INGREDIENT}
    private static final class Bookmark{
        int groupId;Stack itemStack=new Stack();Recipe recipeId=new Recipe();Kind type=Kind.RESULT;
        long multiplier=1,factor=1,chance=10000;int fluidCellAmount=1;Map<String,Stack> permutations=new LinkedHashMap<String,Stack>();
        Bookmark(int group){groupId=group;permutations.put("first",itemStack);}
    }
    private static final class Recipe{String handlerName="codechicken.nei.recipe.FurnaceRecipeHandler";List<Stack> ingredients=new ArrayList<Stack>(Arrays.asList(new Stack()));Stack result=new Stack();}
    private static final class Tag{}
    private interface DelegateType{}
    private static final class Delegate implements DelegateType{Object referant;String name="test:item";Class<?> type=Object.class;Delegate(Object item){referant=item;}}
    private static final class Stack{Object item=new Object();int stackSize=1,itemDamage;Tag stackTagCompound;DelegateType delegate=new Delegate(item);}
    private static final class HostileList extends ArrayList<Stack>{private static final long serialVersionUID=1L;@Override public int size(){throw new AssertionError("不得查询未知列表");}}
    private static final class HostileMap extends HashMap<String,Stack>{private static final long serialVersionUID=1L;@Override public int size(){throw new AssertionError("不得查询未知映射");}}
}
