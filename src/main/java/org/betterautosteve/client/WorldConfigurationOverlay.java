package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 世界关系仅表达已确认配置，不查询库存或授予执行权限。 */
final class WorldConfigurationOverlay {
    private static final int MAX_POINTS=64,MAX_LINKS=128;
    private static final int STORAGE=0xFF63C9A7,PROCESSING=0xFFF1B869,SELECTED=0xFFFFE8A6;
    static final class Point {
        final int dimension,x,y,z,color;final String label;
        Point(int dimension,int x,int y,int z,String label,int color){
            if(Math.abs((long)x)>29999984||Math.abs((long)z)>29999984||y<0||y>255||label==null||label.isEmpty()||label.length()>128){throw new IllegalArgumentException("世界配置点无效");}
            this.dimension=dimension;this.x=x;this.y=y;this.z=z;this.label=label;this.color=color;
        }
    }
    static final class Link {
        final Point from,to;final String itemIdentity;
        Link(Point from,Point to,String itemIdentity){
            if(from==null||to==null||from.dimension!=to.dimension||key(from).equals(key(to))
                    ||itemIdentity==null||itemIdentity.isEmpty()||itemIdentity.length()>65536){throw new IllegalArgumentException("世界配置关系无效");}
            this.from=from;this.to=to;this.itemIdentity=itemIdentity;
        }
    }
    static final class Scene {
        final List<Point> points;final List<Link> links;
        Scene(List<Point> points,List<Link> links){
            if(points==null||links==null||points.size()>MAX_POINTS||links.size()>MAX_LINKS){throw new IllegalArgumentException("世界配置场景超过预算");}
            Set<String> positions=new HashSet<String>();for(Point point:points){if(point==null||!positions.add(key(point))){throw new IllegalArgumentException("世界配置点重复或缺失");}}
            for(Link link:links){if(link==null||!points.contains(link.from)||!points.contains(link.to)){throw new IllegalArgumentException("世界配置关系不属于当前场景");}}
            this.points=Collections.unmodifiableList(new ArrayList<Point>(points));this.links=Collections.unmodifiableList(new ArrayList<Link>(links));
        }
    }
    static Scene capture(StationBindings bindings,int nodeId,ConfigurationDraft.Marker selected){
        Builder result=new Builder();
        if(selected!=null){result.add(new Point(selected.dimension,selected.x,selected.y,selected.z,"已选",SELECTED));}
        if(bindings==null){return result.scene();}
        ExecutionPlan.Node node=null;for(ExecutionPlan.Step step:bindings.plan.steps){if(step.node.id==nodeId){node=step.node;break;}}
        if(node==null){return result.scene();}
        Endpoint station=bindings.genericMachines.get(nodeId);String role="机器";
        if(station==null){station=bindings.furnaces.get(nodeId);role="熔炉";}
        if(station==null){station=bindings.workbenches.get(nodeId);role="工作台";}
        String processing=station==null?null:result.add(station,role,PROCESSING);
        Set<String> sources=new java.util.LinkedHashSet<String>();
        for(Endpoint source:bindings.storageContainers){String at=result.add(source,"共享仓储",STORAGE);if(at!=null){sources.add(at);}}
        for(org.betterautosteve.inventory.GenericFluidPort.Address at:bindings.fluidStores()){
            result.add(new Point(at.dimension,at.x,at.y,at.z,"共享仓储",STORAGE));
        }
        for(Binding binding:bindings.bindings){
            if(binding.stepNodeId!=nodeId||binding.role!=Role.SOURCE){continue;}
            String at=result.add(binding.endpoint,"来源",STORAGE);if(at!=null){sources.add(at);}
        }
        Map<String,List<String>> fluidSources=new LinkedHashMap<String,List<String>>();Map<String,String> fluidInputs=new LinkedHashMap<String,String>();
        for(org.betterautosteve.task.TaskConfiguration.FluidBinding binding:bindings.fluidBindings){
            if(binding.stepNodeId!=nodeId){continue;}
            org.betterautosteve.inventory.GenericFluidPort.Address address=binding.address;
            boolean source=binding.role==Role.SOURCE;
            String at=result.add(new Point(address.dimension,address.x,address.y,address.z,
                    (source?"流体来源·":"流体投入·")+ConfigurationClient.sideLabel(address.side),source?STORAGE:PROCESSING));
            if(at==null){continue;}
            if(source){fluidSources.computeIfAbsent(binding.fluidIdentity,unused->new ArrayList<String>()).add(at);}
            else{fluidInputs.put(binding.fluidIdentity,at);}
        }
        // 先合并全部物品/流体用途点，再引用最终点连线；身份只是计划提示，不表示仓储有货。
        if(processing!=null){
            for(String source:sources){for(String material:node.inputsPerRun.keySet()){result.link(source,processing,material);}}
        }
        for(Map.Entry<String,String> input:fluidInputs.entrySet()){
            List<String> from=fluidSources.get(input.getKey());if(from!=null){for(String source:from){result.link(source,input.getValue(),input.getKey());}}
        }
        return result.scene();
    }
    private static String key(Point point){return point.dimension+":"+point.x+":"+point.y+":"+point.z;}
    private static final class Builder {
        final Map<String,Point> points=new LinkedHashMap<String,Point>();final List<Link> links=new ArrayList<Link>();final Set<String> relationships=new HashSet<String>();
        String add(Endpoint endpoint,String role,int color){return add(new Point(endpoint.dimension,endpoint.x,endpoint.y,endpoint.z,role,color));}
        String add(Point point){
            String position=key(point);Point previous=points.get(position);
            if(previous!=null){
                if(!previous.label.contains(point.label)){points.put(position,new Point(point.dimension,point.x,point.y,point.z,previous.label+" · "+point.label,previous.color==SELECTED?SELECTED:point.color));}
                return position;
            }
            if(points.size()==MAX_POINTS){return null;}points.put(position,point);return position;
        }
        void link(String from,String to,String item){
            if(links.size()==MAX_LINKS||from.equals(to)||!points.containsKey(from)||!points.containsKey(to)){return;}
            String identity=from+">"+to+":"+item.length()+":"+item;
            if(relationships.add(identity)){links.add(new Link(points.get(from),points.get(to),item));}
        }
        Scene scene(){return new Scene(new ArrayList<Point>(points.values()),links);}
    }

