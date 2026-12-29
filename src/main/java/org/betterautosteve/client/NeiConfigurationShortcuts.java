package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** 配置树只分发明确允许的 NEI 查看动作，从配置页打开的详情沿原生返回链。 */
final class NeiConfigurationShortcuts {
    private static final int NO_MODIFIER_CHECK=-1,CTRL=0x02000000,SHIFT=0x04000000;
    private static final String[] WRITE_KEYS={"bookmark.add","bookmark.pull_items","bookmark.chat_link","bookmark.open_crafting_tree","gui.overlay",
            "world.dawn","world.noon","world.dusk","world.midnight","world.rain","world.heal","world.creative"};
    private static final String[] HASH_WRITE_KEYS={"bookmark.favorite","bookmark.favorite_item","bookmark.remove_recipe"};

    enum Action {
        SEARCH("gui.search",0,null),
        COPY_NAME("copy.name",CTRL,"copyItemStackName"),
        COPY_ID("copy.identifier",CTRL,"copyItemStackID"),
        COPY_ORE("copy.oredict",CTRL,"copyItemStackOreDictionary"),
        RECIPE("recipe.recipe",NO_MODIFIER_CHECK,null),
        USAGE("recipe.usage",NO_MODIFIER_CHECK,null);

        final String binding,copyMethod;
        final int modifiers;
        Action(String binding,int modifiers,String copyMethod){this.binding=binding;this.modifiers=modifiers;this.copyMethod=copyMethod;}
    }
    interface BindingMatch { boolean matches(String binding,int modifiers)throws ReflectiveOperationException; }
    interface Previous { Object read(Object screen)throws ReflectiveOperationException; }

    private final Class<?> recipe,usage,recipeWidget,favoriteButton,overlayButton;
    private final Method keyCode,keyDown,hashDown,unhash,openRecipe,openUsage,copyStack;
    private final Field previous,first,detailSearch,recipeContainer,bookmarks,widgetX,widgetY;
    private final java.util.EnumMap<Action,Method> copies=new java.util.EnumMap<>(Action.class);
    private final Method mouseButton,mouseDown,mouseWheel,mouseX,mouseY,keyboardCode,keyboardDown,keyboardCharacter,control,shift,alt;
    private final Method panelVisible,panelContains,widgetAt,recipeButtons,buttonContains;

    NeiConfigurationShortcuts()throws ReflectiveOperationException {
        Class<?> keys=Class.forName("codechicken.nei.KeyManager");
        keyCode=keys.getMethod("getKeyCode",String.class);
        keyDown=keys.getMethod("isKeyDown",String.class);
        hashDown=keys.getMethod("isHashDown",String.class,int.class);
        unhash=Class.forName("codechicken.nei.util.NEIKeyboardUtils").getMethod("unhash",int.class);
        recipe=Class.forName("codechicken.nei.recipe.GuiCraftingRecipe");
        usage=Class.forName("codechicken.nei.recipe.GuiUsageRecipe");
        Class<?> base=Class.forName("codechicken.nei.recipe.GuiRecipe");
        previous=base.getField("prevGui");first=base.getField("firstGuiGeneral");
        detailSearch=ConfigurationClient.NativeUi.field(base,"searchField");
        recipeContainer=ConfigurationClient.NativeUi.field(base,"container");
        bookmarks=Class.forName("codechicken.nei.ItemPanels").getField("bookmarkPanel");
        Class<?> widget=Class.forName("codechicken.nei.Widget");
        widgetX=widget.getField("x");widgetY=widget.getField("y");
        panelVisible=widget.getMethod("isVisible");
        panelContains=bookmarks.getType().getMethod("contains",int.class,int.class);
        widgetAt=ConfigurationClient.NativeUi.method(recipeContainer.getType(),new Class<?>[]{int.class,int.class},"getWidgetUnderMouse");
        recipeWidget=Class.forName("codechicken.nei.recipe.widget.RecipeWidget");
        recipeButtons=recipeWidget.getDeclaredMethod("getRecipeButtonsIfInit");recipeButtons.setAccessible(true);
        favoriteButton=Class.forName("codechicken.nei.recipe.GuiFavoriteButton");
        overlayButton=Class.forName("codechicken.nei.recipe.GuiOverlayButton");
        buttonContains=Class.forName("codechicken.nei.recipe.GuiRecipeButton").getMethod("contains",int.class,int.class);
        openRecipe=recipe.getMethod("openRecipeGui",String.class,Object[].class);
        openUsage=usage.getMethod("openRecipeGui",String.class,Object[].class);
        Class<?> stack=Class.forName("net.minecraft.item.ItemStack");
        copyStack=ConfigurationClient.NativeUi.method(stack,new Class<?>[0],"copy","func_77946_l");
        Class<?> shortcuts=Class.forName("codechicken.nei.api.ShortcutInputHandler");
        for(Action action:Action.values()){
            if(action.copyMethod!=null){
                Method method=shortcuts.getDeclaredMethod(action.copyMethod,stack);method.setAccessible(true);copies.put(action,method);
            }
        }
        Class<?> mouse=Class.forName("org.lwjglx.input.Mouse");
        mouseButton=mouse.getMethod("getEventButton");mouseDown=mouse.getMethod("getEventButtonState");
        mouseWheel=mouse.getMethod("getEventDWheel");
        mouseX=mouse.getMethod("getEventX");mouseY=mouse.getMethod("getEventY");
        Class<?> keyboard=Class.forName("org.lwjglx.input.Keyboard");
        keyboardDown=keyboard.getMethod("getEventKeyState");keyboardCode=keyboard.getMethod("getEventKey");
        keyboardCharacter=keyboard.getMethod("getEventCharacter");
        Class<?> utils=Class.forName("codechicken.nei.NEIClientUtils");
        control=utils.getMethod("controlKey");shift=utils.getMethod("shiftKey");alt=utils.getMethod("altKey");
    }

