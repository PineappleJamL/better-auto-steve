package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** 确定时钟证明同步联合事务不以墙钟误杀，权限与结构边界仍拒绝。 */
public final class InventoryReadBudgetTest {
    private static int checks;
    private InventoryReadBudgetTest(){ }
    public static void main(String[] args)throws Exception {
        slow("resolve",1,"resolve");slow("size",1,"layout");slow("stack",1,"snapshot");
        slow("describe",1,"describe");slow("resolve",2,"resolve-recheck");
        slow("stack",2,"final-read");slow("passiveScope",1,"scope");
        Fake warm=new Fake();warm.describeCost=10000000L;
        GenericInventoryPort port=new GenericInventoryPort(warm.access(),"world");
        check(port.capture(endpoint()).slots.size()==1,"独立完整读取40ms可以成功");
        check(port.capture(endpoint()).slots.size()==1&&warm.now==80000000L,"独立读取重新起算，不累加上次40ms");
        Fake denied=new Fake();denied.denied=true;
        try{new GenericInventoryPort(denied.access(),"world").capture(endpoint());throw new AssertionError("拒绝权限");}
        catch(ReadBudgetExceededException wrong){throw new AssertionError("权限失败不能冒充可恢复的时间预算",wrong);}
        catch(ReflectiveOperationException expected){checks++;}
        check(denied.calls.get("resolve")==1&&denied.writes==0,"端口权限失败没有重试或写入");
        System.out.println("InventoryReadBudgetTest: "+checks+" checks passed");
    }
    private static void slow(String callback,int ordinal,String phase)throws Exception {
        Fake fake=new Fake();fake.slow=callback;fake.ordinal=ordinal;
        check(new GenericInventoryPort(fake.access(),"world").capture(endpoint()).slots.size()==1,"合法慢回调完成全观察 "+phase);
        check(fake.now==60000000L&&fake.calls.get(callback)>=ordinal&&fake.writes==0,"慢回调不重放且完整读后零写 "+phase);
    }
    private static Endpoint endpoint(){return Endpoint.inventory("world",0,1,4,1,1,0,1);}
    private static void check(boolean result,String message){checks++;if(!result){throw new AssertionError(message);}}
    private static final class Fake {
        final Object inventory=new Object();final Map<String,Integer> calls=new HashMap<String,Integer>();
        String slow="";int ordinal,writes;long now,describeCost;boolean denied;
        GenericInventoryPort.Access access(){
            return (GenericInventoryPort.Access)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{GenericInventoryPort.Access.class},(proxy,method,args)->{
                String name=method.getName();if("nanoTime".equals(name)){return now;}
                int count=calls.getOrDefault(name,0)+1;calls.put(name,count);
                if(name.equals(slow)&&count==ordinal){now+=60000000L;}
                switch(name){
                    case "resolve":if(denied){throw new ReflectiveOperationException("permission denied");}return inventory;
                    case "size":return 1;case "limit":return 64;case "accessible":return new int[]{0};
                    case "virtualSlot":return -1;
                    case "stack":case "freeze":return null;
                    case "describe":now+=describeCost;return new GenericInventoryPort.Value(null,0,64,64);
                    case "stable":case "passiveScope":return true;
                    case "projectedInventory":return false;
                    case "put":case "decr":case "dirty":writes++;throw new AssertionError("只读不得调用实物写入");
                    default:throw new AssertionError("意外接口 "+name);
                }
            });
        }
    }
}
