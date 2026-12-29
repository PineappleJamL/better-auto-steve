package org.betterautosteve.client;

/** 客户端排队，服务端在导航许可内完成原生门交互。调用方持有 Host 的步行锁。 */
final class WalkingDoorRequests {
    private enum Stage { OPEN, OPENED, CLOSE, CLOSED, FAILED }

    private String scope;
    private NativeWalkingDoor.Door door;
    private NativeWalkingDoor.Ownership ownership;
    private Stage stage;
    private String failure;
    private int closeChecks;

    boolean open(String caller,NativeWalkingDoor.Door expected) {
        if(stage==null){
            scope=caller;door=expected;stage=Stage.OPEN;
        }
        verify(caller,expected);
        return stage==Stage.OPENED;
    }

    boolean close(String caller,NativeWalkingDoor.Door expected) {
        verify(caller,expected);
        if(stage==Stage.OPENED){stage=Stage.CLOSE;}
        if(stage!=Stage.CLOSED){return false;}
        cancel(caller);
        return true;
    }

    private void verify(String caller,NativeWalkingDoor.Door expected){
        if(!caller.equals(scope)||door==null||!door.sameLayout(expected)){
            throw new IllegalStateException("通道门请求已变化");
        }
        if(stage==Stage.FAILED){throw new IllegalStateException(failure);}
    }

    void serverTick(String allowed,Object player) {
        if(stage==null||!scope.equals(allowed)){return;}
        try{
            if(stage==Stage.OPEN){
                ownership=NativeWalkingDoor.open(player,door);
                stage=Stage.OPENED;
            }else if(stage==Stage.CLOSE){
                if(ownership==null||NativeWalkingDoor.close(player,ownership)){
                    stage=Stage.CLOSED;
                }else if(++closeChecks>=60){
                    fail("门口仍被占用，暂时保留门开启");
                }
            }
        }catch(Exception|LinkageError error){
            fail(BoundedWalkingNavigator.diagnostic(error));
        }
    }

    String failure(String caller){return stage==Stage.FAILED&&scope.equals(caller)?failure:null;}

    boolean pending(String allowed){return allowed!=null&&allowed.equals(scope)&&(stage==Stage.OPEN||stage==Stage.CLOSE);}

    void cancel(String caller){
        if(caller==null||!caller.equals(scope)){return;}
        reset();
    }

    void reset(){
        scope=null;door=null;ownership=null;stage=null;failure=null;closeChecks=0;
    }

    private void fail(String reason){stage=Stage.FAILED;failure=reason;ownership=null;}
}
