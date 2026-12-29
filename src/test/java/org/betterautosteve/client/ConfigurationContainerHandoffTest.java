package org.betterautosteve.client;

/** 树的EmptyContainer隐藏了服务端原窗口；交接必须正规关闭一次并严格等默认窗口。 */
public final class ConfigurationContainerHandoffTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake access=new Fake();ConfigurationContainerHandoff handoff=new ConfigurationContainerHandoff(access);
        ConfigurationContainerHandoff.Ticket ticket=handoff.close(access.tree);
        check(access.closes==1&&access.screen==null&&access.open==access.defaults,"树自有Empty0经正规close一次回默认，不能只隐藏GUI");
        for(int tick=0;tick<20;tick++){check(handoff.valid(ticket),"等待服务端ACK只复核，不重复发关闭包");}
        check(access.closes==1,"等待期间close只发一次");reject(()->handoff.close(access.tree));check(access.closes==1,"重复调用不能重发");
        Fake defaultAccess=new Fake();defaultAccess.open=defaultAccess.defaults;ConfigurationContainerHandoff defaultHandoff=new ConfigurationContainerHandoff(defaultAccess);ConfigurationContainerHandoff.Ticket defaultTicket=defaultHandoff.close(defaultAccess.tree);
        check(defaultAccess.closes==1&&defaultHandoff.valid(defaultTicket),"当前默认容器也正规close以结束原树界面");
        Fake wrong=new Fake();wrong.open=new Object();preReject(wrong,"陌生同类placeholder不能冒充原树自有Empty");
        wrong=new Fake();wrong.openId=7;preReject(wrong,"树placeholder非0不关闭");
        wrong=new Fake();wrong.empty=false;preReject(wrong,"未知容器不关闭");
        wrong=new Fake();wrong.cursor=false;preReject(wrong,"非空cursor不清空、不掉落、不发关闭");
        wrong=new Fake();wrong.clean=false;preReject(wrong,"拖拽未结束不关闭");
        wrong=new Fake();wrong.guiClean=false;preReject(wrong,"原树GUI拖拽或返回栈未结束不关闭");
        wrong=new Fake();wrong.defaultClean=false;preReject(wrong,"默认容器拖拽状态未知不关闭");
        wrong=new Fake();wrong.treeScreen=false;preReject(wrong,"普通外来界面不关闭");
        wrong=new Fake();wrong.screen=new Object();preReject(wrong,"当前screen非调用方原树不关闭");
        wrong=new Fake();wrong.playerWorld=new Object();preReject(wrong,"玩家世界不匹配不关闭");
        wrong=new Fake();wrong.defaultsValid=false;preReject(wrong,"未知默认容器不关闭");
        wrong=new Fake();wrong.changeBeforeClose=true;preReject(wrong,"前置二次读取期间世界替换不关闭");
        Fake fails=new Fake();fails.closeThrows=true;ConfigurationContainerHandoff failed=new ConfigurationContainerHandoff(fails);
        reject(()->failed.close(fails.tree));reject(()->failed.close(fails.tree));check(fails.closes==1,"关闭方法抛异常后不重试可能已发送的包");
        Fake delayed=new Fake();delayed.keepScreen=true;ConfigurationContainerHandoff delayedHandoff=new ConfigurationContainerHandoff(delayed);
        reject(()->delayedHandoff.close(delayed.tree));reject(()->delayedHandoff.close(delayed.tree));check(delayed.closes==1,"本地关闭未确认也不循环重发");
        changedAfter(0);changedAfter(1);changedAfter(2);changedAfter(3);changedAfter(4);changedAfter(5);
        modularClose();
        recipeViewClose();
        returnedTreeClose();
        System.out.println("ConfigurationContainerHandoffTest: "+checks+" checks passed");
    }
    private static void returnedTreeClose()throws Exception {
        for(int change=0;change<12;change++){
            Fake access=new Fake();access.screen=null;access.open=access.defaults;
            ConfigurationContainerHandoff handoff=new ConfigurationContainerHandoff(access);
            handoff.beginTreeReturn(access.tree);
            access.screen=access.tree;access.open=access.ownedEmpty;
            check(!handoff.finishTreeReturn(access.screen)&&access.localCloses==0,"树仍显示时不归还占位");
            if(change==0){
                access.screen=access.recipe;
                check(!handoff.finishTreeReturn(access.screen)&&access.localCloses==0,"原树的配方详情仍交给 NEI 导航");
                access.screen=access.tree;
                check(!handoff.finishTreeReturn(access.screen),"详情返回仍是同一棵树");
            }
            access.screen=null;
            if(change==1){access.open=access.defaults;}
            if(change==2){access.screen=new Object();}
            if(change==3){access.open=new Object();}
            if(change==4){access.player=new Object();}
            if(change==5){access.world=new Object();access.playerWorld=access.world;}
            if(change==6){access.cursor=false;}
            if(change==7){access.guiClean=false;}
            if(change==8){access.openId=7;}
            if(change==9){access.empty=false;}
            if(change==10){access.dimension++;}
            if(change==11){access.ownedEmpty=new Object();access.open=access.ownedEmpty;}
            check(handoff.finishTreeReturn(access.screen),"离开原树后立即结束本次归还资格");
            check(access.localCloses==(change==0?1:0)&&access.closes==0,
                    "只清理本树仍残留的 Empty0，不重发服务端关闭或碰外来窗口 "+change);
            check(change!=0||access.open==access.defaults,"原生本地关闭已恢复默认容器");
            check(access.refreshes==(change==0?1:0),"仅本次实际归还后请求默认容器同步");
            access.screen=null;access.open=access.ownedEmpty;access.cursor=true;
            check(handoff.finishTreeReturn(null)&&access.localCloses==(change==0?1:0)&&access.refreshes==access.localCloses,
                    "本次资格不因界面恢复而复活，不重复请求同步");
        }
        Fake other=new Fake();other.screen=new Object();other.open=other.defaults;
        reject(()->new ConfigurationContainerHandoff(other).beginTreeReturn(other.tree));
        other.screen=null;other.open=new Object();
        reject(()->new ConfigurationContainerHandoff(other).beginTreeReturn(other.tree));
    }
    private static void recipeViewClose()throws Exception {
        Fake access=new Fake();access.open=access.defaults;
        ConfigurationContainerHandoff lookup=new ConfigurationContainerHandoff(access);
        lookup.beginRecipeView(access.tree);
        access.open=access.ownedEmpty;access.screen=access.recipe;
        lookup.finishRecipeView(access.recipe);
        check(access.localCloses==1&&access.closes==0&&access.open==access.defaults&&access.screen==null,
                "详情回图前仅用原生本地关闭归还自己的空容器");
        reject(()->lookup.finishRecipeView(access.recipe));
        for(int change=0;change<4;change++){
            access.screen=access.tree;access.open=access.defaults;access.cursor=true;access.openId=0;
            lookup.beginRecipeView(access.tree);
            access.screen=access.recipe;access.open=access.ownedEmpty;
            if(change==0){access.cursor=false;}
            if(change==1){access.open=new Object();}
            if(change==2){access.openId=1;}
            if(change==3){access.screen=new Object();}
            reject(()->lookup.finishRecipeView(access.recipe));
            check(access.localCloses==1&&access.closes==0,"非空光标、外来容器、编号变化或外来界面都保留现状");
        }
        access.screen=access.tree;access.open=access.defaults;access.cursor=true;
        lookup.beginRecipeView(access.tree);
        access.open=access.ownedEmpty;
        lookup.finishRecipeView(access.recipe);
        check(access.localCloses==2&&access.open==access.defaults,"已由原生返回配置页时仍只归还该详情页占位");
    }
    private static void modularClose()throws Exception {
        String mui1=ConfigurationContainerHandoff.MODULAR_CONTAINER,mui2=ConfigurationContainerHandoff.MUI2_CONTAINER;
        for(String type:new String[]{mui1,mui2}){
            int sync=type.equals(mui2)?109:-1;
            Fake access=new Fake();access.origin=new ConfigurationContainerHandoff.ModularOrigin(type,7,sync);
            ConfigurationContainerHandoff handoff=new ConfigurationContainerHandoff(access);
            check(handoff.modularOrigin(access.tree).matches(type,7)&&access.localCloses==0&&access.closes==0,"读取原机器窗口不关闭任何窗口");
            reject(()->handoff.close(access.tree,new ConfigurationContainerHandoff.ModularOrigin(type,8,sync)));
            reject(()->handoff.close(access.tree,type.equals(mui1)?new ConfigurationContainerHandoff.ModularOrigin(mui2,7,109)
                    :new ConfigurationContainerHandoff.ModularOrigin(mui1,7)));
            if(sync>=0){reject(()->handoff.close(access.tree,new ConfigurationContainerHandoff.ModularOrigin(type,7,110)));}
            reject(()->handoff.close(access.tree));
            check(access.localCloses==0&&access.closes==0,"不同编号、跨版本与无服务端确认均不能关闭原树");
            ConfigurationContainerHandoff.Ticket ticket=handoff.close(access.tree,access.origin);
            check(handoff.valid(ticket)&&access.localCloses==1&&access.closes==0,"服务端已关闭机器后只还原客户端，不再发送关闭包");
            reject(()->handoff.close(access.tree,access.origin));
            check(access.localCloses==1,"原生本地恢复不重复");
        }
        reject(()->new ConfigurationContainerHandoff.ModularOrigin(mui2,0,109));
        reject(()->new ConfigurationContainerHandoff.ModularOrigin(mui2+"Subclass",7,109));
    }
    private static void changedAfter(int kind)throws Exception {
        Fake access=new Fake();ConfigurationContainerHandoff handoff=new ConfigurationContainerHandoff(access);ConfigurationContainerHandoff.Ticket ticket=handoff.close(access.tree);
        Object world=access.world,player=access.player,defaults=access.defaults;int dimension=access.dimension;
        if(kind==0){access.world=new Object();access.playerWorld=access.world;}
        else if(kind==1){access.player=new Object();}
        else if(kind==2){access.dimension=1;}
        else if(kind==3){access.open=new Object();}
        else if(kind==4){access.screen=new Object();}
        else{access.cursor=false;}
        check(!handoff.valid(ticket),"等待中身份、容器、screen或cursor变化撤销ticket");
        access.world=world;access.playerWorld=world;access.player=player;access.defaults=defaults;access.dimension=dimension;access.open=defaults;access.screen=null;access.cursor=true;
        check(!handoff.valid(ticket)&&access.closes==1,"状态改回也不能复活撤销ticket或重发close");
    }
    private static void preReject(Fake access,String reason)throws Exception {
        ConfigurationContainerHandoff handoff=new ConfigurationContainerHandoff(access);Object open=access.open,screen=access.screen;boolean cursor=access.cursor;
        reject(()->handoff.close(access.tree));check(access.closes==0&&access.open==open&&access.screen==screen&&access.cursor==cursor,reason);
    }
    private static final class Fake implements ConfigurationContainerHandoff.Access {
        final Object tree=new Object(),recipe=new Object();Object ownedEmpty=new Object(),screen=tree,player=new Object(),world=new Object(),playerWorld=world,defaults=new Object(),open=ownedEmpty;
        int dimension,openId,closes,localCloses,reads;ConfigurationContainerHandoff.ModularOrigin origin;
        boolean treeScreen=true,empty=true,defaultsValid=true,cursor=true,clean=true,defaultClean=true,guiClean=true,closeThrows,keepScreen,changeBeforeClose;
        public ConfigurationContainerHandoff.Snapshot snapshot(Object original){
            if(changeBeforeClose&&++reads==2){world=new Object();playerWorld=world;}
            return new ConfigurationContainerHandoff.Snapshot(screen,player,world,playerWorld,defaults,open,ownedEmpty,dimension,open==defaults?0:openId,treeScreen,empty,defaultsValid,cursor,clean,defaultClean,guiClean);
        }
        public ConfigurationContainerHandoff.Snapshot recipeView(Object page){return snapshot(page);}
        public boolean treeDetail(Object page,Object parent){return page==recipe&&parent==tree;}
        int refreshes;
        public void refreshContainer(){
            if(screen!=null||open!=defaults||localCloses!=1){throw new AssertionError("必须先确认归还默认容器");}
            refreshes++;
        }
        public void close(Object expected){closes++;if(expected!=player){throw new AssertionError("错误玩家");}if(closeThrows){throw new IllegalStateException("关闭结果未知");}open=defaults;if(!keepScreen){screen=null;}}
        public ConfigurationContainerHandoff.ModularOrigin modularOrigin(Object screen){return origin;}
        public void closeLocal(Object expected){
            if(expected!=player){throw new AssertionError("错误玩家");}
            localCloses++;open=defaults;screen=null;
        }
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("不安全交接必须拒绝");}catch(IllegalArgumentException|IllegalStateException expected){checks++;}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
