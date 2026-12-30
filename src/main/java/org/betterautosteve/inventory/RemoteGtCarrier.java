package org.betterautosteve.inventory;

/** 原生液格一次只拿一个容器。仅在独立副本上探测原生整次点击将产生的精确结果。 */
public final class RemoteGtCarrier {
    private final GenericFluidContainer containers;
    public RemoteGtCarrier()throws ClassNotFoundException {containers=new GenericFluidContainer();}
    public static final class Change {
        public final Object after;
        public final int amount;
        private Change(Object after,int amount){this.after=after;this.amount=amount;}
    }
    private static Object one(Object raw)throws Exception {
        Object copy=GenericFluidContainer.findMethod(raw.getClass(),new Class<?>[0],"copy","func_77946_l").invoke(raw);
        if(copy==null||copy==raw){throw new IllegalStateException("无法隔离流体容器副本");}
        GenericFluidContainer.findField(copy.getClass(),"stackSize","field_77994_a").setInt(copy,1);
        return copy;
    }
    private static int amount(Object fluid)throws Exception {return fluid.getClass().getField("amount").getInt(fluid);}
    public GenericFluidTransfer.Contents contents(Object raw)throws Exception {
        if(raw==null){return null;}
        Object carrier=one(raw),fluid=containers.contained(carrier);
        return fluid==null?null:new GenericFluidTransfer.Contents(GenericFluidPort.sampleIdentity(fluid),amount(fluid),containers.partial(carrier));
    }
    private static Object limited(Object sample,int amount)throws Exception {
        if(sample==null||amount<1||amount>amount(sample)){return null;}
        Object copy=GenericFluidContainer.findMethod(sample.getClass(),new Class<?>[0],"copy","func_77946_l").invoke(sample);
        if(copy==null||copy==sample){throw new IllegalStateException("无法隔离液格流体副本");}
        GenericFluidContainer.findField(copy.getClass(),"amount").setInt(copy,amount);
        return copy;
    }

    public Change exchange(Object raw,Object tankSample,String identity,boolean input,int space)throws Exception {
        Object carrier=one(raw);
        if(input){
            Object fluid=containers.contained(carrier);
            if(fluid==null||!identity.equals(GenericFluidPort.sampleIdentity(fluid))||space<1){return null;}
            int moved=Math.min(space,amount(fluid));
            GenericFluidContainer.Result result=containers.probeDrain(carrier,moved);
            if(result==null||result.after==null||amount(result.fluid)!=moved
                    ||!identity.equals(GenericFluidPort.sampleIdentity(result.fluid))){return null;}
            return new Change(result.after,moved);
        }
        if(tankSample==null||!containers.empty(carrier)){return null;}
        Object after=containers.probeFill(limited(tankSample,space),carrier);
        if(after==null){return null;}
        Object filled=containers.contained(after);
        if(filled==null||!identity.equals(GenericFluidPort.sampleIdentity(filled))){return null;}
        return new Change(after,amount(filled));
    }
}


