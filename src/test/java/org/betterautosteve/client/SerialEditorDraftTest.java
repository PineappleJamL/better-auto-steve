package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;

public final class SerialEditorDraftTest {
    public static void main(String[] args) {
        Endpoint at=Endpoint.inventory("world",0,1,64,2,4,1,2);
        SerialRoute.Node saved=new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,"ore",4,at,null);
        check(!SerialEditorDraft.dirty(saved,saved,"4"),"原数字未修改");
        check(SerialEditorDraft.dirty(saved,saved,""),"空数字也属于未保存编辑");
        check(SerialEditorDraft.dirty(saved,saved,"9"),"手填数字未落入Node仍受保护");
        check(SerialEditorDraft.dirty(null,saved,"4"),"新增节点即为草稿");
        SerialRoute.Node clone=new SerialRoute.Node("a",saved.kind,"ore",4,
                Endpoint.inventory("world",0,1,64,2,4,1,2),null);
        check(!SerialEditorDraft.dirty(saved,clone,"4"),"同端点重建不虚报变化");
        SerialRoute.Node changed=new SerialRoute.Node("a",saved.kind,"ore",4,
                Endpoint.inventory("world",0,1,64,2,4,2,2),null);
        check(SerialEditorDraft.dirty(saved,changed,"4"),"改变槽位受草稿保护");
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,
                Arrays.asList(saved,new SerialRoute.Node("b",SerialRoute.Kind.ITEM_OUTPUT,"ingot",1,at,null)));
        SerialRoute moved=SerialEditorDraft.move(route,"operation:b",-1);
        check(moved.nodes.get(0).id.equals("b")&&route.nodes.get(0).id.equals("a"),"排序预览不修改保存路线");
        check(SerialEditorDraft.move(moved,"operation:b",-1)==moved,"首步不能上移");
        SerialRoute.Node updated=new SerialRoute.Node("a",saved.kind,"ore",9,at,null);
        SerialRoute fresh=route.withNodes(Arrays.asList(updated,route.nodes.get(1)));
        SerialRoute reordered=SerialEditorDraft.orderOnto(fresh,moved);
        check(reordered.nodes.get(1)==updated&&reordered.nodes.get(1).amount==9,"保存顺序不回放旧字段");
        check(SerialEditorDraft.quantityProblem(saved,"0",64).length()>0,"零投入不能保存");
        check(SerialEditorDraft.quantityProblem(saved,"65",64).length()>0,"遵守堆叠上限");
        check(SerialEditorDraft.quantityProblem(saved,"64",64).isEmpty(),"合法量可保存");
        SerialRoute.Node circuit=new SerialRoute.Node("c",SerialRoute.Kind.SET_CIRCUIT,null,-1,null,null);
        check(SerialEditorDraft.quantityProblem(circuit,"",64).contains("电路编号"),"空白编号须提示电路范围，不能默认为0或提示物品件数");
        check(SerialEditorDraft.quantityProblem(circuit,"0",64).isEmpty(),"电路0为明确清除");
        System.out.println("SerialEditorDraftTest: 14 checks");
    }
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}}
}
