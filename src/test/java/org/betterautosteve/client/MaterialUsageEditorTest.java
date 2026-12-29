package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.task.SupplyLink;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 使用真实编辑坐标验证单任务、多任务替换和跨页暂存，库存及执行端不参加。 */
public final class MaterialUsageEditorTest {
    private static final String RUBBER="13:molten.rubber:null";
    private static final SupplyLink FIRST=link(5),SECOND=link(6),LOST=link(7),PRIVATE=link(8);
    private static final SupplyLink OTHER=new SupplyLink(false,RUBBER,RUBBER,scope(9),"same-name-item");
    private static int checks;
    private MaterialUsageEditorTest(){}
    private static String scope(int n){return "nei-group:00000000-0000-0000-0000-00000000000"+n;}
    private static SupplyLink link(int n){return new SupplyLink(true,RUBBER,RUBBER,scope(n),"rubber"+n);}
    private static SupplyMaterial row(int amount,boolean locked){
        return new SupplyMaterial(RUBBER,true,0,amount,Collections.singletonMap(RUBBER,(long)amount),locked);
    }
    private static MaterialUsage usage(int n,int amount,boolean local,SupplyLink... options){
        Map<SupplyLink,NeiSupplyCatalog.Candidate> available=new LinkedHashMap<>();
        for(SupplyLink link:options){available.put(link,null);}
        SupplyMaterial material=row(amount,local);
        ChainReport.Group group=new ChainReport.Group(scope(n),"分支",false,Collections.singletonList(material),
                Arrays.asList(OTHER,LOST),available,null,Collections.emptyList(),"output"+n,String.valueOf(n));
        List<SupplyMaterial> entries=amount==0?Collections.emptyList():amount==864
                ?Arrays.asList(row(144,false),row(720,false)):Collections.singletonList(material);
        return new MaterialUsage(group,material,entries,"产物"+n);
    }
    private static void check(boolean success,String message){
        if(!success){throw new AssertionError(message);}
        checks++;
    }
    private static String click(MaterialUsageEditor editor,Rect r){
        return editor.mouse((int)r.x+1,(int)r.y+1,0,true,0);
    }
    private static SupplyLinkEditor.Layout view(MaterialUsageEditor editor){return editor.layout(640,480);}
    public static void main(String[] args){
        MaterialUsage a=usage(1,144,false,FIRST,SECOND,PRIVATE),b=usage(2,864,false,FIRST,SECOND),
                c=usage(3,0,false,FIRST,SECOND),local=usage(4,0,true,FIRST,SECOND);
        Map<String,List<SupplyLink>> prior=Collections.singletonMap(scope(9),Collections.singletonList(OTHER));
        MaterialUsageEditor editor=new MaterialUsageEditor(row(1008,false),Arrays.asList(a,b,c,local),prior);
        check(editor.choices().equals(prior),"打开页面不能擅改旧草稿");
        click(editor,view(editor).left(0));
        click(editor,view(editor).left(1));
        click(editor,view(editor).left(3));
        check(editor.choices().equals(prior),"仅勾选任务不改变链接，本地生产不能勾选");
        click(editor,view(editor).toggle(2));
        check(editor.choices().equals(prior),"非共同来源不能勾选");
        click(editor,view(editor).toggle(0));
        click(editor,view(editor).toggle(1));
        click(editor,view(editor).up(1));
        Map<String,List<SupplyLink>> changed=editor.choices();
        check(changed.size()==3&&changed.get(scope(1)).equals(Arrays.asList(OTHER,SECOND,FIRST))
                &&changed.get(scope(2)).equals(changed.get(scope(1)))&&changed.get(scope(9)).equals(prior.get(scope(9))),
                "只替换两个勾选任务的失效流体链接，保留同名物品与旧草稿");
        check("save".equals(click(editor,view(editor).save))&&"once".equals(click(editor,view(editor).once)),
                "保存与仅本次返回独立操作");
        check("cancel".equals(editor.escape())&&prior.size()==1,"退出丢弃本页，不修改上层草稿");
        editor=new MaterialUsageEditor(row(1008,false),Arrays.asList(a,b,c,local),prior);
        click(editor,view(editor).all());
        click(editor,view(editor).toggle(0));
        check(editor.choices().size()==4&&editor.choices().containsKey(scope(3))&&!editor.choices().containsKey(scope(4)),
                "全选包括库存充足任务，排除本地配置");
        click(editor,view(editor).toggle(0));
        check(editor.choices().equals(prior),"未选新链接时不能清空原链接");
        click(editor,view(editor).expand(1));
        click(editor,view(editor).left(2));
        check(editor.choices().equals(prior),"展开的分处用量只读");
        click(editor,view(editor).toggle(0));
        check(editor.choices().size()==4,"查看各处用量不改变勾选");
        editor=new MaterialUsageEditor(row(144,false),Collections.singletonList(a),changed);
        click(editor,view(editor).toggle(2));
        check(editor.choices().get(scope(1)).equals(Arrays.asList(OTHER,PRIVATE))
                &&editor.choices().get(scope(2)).equals(changed.get(scope(2))),"单任务编辑保留其它任务暂存");
        check("cancel".equals(click(editor,view(editor).cancel)),"暂存返回由上层接收");
        for(int[] size:new int[][]{{240,180},{320,240},{640,480},{1280,720}}){
            SupplyLinkEditor.Layout v=editor.layout(size[0],size[1]);
            check(v.available&&v.panel.encloses(v.all())&&!v.all().overlaps(v.materials)
                    &&!v.save.overlaps(v.once)&&!v.cancel.overlaps(v.once),"全选和底部按钮互不遮挡");
            check(v.toggle(0).width>=100,"窄窗口供料任务标题须有足够空间显示完整材料名");
            for(int i=0;i<v.rows;i++){
                check(v.left(i).encloses(v.expand(i))&&!v.left(i).overlaps(v.right(i))
                        &&!v.toggle(i).overlaps(v.up(i))&&v.right(i).encloses(v.preview(i)),"展开、排序与预览独立命中");
            }
        }
        ChainReport.Group mixed=new ChainReport.Group(a.group.scope,"主任务",false,a.group.materials,a.group.selected,
                a.group.available,null,Collections.emptyList(),"motor","1",Arrays.asList(row(12,true),row(48,false)));
        MaterialUsage covered=new MaterialUsage(mixed,a.material,Collections.emptyList(),"马达");
        editor=new MaterialUsageEditor(a.material,Collections.singletonList(covered),prior);
        click(editor,view(editor).expand(0));
        check(editor.rowCount()==3&&covered.missing==0,"没有实测缺口也可展开两个用料位置，不能把单份投入当缺口");
        click(editor,view(editor).left(1));
        check(editor.choices().equals(prior),"本地生产用量只读");
        System.out.println("MaterialUsageEditorTest: "+checks+" checks passed");
    }
}
