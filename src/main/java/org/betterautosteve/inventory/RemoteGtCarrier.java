package org.betterautosteve.inventory;

/** 物资核对仅在单件独立副本上读取原生载体内容。 */
public final class RemoteGtCarrier {
    private final GenericFluidContainer containers;
    public RemoteGtCarrier()throws ClassNotFoundException {containers=new GenericFluidContainer();}
    private static Object one(Object raw)throws Exception {
        Object copy=GenericFluidContainer.findMethod(raw.getClass(),new Class<?>[0],"copy","func_77946_l").invoke(raw);
        if(copy==null||copy==raw){throw new IllegalStateException("无法隔离流体容器副本");}
        GenericFluidContainer.findField(copy.getClass(),"stackSize","field_77994_a").setInt(copy,1);
        return copy;
    }
    private static int amount(Object fluid)throws Exception {return fluid.getClass().getField("amount").getInt(fluid);}
    public boolean empty(Object raw)throws Exception {return raw!=null&&containers.empty(one(raw));}
    public GenericFluidTransfer.Contents contents(Object raw)throws Exception {
        if(raw==null){return null;}
        Object carrier=one(raw),fluid=containers.contained(carrier);
        return fluid==null?null:new GenericFluidTransfer.Contents(GenericFluidPort.sampleIdentity(fluid),amount(fluid),containers.partial(carrier));
    }
}
