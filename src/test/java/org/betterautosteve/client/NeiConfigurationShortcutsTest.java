package org.betterautosteve.client;

import java.util.HashMap;
import java.util.Map;

public final class NeiConfigurationShortcutsTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        check(NeiConfigurationShortcuts.action((id,modifiers)->"recipe.recipe".equals(id))==NeiConfigurationShortcuts.Action.RECIPE,
                "查看配方按 NEI 配置的动作选择");
        check(NeiConfigurationShortcuts.action((id,modifiers)->"recipe.usage".equals(id))==NeiConfigurationShortcuts.Action.USAGE,
                "查看用途走不同的原生入口");
        check(NeiConfigurationShortcuts.action((id,modifiers)->id.startsWith("bookmark.")||id.equals("gui.craft_items"))==null,
                "配置画布没有修改书签和执行合成的分发");
        check(NeiConfigurationShortcuts.action((id,modifiers)->id.equals("copy.name")&&modifiers==0x02000000)==NeiConfigurationShortcuts.Action.COPY_NAME,
                "复制名称按原生 Ctrl 规则判断");
        check(NeiConfigurationShortcuts.writesInDetail((id,modifiers)->id.equals("bookmark.open_crafting_tree"),false),
                "书签组的原生 T 会离开查看链，已从详情输入隔离");
        check(!NeiConfigurationShortcuts.writesInDetail((id,modifiers)->id.equals("bookmark.favorite")&&modifiers==0,false),
                "与收藏共用裸键的搜索仍可用");
        check(NeiConfigurationShortcuts.writesInDetail((id,modifiers)->id.equals("bookmark.favorite")&&modifiers==0x04000000,true),
                "原生 Shift 收藏组合仍被详情隔离");
        check(!NeiConfigurationShortcuts.writesInDetail((id,modifiers)->id.equals("gui.craft_items"),false)
                &&NeiConfigurationShortcuts.writesInDetail((id,modifiers)->id.equals("gui.craft_items"),true),
                "没有 Shift 的键不会因共用合成键而阻断复制");
        Object graph=new Object(),root=new Object(),nested=new Object(),outside=new Object();
        Map<Object,Object> previous=new HashMap<>();previous.put(root,graph);previous.put(nested,root);previous.put(outside,graph);
        check(NeiConfigurationShortcuts.inReturnChain(nested,root,graph,previous::get),"嵌套用途页仍归本次配置查看链");
        check(!NeiConfigurationShortcuts.inReturnChain(outside,root,graph,previous::get),"直接指向同一图的其它窗口没有本次链的根");
        previous.put(root,nested);
        check(!NeiConfigurationShortcuts.inReturnChain(nested,root,graph,previous::get),"循环返回链不可接管");
        System.out.println("NeiConfigurationShortcutsTest: "+checks+" checks");
    }
    private static void check(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}checks++;}
}
