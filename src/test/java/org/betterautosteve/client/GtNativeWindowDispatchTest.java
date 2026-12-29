package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;

/** 直接调用产品反射开窗入口，输入总线必须经元机器自己的MUI版本选择。 */
public final class GtNativeWindowDispatchTest {
    private static int checks;
    private GtNativeWindowDispatchTest() { }

    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"gt-window-dispatch-");
        Map<String,String> sources=new LinkedHashMap<String,String>();
        sources.put("net.minecraft.entity.player.EntityPlayer","public class EntityPlayer { }");
        sources.put("gregtech.api.interfaces.tileentity.IGregTechTileEntity",
                "public interface IGregTechTileEntity { Object getMetaTileEntity(); }");
        sources.put("gregtech.api.interfaces.tileentity.IHasWorldObjectAndCoords","public interface IHasWorldObjectAndCoords { }");
        sources.put("com.gtnewhorizons.modularui.api.screen.ITileWithModularUI","public interface ITileWithModularUI { }");
        sources.put("gregtech.api.gui.modularui.GTUIInfos","public class GTUIInfos { public static int legacyOpens;"
                +" public static void openGTTileEntityUI(gregtech.api.interfaces.tileentity.IHasWorldObjectAndCoords tile,"
                +" net.minecraft.entity.player.EntityPlayer player){legacyOpens++;} }");
        sources.put("gregtech.api.interfaces.metatileentity.IMetaTileEntity",
                "public interface IMetaTileEntity { Object getBaseMetaTileEntity(); }");
        sources.put("fixture.Meta","public class Meta implements gregtech.api.interfaces.metatileentity.IMetaTileEntity {"
                +" public Object base,seenPlayer; public int opens,notifications; public boolean mui2=true,throwOnOpen; public String page;"
                +" public Object getBaseMetaTileEntity(){return base;}"
                +" public void openGui(net.minecraft.entity.player.EntityPlayer player){opens++;seenPlayer=player;"
                +" if(throwOnOpen){throw new IllegalStateException(\"native\");} page=mui2?\"input-bus-items\":\"legacy\";notifications++;} }");
        sources.put("fixture.Tile","public class Tile implements gregtech.api.interfaces.tileentity.IGregTechTileEntity,"
                +" gregtech.api.interfaces.tileentity.IHasWorldObjectAndCoords,com.gtnewhorizons.modularui.api.screen.ITileWithModularUI {"
                +" public Object meta=new Meta(); public Tile(){((Meta)meta).base=this;} public Object getMetaTileEntity(){return meta;} }");
        List<String> compilerArgs=new ArrayList<String>();
        java.util.Collections.addAll(compilerArgs,"--release","8","-proc:none","-d",root.toString());
        for(Map.Entry<String,String> source:sources.entrySet()){
            String name=source.getKey();Path file=root.resolve(name.replace('.','/')+".java");Files.createDirectories(file.getParent());
            Files.write(file,("package "+name.substring(0,name.lastIndexOf('.'))+"; "+source.getValue()).getBytes(StandardCharsets.UTF_8));
            compilerArgs.add(file.toString());
        }
        ByteArrayOutputStream errors=new ByteArrayOutputStream();
        int code=ToolProvider.getSystemJavaCompiler().run(null,errors,errors,compilerArgs.toArray(new String[compilerArgs.size()]));
        if(code!=0){throw new AssertionError(new String(errors.toByteArray(),StandardCharsets.UTF_8));}
        try(URLClassLoader loader=new FixtureLoader(root)){
            Class<?> playerType=loader.loadClass("net.minecraft.entity.player.EntityPlayer");
            Object player=playerType.getConstructor().newInstance();
            Class<?> tileType=loader.loadClass("fixture.Tile");
            Object productionTile=tileType.getConstructor().newInstance();
            productionDispatch(loader,productionTile,value(productionTile,"meta"),player,playerType);
            Object tile=tileType.getConstructor().newInstance();
            Object meta=tile.getClass().getField("meta").get(tile);
            Method open;
            try{open=NativeConfigurationWindow.class.getDeclaredMethod("openGtInventory",Object.class,Object.class,Class.class);}
            catch(NoSuchMethodException missing){throw new AssertionError("GT通用库存仍缺少元机器原生开窗分派，输入总线会落入父类流体页",missing);}
            open.setAccessible(true);
            open.invoke(null,tile,player,playerType);
            check("input-bus-items".equals(value(meta,"page")),"输入总线经原生分派得到专用物品页");
            check(value(meta,"seenPlayer")==player&&(Integer)value(meta,"opens")==1&&(Integer)value(meta,"notifications")==1,
                    "原玩家只开一次并保留原生打开通知");
            meta.getClass().getField("mui2").setBoolean(meta,false);
            open.invoke(null,tile,player,playerType);
            check("legacy".equals(value(meta,"page")),"元机器选择旧界面时仍由其原生方法决定");
            meta.getClass().getField("base").set(meta,new Object());
            reject(open,tile,player,playerType,"元机器反向所属变化时不能打开");
            check((Integer)value(meta,"opens")==2,"错误元机器零开窗");
            meta.getClass().getField("base").set(meta,tile);
            tile.getClass().getField("meta").set(tile,null);
            reject(open,tile,player,playerType,"元机器缺失时拒绝");
            tile.getClass().getField("meta").set(tile,new Object());
            reject(open,tile,player,playerType,"未知元机器不能凭同名方法取得开窗资格");
            tile.getClass().getField("meta").set(tile,meta);
            meta.getClass().getField("throwOnOpen").setBoolean(meta,true);
            reject(open,tile,player,playerType,"原生开窗异常向原生命周期传播");
            check((Integer)value(meta,"opens")==3,"原生异常之后不重开其它界面");
        }
        System.out.println("GtNativeWindowDispatchTest: "+checks+" checks passed");
    }
    private static void productionDispatch(ClassLoader loader,Object tile,Object meta,Object player,Class<?> playerType)throws Exception {
        Class<?> accessType=loader.loadClass(NativeConfigurationWindow.class.getName()+"$ReflectiveAccess");
        Class<?> unsafeType=Class.forName("sun.misc.Unsafe");Field singleton=unsafeType.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        Object access=unsafeType.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),accessType);
        for(String name:new String[]{"player","playerType"}){
            Field field=accessType.getDeclaredField(name);field.setAccessible(true);field.set(access,name.equals("player")?player:playerType);
        }
        Method open=accessType.getDeclaredMethod("open",ConfigurationRead.Request.class,Object.class);open.setAccessible(true);
        ConfigurationRead.Request generic=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "tree",0,1,4,2,0,ConfigurationRead.Kind.INVENTORY,1);
        open.invoke(access,generic,tile);
        Class<?> legacy=loader.loadClass("gregtech.api.gui.modularui.GTUIInfos");
        check("input-bus-items".equals(value(meta,"page"))&&(Integer)value(meta,"opens")==1&&legacy.getField("legacyOpens").getInt(null)==0,
                "生产INVENTORY入口实际进入输入总线原生物品页，旧父类入口零调用");
        ConfigurationRead.Request old=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "tree",0,1,4,2,0,ConfigurationRead.Kind.GT_STEAM_FURNACE);
        open.invoke(access,old,tile);
        check((Integer)value(meta,"opens")==1&&legacy.getField("legacyOpens").getInt(null)==1,"旧蒸汽炉专用生产入口仍匹配其原39槽协议");
    }
    private static final class FixtureLoader extends URLClassLoader {
        FixtureLoader(Path root)throws Exception {super(new URL[]{root.toUri().toURL()},GtNativeWindowDispatchTest.class.getClassLoader());}
        @Override protected synchronized Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
            if(name.equals(NativeConfigurationWindow.class.getName())||name.startsWith(NativeConfigurationWindow.class.getName()+"$")){
                Class<?> loaded=findLoadedClass(name);
                if(loaded==null){
                    String resource=name.replace('.','/')+".class";
                    try(java.io.InputStream input=getParent().getResourceAsStream(resource)){
                        if(input==null){throw new ClassNotFoundException(name);}
                        ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int read;
                        while((read=input.read(buffer))!=-1){bytes.write(buffer,0,read);}
                        byte[] code=bytes.toByteArray();loaded=defineClass(name,code,0,code.length);
                    }catch(java.io.IOException error){throw new ClassNotFoundException(name,error);}
                }
                if(resolve){resolveClass(loaded);}return loaded;
            }
            return super.loadClass(name,resolve);
        }
    }
    private static Object value(Object target,String name)throws Exception {Field field=target.getClass().getField(name);return field.get(target);}
    private static void reject(Method open,Object tile,Object player,Class<?> playerType,String message)throws Exception {
        try{open.invoke(null,tile,player,playerType);throw new AssertionError(message);}
        catch(InvocationTargetException expected){
            Throwable cause=expected.getCause();
            if(!(cause instanceof ReflectiveOperationException)&&!(cause instanceof IllegalStateException)){throw expected;}
            checks++;
        }
    }
    private static void check(boolean passed,String message){checks++;if(!passed){throw new AssertionError(message);}}
}
