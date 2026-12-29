package org.betterautosteve.client;

/** 离线没有游戏名称注册表时用未知提示，身份结构校验独立保留。 */
public final class ConfigurationItemLabelTest {
    private static int checks;
    public static void main(String[] args){
        String slab="21:minecraft:wooden_slab:4:null",chest="15:minecraft:chest:0:null";
        check("未知物品",ConfigurationClient.itemLabel(slab));
        check("未知物品",ConfigurationClient.itemLabel(chest));
        check("未知物品",ConfigurationClient.itemLabel("27:StorageDrawers:fullDrawers1:0:null"));
        check("未知物品",ConfigurationClient.itemLabel("15:minecraft:chest:7:{tag:other:value}"));
        check("未知物品",ConfigurationClient.itemLabel("2:minecraft:chest:0:null"));
        check("未知物品",ConfigurationClient.itemLabel(null));
        TreeConfigurationRenderer.VisualIdentity parsed=TreeConfigurationRenderer.parseIdentity(slab);
        require(parsed!=null&&parsed.registry.equals("minecraft:wooden_slab")&&parsed.damage==4,"可读名回退不改原完整身份的注册名和meta");
        require(TreeConfigurationRenderer.parseIdentity("2:minecraft:chest:0:null")==null,"错误身份长度仍不通过结构校验");
        require(TreeConfigurationRenderer.parseIdentity("15:minecraft:chest:7:{tag:other:value}")==null,"未知NBT文本仍不作为合法身份");
        check("橡木台阶",GameDisplayNames.readableName("橡木台阶","tile.woodSlab","minecraft:wooden_slab","未知物品"));
        check("未知物品",GameDisplayNames.readableName("tile.woodSlab.name","tile.woodSlab","minecraft:wooden_slab","未知物品"));
        System.out.println("ConfigurationItemLabelTest: "+checks+" checks");
    }
    private static void check(String expected,String actual){require(expected.equals(actual),"物品标签使用可读名称或未知回退："+expected+" / "+actual);}
    private static void require(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