    static Action action(BindingMatch match)throws ReflectiveOperationException {
        for(Action action:Action.values()){
            if(match.matches(action.binding,action.modifiers)){return action;}
        }
        return null;
    }

    Action key(int eventCode)throws ReflectiveOperationException {
        return action((binding,modifiers)->{
            int configured=(Integer)keyCode.invoke(null,binding);
            if(configured==0||eventCode==0||decoded(configured)!=eventCode){return false;}
            return eventCode<0?modifiers==NO_MODIFIER_CHECK||currentModifiers()==modifiers:pressed(binding,modifiers);
        });
    }

    private int currentModifiers()throws ReflectiveOperationException {
        return (Boolean.TRUE.equals(control.invoke(null))?CTRL:0)|(shiftDown()?SHIFT:0)
                |(Boolean.TRUE.equals(alt.invoke(null))?0x08000000:0);
    }

    boolean shiftDown()throws ReflectiveOperationException {return Boolean.TRUE.equals(shift.invoke(null));}

    private int decoded(int configured)throws ReflectiveOperationException {
        return configured<0?configured:(Integer)unhash.invoke(null,configured);
    }

    private boolean pressed(String binding,int modifiers)throws ReflectiveOperationException {
        return modifiers==NO_MODIFIER_CHECK?Boolean.TRUE.equals(keyDown.invoke(null,binding)):
                Boolean.TRUE.equals(hashDown.invoke(null,binding,modifiers));
    }

    enum DetailInput { NORMAL, RETURN, BACK, SEARCH_TEXT, BLOCK }

    DetailInput detailInput(boolean mouse,int inventoryKey,Object screen,ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
        if(mouse&&writesWithPointer(screen,ui)){return DetailInput.BLOCK;}
        if(!Boolean.TRUE.equals((mouse?mouseDown:keyboardDown).invoke(null))){return DetailInput.NORMAL;}
        boolean searchFocused=!mouse&&detailSearchFocused();
        int key=mouse?(Integer)mouseButton.invoke(null)-100:(Integer)keyboardCode.invoke(null);
        // 原生 Esc/背包键还会发容器恢复包，配置页只沿既有首屏返回。
        if(!mouse&&(key==1||key>0&&key==inventoryKey)){return searchFocused?DetailInput.NORMAL:DetailInput.RETURN;}
        int back=(Integer)keyCode.invoke(null,"recipe.back");
        if(!searchFocused&&back!=0&&decoded(back)==key&&(mouse||pressed("recipe.back",NO_MODIFIER_CHECK))){return DetailInput.BACK;}
        if(writesInDetail((binding,modifiers)->writingKey(binding,mouse,key,modifiers),shiftDown())){
            return searchFocused?DetailInput.SEARCH_TEXT:DetailInput.BLOCK;
        }
        return DetailInput.NORMAL;
    }

