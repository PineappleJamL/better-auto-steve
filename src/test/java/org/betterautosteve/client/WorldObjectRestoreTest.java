package org.betterautosteve.client;
public final class WorldObjectRestoreTest {
    public static void main(String[] args){
        ConfigurationDraft draft=ConfigurationDraft.empty("world","episode","00000000-0000-0000-0000-000000000001",0);
        ConfigurationDraft.Marker hit=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,28,4,429,5);
        draft=draft.mark(hit).mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,28,4,429,-1));
        ConfigurationDraft restored=ConfigurationClient.retainSelection(draft,hit);
        if(restored.markers.size()!=1||restored.markers.get(0).side!=5){throw new AssertionError("恢复已绑定坐标不能覆盖当前真实命中访问面");}
        if(!NativeContainerConfigurationClient.closedScreen(null,null)||!NativeContainerConfigurationClient.closedScreen(null,new Object())||NativeContainerConfigurationClient.closedScreen(new Object(),null)){throw new AssertionError("从未创建窗口或已收起窗口都可进入其余双端关闭检查");}
        Object screen=new Object();if(NativeContainerConfigurationClient.closedScreen(screen,screen)){throw new AssertionError("仍持有同窗口不能确认关闭");}
        System.out.println("WorldObjectRestoreTest: 4 checks");
    }
}
