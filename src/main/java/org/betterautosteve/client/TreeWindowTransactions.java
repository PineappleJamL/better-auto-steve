package org.betterautosteve.client;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.HashSet;
import java.util.Set;
import static org.betterautosteve.client.NativeContainerConfigurationClient.field;

/** 每个连接只观察原生窗口号和点击回执。网络线程不访问世界，不改写或吞掉游戏包。 */
final class TreeWindowTransactions extends ChannelDuplexHandler {
    private static final String NAME="bas_tree_transactions";
    private final Set<Integer> pending=new HashSet<>();
    // 已结束的窗口可能还有迟到回执。相同编号和流水重用时，不让旧回执解除新点击。
    private final Set<Integer> retired=new HashSet<>();
    private final java.util.WeakHashMap<Object,Long> treeGenerations=new java.util.WeakHashMap<>();
    private final short[] last=new short[256];
    private final boolean[] rejected=new boolean[256];
    private volatile boolean failed;
    private int active,closed=-1;
    private long generation;

    static void attach(Object manager)throws ReflectiveOperationException {
        Channel channel=(Channel)field(manager,"channel","field_150746_k");
        if(channel.pipeline().get(NAME)==null){
            channel.pipeline().addBefore("packet_handler",NAME,new TreeWindowTransactions());
        }
    }
    static TreeWindowTransactions current(Object mc)throws ReflectiveOperationException {
        Object manager=RemoteWindow.read(RemoteWindow.read(mc,"getNetHandler","func_147114_u"),"getNetworkManager","func_147298_b");
        Channel channel=(Channel)field(manager,"channel","field_150746_k");
        TreeWindowTransactions result=(TreeWindowTransactions)channel.pipeline().get(NAME);
        if(result==null||!channel.isActive()){throw new IllegalStateException("窗口回执监听不可用，请重新连接");}
        return result;
    }
    private void retire(int id){
        if(id<=0){return;}
        pending.removeIf(key->{
            if((key>>>16)!=id){return false;}
            if(retired.size()>=512){failed=true;}
            else{retired.add(key);}
            return true;
        });
        rejected[id]=false;
    }
    synchronized void open(int id){
        if(id<=0||id>=last.length){failed=true;return;}
        retire(active);retire(closed);
        active=id;closed=-1;generation++;last[id]=0;rejected[id]=false;
    }
    synchronized void sync(int id){
        // S30 只证明同步，不能把已关窗口重新认成新窗口。
        if(id<0||id>=last.length){return;}
        if(id==0&&active==0){retire(closed);}
        rejected[id]=false;
    }
    synchronized void closed(int id){
        if(id>0&&active==id){closed=id;active=0;}
    }
    synchronized void serverClosed(int id){
        closed(id);
        if(closed==id){retire(id);}
    }
    synchronized void click(int id,short action){
        if(id<0||id>=last.length){return;}
        if(pending.size()>=512||!pending.add((id<<16)|(action&65535))){failed=true;return;}
        last[id]=action;
    }
    synchronized void ack(int id,short action,boolean accepted){
        if(id<0||id>=last.length){return;}
        int key=(id<<16)|(action&65535);
        if(retired.remove(key)){return;}
        if(pending.remove(key)&&!accepted){rejected[id]=true;}
    }
    synchronized long check(int id,short transaction){
        if(failed||id<0||id>=last.length){throw new IllegalStateException("原生窗口同步已中断，请重新连接");}
        // 本地流水已递增而网络线程还未收到写事件时，同样禁止交接。
        if(!pending.isEmpty()||rejected[id]||rejected[0]||transaction!=0&&last[id]!=transaction){
            throw new IllegalStateException("原生点击尚未确认，请等待物品同步后再试");
        }
        return generation;
    }
    synchronized void rememberTree(Object tree,int id,long observed){
        if(generation!=observed||active!=0&&id!=0&&active!=id){
            throw new IllegalStateException("原窗口已被替换，请重新打开合成树");
        }
        // Forge 自定义窗口可以不发 S2D，只有切换前仍由玩家持有的实际窗口能补证。
        if(id>0&&active==0){retire(closed);active=id;closed=-1;generation++;}
        treeGenerations.put(tree,generation);
    }
    synchronized boolean unchanged(long expected){
        return !failed&&generation==expected&&pending.isEmpty()&&!rejected[0];
    }
    synchronized void verifyTree(Object tree,long expected){
        Long captured=treeGenerations.get(tree);
        if(generation!=expected||captured!=null&&captured!=expected){
            throw new IllegalStateException("打开合成树后原窗口已被替换");
        }
    }
    synchronized void checkModular(int id,long expected){
        // MUI2 由独立会话认证，原版窗口可以为空，但不能属于其他窗口。
        needsClose(active==0?0:id,expected);
    }
    synchronized boolean needsClose(int id,long expected){
        if(failed||generation!=expected||!pending.isEmpty()||rejected[0]||id>=0&&id<last.length&&rejected[id]){
            throw new IllegalStateException("原窗口或点击状态已变化");
        }
        if(active==0&&(id==0||closed==id)){return false;}
        if(id<=0||active!=id){throw new IllegalStateException("无法确认原生窗口编号，请先正常关闭原窗口");}
        return true;
    }
    @Override public void write(ChannelHandlerContext ctx,Object packet,ChannelPromise promise)throws Exception {
        try{
            switch(packet.getClass().getName()){
                case "net.minecraft.network.play.client.C0EPacketClickWindow":
                    click((Integer)RemoteWindow.read(packet,"func_149548_c","getWindowId"),(Short)RemoteWindow.read(packet,"func_149547_f","getActionNumber"));break;
                case "net.minecraft.network.play.client.C0DPacketCloseWindow":
                    closed((Integer)field(packet,"windowId","field_149556_a"));break;
                default:break;
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){failed=true;}
        ctx.write(packet,promise);
    }
    @Override public void channelRead(ChannelHandlerContext ctx,Object packet)throws Exception {
        try{
            switch(packet.getClass().getName()){
                case "net.minecraft.network.play.server.S2DPacketOpenWindow":
                    open((Integer)RemoteWindow.read(packet,"func_148901_c","getWindowId"));break;
                case "net.minecraft.network.play.server.S30PacketWindowItems":
                    sync((Integer)RemoteWindow.read(packet,"func_148911_c","getWindowId"));break;
                case "net.minecraft.network.play.server.S2EPacketCloseWindow":
                    serverClosed((Integer)field(packet,"windowId","field_148896_a"));break;
                case "net.minecraft.network.play.server.S32PacketConfirmTransaction":
                    ack((Integer)RemoteWindow.read(packet,"func_148889_c","getWindowId"),(Short)RemoteWindow.read(packet,"func_148890_d","getActionNumber"),
                            (Boolean)RemoteWindow.read(packet,"func_148888_e","wasAccepted"));break;
                default:break;
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){failed=true;}
        ctx.fireChannelRead(packet);
    }
}
