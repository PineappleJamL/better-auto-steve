package org.betterautosteve.client;

/** 树、世界点选和只读暂收界面共享同一编辑代次；不包含世界对象或库存权限。 */
final class TreeConfigurationFlow {
    enum Phase { CLOSED, STARTING, TREE, GRAPH, OBJECT, WORLD, READING, CONTAINER, RETURNING }
    private Phase phase=Phase.CLOSED;
    private Object screen;
    private Object graphScreen;
    private long generation;
    private int settleTicks;
    Phase phase(){return phase;}
    long generation(){return generation;}
    boolean active(){return phase!=Phase.CLOSED;}
    boolean owns(Object value){return active()&&screen==value;}
    boolean canEdit(Object value){return ((phase==Phase.TREE||phase==Phase.OBJECT||phase==Phase.GRAPH)&&owns(value))
            ||phase==Phase.GRAPH&&graphScreen==value&&value!=null;}
    boolean readMatches(Object value,long expected){return phase==Phase.READING&&owns(value)&&generation==expected;}
    void open(Object value){if(value==null){throw new IllegalArgumentException("缺少原树");}screen=value;generation++;phase=Phase.STARTING;}
    void ready(){if(phase!=Phase.STARTING){throw new IllegalStateException("树配置没有等待控制权");}phase=Phase.TREE;}
    /** 图只取得编辑面，不替换NEI原树的捕获和返回身份。 */
    void graph(Object value){
        if(value==null||value==screen||phase!=Phase.TREE&&phase!=Phase.GRAPH){throw new IllegalStateException("当前不能显示关系图");}
        graphScreen=value;phase=Phase.GRAPH;
    }
    void resumeObject(){if(phase!=Phase.TREE){throw new IllegalStateException("没有待恢复的对象面板");}settleTicks=3;phase=Phase.RETURNING;}
    boolean settleObject(){if(phase!=Phase.RETURNING){return false;}if(--settleTicks>0){return false;}phase=Phase.TREE;return true;}
    void object(){if(phase!=Phase.TREE){throw new IllegalStateException("当前不能显示对象用途");}phase=Phase.OBJECT;}
    void overview(){if(phase!=Phase.OBJECT){throw new IllegalStateException("当前没有对象面板");}phase=Phase.TREE;generation++;}
    void select(){if(!canEdit(screen)){throw new IllegalStateException("当前不能切换节点或用途");}generation++;}
    void world(){if(!canEdit(screen)){throw new IllegalStateException("当前不能进入世界点选");}phase=Phase.WORLD;}
    void reading(){if(!canEdit(screen)){throw new IllegalStateException("当前不能读取");}phase=Phase.READING;}
    void container(){if(!canEdit(screen)){throw new IllegalStateException("当前不能打开原生机器");}generation++;phase=Phase.CONTAINER;}
    void returned(){if(phase!=Phase.WORLD&&phase!=Phase.READING&&phase!=Phase.CONTAINER){throw new IllegalStateException("没有待返回的树");}phase=graphScreen==null?Phase.TREE:Phase.GRAPH;}
    void close(){settleTicks=0;phase=Phase.CLOSED;screen=null;graphScreen=null;generation++;}
}