    static boolean writesInDetail(BindingMatch match,boolean shifted)throws ReflectiveOperationException {
        for(String binding:WRITE_KEYS){if(match.matches(binding,NO_MODIFIER_CHECK)){return true;}}
        for(String binding:HASH_WRITE_KEYS){if(match.matches(binding,SHIFT)){return true;}}
        return shifted&&match.matches("gui.craft_items",NO_MODIFIER_CHECK);
    }

    private boolean writingKey(String binding,boolean mouse,int key,int modifiers)throws ReflectiveOperationException {
        int configured=(Integer)keyCode.invoke(null,binding);
        // 原生会在每次键鼠事件处理仍按住的其它绑定，包括按住鼠标键后再按键盘。
        return configured!=0&&(pressed(binding,modifiers)||mouse&&configured==key&&(modifiers<0||currentModifiers()==modifiers));
    }

    private boolean writesWithPointer(Object screen,ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
        int button=(Integer)mouseButton.invoke(null);
        if(button<0&&((Integer)mouseWheel.invoke(null)).intValue()==0){return false;}
        int displayWidth=ui.displayWidth.getInt(ui.minecraft),displayHeight=ui.displayHeight.getInt(ui.minecraft);
        if(displayWidth<1||displayHeight<1){return true;}
        int x=(Integer)mouseX.invoke(null)*ui.width(screen)/displayWidth;
        int y=ui.height(screen)-1-(Integer)mouseY.invoke(null)*ui.height(screen)/displayHeight;
        Object panel=bookmarks.get(null);
        if(panel!=null&&Boolean.TRUE.equals(panelVisible.invoke(panel))&&Boolean.TRUE.equals(panelContains.invoke(panel,x,y))){return true;}
        Object widget=widgetAt.invoke(recipeContainer.get(screen),x,y);
        if(!recipeWidget.isInstance(widget)){return false;}
        int localX=x-widgetX.getInt(widget),localY=y-widgetY.getInt(widget);
        for(Object control:(Iterable<?>)recipeButtons.invoke(widget)){
            if((favoriteButton.isInstance(control)||overlayButton.isInstance(control))
                    &&Boolean.TRUE.equals(buttonContains.invoke(control,localX,localY))){return true;}
        }
        return false;
    }

    private boolean detailSearchFocused()throws ReflectiveOperationException {
        Object field=detailSearch.get(null);
        return Boolean.TRUE.equals(field.getClass().getMethod("isVisible").invoke(field))
                &&Boolean.TRUE.equals(field.getClass().getMethod("focused").invoke(field));
    }

    void typeInDetailSearch()throws ReflectiveOperationException {
        Object field=detailSearch.get(null);
        field.getClass().getMethod("handleKeyPress",int.class,char.class).invoke(field,keyboardCode.invoke(null),keyboardCharacter.invoke(null));
    }

    boolean show(Action action,Object stack)throws ReflectiveOperationException {
        if(stack==null){return false;}
        Object sample=copyStack.invoke(stack);
        Method copy=copies.get(action);
        if(copy!=null){return Boolean.TRUE.equals(copy.invoke(null,sample));}
        if(action!=Action.RECIPE&&action!=Action.USAGE){return false;}
        return Boolean.TRUE.equals((action==Action.RECIPE?openRecipe:openUsage).invoke(null,"item",new Object[]{sample}));
    }

    Object initialPage(Object current,Object graph)throws ReflectiveOperationException {
        if(!isRecipe(current)||first.get(current)!=graph||previous.get(current)!=graph){return null;}
        return current;
    }

    boolean owns(Object current,Object root,Object graph)throws ReflectiveOperationException {
        return isRecipe(current)&&first.get(current)==graph&&inReturnChain(current,root,graph,
                page->isRecipe(page)&&first.get(page)==graph?previous.get(page):null);
    }

    Object previousPage(Object page)throws ReflectiveOperationException {return previous.get(page);}

    static boolean inReturnChain(Object current,Object root,Object graph,Previous previous)throws ReflectiveOperationException {
        if(root==null||graph==null){return false;}
        boolean found=false;
        java.util.Set<Object> visited=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        while(current!=null&&visited.add(current)){
            if(current==graph){return found;}
            found|=current==root;
            current=previous.read(current);
        }
        return false;
    }

    private boolean isRecipe(Object page){return page!=null&&(page.getClass()==recipe||page.getClass()==usage);}
}
