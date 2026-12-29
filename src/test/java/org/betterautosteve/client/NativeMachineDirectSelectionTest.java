package org.betterautosteve.client;

/** 直接选择列表不得漏掉后页材料；六面命中不能跨按钮间隙。 */
public final class NativeMachineDirectSelectionTest {
    private static int checks;
    public static void main(String[] args){
        for(int count:new int[]{0,1,4,5,9,512}){
            java.util.Set<Integer> reached=new java.util.HashSet<Integer>();
            for(int page=0;page<NativeMachineConfigurationPanel.materialPages(count);page++){
                for(int cell=0;cell<4;cell++){
                    int index=NativeMachineConfigurationPanel.materialIndex(count,page,cell);
                    if(index>=0){check(index<count&&reached.add(index),"每个材料只出现一次且属于当前配方");}
                }
            }
            check(reached.size()==count,"所有配方材料可直接到达，不能截断后页");
        }
        check(NativeMachineConfigurationPanel.materialPages(1)==1,"单材料没有多余页");
        check(NativeMachineConfigurationPanel.materialIndex(5,1,1)==-1,"末页空白不能选中材料");
        for(int face=0;face<6;face++){
            check(NativeMachineConfigurationPanel.sideAt(face%3*84+40,214+face/3*22+10)==face,"六面直接点击与展示同序");
        }
        check(NativeMachineConfigurationPanel.sideAt(83,220)==-1,"列间隙不选相邻面");
        check(NativeMachineConfigurationPanel.sideAt(20,234)==-1,"行间隙不选相邻面");
        check(NativeMachineConfigurationPanel.sideAt(250,220)==-1,"面板外不点击访问面");
        System.out.println("NativeMachineDirectSelectionTest: "+checks+" checks passed");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
