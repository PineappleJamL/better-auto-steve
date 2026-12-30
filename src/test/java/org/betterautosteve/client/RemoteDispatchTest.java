package org.betterautosteve.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

public final class RemoteDispatchTest {
    private static final RemoteOp OP=new RemoteOp(RemoteOp.Kind.FEED,Endpoint.inventory("world",0,2,3,4,9,6,1),null,"iron",2,null);
    private static final class Fake implements RemoteDispatch.IO {
        CompletableFuture<Void> pending;
        int calls,delays;
        boolean sent,fail;
        public Future<?> record(String state,long amount){
            assert pending==null||pending.isDone();
            assert state.equals(calls==0?"INTENT":"CONFIRMED");
            pending=new CompletableFuture<>();return pending;
        }
        public RemoteOp.Result poll(){
            calls++;sent=true;
            if(delays-->0){return null;}
            if(fail){throw new IllegalStateException("中途断线");}
            return new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),2,null);
        }
        public boolean dispatched(){return sent;}
    }
    public static void main(String[] args)throws Exception {
        Fake f=new Fake(); RemoteDispatch d=new RemoteDispatch(OP,f);
        assert d.tick()==null&&d.tick()==null&&f.calls==0;
        f.pending.complete(null);
        assert d.tick()==null&&d.tick()==null&&f.calls==1;
        assert d.uncertain();
        f.pending.complete(null);
        assert d.tick().moved==2;
        try{d.tick();throw new AssertionError();}catch(IllegalStateException expected){assert f.calls==1;}
        f=new Fake();f.fail=true;d=new RemoteDispatch(OP,f);d.tick();f.pending.complete(null);
        try{d.tick();throw new AssertionError();}catch(IllegalStateException expected){assert d.uncertain();}
        try{d.tick();throw new AssertionError();}catch(IllegalStateException expected){assert f.calls==1;}
        f=new Fake();d=new RemoteDispatch(OP,f);d.tick();f.pending.completeExceptionally(new java.io.IOException());
        try{d.tick();throw new AssertionError();}catch(java.util.concurrent.ExecutionException expected){assert !d.uncertain()&&f.calls==0;}
        f=new Fake();f.delays=2;d=new RemoteDispatch(OP,f);
        assert d.tick()==null;f.pending.complete(null);
        assert d.tick()==null&&d.tick()==null&&d.tick()==null&&f.calls==3;
        assert d.uncertain();f.pending.complete(null);assert d.tick().moved==2&&!d.uncertain();
        String id=UUID.randomUUID().toString();
        String key=RemoteContext.key("EXAMPLE.org",id);
        assert key.equals(RemoteContext.key("example.org:25565",id));
        assert !key.equals(RemoteContext.key("example.org:25566",id));
        assert !key.equals(RemoteContext.key("example.org",UUID.randomUUID().toString()));
        assert !key.contains("example");
        Path tmp=Files.createTempDirectory("remote-runtime").toRealPath();
        Path dir=RemoteContext.directory(tmp,key);
        assert dir.startsWith(tmp)&&Files.isDirectory(dir);
        Path file=dir.resolve("run.jsonl");
        RemoteDispatch.append(file,OP,1,"INTENT",0);
        RemoteDispatch.append(file,OP,1,"CONFIRMED",2);
        assert Files.readAllLines(file).size()==2;
        assert Files.readAllLines(file).get(0).contains("\"slot\":6");
        System.out.println("RemoteDispatchTest OK");
    }
}
