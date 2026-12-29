package org.betterautosteve.client;

import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.FurnaceReaderTest;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.Map;

/** 独立三槽绘制数据和点击几何，不以离线几何冒充实际图输入验收。 */
public final class FurnaceConfigurationVisualTest {
    private static int checks;
    private FurnaceConfigurationVisualTest() {}
    public static void main(String[] args)throws Exception {
        if(args.length==0||"layout".equals(args[0])){layout();}
        if(args.length==0||"camera".equals(args[0])){camera();}
        if(args.length==0||"slots".equals(args[0])){slots();}
        System.out.println("FurnaceConfigurationVisualTest: "+checks+" checks passed");
    }
    private static Method method(Class<?> type,String name,Class<?>...parameters)throws Exception {
        try{return type.getDeclaredMethod(name,parameters);}
        catch(NoSuchMethodException missing){throw new AssertionError("炉专用路径尚未实现: "+name,missing);}
    }
    private static void layout()throws Exception {
        Method x=method(TreeConfigurationLayout.class,"furnaceSlotX",int.class);
        Method y=method(TreeConfigurationLayout.class,"furnaceSlotY",int.class);
        Method hit=method(TreeConfigurationLayout.class,"furnaceSlotAt",int.class,int.class);
        for(int[] size:new int[][]{{1281,720,1},{640,360,2},{640,360,3},{561,633,1},{369,321,2}}){
            TreeConfigurationLayout layout=TreeConfigurationLayout.create(size[0],size[1],size[2]);
            for(int slot=0;slot<3;slot++){
                int left=layout.left+((Integer)x.invoke(layout,slot))*layout.zoom;
                int top=layout.top+((Integer)y.invoke(layout,slot))*layout.zoom;
                check(hit.invoke(layout,left,top).equals(slot),"三槽左上与绘制同源");
                check(hit.invoke(layout,left+18*layout.zoom-1,top+18*layout.zoom-1).equals(slot),"三槽末像素半开边界");
                check(hit.invoke(layout,left-1,top).equals(-1)&&hit.invoke(layout,left,top-1).equals(-1),"槽外文字不成为可点击格");
                check(hit.invoke(layout,left+18*layout.zoom,top).equals(-1)&&hit.invoke(layout,left,top+18*layout.zoom).equals(-1),"三槽右下半开边界排除");
                check(layout.actionAt(left+9*layout.zoom,top+9*layout.zoom)==-1,"槽不触发按钮");
            }
            for(int id=0;id<14;id++){
                TreeConfigurationLayout.Rect rect=layout.actionRect(id);
                check(hit.invoke(layout,rect.x,rect.y).equals(-1),"按钮不成为炉槽");
            }
            check(hit.invoke(layout,Integer.MIN_VALUE,Integer.MAX_VALUE).equals(-1),"极端坐标无溢出命中");
        }
        TreeConfigurationLayout unavailable=TreeConfigurationLayout.create(100,100,1);
        check(hit.invoke(unavailable,0,0).equals(-1),"不可用布局禁止选炉槽");
    }
    private static void camera()throws Exception {
        Method allowed=method(ConfigurationCamera.class,"selectableBlock",Object.class,Class.class,Class.class,Class.class);
        check(allowed.invoke(null,new Chest(),Chest.class,Bench.class,Furnace.class).equals(true),"箱仍可射线定位");
        check(allowed.invoke(null,new Bench(),Chest.class,Bench.class,Furnace.class).equals(true),"台仍可射线定位");
        check(allowed.invoke(null,new Furnace(),Chest.class,Bench.class,Furnace.class).equals(true),"原版炉精确类可定位，非静态方块ID");
        check(allowed.invoke(null,new OtherFurnace(),Chest.class,Bench.class,Furnace.class).equals(false),"炉子子类不借父类白名单");
        check(allowed.invoke(null,new Object(),Chest.class,Bench.class,Furnace.class).equals(false),"未知机器拒绝");
        check(allowed.invoke(null,null,Chest.class,Bench.class,Furnace.class).equals(false),"未知空方块拒绝");
    }
    private static void slots()throws Exception {
        Method slot=method(TreeConfigurationRenderer.class,"furnaceSlot",FurnaceReader.Observation.class,int.class);
        FurnaceReader.Observation observation=FurnaceReaderTest.configurationObservation(Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,0,-1));
        for(int index=0;index<3;index++){
            Map<?,?> item=(Map<?,?>)slot.invoke(null,observation,index);
            check(item!=null&&item.get("slot").equals(index),"绘制保留0/1/2原始槽号");
            check(((Number)item.get("count")).longValue()==(index==0?3:index==1?4:2),"完整Reader真实数量而非配方/燃料推测");
            try{item.clear();throw new AssertionError("绘制观察可变");}catch(UnsupportedOperationException expected){checks++;}
        }
        check(slot.invoke(null,observation,-1)==null&&slot.invoke(null,observation,3)==null,"不补成27槽或越界复用");
        check(slot.invoke(null,null,0)==null,"尚未读取仍未知，不能显示为空");
        java.util.Set<Integer> selected=new java.util.LinkedHashSet<Integer>(java.util.Arrays.asList(0,1,2));
        check(TreeConfigurationRenderer.furnaceChosen(selected,0)&&TreeConfigurationRenderer.furnaceChosen(selected,2),"仅输入和产物显示显式选中");
        check(!TreeConfigurationRenderer.furnaceChosen(selected,1),"即使外部集合误含燃料也不能显示燃料已选");
        check(!TreeConfigurationRenderer.furnaceChosen(selected,-1)&&!TreeConfigurationRenderer.furnaceChosen(selected,3),"无第四个可选炉槽");
    }
    private static class Furnace {}
    private static final class OtherFurnace extends Furnace {}
    private static final class Chest {}
    private static final class Bench {}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
