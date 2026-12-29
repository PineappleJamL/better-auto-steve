package org.betterautosteve.client;

/** 固定27格只限制一页显示；实际物理槽和完整库存不被截断。 */
final class InventorySlotPage {
    static final int PAGE_SIZE=27;
    private InventorySlotPage(){}
    static int pages(int count){if(count<0||count>4096){throw new IllegalArgumentException("库存显示规模无效");}return Math.max(1,(count+26)/27);}
    static int page(int requested,int count){return Math.max(0,Math.min(requested,pages(count)-1));}
    static int physical(int display,int page,int count){int index=page(page,count)*27+display;return display<0||display>=27||index>=count?-1:index;}
    static int pager(TreeConfigurationLayout layout,int x,int y){
        if(!layout.available||y<layout.top+62*layout.zoom||y>=layout.top+74*layout.zoom){return 0;}
        if(x>=layout.left+8*layout.zoom&&x<layout.left+42*layout.zoom){return -1;}
        return x>=layout.left+144*layout.zoom&&x<layout.left+178*layout.zoom?1:0;
    }
}
