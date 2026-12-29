package org.betterautosteve.client;

public final class NativeConfigurationWindowIdTest {
    private static int checks;
    public static void main(String[] args) {
        NativeContainerConfigurationClient.WindowIdentity id=new NativeContainerConfigurationClient.WindowIdentity();
        check(id.matches(0)&&!id.confirm(0,7),"同步load默认0只隔离，不绑定服务端窗口");
        check(id.matches(7)&&id.confirm(7,7),"原生包返回后双端同号才一次性绑定");
        check(id.matches(7)&&!id.matches(0)&&!id.matches(8),"已绑定后resize或迟到包不能重置窗口号");
        check(id.confirm(7,7),"同号resize可再次确认");
        reject(()->id.confirm(8,7));reject(()->id.confirm(7,8));
        NativeContainerConfigurationClient.WindowIdentity fresh=new NativeContainerConfigurationClient.WindowIdentity();
        reject(()->fresh.confirm(6,7));reject(()->fresh.confirm(0,0));reject(()->fresh.confirm(101,101));
        check(!fresh.matches(-1)&&!fresh.matches(101),"pending也不接受原生窗口号域外值");
        check(!fresh.confirm(0,3)&&fresh.confirm(3,3),"无效确认不污染新的绑定");
        System.out.println("NativeConfigurationWindowIdTest: "+checks+" checks");
    }
    private static void reject(Runnable action){checks++;try{action.run();}catch(IllegalStateException expected){return;}throw new AssertionError("窗口号不符必须拒绝");}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
