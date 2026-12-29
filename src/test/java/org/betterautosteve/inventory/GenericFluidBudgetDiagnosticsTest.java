package org.betterautosteve.inventory;

import java.util.Collections;
import java.util.List;

/** 用确定时钟核定位信息，不把慢回调重试或额外读取伪装成成功。 */
public final class GenericFluidBudgetDiagnosticsTest {
    private static final String WATER="5:water:null";
    private static final long SLOW=60000000L;
    private static int checks;
    private GenericFluidBudgetDiagnosticsTest() { }

    public static void main(String[] args)throws Exception {
        String[] callbacks={"resolve","read","passive","direction","mapping"};
        int[] ordinals={3,3,2,1,1};
        for(int stage=0;stage<callbacks.length;stage++){
            for(int ordinal=1;ordinal<=ordinals[stage];ordinal++){
                Fake fake=new Fake();fake.slowCallback=callbacks[stage];fake.slowOrdinal=ordinal;
                GenericFluidPort.Observation observed=new GenericFluidPort(fake,"world").capture(fake.address,WATER,false);
                check(observed.tanks.size()==1&&observed.tanks.get(0).amountMb==1000,"慢回调仍发布完整合法数量");
                check(fake.now>=1000000000L+SLOW,"确定慢时钟覆盖实际回调阶段");
                check(fake.resolves==3&&fake.reads==3&&fake.passives==2&&fake.directions==1&&fake.mappings==1,
                        "累计50ms后仍完整核验且不重复回调");
            }
        }
        Fake empty=new Fake();empty.empty=true;empty.slowCallback="read";empty.slowOrdinal=1;
        check(new GenericFluidPort(empty,"world").capture(empty.address).tanks.isEmpty()&&empty.reads==2,"慢空罐完整双读不误失败");
        Fake total=new Fake();total.directionCost=11000000L;
        check(new GenericFluidPort(total,"world").captureAutomatic(total.address,WATER,false).tanks.size()==1
                &&total.directions==7,"六面加终验共77ms仍守结构上限并完整成功");
        Fake consecutive=new Fake();consecutive.readCost=30000000L;GenericFluidPort port=new GenericFluidPort(consecutive,"world");
        check(port.capture(consecutive.address).tanks.size()==1&&port.capture(consecutive.address).tanks.size()==1
                &&consecutive.reads==4,"连续慢完整观察各自成功，不继承失败状态");
        System.out.println("GenericFluidBudgetDiagnosticsTest: "+checks+" checks passed");
    }
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
    private static final class Tile { }
    private static final class Fake implements GenericFluidPort.Access {
        final Tile tile=new Tile();
        final GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,2,3);
        long now=1000000000L,readCost,directionCost,initialResolveCost;
        String slowCallback="";int slowOrdinal=-1,resolves,reads,passives,directions,mappings;boolean empty;
        public long nanoTime(){return now;}
        public Object resolve(GenericFluidPort.Address at){resolves++;if(resolves==1){now+=initialResolveCost;}spend("resolve",resolves);return tile;}
        public List<GenericFluidPort.Tank> read(Object who,GenericFluidPort.Address at){
            reads++;now+=readCost;spend("read",reads);
            return empty?Collections.<GenericFluidPort.Tank>emptyList():Collections.singletonList(new GenericFluidPort.Tank("water","null",1000,2000));
        }
        public boolean passiveScope(Object who,GenericFluidPort.Address at){passives++;spend("passive",passives);return who==tile;}
        public boolean allows(Object who,GenericFluidPort.Address at,String fluid,boolean fill){directions++;now+=directionCost;spend("direction",directions);return true;}
        public Object currentTile(GenericFluidPort.Address at){mappings++;spend("mapping",mappings);return tile;}
        private void spend(String callback,int ordinal){if(slowCallback.equals(callback)&&slowOrdinal==ordinal){now+=SLOW;}}
    }
}
