package org.betterautosteve.client;

import java.util.Objects;

/** 配置控制权只属于同一世界代次；位置草稿不进入物流授权链。 */
final class ConfigurationSession {
    enum Phase { CLOSED, WAITING, CAMERA, PLAYER, CONTAINER, CLOSING }
    interface Ports {
        String begin();
        boolean ready(String token);
        default void prepare() throws Exception { }
        Object openCamera() throws Exception;
        default Object failedCamera(){return null;}
        boolean validCamera(Object camera) throws Exception;
        void closeCamera(Object camera) throws Exception;
        void end(String token);
    }
    private final Ports ports;
    private Phase phase=Phase.CLOSED;
    private String world,episode,player,token,reason="";
    private int dimension,cleanupAttempts,cleanupWait;
    private boolean useCamera;
    private Object camera;
    ConfigurationSession(Ports ports){this.ports=Objects.requireNonNull(ports);}
    Phase phase(){return phase;}
    boolean editing(){return phase==Phase.CAMERA||phase==Phase.PLAYER;}
    String reason(){return reason;}
    Object camera(){return camera;}
    String token(){return token;}
    void open(String world,String episode,String player,int dimension) {
        open(world,episode,player,dimension,true);
    }
    void open(String world,String episode,String player,int dimension,boolean useCamera) {
        if(phase!=Phase.CLOSED){return;}
        this.useCamera=useCamera;
        this.world=Objects.requireNonNull(world);this.episode=Objects.requireNonNull(episode);
        this.player=Objects.requireNonNull(player);this.dimension=dimension;reason="正在暂停并释放控制";
        token=ports.begin();
        if(token==null){reason="配置未启用：运行身份或控制权尚未就绪";return;}
        phase=Phase.WAITING;
    }
    void tick(String currentWorld,String currentEpisode,String currentPlayer,int currentDimension) {
        if(phase==Phase.CLOSED){return;}
        if(phase==Phase.CLOSING){
            if(cleanupAttempts<3){cleanup();}
            else if(++cleanupWait>=20){cleanupWait=0;cleanup();}
            return;
        }
        if(!world.equals(currentWorld)||!episode.equals(currentEpisode)||!player.equals(currentPlayer)||dimension!=currentDimension){
            stop("世界或玩家已变化，配置已退出");return;
        }
        try {
            if(phase==Phase.WAITING) {
                // 客户端tick不能证明服务端已处理暂停，沿原token等ACK并继续核身份与退出。
                if(!ports.ready(token)){return;}
                ports.prepare();
                enterEditor();reason=useCamera?"配置镜头：只标位置，库存未知":"使用角色配置；任务保持暂停";
            }
            if(!ports.ready(token)||(phase==Phase.CAMERA&&!ports.validCamera(camera))){stop("配置控制权已变化，返回角色后仍保持暂停");}
        }catch(Exception | LinkageError error){if(camera==null){camera=ports.failedCamera();}stop("配置失败："+error.getClass().getSimpleName()+" "+String.valueOf(error.getMessage()));}
    }
    void usePlayer() throws Exception {
        requireEditor();
        if(phase==Phase.PLAYER){return;}
        releaseCamera();useCamera=false;phase=Phase.PLAYER;
    }
    void useCamera() throws Exception {
        requireEditor();
        if(phase==Phase.CAMERA){return;}
        useCamera=true;
        try{enterEditor();}
        catch(Exception|LinkageError error){camera=ports.failedCamera();stop("配置镜头未建立");throw error;}
    }
    private void requireEditor(){
        if(!editing()||!ports.ready(token)){throw new IllegalStateException("配置控制权已变化");}
    }
    private void enterEditor()throws Exception {
        if(useCamera){
            camera=ports.openCamera();
            if(camera==null){throw new IllegalStateException("镜头未取得控制权");}
        }
        phase=useCamera?Phase.CAMERA:Phase.PLAYER;
    }
    /** 正规机器窗口使用角色本体；镜头恢复确认前不能派发开窗请求。 */
    void suspendCamera() throws Exception {
        requireEditor();releaseCamera();phase=Phase.CONTAINER;reason="正在原生机器界面配置；任务保持暂停";
    }
    private void releaseCamera() throws Exception {
        try { if(camera!=null){ports.closeCamera(camera);camera=null;} }
        catch(Exception | LinkageError error){phase=Phase.CLOSING;cleanupAttempts=0;reason="镜头归还未确认，禁止打开机器窗口";throw error;}
    }
    /** 仅在外层已证明原生窗口双端关闭后调用，不自动恢复任务。 */
    void resumeCamera() throws Exception {
        if(phase!=Phase.CONTAINER||camera!=null||!ports.ready(token)){throw new IllegalStateException("原生窗口关闭或租约尚未确认");}
        try {
            enterEditor();reason="已返回树配置；任务保持暂停";
        }catch(Exception | LinkageError error){if(camera==null){camera=ports.failedCamera();}stop("原生窗口后镜头恢复失败");throw error;}
    }
    void close(){stop("已退出配置；任务不会自动恢复");}
    private void stop(String message) {
        if(phase==Phase.CLOSED){return;}
        if(phase==Phase.CLOSING){return;}
        // 先禁止标记；恢复失败时保留原句柄和Host门闩，不让残留镜头与新执行并存。
        phase=Phase.CLOSING;reason=message;cleanupAttempts=0;cleanupWait=0;cleanup();
    }
    private void cleanup() {
        cleanupAttempts++;
        try{if(camera!=null){ports.closeCamera(camera);}}
        catch(Exception | LinkageError error){reason="镜头归还尚未确认；任务保持暂停，原处定期核对自有镜头，成功后恢复配置入口";return;}
        camera=null;
        if(token!=null){ports.end(token);}
        token=null;phase=Phase.CLOSED;
    }
}
