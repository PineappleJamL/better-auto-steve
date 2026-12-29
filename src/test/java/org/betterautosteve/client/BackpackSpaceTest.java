package org.betterautosteve.client;

import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只对真实背包快照做容量试排，候选顺序不能变成额外的存入授权。 */
public final class BackpackSpaceTest {
    private static int checks;
    private static void check(boolean ok,String why){
        checks++;
        if(!ok){throw new AssertionError(why);}
    }
    private static Map<String,Long> need(String item,long amount){return Collections.singletonMap(item,amount);}
    private static Stack empty(int capacity){return new Stack(null,0,64,capacity);}
    private static Stack stack(String name,int amount){return new Stack(name,amount,64,64);}

    public static void main(String[] args){
        List<Stack> full=Collections.nCopies(36,stack("other",64));
        check(BackpackSpace.missing(full,need("output",64),Collections.emptyMap())==1,"节点 24 收货缺一格");
        check(BackpackSpace.missing(full,need("output",65),Collections.emptyMap())==2,"最后一件需要第二格");
        check(BackpackSpace.missing(full,need("tool",3),Collections.singletonMap("tool",1))==3,"不可堆叠物");
        check(BackpackSpace.missing(full,need("tool",Long.MAX_VALUE),Collections.singletonMap("tool",1))
                ==Integer.MAX_VALUE,"大目标不能溢出为有空间");
        List<Stack> partial=Arrays.asList(stack("A",57),stack("A",62),stack("B",1),empty(64));
        check(BackpackSpace.missing(partial,need("A",73),Collections.emptyMap())==0,"同物品跨槽合堆后占一空格");
        check(BackpackSpace.missing(partial,need("A",74),Collections.emptyMap())==1,"合堆后仍差一件");
        check(BackpackSpace.missing(partial,need("A#nbt2",65),Collections.emptyMap())==1,"不同身份不得合堆");
        List<Stack> cells=Arrays.asList(new Stack("cell",13,16,64),new Stack("cell",2,16,3),empty(64));
        check(BackpackSpace.missing(cells,need("cell",21),Collections.emptyMap())==1,"沿用实际物品与槽位上限");
        check(BackpackSpace.missing(cells,need("cell",7),Collections.singletonMap("cell",4))==1,"实物更小的上限优先");
        Map<String,Long> mixed=new LinkedHashMap<>();
        mixed.put("A",64L);mixed.put("tool",1L);
        check(BackpackSpace.missing(Arrays.asList(empty(64),empty(1)),mixed,Collections.emptyMap())==0,"小格装小件");
        check(BackpackSpace.missing(Collections.singletonList(empty(64)),mixed,Collections.emptyMap())==1,"不同物品不能复用空槽");
        check(BackpackSpace.missing(Collections.singletonList(empty(32)),mixed,Collections.emptyMap())==1,"小槽优先装能省一格的物品");
        mixed.put("A",65L);
        check(BackpackSpace.missing(Collections.singletonList(empty(32)),mixed,Collections.emptyMap())==2,"装下尾数也能省一格");
        mixed.put("A",64L);
        check(BackpackSpace.missing(Arrays.asList(empty(32),empty(32)),need("A",64),Collections.emptyMap())==0,"空格限制可拆栈");
        check(BackpackSpace.missing(Arrays.asList(empty(3),empty(3),empty(4)),need("A",11),Collections.emptyMap())==1,"小格容量不足");
        check(BackpackSpace.missing(full,need("A",0),Collections.emptyMap())==0,"需求已满足");

        List<Stack> bag=Arrays.asList(stack("private",1),stack("A",61),stack("A",5),stack("A",3),
                stack("B",2),stack("C",1),empty(64));
        Map<String,Long> movable=new LinkedHashMap<>();
        movable.put("A",8L);movable.put("B",2L);movable.put("C",1L);
        List<Integer> candidates=BackpackSpace.candidates(bag,movable,need("A",61),Collections.singleton("C"));
        check(candidates.equals(Arrays.asList(4,3,2,5)),"优先整格、少件、不急用，不触碰私有槽");
        check(BackpackSpace.candidates(bag,need("A",8),need("A",64),Collections.emptySet()).equals(Arrays.asList(3,2)),
                "保留数量按同身份总量计算，每个候选都可独立腾一格");
        check(BackpackSpace.candidates(bag,need("A",8),need("A",67),Collections.emptySet()).isEmpty(),"预留后不足一格就不搬");
        check(BackpackSpace.candidates(bag,need("A",2),Collections.emptyMap(),Collections.emptySet()).isEmpty(),"新增少于任意栈");
        check(BackpackSpace.candidates(bag,need("A",8),need("A",80),Collections.emptySet()).isEmpty(),"跨分支已过量预留");
        check(BackpackSpace.candidates(bag,Collections.emptyMap(),Collections.emptyMap(),Collections.emptySet()).isEmpty(),"玩家原有物品绝不参与");
        check(bag.get(1).count==61&&partial.get(0).count==57&&movable.get("A")==8L&&mixed.get("A")==64L,"纯预测不改实物和预留");
        System.out.println("BackpackSpaceTest: "+checks+" checks passed");
    }
}
