package org.betterautosteve.client;

import java.awt.Point;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只调用当前真实配方收藏按钮的原生保存树动作，不创建或改写配方。 */
public final class DevNeiRecipeTreeAction {
    private final Access access;
    private boolean attempted;
    private boolean chainAttempted;
    private boolean mergeAttempted;
    private int chainSaved;
    private Object chainGrid;
    private Map<Integer, Group> chainGroups = Collections.emptyMap();
    public DevNeiRecipeTreeAction() { this(new ReflectiveAccess()); }
    DevNeiRecipeTreeAction(Access access) {
        if (access == null) { throw new IllegalArgumentException("缺少NEI原生保存接口"); }
        this.access = access;
    }
    public synchronized Map<String, Object> saveFurnace(Object screen) throws ReflectiveOperationException { return save(screen, true); }
    interface BeforeNativeSave { void claim()throws ReflectiveOperationException; }
    /** 新隔离场景：先选中并最终核验真实按钮，再持久claim，随后只调用一次原生保存。 */
    synchronized Map<String,Object> saveFurnacePrepared(Object screen,BeforeNativeSave claim)throws ReflectiveOperationException {
        if(claim==null){throw failure("缺少原生调用前持久许可");}
        return save(screen,true,false,claim,true);
    }
    public synchronized Map<String, Object> save(Object screen) throws ReflectiveOperationException {
        return save(screen, false);
    }
    /** 文件线程已保留对应序号的尝试后，才可调用；此处只维护本次进程的两次原生成功前缀。 */
    public synchronized Map<String, Object> saveChainFurnace(Object screen, int ordinal) throws ReflectiveOperationException {
        if (ordinal < 1 || ordinal > 2 || ordinal != chainSaved + 1 || chainAttempted || attempted && chainSaved == 0) {
            throw failure("双目标保存序号或成功前缀不符，禁止重发");
        }
        return save(screen, true, true);
    }

