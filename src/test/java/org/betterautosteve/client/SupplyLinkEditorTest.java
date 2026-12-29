package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.task.SupplyLink;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 直接从面板坐标驱动草稿，不启动游戏或操作玩家存档。 */
public final class SupplyLinkEditorTest {
    private static int checks;
    private static final String COPPER="16:minecraft:copper:0:null", TIN="13:minecraft:tin:0:null";
    private static final SupplyMaterial COPPER_LEAF=material(COPPER,-1);
    private static final SupplyMaterial FIRST=material(COPPER,1), SECOND=material(COPPER,2);
    private static final SupplyMaterial TIN_LEAF=material(TIN,-1);
    private static final SupplyLink A=link(COPPER,1), B=link(COPPER,2), C=link(TIN,3);
    private static final SupplyLink LOST=link(TIN,4);

    private static SupplyMaterial material(String identity,int id){
        return new SupplyMaterial(identity,false,id,8L,Collections.singletonMap(identity,8L),id>=0);
    }
    private static SupplyLink link(String material,int id){
        return new SupplyLink(false,material,material,"nei-group:00000000-0000-0000-0000-00000000000"+id,"recipe-"+id);
    }
    private static SupplyLinkEditor create(boolean runtime,SupplyMaterial focus,List<SupplyLink> links){
        Map<SupplyLink,NeiSupplyCatalog.Candidate> options=new LinkedHashMap<>();
        // 候选资格已由检索器认证。此处没有原生预览画布，仍可验证点击、分页与排序。
        for(SupplyLink link:Arrays.asList(A,B,C)){options.put(link,null);}
        options.put(new SupplyLink(false,COPPER,TIN,C.treeScope,C.recipeKey),null);
        return new SupplyLinkEditor(Arrays.asList(COPPER_LEAF,FIRST,SECOND,TIN_LEAF),links,options,runtime,focus);
    }
    private static String click(SupplyLinkEditor editor,Rect rect){
        return editor.mouse((int)rect.x+1,(int)rect.y+1,0,true,0);
    }
    private static void rightClick(SupplyLinkEditor editor,Rect rect){
        check(editor.mouse((int)rect.x+1,(int)rect.y+1,1,true,0).isEmpty(),"右键不提交或关闭");
    }
    private static SupplyLinkEditor.Layout frame(SupplyLinkEditor editor){return editor.layout(640,480);}
    private static void check(boolean condition,String message){
        if(!condition){throw new AssertionError(message);}
        checks++;
    }
    public static void main(String[] args){
        Map<String,Object> prompt=new LinkedHashMap<>();
        prompt.put("linkMaterials",Collections.singletonList(COPPER_LEAF));
        prompt.put("savedLinks",Collections.emptyList());
        prompt.put("linkOptions",Collections.singletonMap(A,null));
        for(String phase:Arrays.asList("SEARCH","UNAVAILABLE","CONFIRM","CHOOSE")){
            prompt.put("phase",phase);
            check(TaskSupplyDialog.linkPrompt(prompt)==phase.equals("CHOOSE"),"仅完成搜索且可选时展示链接操作");
        }
        prompt.remove("linkOptions");
        check(!TaskSupplyDialog.linkPrompt(prompt),"数据未就绪时不展示提交控件");
        prompt.put("phase","SEARCH");
        check(TaskSupplyDialog.missingReason(prompt,false).contains("正在检索"),"检索时不能再提示点击搜索");
        prompt.put("phase","SAVING");prompt.put("token","save");prompt.put("amount",8L);prompt.put("identity",COPPER);
        check(TaskSupplyDialog.prompt(Collections.singletonMap("serialSupply",prompt))==prompt
                &&!TaskSupplyDialog.linkPrompt(prompt)&&"正在保存任务链接…".equals(TaskSupplyDialog.missingReason(prompt,false)),
                "保存阶段保持弹窗和取消入口，不能二次提交");
        prompt.put("phase","UNAVAILABLE");
        prompt.put("reason","缺少材料，链接存在循环依赖");
        check(TaskSupplyDialog.missingReason(prompt,false).equals(prompt.get("reason")),"多页时仍显示完整失效原因");
        for(int[] size:new int[][]{{240,180},{320,240},{640,480},{1280,720}}){
            SupplyLinkEditor.Layout v=new SupplyLinkEditor.Layout(size[0],size[1],true,20);
            check(v.available&&v.rows>0&&v.panel.encloses(v.cancel)&&v.panel.encloses(v.save)
                    &&v.panel.encloses(v.once)&&!v.once.overlaps(v.cancel)&&!v.once.overlaps(v.save),"底部操作区");
            for(int i=0;i<v.rows;i++){
                check(v.panel.encloses(v.left(i))&&v.panel.encloses(v.right(i))&&!v.left(i).overlaps(v.right(i))
                        &&!v.left(i).overlaps(v.cancel)&&!v.right(i).overlaps(v.save),"同列各行不能越界");
                check(!v.up(i).overlaps(v.down(i))&&!v.down(i).overlaps(v.preview(i))
                        &&!v.toggle(i).overlaps(v.up(i))&&v.right(i).encloses(v.preview(i)),"路线勾选、排序与预览独立命中");
            }
        }
        SupplyLinkEditor editor=create(false,FIRST,Collections.singletonList(A));
        check(click(editor,frame(editor).save).isEmpty(),"未修改链接不重复写入");
        SupplyLinkEditor.Layout compact=editor.layout(1280,720);
        check(compact.panel.width<=470&&compact.panel.height<=230&&compact.rows>=4,"四行材料按内容收紧，保留左右列");
        check(compact.panel.x*2+compact.panel.width==1280&&Math.abs(compact.panel.y*2+compact.panel.height-720)<=1,"大屏补料页居中");
        for(boolean runtime:new boolean[]{false,true}){
            SupplyLinkEditor quick=create(runtime,COPPER_LEAF,Collections.singletonList(A));
            rightClick(quick,frame(quick).toggle(1));
            rightClick(quick,frame(quick).save);
            check(quick.links().equals(Collections.singletonList(A)),"右键不能新增链接");
            rightClick(quick,frame(quick).toggle(0));
            check(quick.links().isEmpty(),"右键只取消当前已选项");
        }
        rightClick(editor,frame(editor).toggle(0));
        check(editor.links().equals(Collections.singletonList(A)),"已配置节点右键不能解除其它节点共享链接");
        SupplyLink otherSlot=new SupplyLink(false,COPPER,TIN,C.treeScope,C.recipeKey);
        for(boolean runtime:new boolean[]{false,true}){
            SupplyLinkEditor strict=create(runtime,COPPER_LEAF,Collections.singletonList(otherSlot));
            click(strict,frame(strict).toggle(0));
            check(strict.links().equals(Arrays.asList(otherSlot,A)),"当前槽不得显示或解除其它槽独有的授权");
        }
        check(editor.cleared().isEmpty(),"共享已链接不自动删除配置");
        click(editor,frame(editor).toggle(0));
        check(editor.links().equals(Collections.singletonList(A))&&editor.cleared().isEmpty(),"配置行未切换禁止改共享选择");
        click(editor,frame(editor).replace);
        check(editor.escape().isEmpty()&&editor.cleared().isEmpty(),"Esc 只撤回切换确认");
        click(editor,frame(editor).replace);
        click(editor,frame(editor).confirm);
        check(editor.cleared().equals(Collections.singleton(1)),"仅明确切换的生产配方清空");
        check("save".equals(click(editor,frame(editor).save)),"已选择共享任务可提交");
        click(editor,frame(editor).toggle(0));
        check(editor.links().isEmpty()&&editor.cleared().isEmpty(),"取消最后一个链接不能误删配置");

        editor=create(true,COPPER_LEAF,Collections.singletonList(LOST));
        click(editor,frame(editor).toggle(0));
        click(editor,frame(editor).toggle(1));
        click(editor,frame(editor).up(1));
        check(editor.links().equals(Arrays.asList(LOST,B,A)),"同料多个供应树排序，不丢失已失效链接");
        click(editor,frame(editor).toggle(2));
        check(editor.links().equals(Arrays.asList(LOST,B,A)),"无关候选不能选择");
        click(editor,frame(editor).left(3));
        click(editor,frame(editor).toggle(0));
        click(editor,frame(editor).toggle(0));
        check(editor.links().equals(Arrays.asList(B,A,C)),"跨行多选和取消失效链接");
        check("once".equals(click(editor,frame(editor).once))&&"save".equals(click(editor,frame(editor).save)),"仅本次和持久选择分离");
        click(editor,frame(editor).left(1));
        click(editor,frame(editor).replace);
        click(editor,frame(editor).confirm);
        check(editor.cleared().isEmpty()&&editor.escape().equals("cancel"),"缺料时禁止清除本树配置");
        editor=create(false,TIN_LEAF,Collections.singletonList(LOST));
        click(editor,frame(editor).filter(3));
        click(editor,frame(editor).toggle(0));
        check(editor.links().isEmpty()&&"save".equals(click(editor,frame(editor).save)),"筛选失效后可移除末条并保存");
        check(editor.escape().equals("cancel"),"取消放弃草稿");
        editor=create(false,FIRST,Collections.emptyList());
        click(editor,frame(editor).replace);
        click(editor,frame(editor).confirm);
        check(click(editor,frame(editor).save).isEmpty()&&editor.cleared().isEmpty(),"没有合法链接不能清空");
        click(editor,frame(editor).toggle(0));
        check(editor.cleared().equals(Collections.singleton(1)),"待切换时必须有合法选择");
        click(editor,frame(editor).replace);
        check(editor.cleared().isEmpty()&&editor.links().equals(Collections.singletonList(A)),"保留原配置不误删其他行的共享选择");
        editor=create(true,COPPER_LEAF,Collections.emptyList());
        SupplyLinkEditor.Layout narrow=editor.layout(240,180);
        check(!narrow.left(0).overlaps(narrow.right(0))&&narrow.rows<4,"小窗允许滚动浏览缺项");
        check(COPPER.equals(editor.bookmarkAt((int)narrow.left(0).x+3,(int)narrow.left(0).y+3)),"书签选择鼠标指向的原料");
        check(click(editor,narrow.once).isEmpty()&&click(editor,narrow.save).isEmpty(),"空选择不能执行");
        editor.mouse((int)narrow.left(0).x+3,(int)narrow.left(0).y+3,-1,false,-1);
        click(editor,narrow.toggle(0));
        check(editor.links().isEmpty(),"切页未重绘时拒绝旧坐标");
        narrow=editor.layout(240,180);
        check(TIN.equals(editor.bookmarkAt((int)narrow.left(2).x+3,(int)narrow.left(2).y+3)),"滚动后按新行收藏材料");
        click(editor,narrow.left(2));
        click(editor,frame(editor).toggle(0));
        check("save".equals(click(editor,frame(editor).save))&&click(editor,frame(editor).once).isEmpty(),
                "可保存非首项但未选首项时不可临时执行");
        SupplyLinkEditor.Layout tiny=editor.layout(120,90);
        check(!tiny.available&&"cancel".equals(click(editor,tiny.cancel)),"过小窗口仍能退出");
        SupplyLinkEditor configured=create(true,FIRST,Collections.emptyList());
        SupplyLinkEditor.Layout first=frame(configured);
        click(configured,first.toggle(0));
        check(configured.links().isEmpty()&&configured.cleared().isEmpty(),"运行时不可编辑已配置行或清空生产步骤");
        check(click(configured,frame(configured).once).isEmpty(),"未授权的任务不能开始");
        System.out.println("SupplyLinkEditorTest: "+checks+" checks passed");
    }
}
