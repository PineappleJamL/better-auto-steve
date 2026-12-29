package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** 不依赖游戏实例，验证静默后的故障提示、界面切换和重复显示边界。 */
public final class ScreenNoticeTest {
    private ScreenNoticeTest(){ }
    public static void main(String[] args)throws Exception{
        ConfigurationGraphEditingTest.failureFeedback();
        Object world=new Object();
        ScreenNotice.Message normal=new ScreenNotice.Message("提示，很长的中文文字应该按宽度换行。",false);
        assert normal.visible(world,7L,false);
        assert !normal.visible(world,8L,true);
        assert !normal.visible(new Object(),8L,false);
        assert !normal.visible(null,8L,false);
        assert !normal.visible(world,6500000007L,false);
        ScreenNotice.Message error=new ScreenNotice.Message("面板不可用，任务已停止，请查看日志。",true);
        assert error.visible(null,0L,false);
        assert error.visible(world,10L,true);
        assert error.visible(world,11999999999L,true);
        assert !error.visible(world,12000000010L,true);
        Capture shortNotice=new Capture();
        ScreenNotice.Message saved=new ScreenNotice.Message("已保存",false);
        saved.draw(shortNotice,1280,720,9,false);
        assert shortNotice.right-shortNotice.left<=64&&shortNotice.left+shortNotice.right==1280:"短提示按正文宽度居中";
        int measured=shortNotice.measures;
        saved.draw(shortNotice,1280,720,9,false);
        assert shortNotice.measures==measured:"窗口不变时复用测宽结果";
        Capture capture=new Capture();
        error.draw(capture,90,140,9,false);
        assert capture.colors.contains(MonitorStyle.PANEL)&&capture.colors.contains(MonitorStyle.SHADE);
        assert capture.colors.contains(MonitorStyle.RED)&&capture.textColor==MonitorStyle.RED;
        Capture tree=new Capture();
        error.draw(tree,90,140,9,true);
        assert tree.top>70&&tree.bottom<=140&&tree.lines.equals(capture.lines):"树中异常避开顶栏，保留完整文字";
        assert capture.top==4:"其它界面仍在原位提示";
        Capture info=new Capture();
        normal.draw(info,90,140,9,false);
        assert info.colors.contains(MonitorStyle.BLUE)&&info.textColor==MonitorStyle.INK;
        assert capture.lines.size()>1;
        assert String.join("",capture.lines).equals(error.text);
        int first=capture.measures;
        error.draw(capture,90,140,9,false);
        assert capture.measures==first;
        error.draw(capture,192,140,9,false);
        assert capture.measures>first;
        Field pending=ScreenNotice.class.getDeclaredField("pending");pending.setAccessible(true);
        Field screen=TaskRunInputLock.class.getDeclaredField("ownedScreen");screen.setAccessible(true);
        try {
            assert ScreenNotice.available();
            assert ScreenNotice.show("配置已保存");
            assert !ScreenNotice.available();
            screen.set(null,new Object());
            assert !ScreenNotice.available();
            assert !ScreenNotice.show("请求已处理");
            ScreenNotice.alert("诊断已停用");
            ScreenNotice.Message visible=(ScreenNotice.Message)pending.get(null);
            assert visible.urgent&&visible.text.equals("诊断已停用");
            screen.set(null,null);
            assert !ScreenNotice.available();
            assert !ScreenNotice.show("已提交");
            assert pending.get(null)==visible;
            ScreenNotice.alert("诊断已停用");
            assert pending.get(null)==visible;
            ScreenNotice.alert("任务反馈已停止");
            assert pending.get(null)==visible : "第二条独立故障不能覆盖尚未绘制的第一条";
            ScreenNotice.alert("任务反馈已停止");
            ScreenNotice.alert("旧末条");
            ScreenNotice.alert("新末条");
            long start=System.nanoTime();
            assert ScreenNotice.current(world,start,true)==visible;
            assert ScreenNotice.current(world,start+12000000000L,true).text.equals("任务反馈已停止");
            assert ScreenNotice.current(world,start+24000000000L,true).text.equals("新末条");
            assert ScreenNotice.current(world,start+36000000000L,true)==null;
            ScreenNotice.alert("旧世界第一条");
            ScreenNotice.alert("旧世界第二条");
            assert ScreenNotice.current(world,start,true)!=null;
            assert ScreenNotice.current(new Object(),start+12000000000L,false)==null;
            assert ScreenNotice.available();
            ScreenNotice.alert("离开世界");
            assert ScreenNotice.current(null,start,false)==null;
        }finally{screen.set(null,null);ScreenNotice.current(null,Long.MAX_VALUE,false);pending.set(null,null);}
        System.out.println("ScreenNoticeTest passed");
    }
    private static final class Capture implements ScreenNotice.Canvas{
        int measures,textColor,top=Integer.MAX_VALUE,bottom,left=Integer.MAX_VALUE,right;
        final List<Integer> colors=new ArrayList<>();
        final List<String> lines=new ArrayList<>();
        public int width(String value){measures++;return value.length()*9;}
        public void rectangle(int x,int y,int right,int bottom,int color){assert x>=0&&y>=0&&right>x&&bottom>y;left=Math.min(left,x);this.right=Math.max(this.right,right);
            top=Math.min(top,y);this.bottom=Math.max(this.bottom,bottom);colors.add(color);}
        public void text(String value,int x,int y,int color){assert x>=0&&y>=0;lines.add(value);textColor=color;}
    }
}