    private final Method push,pop,enable,disable,blend,width,depthMask,start,vertex,color,finish;
    private final Object tessellator;
    WorldConfigurationOverlay()throws ReflectiveOperationException {
        // Angelica的公开状态接口保持core后端一致性；不反射兼容模式glBegin或原生矩阵。
        String prefix="com.gtnewhorizons.angelica.glsm.";
        Class<?> attributes=Class.forName(prefix+"GLSMAttribStack"),enabled=Class.forName(prefix+"GLSMEnable");
        push=attributes.getMethod("glPushAttrib",int.class);pop=attributes.getMethod("glPopAttrib");
        enable=enabled.getMethod("glEnable",int.class);disable=enabled.getMethod("glDisable",int.class);
        blend=Class.forName(prefix+"GLSMBlend").getMethod("glBlendFunc",int.class,int.class);
        width=Class.forName(prefix+"GLSMRasterizer").getMethod("glLineWidth",float.class);
        depthMask=Class.forName(prefix+"GLSMDepthStencilAlpha").getMethod("glDepthMask",boolean.class);
        Class<?> tess=Class.forName("net.minecraft.client.renderer.Tessellator");
        tessellator=field(tess,"instance","field_78398_a").get(null);
        if(tessellator==null){throw new IllegalStateException("原生世界线框绘制器未就绪");}
        start=method(tess,new Class<?>[]{int.class},"startDrawing","func_78371_b");
        vertex=method(tess,new Class<?>[]{double.class,double.class,double.class},"addVertex","func_78377_a");
        color=method(tess,new Class<?>[]{float.class,float.class,float.class,float.class},"setColorRGBA_F","func_78369_a");
        finish=method(tess,new Class<?>[0],"draw","func_78381_a");
    }
    void draw(Scene scene,double[] cameraPosition,int dimension)throws ReflectiveOperationException {
        if(scene==null||cameraPosition==null||cameraPosition.length!=3){return;}double[] camera=cameraPosition.clone();
        for(double value:camera){if(!Double.isFinite(value)){return;}}
        push.invoke(null,0x00006105);
        try {
            disable.invoke(null,3553);disable.invoke(null,2896);enable.invoke(null,3042);enable.invoke(null,2929);
            blend.invoke(null,770,771);depthMask.invoke(null,false);
            for(Link link:scene.links){
                if(visible(link.from,camera,dimension)&&visible(link.to,camera,dimension)){
                    width.invoke(null,2.0f);arrow(link,camera);
                }
            }
            for(Point point:scene.points){
                if(visible(point,camera,dimension)){width.invoke(null,point.color==SELECTED?3.0f:2.0f);outline(point,camera);}
            }
        }finally{pop.invoke(null);}
    }
    private static boolean visible(Point point,double[] camera,int dimension){
        double dx=point.x+0.5-camera[0],dy=point.y+0.5-camera[1],dz=point.z+0.5-camera[2];
        return point.dimension==dimension&&dx*dx+dy*dy+dz*dz<=256.0;
    }
    private void outline(Point point,double[] camera)throws ReflectiveOperationException {
        start.invoke(tessellator,1);
        try {
            tint(point.color);
            for(int corner=0;corner<8;corner++){
                for(int axis=0;axis<3;axis++){
                    int bit=1<<axis;if((corner&bit)!=0){continue;}
                    corner(point,camera,corner);corner(point,camera,corner|bit);
                }
            }
        }finally{finish.invoke(tessellator);}
    }
    private void corner(Point point,double[] camera,int corner)throws ReflectiveOperationException {
        vertex.invoke(tessellator,point.x+((corner&1)==0?-0.004:1.004)-camera[0],
                point.y+((corner&2)==0?-0.004:1.004)-camera[1],point.z+((corner&4)==0?-0.004:1.004)-camera[2]);
    }
    private void arrow(Link link,double[] camera)throws ReflectiveOperationException {
        double ax=link.from.x+0.5-camera[0],ay=link.from.y+1.16-camera[1],az=link.from.z+0.5-camera[2];
        double bx=link.to.x+0.5-camera[0],by=link.to.y+1.16-camera[1],bz=link.to.z+0.5-camera[2];
        double dx=bx-ax,dy=by-ay,dz=bz-az,length=Math.sqrt(dx*dx+dy*dy+dz*dz);
        if(length<0.01){return;}dx/=length;dy/=length;dz/=length;
        double px=-dz,pz=dx,across=Math.sqrt(px*px+pz*pz);
        if(across<0.01){px=1;pz=0;}else{px/=across;pz/=across;}
        double tipX=ax+(bx-ax)*0.72,tipY=ay+(by-ay)*0.72,tipZ=az+(bz-az)*0.72;
        start.invoke(tessellator,1);
        try {
            tint(STORAGE);
            segment(ax,ay,az,bx,by,bz);
            segment(tipX,tipY,tipZ,tipX-dx*0.28+px*0.14,tipY-dy*0.28,tipZ-dz*0.28+pz*0.14);
            segment(tipX,tipY,tipZ,tipX-dx*0.28-px*0.14,tipY-dy*0.28,tipZ-dz*0.28-pz*0.14);
        }finally{finish.invoke(tessellator);}
    }
    private void tint(int value)throws ReflectiveOperationException {color.invoke(tessellator,((value>>>16)&255)/255.0f,((value>>>8)&255)/255.0f,(value&255)/255.0f,0.92f);}
    private void segment(double ax,double ay,double az,double bx,double by,double bz)throws ReflectiveOperationException {vertex.invoke(tessellator,ax,ay,az);vertex.invoke(tessellator,bx,by,bz);}
    private static Field field(Class<?> type,String...names)throws NoSuchFieldException {for(String name:names){try{return type.getField(name);}catch(NoSuchFieldException absent){/* MCP/SRG别名。 */}}throw new NoSuchFieldException(names[0]);}
    private static Method method(Class<?> type,Class<?>[] arguments,String...names)throws NoSuchMethodException {for(String name:names){try{return type.getMethod(name,arguments);}catch(NoSuchMethodException absent){/* MCP/SRG别名。 */}}throw new NoSuchMethodException(names[0]);}
}
