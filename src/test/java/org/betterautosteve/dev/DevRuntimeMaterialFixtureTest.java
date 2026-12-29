package org.betterautosteve.dev;

import java.util.LinkedHashMap;
import java.util.Map;

public final class DevRuntimeMaterialFixtureTest {
    private static int checks;
    private DevRuntimeMaterialFixtureTest() {}
    public static void main(String[] args) throws Exception {
        Fake fake = new Fake(); DevRuntimeMaterialFixture fixture = new DevRuntimeMaterialFixture(fake);
        Map<String,Object> result = fixture.prepare(new Object());
        check(fake.prepares == 1 && fake.writes == 2 && fake.slabs == 8 && fake.chests == 1,"仅新箱种入固定完整一份材料");
        check(result.get("slabIdentity").equals("21:minecraft:wooden_slab:4:null") && result.get("chestIdentity").equals("15:minecraft:chest:0:null"),"报告真实读回身份");
        reject(fixture); check(fake.prepares == 1 && fake.writes == 2,"成功后不重建或重发");
        Fake changed = new Fake(); changed.changed = true; DevRuntimeMaterialFixture bad = new DevRuntimeMaterialFixture(changed);
        reject(bad); reject(bad); check(changed.prepares == 1 && changed.writes == 0,"种料前全槽不符零覆盖且失败不重建");
        Fake writeFail = new Fake(); writeFail.failWrite = true; DevRuntimeMaterialFixture failed = new DevRuntimeMaterialFixture(writeFail);
        reject(failed); reject(failed); check(writeFail.prepares == 1 && writeFail.writes == 1,"写后异常保留事实不继续第二槽不重试");
        Fake blocked = new Fake(); blocked.noLocation = true; DevRuntimeMaterialFixture noPlace = new DevRuntimeMaterialFixture(blocked);
        reject(noPlace); reject(noPlace); check(blocked.prepares == 1 && blocked.writes == 0,"无安全位置不移动或反复新建");
        Fake swapped = new Fake(); swapped.swapped = true; DevRuntimeMaterialFixture stale = new DevRuntimeMaterialFixture(swapped);
        reject(stale); check(swapped.writes == 0,"新创建方块对象变化则拒绝");
        System.out.println("DevRuntimeMaterialFixtureTest: " + checks + " checks passed");
    }
    private static void reject(DevRuntimeMaterialFixture fixture)throws Exception {try{fixture.prepare(new Object());throw new AssertionError("应拒绝重复或未知夹具");}catch(ReflectiveOperationException expected){checks++;}}
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
    private static final class Fake implements DevRuntimeMaterialFixture.Access {
        int prepares,writes,slabs,chests; boolean changed,failWrite,noLocation,swapped;
        final Object chest = new Object();
        @Override public Map<String,Object> prepare(Object player)throws ReflectiveOperationException {
            prepares++; if(noLocation){throw new ReflectiveOperationException("无位置");}
            Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("x",1);result.put("y",4);result.put("z",2);result.put("dimension",0);return result;
        }
        @Override public Object chest(Object player,Map<String,Object> location){return swapped?new Object():chest;}
        @Override public Map<String,Object> stack(Object chest,int slot){
            String id = slot==0 ? (slabs==0?"21:minecraft:cobblestone:0:null":"21:minecraft:wooden_slab:4:null") : slot==1&&chests>0?"15:minecraft:chest:0:null":null;
            int count=slot==0?(slabs==0?12:slabs):slot==1?chests:0;
            if(changed&&slot==26){id="15:minecraft:chest:0:null";count=1;}
            Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("identity",id);result.put("count",count);return result;
        }
        @Override public void seed(Object chest,int slot)throws ReflectiveOperationException {writes++;if(slot==0){slabs=8;}else{chests=1;}if(failWrite){throw new ReflectiveOperationException("写后异常");}}
        @Override public void dirty(Object chest){}
    }
}
