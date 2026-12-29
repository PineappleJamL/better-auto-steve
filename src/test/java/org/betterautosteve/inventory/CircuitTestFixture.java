package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;

/** 跨包串行集成复用真实电路协调器；替身只提供原生机器协议。 */
public final class CircuitTestFixture {
    public int setting,setCalls,captures;
    public int pollsPerCapture,pollCalls;
    public boolean reject,throwAfterSet;
    private final Object tile=new Object(),meta=new Object();
    private final GtVirtualCircuit adapter;
    public CircuitTestFixture(){this("world");}
    public CircuitTestFixture(String worldKey){
        adapter=new GtVirtualCircuit(new GtVirtualCircuit.Access(){
            private int waiting;
            @Override public GtVirtualCircuit.State pollCapture(Endpoint endpoint){
                pollCalls++;
                if(waiting++<pollsPerCapture){return null;}
                waiting=0;return capture(endpoint);
            }
            @Override public GtVirtualCircuit.State capture(Endpoint endpoint){
                captures++;if(reject){throw new IllegalStateException("原生机器拒绝编程电路设置");}
                return new GtVirtualCircuit.State(tile,meta,setting,Collections.singletonMap("inventory","unchanged"),null);
            }
            @Override public boolean stable(GtVirtualCircuit.State state){return !reject;}
            @Override public void set(GtVirtualCircuit.State state,int value){
                setCalls++;setting=value;if(throwAfterSet){throw new IllegalStateException("原生setter后失败，保留未知");}
            }
            @Override public void changed(GtVirtualCircuit.State state){ }
        },worldKey);
    }
    public GtVirtualCircuit adapter(){return adapter;}
}