    /** 只调用NEI原生GroupingItem/createGroup，把当前两个真实炉组归并。 */
    public synchronized Map<String, Object> mergeChainFurnaceGroups(Object screen) throws ReflectiveOperationException {
        if (mergeAttempted) { throw failure("原生合组已经尝试，未知结果不重发"); }
        if (screen == null || access.currentScreen() != screen || !access.mergeScreen(screen)) {
            throw failure("需要当前真实NEI书签界面");
        }
        Object grid = access.grid();
        Map<Integer, Group> before = groups(grid);
        Group target = before.get(1), source = before.get(2);
        if (target == null || source == null || target.count != 2 || source.count != 2
                || !target.crafting || !source.crafting || before.size() != 3
                || before.get(0) == null || before.get(0).count != 0) {
            throw failure("只接受刚保存的两个非空原生炉组");
        }
        int start = access.rowForGroup(grid, 1), end = access.rowForGroup(grid, 2);
        if (start < 0 || end < 0 || end <= start) { throw failure("两个原生组行号未知或不连续"); }
        if (!sameGroups(before, groups(grid)) || access.currentScreen() != screen || access.grid() != grid) {
            throw failure("合组前原生界面或组发生变化");
        }
        mergeAttempted = true;
        access.mergeGroups(grid, 1, start, end);
        if (access.currentScreen() != screen || access.grid() != grid) {
            throw failure("原生合组后界面或书签网格已变化");
        }
        Map<Integer, Group> after = groups(grid);
        Group merged = after.get(1);
        if (merged == null || merged.identity != target.identity || merged.count != 4 || !merged.crafting || after.containsKey(2)
                || after.size() != 2 || after.get(0) == null || after.get(0).count != 0
                || after.get(0).identity != before.get(0).identity) {
            throw failure("未确认四项原生书签归入组1");
        }
        if(!access.verifyMerged(grid)||access.currentScreen()!=screen||access.grid()!=grid){
            throw failure("合组后最终查询期间界面或原生书签改变");
        }
        Map<String,Object> result = new LinkedHashMap<String,Object>();
        result.put("mergedNativeGroups", true); result.put("groupId", 1); result.put("bookmarks", 4);
        return Collections.unmodifiableMap(result);
    }
    private Map<String, Object> save(Object screen, boolean furnaceOnly) throws ReflectiveOperationException {
        return save(screen, furnaceOnly, false);
    }
    private Map<String, Object> save(Object screen, boolean furnaceOnly, boolean chain) throws ReflectiveOperationException {
        return save(screen,furnaceOnly,chain,null,false);
    }
    private Map<String, Object> save(Object screen, boolean furnaceOnly, boolean chain,BeforeNativeSave claim,boolean uniquePage) throws ReflectiveOperationException {
        if (attempted && !chain) { throw failure("已调用原生保存，不重发；请核对书签"); }
        if (screen == null || access.currentScreen() != screen || !access.recipeScreen(screen)) { throw failure("需要当前真实NEI配方界面"); }
        Object grid = access.grid();
        if (grid == null) { throw failure("当前书签网格未就绪"); }
        Map<Integer, Group> before = groups(grid);
        if (chain && chainSaved > 0) {
            // 仅核前次已知组的身份、条数与合成模式；完整路线与数量仍由正式树捕获认证。
            if (grid != chainGrid || !sameGroups(chainGroups, before)) { throw failure("前次保存后的书签网格或组元信息已变化"); }
        } else {
            for (Group group : before.values()) { if (group.count != 0) { throw failure("已有非空书签组，不重复保存树"); } }
        }
        int expected = access.nextGroupId(grid);
        if (expected < 1 || expected > 10000 || before.containsKey(expected)) { throw failure("下一书签组身份无法确认"); }
        Selection selected = uniquePage?selectUniquePage(screen):select(screen);
        requireFurnace(selected.button, furnaceOnly);
        // 不依赖旧截图或按钮索引；调用前重新核对同屏、同网格及同一真实命中对象。
        if (access.currentScreen() != screen || access.grid() != grid || access.nextGroupId(grid) != expected
                || !sameGroups(before, groups(grid))) { throw failure("调用前界面或书签已变化"); }
        Selection fresh = uniquePage?selectUniquePage(screen):select(screen);
        requireFurnace(fresh.button, furnaceOnly);
        if (fresh.widget != selected.widget || fresh.button != selected.button || !fresh.location.equals(selected.location)
                || !fresh.mouse.equals(selected.mouse)) { throw failure("当前鼠标或配方按钮已变化"); }
        // 读取按钮可能触发NEI初始化回调，回调后也不能把已换网格当作原来的保存目标。
        if (access.currentScreen() != screen || access.grid() != grid || access.nextGroupId(grid) != expected
                || !sameGroups(before, groups(grid))) { throw failure("按钮复核后界面或书签已变化"); }
        requireFurnace(selected.button, furnaceOnly);
        if(claim!=null){claim.claim();}
        attempted = true;
        if (chain) { chainAttempted = true; }
        if (!access.nativeSave(selected.button)) { throw failure("原生保存未确认，禁止重试"); }
        if (chain && access.currentScreen() != screen) { throw failure("保存后当前配方界面已更换，不报告成功"); }
        if (access.grid() != grid) { throw failure("保存后书签网格已更换，不报告成功"); }
        Map<Integer, Group> after = groups(grid);
        Group created = after.get(expected);
        if (after.size() != before.size() + 1 || created == null || created.count <= 0 || !created.crafting
                || access.nextGroupId(grid) != expected + 1) { throw failure("未确认唯一新非空合成树组"); }
        for (Map.Entry<Integer, Group> old : before.entrySet()) {
            Group current = after.get(old.getKey());
            if (!sameGroup(old.getValue(), current)) { throw failure("保存时原书签组发生变化，不报告成功"); }
        }
        if (chain) {
            // 后验查询也可能执行原生回调；完成全部查询后再次核同屏、同网格与元信息。
            if (access.currentScreen() != screen || access.grid() != grid || access.nextGroupId(grid) != expected + 1
                    || !sameGroups(after, groups(grid))) { throw failure("保存后复核期间界面或书签已变化"); }
            chainGrid = grid;
            chainGroups = after;
            chainSaved++;
            chainAttempted = false;
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("groupId", expected); result.put("bookmarks", created.count);
        result.put("saveNativeRecipeTree", true); result.put("testOnly", true);
        return Collections.unmodifiableMap(result);
    }
    private void requireFurnace(Object button, boolean furnaceOnly) throws ReflectiveOperationException {
        if (furnaceOnly && !access.furnaceButton(button)) { throw failure("熔炼选树只接受当前原生熔炉处理器按钮"); }
    }
    private Selection select(Object screen) throws ReflectiveOperationException {
        Point mouse = access.mouse();
        if (mouse == null) { throw failure("原生鼠标位置未知"); }
        mouse = new Point(mouse);
        Object widget = access.widget(screen, mouse);
        if (widget == null || !access.recipeWidget(widget)) { throw failure("鼠标未命中可见真实配方"); }
        Point location = access.location(widget);
        if (location == null) { throw failure("配方坐标未知"); }
        location = new Point(location);
        List<?> buttons = access.buttons(widget);
        if (buttons == null || buttons.size() > 32) { throw failure("配方按钮缺失或超过32个"); }
        Object selected = null;
        for (Object button : buttons) {
            // 原生forEachButtons会临时平移按钮；这里换算鼠标到局部坐标，完全不写坐标。
            if (button != null && access.favorite(button) && access.enabledVisible(button)
                    && access.contains(button, Math.subtractExact(mouse.x, location.x), Math.subtractExact(mouse.y, location.y))) {
                if (selected != null) { throw failure("命中多个收藏按钮，不能猜测"); }
                selected = button;
            }
        }
        if (selected == null) { throw failure("鼠标未命中可用收藏按钮"); }
        return new Selection(widget, selected, location, mouse);
    }
    private Selection selectUniquePage(Object screen)throws ReflectiveOperationException {
        List<?> widgets=access.visibleWidgets(screen);
        if(widgets==null||widgets.size()>512){throw failure("当前真实配方页缺少有界可见widget集合");}
        Object selectedWidget=null,selectedButton=null;Point selectedLocation=null;
        for(Object widget:widgets){
            if(widget==null||!access.recipeWidget(widget)){continue;}
            if(selectedWidget!=null){throw failure("当前页存在多个真实配方，不能猜选");}
            selectedWidget=widget;selectedLocation=access.location(widget);
            List<?> buttons=access.buttons(widget);if(buttons==null||buttons.size()>32){throw failure("配方按钮缺失或超限");}
            for(Object button:buttons){
                if(button!=null&&access.favorite(button)&&access.enabledVisible(button)&&access.furnaceButton(button)){
                    if(selectedButton!=null){throw failure("当前唯一配方存在多个收藏按钮");}selectedButton=button;
                }
            }
        }
        if(selectedWidget==null||selectedButton==null||selectedLocation==null){throw failure("当前页没有唯一可用真实熔炉收藏按钮");}
        return new Selection(selectedWidget,selectedButton,new Point(selectedLocation),new Point(0,0));
    }
    private Map<Integer, Group> groups(Object grid) throws ReflectiveOperationException {
        Map<Integer, Group> groups = access.groups(grid);
        if (groups == null || groups.size() > 256) { throw failure("书签组缺失或超限"); }
        int total = 0;
        Map<Integer, Group> copy = new LinkedHashMap<Integer, Group>();
        for (Map.Entry<Integer, Group> entry : groups.entrySet()) {
            Group group = entry.getValue(); Integer id = entry.getKey();
            if (id == null || id < 0 || id > 10000 || group == null || group.identity == null || group.count < 0 || group.count > 4096) {
                throw failure("书签组身份或数量不符");
            }
            total = Math.addExact(total, group.count);
            if (total > 4096) { throw failure("书签项目超限"); }
            copy.put(id, group);
        }
        return copy;
    }
    private static boolean sameGroups(Map<Integer, Group> a, Map<Integer, Group> b) {
        if (!a.keySet().equals(b.keySet())) { return false; }
        for (Integer id : a.keySet()) { if (!sameGroup(a.get(id), b.get(id))) { return false; } }
        return true;
    }
    private static boolean sameGroup(Group a, Group b) {
        return a != null && b != null && a.identity == b.identity && a.count == b.count && a.crafting == b.crafting;
    }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException("NEI原生树保存：" + reason); }
    static void requireNativeContainer(Object container, Object screen, Class<?> expected, Class<?> parent) throws ReflectiveOperationException {
        if (container == null || container.getClass() != expected || expected.getSuperclass() != parent) {
            throw failure("配方滚动容器类型不符：" + (container == null ? "null" : container.getClass().getName()));
        }
        // 精确2.8.175构造器创建GuiRecipe$9；它必须仍属于当前屏幕，不接受未知扩展容器。
        Field owner = expected.getDeclaredField("this$0"); owner.setAccessible(true);
        if (owner.get(container) != screen) { throw failure("配方滚动容器属于另一屏幕"); }
    }
    private static final class Selection {
        final Object widget, button;
        final Point location, mouse;
        Selection(Object widget, Object button, Point location, Point mouse) { this.widget = widget; this.button = button; this.location = location; this.mouse = mouse; }
    }
    interface Access {
        default List<?> visibleWidgets(Object screen)throws ReflectiveOperationException {return Collections.emptyList();}
        default boolean furnaceButton(Object button) throws ReflectiveOperationException { return false; }
        Object currentScreen() throws ReflectiveOperationException;
        boolean recipeScreen(Object screen) throws ReflectiveOperationException;
        Point mouse() throws ReflectiveOperationException;
        Object widget(Object screen, Point mouse) throws ReflectiveOperationException;
        boolean recipeWidget(Object widget) throws ReflectiveOperationException;
        Point location(Object widget) throws ReflectiveOperationException;
        List<?> buttons(Object widget) throws ReflectiveOperationException;
        boolean favorite(Object button) throws ReflectiveOperationException;
        boolean enabledVisible(Object button) throws ReflectiveOperationException;
        boolean contains(Object button, int x, int y) throws ReflectiveOperationException;
        Object grid() throws ReflectiveOperationException;
        Map<Integer, Group> groups(Object grid) throws ReflectiveOperationException;
        default int rowForGroup(Object grid, int groupId) throws ReflectiveOperationException { return -1; }
        default boolean mergeScreen(Object screen) throws ReflectiveOperationException { return recipeScreen(screen); }
        default void mergeGroups(Object grid, int targetGroup, int startRow, int endRow) throws ReflectiveOperationException {
            throw failure("原生合组接口未实现");
        }
        default boolean verifyMerged(Object grid) throws ReflectiveOperationException { return true; }
        int nextGroupId(Object grid) throws ReflectiveOperationException;
        boolean nativeSave(Object button) throws ReflectiveOperationException;
    }
    static final class Group {
        final Object identity;
        final int count;
        final boolean crafting;
        Group(Object identity, int count, boolean crafting) { this.identity = identity; this.count = count; this.crafting = crafting; }
    }
    private static final class ReflectiveAccess implements Access {
        private DevNeiBookmarkMergeGuard mergeGuard;
        private Object[] mergeItems;
        @Override public boolean furnaceButton(Object button) throws ReflectiveOperationException {
            // 精确本版两个final字段；不调用Recipe.of或枚举处理器。
            Object reference = field(button, "handlerRef");
            if (reference == null || reference.getClass() != Class.forName("codechicken.nei.recipe.RecipeHandlerRef")) { return false; }
            Object handler = field(reference, "handler");
            return handler != null && handler.getClass() == Class.forName("codechicken.nei.recipe.FurnaceRecipeHandler");
        }
        @Override public Object currentScreen() throws ReflectiveOperationException {
            Object minecraft = call(Class.forName("net.minecraft.client.Minecraft"), new Class<?>[0], "getMinecraft", "func_71410_x");
            return field(minecraft, "currentScreen", "field_71462_r");
        }
        @Override public boolean recipeScreen(Object screen) throws ReflectiveOperationException {
            return screen.getClass() == Class.forName("codechicken.nei.recipe.GuiCraftingRecipe");
        }
        @Override public boolean mergeScreen(Object screen) throws ReflectiveOperationException {
            return recipeScreen(screen)||screen.getClass()==Class.forName("net.minecraft.client.gui.inventory.GuiInventory");
        }
        @Override public Point mouse() throws ReflectiveOperationException {
            Object value = call(Class.forName("codechicken.lib.gui.GuiDraw"), new Class<?>[0], "getMousePosition");
            if (!(value instanceof Point)) { throw failure("原生鼠标类型不符"); }
            return (Point) value;
        }
        @Override public Object widget(Object screen, Point mouse) throws ReflectiveOperationException {
            Object container = field(screen, "container");
            requireNativeContainer(container, screen, Class.forName("codechicken.nei.recipe.GuiRecipe$9"),
                    Class.forName("codechicken.nei.scroll.ScrollContainer"));
            return call(container, new Class<?>[] {int.class, int.class}, "getWidgetUnderMouse", mouse.x, mouse.y);
        }
        @Override public List<?> visibleWidgets(Object screen)throws ReflectiveOperationException {
            Object container=field(screen,"container");
            requireNativeContainer(container,screen,Class.forName("codechicken.nei.recipe.GuiRecipe$9"),Class.forName("codechicken.nei.scroll.ScrollContainer"));
            Object raw=call(container,new Class<?>[0],"getWidgets");
            if(!(raw instanceof List<?>)||((List<?>)raw).size()>512){throw failure("当前配方页widget集合无效");}
            List<Object> result=new java.util.ArrayList<Object>();
            for(Object widget:(List<?>)raw){if(widget!=null&&Boolean.TRUE.equals(call(widget,new Class<?>[0],"isVisible"))){result.add(widget);}}
            return result;
        }
        @Override public boolean recipeWidget(Object widget) { return "codechicken.nei.recipe.widget.RecipeWidget".equals(widget.getClass().getName()); }
        @Override public Point location(Object widget) throws ReflectiveOperationException { return new Point(integer(field(widget, "x")), integer(field(widget, "y"))); }
        @Override public List<?> buttons(Object widget) throws ReflectiveOperationException {
            Object raw = call(widget, new Class<?>[0], "getRecipeButtons");
            if (!(raw instanceof List<?>)) { throw failure("配方按钮列表类型不符"); }
            return (List<?>) raw;
        }
        @Override public boolean favorite(Object button) { return "codechicken.nei.recipe.GuiFavoriteButton".equals(button.getClass().getName()); }
        @Override public boolean enabledVisible(Object button) throws ReflectiveOperationException {
            return Boolean.TRUE.equals(field(button, "enabled", "field_146124_l")) && Boolean.TRUE.equals(field(button, "visible", "field_146125_m"));
        }
        @Override public boolean contains(Object button, int x, int y) throws ReflectiveOperationException {
            return Boolean.TRUE.equals(call(button, new Class<?>[] {int.class, int.class}, "contains", x, y));
        }
        @Override public Object grid() throws ReflectiveOperationException {
            Object panel = Class.forName("codechicken.nei.ItemPanels").getField("bookmarkPanel").get(null);
            Object active = call(field(panel, "storage"), new Class<?>[0], "getActiveGrid");
            if (active == null || active.getClass() != Class.forName("codechicken.nei.bookmark.BookmarkGrid")
                    || call(panel, new Class<?>[0], "getGrid") != active) { throw failure("可见网格与活动书签不一致"); }
            return active;
        }
        @Override public Map<Integer, Group> groups(Object grid) throws ReflectiveOperationException {
            Object raw = field(grid, "groups");
            if (!(raw instanceof Map<?, ?>) || ((Map<?, ?>) raw).size() > 256) { throw failure("书签组集合缺失或超限"); }
            Map<?, ?> groups = (Map<?, ?>) raw;
            int size = integer(call(grid, new Class<?>[0], "size"));
            if (size < 0 || size > 4096) { throw failure("书签项数量超限"); }
            Map<Integer, Integer> counts = new LinkedHashMap<Integer, Integer>();
            for (int index = 0; index < size; index++) {
                Object bookmark = call(grid, new Class<?>[] {int.class}, "getBookmarkItem", index);
                int id = integer(field(bookmark, "groupId"));
                if (!groups.containsKey(id)) { throw failure("书签项没有所属组"); }
                counts.put(id, counts.containsKey(id) ? counts.get(id) + 1 : 1);
            }
            Map<Integer, Group> result = new LinkedHashMap<Integer, Group>();
            for (Map.Entry<?, ?> entry : groups.entrySet()) {
                int id = integer(entry.getKey());
                Object group = call(grid, new Class<?>[] {int.class}, "getGroup", id);
                if (group != entry.getValue()) { throw failure("书签组对象不一致"); }
                boolean crafting = Boolean.TRUE.equals(call(grid, new Class<?>[] {int.class}, "isCraftingMode", id));
                result.put(id, new Group(group, counts.containsKey(id) ? counts.get(id) : 0, crafting));
            }
            return result;
        }
        @Override public int rowForGroup(Object grid, int groupId) throws ReflectiveOperationException {
            int rows = integer(call(grid, new Class<?>[0], "getRows"));
            if (rows < 1 || rows > 256) { throw failure("当前书签页行数超限"); }
            for (int row = 0; row < rows; row++) {
                Object value = call(grid, new Class<?>[] {int.class}, "getRowGroupId", row);
                if (value instanceof Integer && ((Integer) value).intValue() == groupId) { return row; }
            }
            return -1;
        }
        @Override public void mergeGroups(Object grid, int targetGroup, int startRow, int endRow) throws ReflectiveOperationException {
            int page = integer(call(grid, new Class<?>[0], "getPage"));
            int rows = integer(call(grid, new Class<?>[0], "getRows"));
            int columns = integer(call(grid, new Class<?>[0], "getColumns"));
            Object[] originals = originalItems(grid);
            DevNeiBookmarkMergeGuard guard = DevNeiBookmarkMergeGuard.capture(originals);
            mergeGuard=guard;mergeItems=originals;
            Object generator = field(grid,"gridGenerator");
            Map<?,?> rowMap = (Map<?,?>)field(generator,"rowToGroupId");
            Map<?,?> slotMap = (Map<?,?>)field(generator,"slotToItem");
            if(rowMap.size()<2||rowMap.size()>256||slotMap.size()>4096){throw failure("原生合组布局超限");}
            Map<?,?> savedRows = new LinkedHashMap<Object,Object>(rowMap);
            Map<?,?> savedSlots = new LinkedHashMap<Object,Object>(slotMap);
            Map<Integer,Group> savedGroups=groups(grid);
            Object[][] groupModes = new Object[3][];
            for(int id=0;id<3;id++){
                Object group=savedGroups.get(id).identity;
                groupModes[id]=new Object[]{field(group,"viewMode"),field(group,"collapsed"),field(group,"crafting")};
            }
            Class<?> gridType = Class.forName("codechicken.nei.bookmark.BookmarkGrid");
            Class<?> groupingType = Class.forName("codechicken.nei.bookmark.GroupingItem");
            Object grouping = groupingType.getConstructor(gridType, int.class, int.class).newInstance(grid, targetGroup, startRow);
            groupingType.getMethod("setEndPoint", int.class).invoke(grouping, endRow);
            if (!Boolean.TRUE.equals(groupingType.getMethod("hasEndRow").invoke(grouping))) {
                throw failure("原生GroupingItem未确认结束行");
            }
            Object prepared=groupingType.getMethod("prepareGroups",Map.class).invoke(grouping,rowMap);
            if(!(prepared instanceof Map<?,?>)||((Map<?,?>)prepared).size()!=rowMap.size()){
                throw failure("原生归组范围不完整");
            }
            for(Map.Entry<?,?> entry:((Map<?,?>)prepared).entrySet()){
                if(!Integer.valueOf(1).equals(entry.getValue())){throw failure("原生归组未覆盖全部两个炉组");}
            }
            if (integer(call(grid, new Class<?>[0], "getPage")) != page
                    || integer(call(grid, new Class<?>[0], "getRows")) != rows
                    || integer(call(grid, new Class<?>[0], "getColumns")) != columns
                    || generator!=field(grid,"gridGenerator")||rowMap!=field(generator,"rowToGroupId")
                    || slotMap!=field(generator,"slotToItem")||!savedRows.equals(rowMap)||!savedSlots.equals(slotMap)
                    ||!sameGroups(savedGroups,groups(grid))
                    || !sameItemObjects(originals, originalItems(grid))
                    ) {
                throw failure("原生合组范围、四项书签或当前页布局改变");
            }
            for(int id=0;id<3;id++){
                Object group=savedGroups.get(id).identity;
                if(field(group,"viewMode")!=groupModes[id][0]||!field(group,"collapsed").equals(groupModes[id][1])
                        ||field(group,"crafting")!=groupModes[id][2]){throw failure("原生组显示模式改变");}
            }
            guard.requireUnchanged(false);
            gridType.getMethod("createGroup", groupingType).invoke(grid, grouping);
            Object[] after = originalItems(grid);
            guard.requireUnchanged(true);
            if (!sameItemObjects(originals, after)) {
                throw failure("合组后原生书签对象、配方或数量改变，未报告成功");
            }
            for(int id=0;id<2;id++){
                Object group=savedGroups.get(id).identity;
                if(field(group,"viewMode")!=groupModes[id][0]||!field(group,"collapsed").equals(groupModes[id][1])
                        ||field(group,"crafting")!=groupModes[id][2]){throw failure("合组改变保留组显示模式");}
            }
        }
        @Override public boolean verifyMerged(Object grid)throws ReflectiveOperationException {
            if(mergeGuard==null||mergeItems==null){return false;}
            Object[] current=originalItems(grid);
            if(!sameItemObjects(mergeItems,current)){return false;}
            mergeGuard.requireUnchanged(true);
            return true;
        }
        private static Object[] originalItems(Object grid) throws ReflectiveOperationException {
            if (integer(call(grid, new Class<?>[0], "size")) != 4) { throw failure("只接受四项实际书签"); }
            Object[] result = new Object[4];
            for (int index = 0; index < 4; index++) {
                result[index] = call(grid, new Class<?>[] {int.class}, "getBookmarkItem", index);
                if (result[index] == null || result[index].getClass() != Class.forName("codechicken.nei.bookmark.BookmarkItem")) {
                    throw failure("原生书签类型不符");
                }
            }
            return result;
        }
        private static boolean sameItemObjects(Object[] first, Object[] second) {
            for (Object item : first) {
                int matches = 0; for (Object candidate : second) { if (item == candidate) { matches++; } }
                if (matches != 1) { return false; }
            }
            return true;
        }
        @Override public int nextGroupId(Object grid) throws ReflectiveOperationException { return integer(call(grid, new Class<?>[0], "getNextGroupId")); }
        @Override public boolean nativeSave(Object button) throws ReflectiveOperationException { return Boolean.TRUE.equals(call(button, new Class<?>[0], "saveRecipeInBookmark")); }
        private static int integer(Object value) throws ReflectiveOperationException {
            if (!(value instanceof Integer)) { throw failure("本版整数字段类型不符"); }
            return (Integer) value;
        }
        private static Object field(Object target, String... names) throws ReflectiveOperationException {
            if (target == null) { throw failure("字段对象缺失"); }
            for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
                for (String name : names) {
                    try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(target); }
                    catch (NoSuchFieldException absent) { /* 只尝试精确版本字段别名。 */ }
                }
            }
            throw failure("本版字段缺失");
        }
        private static Object call(Object target, Class<?>[] types, String name, Object... arguments) throws ReflectiveOperationException {
            return invoke(target, types, new String[] {name}, arguments);
        }
        private static Object call(Object target, Class<?>[] types, String first, String second) throws ReflectiveOperationException {
            return invoke(target, types, new String[] {first, second}, new Object[0]);
        }
        private static Object invoke(Object target, Class<?>[] types, String[] names, Object[] arguments) throws ReflectiveOperationException {
            if (target == null) { throw failure("方法对象缺失"); }
            Class<?> source = target instanceof Class<?> ? (Class<?>) target : target.getClass();
            for (Class<?> type = source; type != null; type = type.getSuperclass()) {
                for (String name : names) {
                    try {
                        Method method = type.getDeclaredMethod(name, types); method.setAccessible(true);
                        return method.invoke(target instanceof Class<?> ? null : target, arguments);
                    } catch (NoSuchMethodException absent) { /* 包私有NEI对象只按精确签名访问。 */ }
                }
            }
            throw failure("本版方法缺失");
        }
    }
}
