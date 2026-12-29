package org.betterautosteve.client;

import org.betterautosteve.client.BindingScan.Issue;
import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 通过实际布局命中原问题索引，不需要加载游戏界面。 */
public final class BindingReviewDialogTest {
    private static int checks;
    private BindingReviewDialogTest(){}

    private static Issue issue(int id,boolean unknown){
        return new Issue(new ChainPreflight.Job("main",null,null,null,null,null),id,"node"+id,
                "5:water:null","共用收货","(1,2,3) 槽 4\n(10,2,4) 槽 7",
                unknown?"区块尚未加载":"方块已拆除\n槽位不存在",unknown);
    }
    private static int click(BindingReviewDialog dialog,Rect area){
        return dialog.click((int)area.x+3,(int)area.y+3);
    }
    private static void check(boolean condition,String message){
        checks++;if(!condition){throw new AssertionError(message);}
    }
    private static void namesAndSamples(){
        Map<String,String> names=new HashMap<>(),bookmarks=new HashMap<>();
        for(String id:Arrays.asList("0/1","1/1","2/3","2/5")){
            names.put(id,id.equals("2/5")?"电动泵":"电动马达");
            bookmarks.put(id,id);
        }
        Map<String,String> titles=BindingReviewDialog.taskTitles(names,bookmarks);
        check(titles.get("0/1").endsWith("第 1 页第 1 组")&&titles.get("1/1").endsWith("第 2 页第 1 组"),
                "跨页同名且组号相同的补料任务要显示页号");
        check(titles.get("2/3").equals("补料任务 · 电动马达 · 第 3 组")
                &&titles.get("2/5").equals("补料任务 · 电动泵"),"同名显示组号，唯一名称保持简洁");
        Issue first=issue(0,false),other=issue(6,false);
        int[] samples={0};
        BindingReviewDialog d=new BindingReviewDialog(Arrays.asList(first,other),()->{samples[0]++;return null;});
        check(d.product(first)==d.product(first)&&samples[0]==1,"主树图标读取真实根来源，同一行缓存一次");
        check(d.recipe(first).contains("配方 1")&&d.recipe(other).contains("配方 7"),"同名配方显示原树中各自的序号");
    }
    public static void main(String[] args){
        namesAndSamples();
        List<Issue> mixed=Arrays.asList(issue(4,true),issue(2,false),issue(3,true),issue(1,false));
        BindingReviewDialog dialog=new BindingReviewDialog(mixed);
        check(dialog.click(10,10)==-1,"首次绘制前不能修改");
        BindingReviewDialog.Layout view=dialog.layout(640,480);
        check(view.visible==4&&view.first==0,"短列表一次显示");
        check(click(dialog,view.row(0))==1&&click(dialog,view.row(1))==3,"失效置顶且保留原列表索引");
        check(click(dialog,view.row(2))==-1&&click(dialog,view.row(3))==-1,"未知只读");
        check(click(dialog,view.close)==-2&&dialog.click(0,0)==-1,"关闭和外部点击不同");
        int x=(int)view.row(0).x+3,y=(int)view.row(0).y+3;
        check(dialog.click(x,y,641,480)==-1&&dialog.click(x,y,640,480)==-1,"宽度变化后废弃旧帧");
        view=dialog.layout(640,480);
        check(dialog.click((int)view.close.x+2,(int)view.close.y+2,640,481)==-1,"高度变化后旧关闭按钮无效");
        view=dialog.layout(640,480);
        check(dialog.click(x,y,640,480)==1,"重新绘制并校验尺寸后可打开");
        check(BindingReviewDialog.details(mixed.get(1)).equals(Arrays.asList(
                "(1,2,3) 槽 4 · 方块已拆除","(10,2,4) 槽 7 · 槽位不存在")),"多端口坐标和原因对应");
        check(BindingReviewDialog.details(mixed.get(0)).equals(Arrays.asList(
                "(1,2,3) 槽 4 · 区块尚未加载","(10,2,4) 槽 7 · 区块尚未加载")),"相同原因共享");
        List<Issue> many=new ArrayList<>();
        for(int i=0;i<32;i++){many.add(issue(i,false));}
        dialog=new BindingReviewDialog(many);
        for(int[] size:new int[][]{{320,240},{427,240},{640,480},{1024,720}}){
            int w=size[0],h=size[1];
            view=dialog.layout(w,h);
            check(view.visible>0&&view.visible<many.size()&&new Rect(0,0,w,h).encloses(view.panel),"窗口容纳面板");
            for(int i=0;i<view.visible;i++){
                check(view.panel.encloses(view.row(i))&&!view.close.overlaps(view.row(i))
                        &&(i==0||!view.row(i-1).overlaps(view.row(i))),"行与按钮互不重叠");
            }
            dialog.scroll(-120);
            check(click(dialog,view.row(0))==-1,"滚动后旧帧不能误开别的节点");
            view=dialog.layout(w,h);
            check(view.first==1&&click(dialog,view.row(0))==1,"滚轮向下");
            for(int i=0;i<50;i++){dialog.scroll(-120);}
            view=dialog.layout(w,h);
            check(click(dialog,view.row(view.visible-1))==31,"可以到达末行且不越界");
            for(int i=0;i<50;i++){dialog.scroll(120);}
            view=dialog.layout(w,h);
            check(view.first==0&&click(dialog,view.row(0))==0,"可以回到首行");
        }
        view=dialog.layout(180,120);
        check(!view.available&&click(dialog,view.row(0))==-1&&click(dialog,view.close)==-2,"小屏不误选");
        dialog=new BindingReviewDialog(Collections.emptyList());
        view=dialog.layout(320,240);
        check(view.visible==0&&click(dialog,view.row(0))==-1&&click(dialog,view.close)==-2,"已全部处理只能关闭");
        System.out.println("BindingReviewDialogTest passed "+checks+" checks");
    }
}
