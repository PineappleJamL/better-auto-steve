package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 纯展示布局回归；不创建Minecraft、读取世界或触发按钮动作。 */
public final class WorldConfigurationPanelTest {
    private static int checks;
    private WorldConfigurationPanelTest(){ }
    public static void main(String[] args){
        WorldConfigurationPanel.View full=view(18,8);
        WorldConfigurationPanel.Layout compact=WorldConfigurationPanel.create(320,240,1,full);
        check(compact.zoom==1&&compact.buttons.size()==26,"320×240须同时保留18个真实槽和8个阶段动作，无最大化门");
        geometry(compact,full);
        WorldConfigurationPanel.Layout shortScreen=WorldConfigurationPanel.create(320,180,3,full);
        check(shortScreen.buttons.size()==26&&shortScreen.panelHeight<=180,"矮窗口压缩空白并保留完整操作");
        geometry(shortScreen,full);
        geometry(WorldConfigurationPanel.createOverview(320,180,3,full),full);
        geometry(WorldConfigurationPanel.create(320,150,4,full),full);
        WorldConfigurationPanel.Layout small=WorldConfigurationPanel.create(1280,720,1,full);
        check(small.zoom==1,"原生逻辑坐标保留游戏界面尺寸设置");geometry(small,full);
        for(int[] size:new int[][]{{854,480,2},{427,240,3},{1281,721,1},{640,360,1},{320,240,4}}){geometry(WorldConfigurationPanel.create(size[0],size[1],size[2],full),full);}
        WorldConfigurationPanel.View few=view(0,3);WorldConfigurationPanel.Layout shorter=WorldConfigurationPanel.create(320,240,1,few);
        check(shorter.buttons.size()==3,"用途阶段只显示该阶段3个动作，不灌入完整14动作");geometry(shorter,few);
        immutable();invalid();
        System.out.println("WorldConfigurationPanelTest: "+checks+" checks passed");
    }
    private static void geometry(WorldConfigurationPanel.Layout layout,WorldConfigurationPanel.View view){
        Set<Integer> ids=new HashSet<Integer>();
        for(WorldConfigurationPanel.Button button:layout.buttons){
            check(button.x>=0&&button.y>=0&&button.width>0&&button.height>=16*layout.zoom
                    &&(long)button.x+button.width<=layout.width&&(long)button.y+button.height<=layout.height,"每个点击目标必须完整留在实际GUI屏内");
            check(ids.add(button.id),"原生按钮ID不得冲突");
            check(button.contains(button.x,button.y)&&button.contains(button.x+button.width-1,button.y+button.height-1)
                    &&!button.contains(button.x+button.width,button.y)&&!button.contains(button.x,button.y+button.height),"右下边界排除，视觉与原生点击几何一致");
            if(button.action!=null){check(button.id==button.action.ordinal()&&button.enabled==view.enabled.contains(button.action),"动作ID与enabled按当前View，不从世界或页面推断");}
            else{check(button.id>=2000&&button.enabled,"槽按钮使用物理ID偏移且不冒充动作");}
            for(WorldConfigurationPanel.Button other:layout.buttons){
                if(other.id>=button.id){continue;}
                check(button.x+button.width<=other.x||other.x+other.width<=button.x||button.y+button.height<=other.y||other.y+other.height<=button.y,
                        "任意两个原生点击目标不能重叠");
            }
        }
        for(WorldConfigurationPanel.Slot slot:view.slots){check(ids.contains(2000+slot.physical),"稀疏物理槽号不得压成页面序号");}
    }
    private static void immutable(){
        List<String> relations=new ArrayList<String>(Arrays.asList("产物送入已选机器"));
        List<WorldConfigurationPanel.Action> actions=new ArrayList<WorldConfigurationPanel.Action>(Collections.singletonList(WorldConfigurationPanel.Action.CONFIRM));
        Set<WorldConfigurationPanel.Action> enabled=EnumSet.of(WorldConfigurationPanel.Action.CONFIRM);
        List<WorldConfigurationPanel.Slot> slots=new ArrayList<WorldConfigurationPanel.Slot>(Collections.singletonList(new WorldConfigurationPanel.Slot(71,null,0)));
        Set<Integer> selected=new HashSet<Integer>(Collections.singleton(71));
        WorldConfigurationPanel.View copy=new WorldConfigurationPanel.View("箱子",null,"当前产物","选择用途",relations,"尚未启动",actions,enabled,slots,selected);
        relations.clear();actions.clear();enabled.clear();slots.clear();selected.clear();
        check(copy.relations.size()==1&&copy.actions.size()==1&&copy.enabled.size()==1&&copy.slots.size()==1&&copy.selected.contains(71),"View必须复制所有外部集合");
        try{copy.actions.clear();throw new AssertionError("actions不可变");}catch(UnsupportedOperationException expected){checks++;}
        try{copy.selected.clear();throw new AssertionError("selected不可变");}catch(UnsupportedOperationException expected){checks++;}
    }
    private static void invalid(){
        reject(()->view(19,8));reject(()->view(18,9));reject(()->new WorldConfigurationPanel.Slot(-1,null,0));reject(()->new WorldConfigurationPanel.Slot(1,null,-1));
        reject(()->WorldConfigurationPanel.create(0,240,1,view(0,1)));
    }
    private static WorldConfigurationPanel.View view(int slotCount,int actionCount){
        List<WorldConfigurationPanel.Slot> slots=new ArrayList<WorldConfigurationPanel.Slot>();for(int index=0;index<slotCount;index++){slots.add(new WorldConfigurationPanel.Slot(index*3+2,index%2==0?"15:minecraft:stone:0:null":null,index%2==0?1000L:0));}
        List<WorldConfigurationPanel.Action> actions=Arrays.asList(WorldConfigurationPanel.Action.values()).subList(0,actionCount);
        return new WorldConfigurationPanel.View("选中的机器","15:minecraft:stone:0:null","加工圆石","先点对象，再选择用途",
                Arrays.asList("来源：计划共享仓储","投入：当前机器","产物：送入成品箱"),"选择好用途后确认；这不会启动任务。",actions,
                EnumSet.of(WorldConfigurationPanel.Action.STORAGE,WorldConfigurationPanel.Action.CONFIRM),slots,Collections.singleton(2));
    }
    private interface Action{void run();}
    private static void reject(Action action){try{action.run();throw new AssertionError("非法展示合同必须明确拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
