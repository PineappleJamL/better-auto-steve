package org.betterautosteve.client;

public final class TreeConfigurationRendererTest {
    private static int checks;
    public static void main(String[] args){
        TreeConfigurationRenderer.VisualIdentity stone=TreeConfigurationRenderer.parseIdentity(identity("minecraft:stone",0,"null"));
        check(stone!=null&&stone.registry.equals("minecraft:stone")&&stone.damage==0&&!stone.hasNbt,"长度前缀包含namespace冒号，不能按冒号直接拆分");
        TreeConfigurationRenderer.VisualIdentity varied=TreeConfigurationRenderer.parseIdentity(identity("gregtech:gt.metaitem.01",32767,"compound{4:Name=string4:test;}"));
        check(varied!=null&&varied.registry.equals("gregtech:gt.metaitem.01")&&varied.damage==32767&&varied.hasNbt,"元物品损伤和NBT视觉差异保留标记");
        check(TreeConfigurationRenderer.parseIdentity(identity("minecraft:chest",0,"compound{}")).hasNbt,"空compound与缺失NBT不混淆");
        check(TreeConfigurationRenderer.parseIdentity(identity("mod:item",Integer.MAX_VALUE,"null")).damage==Integer.MAX_VALUE,"损伤精确整数上界");
        for(String invalid:new String[]{null,"","minecraft:stone:0:null","0::0:null","15:minecraft:stone0:null",
                "15:minecraft:stone:0:","15:minecraft:stone:-1:null","15:minecraft:stone:+1:null",
                "15:minecraft:stone:01:null","015:minecraft:stone:0:null","15:minecraft:stone:2147483648:null",
                "15:minecraft:stone:0:nulp","15:minecraft:stone:0:compound{","99999999999999999999:x:0:null",
                identity(":stone",0,"null"),identity("minecraft:",0,"null"),identity("minecraft:stone:extra",0,"null"),
                identity("minecraft:sto\nne",0,"null"),identity("minecraft:sto\u00a7ne",0,"null")}){
            check(TreeConfigurationRenderer.parseIdentity(invalid)==null,"畸形身份不进入基本图标构造");
        }
        StringBuilder longName=new StringBuilder("mod:");while(longName.length()<1025){longName.append('a');}
        check(TreeConfigurationRenderer.parseIdentity(identity(longName.toString(),0,"null"))==null,"注册名遵守库存身份的1024长度上限");
        workbenchLayout();
        System.out.println("TreeConfigurationRendererTest: "+checks+" checks");
    }
    private static void workbenchLayout(){
        java.util.List<String> grid=new java.util.ArrayList<String>(java.util.Collections.nCopies(9,identity("minecraft:stone",0,"null")));
        check(TreeConfigurationRenderer.workbenchGridValid(grid),"恰好九个冻结身份形成配方布局");
        check(!TreeConfigurationRenderer.workbenchGridValid(null)&&!TreeConfigurationRenderer.workbenchGridValid(java.util.Collections.<String>emptyList()),"缺少布局不显示伪配方图标");
        check(!TreeConfigurationRenderer.workbenchGridValid(grid.subList(0,8)),"不足九格保持尚未认证");
        grid.add(identity("minecraft:chest",0,"null"));check(!TreeConfigurationRenderer.workbenchGridValid(grid),"多余配方格拒绝猜测截断");grid.remove(9);
        grid.set(4,null);check(!TreeConfigurationRenderer.workbenchGridValid(grid),"未认证空格不伪装实际空库存");
        grid.set(4,"invalid");check(!TreeConfigurationRenderer.workbenchGridValid(grid),"畸形配方身份不显示基本图标");
        for(int scale:new int[]{1,2,3}){
            TreeConfigurationLayout layout=TreeConfigurationLayout.create(scale==1?1281:640,scale==1?720:360,scale);
            for(int row=0;row<3;row++){
                for(int col=0;col<3;col++){
                    int logicalSlot=row*9+col,x=layout.left+layout.slotX(logicalSlot)*layout.zoom,y=layout.top+layout.slotY(logicalSlot)*layout.zoom;
                    check(TreeConfigurationRenderer.workbenchIndex(layout,x,y)==row*3+col,"配方九格命中是行优先，不能沿用27槽索引");
                    check(TreeConfigurationRenderer.workbenchIndex(layout,x+18*layout.zoom-1,y+18*layout.zoom-1)==row*3+col,"配方格内末像素映射正确");
                }
            }
            int left=layout.left+layout.slotX(0)*layout.zoom,top=layout.top+layout.slotY(0)*layout.zoom;
            check(TreeConfigurationRenderer.workbenchIndex(layout,left-1,top)==-1&&TreeConfigurationRenderer.workbenchIndex(layout,left,top-1)==-1,"九格左上外侧不命中");
            check(TreeConfigurationRenderer.workbenchIndex(layout,left+54*layout.zoom,top)==-1,"九格右边界不是第四个持久库存槽");
            check(TreeConfigurationRenderer.workbenchIndex(layout,left,top+54*layout.zoom)==-1,"九格下边界排除");
            check(TreeConfigurationRenderer.workbenchIndex(layout,layout.actionRect(0).x,layout.actionRect(0).y)==-1,"按钮不成为配方格");
        }
        check(TreeConfigurationRenderer.workbenchIndex(TreeConfigurationLayout.create(100,100,1),0,0)==-1,"不可用布局不能命中配方格");
    }
    private static String identity(String registry,int damage,String nbt){return registry.length()+":"+registry+":"+damage+":"+nbt;}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
