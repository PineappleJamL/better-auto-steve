package org.betterautosteve.task;

import java.util.ArrayList;
import java.util.List;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 工作台退料、扣料、原生返还和产物的共同试排。只修改调用者传入的工作副本。 */
public final class WorkbenchSpace {
    private WorkbenchSpace(){}

    public static int room(Stack source,Stack target){
        if(source.count==0||target.count>0&&(!source.item.equals(target.item)||source.stackLimit!=target.stackLimit)){return 0;}
        return Math.max(0,Math.min(source.stackLimit,target.slotLimit)-target.count);
    }

    public static boolean reserve(List<Stack> bag,Stack item){
        int left=item.count;
        for(int pass=0;pass<2&&left>0;pass++){
            for(int i=0;i<bag.size()&&left>0;i++){
                Stack slot=bag.get(i);
                if((pass==0)!=(slot.count>0)){continue;}
                int amount=Math.min(left,room(item,slot));
                if(amount>0){
                    bag.set(i,new Stack(item.item,slot.count+amount,item.stackLimit,slot.slotLimit));
                    left-=amount;
                }
            }
        }
        return left==0;
    }

    public static List<Stack> afterInputs(List<Stack> before,List<Integer> sources){
        List<Stack> bag=new ArrayList<>(before);
        for(int slot:sources){
            if(slot<0){continue;}
            Stack stack=bag.get(slot);
            bag.set(slot,stack.count==1?new Stack(null,0,64,stack.slotLimit):
                    new Stack(stack.item,stack.count-1,stack.stackLimit,stack.slotLimit));
        }
        return bag;
    }

    /** 已扣料后按实际取出顺序核对所有返还分支，包括电动工具损坏和未损坏两种情况。 */
    public static boolean fits(List<Stack> afterInputs,List<Stack> returns,Stack output){
        if(returns.size()>9){throw new IllegalArgumentException("工作台返还项目过多");}
        return fits(new ArrayList<>(afterInputs),returns,output,0);
    }

    private static boolean fits(List<Stack> bag,List<Stack> returns,Stack output,int index){
        if(index==returns.size()){return output==null||reserve(bag,output);}
        Stack stack=returns.get(index);
        if(stack.alternativeReturn!=null){
            List<Stack> other=new ArrayList<>(bag);
            if(!reserve(other,stack.alternativeReturn)||!fits(other,returns,output,index+1)){return false;}
        }
        return reserve(bag,stack)&&fits(bag,returns,output,index+1);
    }
}
