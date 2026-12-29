package org.betterautosteve.client;

import java.util.Arrays;
import java.util.List;

public final class ConfigurationImportAreaTest {
    public static void main(String[] args){
        List<int[]> screenshot=Arrays.asList(new int[]{14,8,136,16},new int[]{222,0,35,26},new int[]{323,7,144,19});
        ConfigurationClient.TreeEntryPlacement compact=fit(479,screenshot);
        check(compact,screenshot,479);
        if(compact.configurationWidth!=28){throw new AssertionError("截图布局应保留两入口，配置使用短标签");}

        List<int[]> narrow=Arrays.asList(new int[]{14,8,136,16},new int[]{143,0,35,26},new int[]{165,7,144,19});
        if(fit(320,narrow)!=null){throw new AssertionError("原顶栏无可用空间，请压缩搜索");}
        narrow.get(2)[0]=277;narrow.get(2)[2]=32;
        check(fit(320,narrow),narrow,320);

        List<int[]> normal=Arrays.asList(new int[]{13,8,200,16},new int[]{409,0,35,26},new int[]{697,7,144,19});
        ConfigurationClient.TreeEntryPlacement wide=fit(854,normal);
        check(wide,normal,854);
        if(wide.configurationWidth!=28){throw new AssertionError("宽窗口同样使用配置短标签");}
        ConfigurationClient.TreeEntryPlacement stacked=ConfigurationClient.TreeEntryPlacement.stacked(160,140,
                Arrays.asList(new int[]{8,8,140,16}),28,64);
        if(stacked==null||stacked.taskY<ConfigurationGraphLayout.SERIAL_RETURN_Y+ConfigurationGraphLayout.SERIAL_RETURN_HEIGHT){
            throw new AssertionError("窄窗换行时启动按钮也避开路线返回区");
        }
        System.out.println("ConfigurationImportAreaTest: 6 checks");
    }
    private static ConfigurationClient.TreeEntryPlacement fit(int width,List<int[]> blocked){
        return ConfigurationClient.TreeEntryPlacement.fit(width,blocked,28,64);
    }
    private static void check(ConfigurationClient.TreeEntryPlacement placement,List<int[]> blocked,int width){
        if(placement==null||placement.y!=8||placement.configurationX<8||placement.taskX+64>width-8
                ||placement.configurationX+placement.configurationWidth+4>placement.taskX
                ||placement.taskX<ConfigurationGraphLayout.SERIAL_RETURN_X+ConfigurationGraphLayout.SERIAL_RETURN_WIDTH){
            throw new AssertionError("两个入口应留在同一行并隔开");
        }
        for(int[] area:blocked){
            if(overlaps(placement.configurationX,placement.configurationWidth,area)||overlaps(placement.taskX,64,area)){
                throw new AssertionError("入口覆盖 NEI 原控件");
            }
        }
    }
    private static boolean overlaps(int x,int width,int[] area){return x<area[0]+area[2]&&x+width>area[0];}
}
