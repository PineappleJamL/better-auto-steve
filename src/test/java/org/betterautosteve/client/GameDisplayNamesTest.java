package org.betterautosteve.client;

public final class GameDisplayNamesTest {
    private GameDisplayNamesTest(){}

    public static void main(String[] args){
        expect("未知物品",GameDisplayNames.item("gt.meta~32559").name);
        expect("未知流体",GameDisplayNames.fluid("water").name);
        expect("未知方块",GameDisplayNames.block(null,1,2,3).name);
        expect("蒸汽",GameDisplayNames.readableName("\u00a7b蒸汽","fluid.steam","steam","未知流体"));
        expect("Basic Steam Turbine",GameDisplayNames.readableName("Basic Steam Turbine","gt.blockmachines.125","gregtech:gt.blockmachines","未知方块"));
        expect("未知流体",GameDisplayNames.readableName("fluid.steam","fluid.steam","steam","未知流体"));
        expect("Steam",GameDisplayNames.readableName("Steam","steam","steam","未知流体"));
        expect("未知物品",GameDisplayNames.readableName("gt.meta~32559","item.invalid","gregtech:gt.metaitem.01","未知物品"));
        expect("未知物品",GameDisplayNames.readableName("item.someMissingKey.name","item.other","mod:item","未知物品"));
        expect("未知物品",GameDisplayNames.readableName("gregtech:gt.metaitem.01","item.invalid","other:identity","未知物品"));
        expect("steam",GameDisplayNames.fluidRegistryName("5:steam:null"));
        expect("mod:steam",GameDisplayNames.fluidRegistryName("9:mod:steam:compound{}"));
        expect(null,GameDisplayNames.fluidRegistryName("9:mod:steam:0:null"));
        expect(null,GameDisplayNames.fluidRegistryName("05:steam:null"));
        System.out.println("GameDisplayNamesTest passed");
    }

    private static void expect(String expected,String actual){
        if(!java.util.Objects.equals(expected,actual)){throw new AssertionError("预期 "+expected+"，实际 "+actual);}
    }
}
