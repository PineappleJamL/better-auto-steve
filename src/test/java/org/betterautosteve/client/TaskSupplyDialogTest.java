package org.betterautosteve.client;

import java.util.HashMap;
import java.util.Map;

public final class TaskSupplyDialogTest {
    private static int checks;

    public static void main(String[] args) {
        for (int[] viewport : new int[][]{{240, 180}, {320, 240}, {640, 480}, {1280, 720}}) {
            checkConfirmation(viewport[0], viewport[1]);
            checkCards(viewport[0], viewport[1]);
        }
        TaskSupplyDialog.Layout one = new TaskSupplyDialog.Layout(1280, 720, 1, 0);
        TaskSupplyDialog.Layout many = new TaskSupplyDialog.Layout(1280, 720, 12, 0);
        check(one.panel.width<=328&&one.panel.height<=310&&one.visible==1,"单个候选紧凑显示");
        check(many.panel.width<=580&&many.visible>=3&&many.pages>1,"多候选限制宽度并分页");
        TaskSupplyDialog.Layout tiny = new TaskSupplyDialog.Layout(120, 100, 7, 0);
        check(!tiny.available, "过小窗口不显示截断的合成树内容");
        check(tiny.panel.encloses(tiny.cancel), "过小窗口仍可点击取消");
        checkPrompt();
        TaskSupplyDialog.Layout completeMissing=new TaskSupplyDialog.Layout(640,480,0,0,18);
        check(completeMissing.missingRows>=18,"标准界面可同时显示整份预检缺料清单");
        TaskSupplyDialog.Layout manyMissing=new TaskSupplyDialog.Layout(320,240,0,0,37);
        TaskSupplyDialog.Layout narrow=new TaskSupplyDialog.Layout(184,180,0,0,37);
        check(!narrow.available||!narrow.next.overlaps(narrow.cancel),"窄屏翻页不能误触取消");
        check(TaskSupplyDialog.missingRowY(manyMissing,0)==manyMissing.material.y,"多项列表不额外占用首项详情区");
        java.util.List<Map<String,String>> rows=new java.util.ArrayList<>();
        for(int i=0;i<37;i++){rows.add(java.util.Collections.singletonMap("identity","id"+i));}
        Map<String,Object> prompt=new HashMap<>();
        prompt.put("allMissing",rows);
        prompt.put("identity","id0");
        prompt.put("phase","CONFIRM");
        check(TaskSupplyDialog.missingReason(prompt,false).contains("缺料"),"多项查找时注明清单数量为缺料");
        int shown=0;
        for(int page=0;page<manyMissing.pages;page++){
            TaskSupplyDialog.Layout current=new TaskSupplyDialog.Layout(320,240,0,page,37);
            check(current.missingRows>0&&current.page==page,"小窗口的缺料清单可分页浏览");
            for(int offset=0;offset<current.missingRows;offset++){
                int rowY=TaskSupplyDialog.missingRowY(current,offset);
                int index=page*current.missingRows+offset,x=(int)current.material.x+2;
                String id=current.bookmarkAt(prompt,x,rowY+3);
                check(index<37?("id"+index).equals(id):id==null,"按页内实际缺项收藏，末页空行无效");
                check(current.bookmarkAt(prompt,x,(int)current.cancel.y)==null,"退出区不命中缺项");
                check(rowY>=current.material.y&&rowY+16<=current.cancel.y,"每页缺项都绘制在面板内且不遮住按钮");
                check(TaskSupplyDialog.missingRowY(current,offset+1)-rowY>=16,"相邻物品图标不能重叠");
            }
            shown+=Math.min(current.missingRows,37-page*current.missingRows);
        }
        check(shown==37,"全部缺项均落在可浏览页");
        System.out.println("TaskSupplyDialogTest: " + checks + " checks");
    }

    private static void checkConfirmation(int width, int height) {
        TaskSupplyDialog.Layout prompt = new TaskSupplyDialog.Layout(width, height, 0, 0);
        check(prompt.available && prompt.panel.encloses(prompt.material) && prompt.panel.encloses(prompt.message),
                "名称、缺口和查找提示均在弹窗内");
        check(prompt.panel.encloses(prompt.confirm) && prompt.panel.encloses(prompt.cancel)
                        && !prompt.confirm.overlaps(prompt.cancel) && !prompt.message.overlaps(prompt.cancel),
                "选项和提示区域保持独立");
    }

    private static void checkCards(int width, int height) {
        TaskSupplyDialog.Layout first = new TaskSupplyDialog.Layout(width, height, 11, 0);
        check(first.available && first.visible >= (width >= 320 ? 2 : 1), "足够宽的界面横排显示多张树卡");
        int next = 0;
        for (int page = 0; page < first.pages; page++) {
            TaskSupplyDialog.Layout layout = new TaskSupplyDialog.Layout(width, height, 11, page);
            check(layout.first == next, "各页按顺序覆盖全部候选");
            for (int column = 0; column < Math.min(layout.visible, layout.count - layout.first); column++) {
                ConfigurationGraphLayout.Rect card = layout.card(column);
                check(layout.panel.encloses(card) && !card.overlaps(layout.material)
                                && !card.overlaps(layout.previous) && !card.overlaps(layout.cancel),
                        "树卡、材料和底部操作各自有独立区域");
                check(card.width - 4 >= 48 && card.height - 4 >= 52, "白边内的原生预览满足可绘制尺寸");
                if (column > 0) {
                    ConfigurationGraphLayout.Rect previous = layout.card(column - 1);
                    check(card.x > previous.x && card.y == previous.y && !card.overlaps(previous),
                            "横排树卡不盖住前一张卡片");
                }
                next++;
            }
        }
        check(next == first.count, "末页也可选择最后一个候选");
    }

    private static void checkPrompt() {
        Map<String,Object> state = new HashMap<String,Object>();
        Map<String,Object> prompt = new HashMap<String,Object>();
        state.put("serialSupply", prompt);
        prompt.put("token", "run");
        prompt.put("identity", "8:hydrogen:null");
        prompt.put("amount", 400L);
        for (String phase : new String[]{"CONFIRM", "SEARCH", "CHOOSE", "UNAVAILABLE"}) {
            prompt.put("phase", phase);
            check(TaskSupplyDialog.prompt(state) == prompt, "各补料状态沿用发布的令牌和材料");
        }
        prompt.put("phase", "CHOOSE");
        prompt.put("amount", 0L);
        check(TaskSupplyDialog.prompt(state) == null, "零缺口不弹出缺料提示");
    }

    private static void check(boolean valid, String message) {
        if (!valid) { throw new AssertionError(message); }
        checks++;
    }
}
