package org.betterautosteve.client;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class PackWalkingNavigationTest {
    private PackWalkingNavigationTest() { }

    public static void main(String[] args) {
        Fixture detour=new Fixture();
        detour.detour(1);
        detour.plate=true;
        check("ARRIVED".equals(run(detour).get("phase"))&&!detour.steppedOnPlate,
                "更长的安全通路优先于压力板捷径");

        Fixture onlyPath=new Fixture();
        onlyPath.plate=true;
        check("ARRIVED".equals(run(onlyPath).get("phase"))&&onlyPath.steppedOnPlate,
                "唯一通路允许真实步行经过压力板");
        check(BoundedWalkingNavigator.isPackPressurePlate("com.carpentersblocks.block.BlockCarpentersPressurePlate")
                &&BoundedWalkingNavigator.isPackPressurePlate("com.emoniph.witchery.brewing.BlockPressurePlateBase"),
                "模组压力板无需继承原版压力板类");

        Fixture door=new Fixture();
        door.hasDoor=true;door.occupied=3;
        Map<String,Object> result=run(door);
        check("ARRIVED".equals(result.get("phase"))&&door.opens==1&&door.closes==1
                &&door.closePolls>=4&&!door.opened,"通过后等门区清空再关门 "+result);

        Fixture existing=new Fixture();
        existing.hasDoor=true;existing.opened=true;
        check("ARRIVED".equals(run(existing).get("phase"))&&existing.opened&&existing.closes==0&&existing.opens==0,
                "不关闭原本已打开的门");

        Fixture locked=new Fixture();
        locked.hasDoor=true;locked.autoDoor=false;
        Map<String,Object> denied=run(locked);
        check("BLOCKED".equals(denied.get("phase"))&&denied.get("reason").toString().contains("手动打开")
                &&locked.opens==0,"不可自动操作的门保留原状态，并说明通路受阻");
        preferFlat(1,1,false);
        preferFlat(2,1,false);
        preferFlat(3,1,true);
        preferFlat(3,3,true);
        preferFlat(0,3,true);
        Fixture unsafe=new Fixture();
        unsafe.detour(3);
        unsafe.ground.remove("2:0");
        check("ARRIVED".equals(run(unsafe).get("phase"))&&unsafe.maxZ>3,
                "危险格不参与四格折算，再远也应走可核实的安全通道");
        Fixture protectedPath=new Fixture();
        protectedPath.detour(1);
        protectedPath.partials.add("2:0");
        protectedPath.sidePlate=true;
        check("ARRIVED".equals(run(protectedPath).get("phase"))&&protectedPath.usedPartial,
                "压力板避让优先于平地偏好");
        Fixture merged=new Fixture();
        // 两条路在 x=3 的平地汇合，最后一格都要踩异形面。不能提前丢掉短路。
        for(int x=0;x<=3;x++){merged.ground.add(x+":1");}
        merged.partials.add("2:0");
        merged.partials.add("4:0");
        check("ARRIVED".equals(run(merged).get("phase"))&&merged.maxZ<1,
                "两路汇入同一异形终点时应走更短的安全路线");
        System.out.println("PackWalkingNavigationTest: 14 scenarios passed");
    }

    private static void preferFlat(int depth,int count,boolean shortcut){
        Fixture terrain=new Fixture();
        terrain.detour(depth);
        for(int x=2-count/2;x<=2+count/2;x++){terrain.partials.add(x+":0");}
        Map<String,Object> status=run(terrain);
        check("ARRIVED".equals(status.get("phase"))&&terrain.usedPartial==shortcut
                &&(shortcut?terrain.maxZ<1:terrain.maxZ>depth),
                "每段平地最多多走四格，异形格不累加。绕行="+(2*depth)+" 异形格="+count+" 实际最远z="+terrain.maxZ+" "+status);
    }

    private static Map<String,Object> run(Fixture terrain){
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(terrain);
        navigator.request(0,4,4,0,"pack-terrain");
        for(int tick=0;tick<500;tick++){
            navigator.tick();terrain.move();
            String phase=(String)navigator.status().get("phase");
            if("BLOCKED".equals(phase)||"ARRIVED".equals(phase)){break;}
        }
        return navigator.status();
    }

    private static void check(boolean condition,String reason){if(!condition){throw new AssertionError(reason);}}

    private static final class Fixture implements BoundedWalkingNavigator.Access {
        final Object player=new Object(),world=new Object();
        final Set<String> ground=new HashSet<>();
        final Set<String> partials=new HashSet<>();
        boolean usedPartial,sidePlate;
        double x=0.5,z=0.5,vx,vz,maxZ;
        int forward,strafe,opens,closes,occupied,closePolls;
        boolean hasDoor,opened,plate,steppedOnPlate,autoDoor=true;

        Fixture(){for(int x=0;x<=4;x++){ground.add(x+":0");}}
        void detour(int depth){
            if(depth==0){return;}
            for(int z=1;z<=depth;z++){ground.add("0:"+z);ground.add("4:"+z);}
            for(int x=1;x<4;x++){ground.add(x+":"+depth);}
        }
        @Override public BoundedWalkingNavigator.Context context(){
            return new BoundedWalkingNavigator.Context(player,world,0,x,4,z,true,false,0,0);
        }
        @Override public boolean safe(int x,int y,int z){
            // 闭门靠在格边，格中心本身仍可能有实体净空。
            return y==4&&ground.contains(x+":"+z);
        }
        @Override public boolean partialAt(int x,int y,int z){return doorFloor(x,y,z)||y==4&&partials.contains(x+":"+z);}
        @Override public boolean pressurePlate(int x,int y,int z){return y==4&&x==2&&(plate&&z==0||sidePlate&&z==1);}
        @Override public boolean doorFloor(int x,int y,int z){return hasDoor&&x==2&&y==4&&z==0;}
        @Override public BoundedWalkingNavigator.Doorway doorAt(int x,int y,int z){
            return doorFloor(x,y,z)?new Gate(opened,autoDoor):null;
        }
        @Override public boolean doorOpened(BoundedWalkingNavigator.Doorway door){
            check(strafe==0&&forward==0&&x<2,"开门时站在门前并释放移动输入");
            if(!opened){opens++;opened=true;}
            return true;
        }
        @Override public boolean doorClosed(BoundedWalkingNavigator.Doorway door){
            check(x>=3.3&&strafe==0&&forward==0,"关门时人已在门区外并停止移动");
            closePolls++;
            if(occupied-- >0){return false;}
            closes++;opened=false;
            return true;
        }
        @Override public double naturalHeight(double px,double pz,double low,double high){
            if(low>4||high<4){return Double.NaN;}
            if(hasDoor&&!opened&&px+0.305>2&&px-0.305<2.1875&&pz+0.305>0&&pz-0.305<1){return Double.NaN;}
            for(int bx=(int)Math.floor(px-0.305);bx<=(int)Math.floor(px+0.305);bx++){
                for(int bz=(int)Math.floor(pz-0.305);bz<=(int)Math.floor(pz+0.305);bz++){
                    if(!safe(bx,4,bz)){return Double.NaN;}
                }
            }
            return 4;
        }
        @Override public void movement(int f,int s){forward=f;strafe=s;}
        void move(){
            double length=Math.hypot(forward,strafe);
            double acceleration=length>1?0.1:length==0?0:0.098;
            vx=vx*0.546+(length==0?0:strafe*acceleration/length);
            vz=vz*0.546+(length==0?0:forward*acceleration/length);
            x+=vx;z+=vz;
            maxZ=Math.max(maxZ,z);
            usedPartial|=partials.contains((int)Math.floor(x)+":"+(int)Math.floor(z));
            steppedOnPlate|=plate&&x>=2&&x<3&&z>=0&&z<1;
        }
    }
    private static final class Gate implements BoundedWalkingNavigator.Doorway {
        final boolean open,automatic;
        Gate(boolean open,boolean automatic){this.open=open;this.automatic=automatic;}
        @Override public boolean isOpen(){return open;}
        @Override public boolean canOpen(){return automatic;}
        @Override public boolean blocks(int dx,int dz){return dx!=0;}
        @Override public boolean sameLayout(BoundedWalkingNavigator.Doorway other){return other instanceof Gate;}
    }
}
