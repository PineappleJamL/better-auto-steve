package org.betterautosteve.client;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;

public final class WorldOverviewLayoutTest {
    public static void main(String[] args){
        WorldConfigurationPanel.View view=new WorldConfigurationPanel.View("计划总览",null,"熟牛肉 ×1","点击产物",Collections.<String>emptyList(),"",
                Arrays.asList(WorldConfigurationPanel.Action.PREVIOUS_NODE,WorldConfigurationPanel.Action.NEXT_NODE,WorldConfigurationPanel.Action.CONFIRM,WorldConfigurationPanel.Action.CHOOSE_OTHER,WorldConfigurationPanel.Action.SAVE_PLAN,WorldConfigurationPanel.Action.RESTORE_PLAN,WorldConfigurationPanel.Action.CLOSE),EnumSet.allOf(WorldConfigurationPanel.Action.class),Collections.<WorldConfigurationPanel.Slot>emptyList(),Collections.<Integer>emptySet());
        for(int[] size:new int[][]{{320,240,2},{640,360,2},{1280,720,1}}){
            WorldConfigurationPanel.Layout layout=WorldConfigurationPanel.createOverview(size[0],size[1],size[2],view);
            if(layout.zoom!=1){throw new AssertionError("原生GUI已经采用逻辑尺寸，总览不重复按屏幕缩放");}
            int logicalWidth=layout.width/layout.zoom;
            int minimumTreeWidth=Math.min(logicalWidth/2-16,logicalWidth-184);
            if(layout.left/layout.zoom-8<minimumTreeWidth){throw new AssertionError("按逻辑GUI尺寸和170像素最小面板宽度给原生树保留空间");}
            for(WorldConfigurationPanel.Button button:layout.buttons){if(button.x<layout.left||button.x+button.width>size[0]||button.y<0||button.y+button.height>size[1]){throw new AssertionError("紧凑总览按钮必须在屏内");}}
        }
        System.out.println("WorldOverviewLayoutTest: 27 checks");
    }
}
