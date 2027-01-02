param([string]$PackRoot = $env:GTNH_PACK_ROOT, [string]$NativeModsDirectory = '')
$ErrorActionPreference = 'Stop'
if (-not $PackRoot) { throw 'Specify -PackRoot or set GTNH_PACK_ROOT.' }
$packDirectory = (Resolve-Path -LiteralPath $PackRoot).Path
$reportDirectory = Join-Path $PSScriptRoot 'build\reports'
$null = New-Item -ItemType Directory -Force -Path $reportDirectory
$neiJar = Join-Path $packDirectory '.minecraft\versions\GT New Horizons 2.9.1\mods\NotEnoughItems-2.8.175-GTNH.jar'
$forgeJar = Join-Path $packDirectory '.minecraft\libraries\net\minecraftforge\forge\1.7.10-10.13.4.1614-1.7.10\forge-1.7.10-10.13.4.1614-1.7.10-universal.jar'
$backhandJar = Join-Path $packDirectory '.minecraft\versions\GT New Horizons 2.9.1\mods\backhand-1.8.18.jar'
$lwjglJar = Join-Path $packDirectory '.minecraft\versions\GT New Horizons 2.9.1\mods\lwjgl3ify-3.1.0.jar'
$checks = @(
    @{ jar = $forgeJar; type = 'net.minecraftforge.fluids.IFluidContainerItem'; members = @('net.minecraftforge.fluids.FluidStack getFluid(add);', 'int getCapacity(add);', 'int fill(add, net.minecraftforge.fluids.FluidStack, boolean);', 'net.minecraftforge.fluids.FluidStack drain(add, int, boolean);') },
    @{ jar = $forgeJar; type = 'net.minecraftforge.fluids.FluidContainerRegistry'; members = @('boolean isEmptyContainer(add);', 'net.minecraftforge.fluids.FluidStack getFluidForFilledItem(add);') },
    @{ jar = $lwjglJar; type = 'org.lwjglx.input.Mouse'; members = @('public static int getEventX();', 'public static int getEventY();', 'public static int getEventButton();', 'public static int getEventDWheel();', 'public static boolean getEventButtonState();', 'public static int getX();', 'public static int getY();', 'public static boolean isButtonDown(int);') },
    @{ jar = $lwjglJar; type = 'org.lwjglx.input.Keyboard'; members = @('public static int getEventKey();', 'public static boolean getEventKeyState();', 'public static boolean isKeyDown(int);') },
    @{ jar = $neiJar; type = 'codechicken.nei.ItemList'; members = @('public static volatile java.util.List<net.minecraft.item.ItemStack> items;', 'public static boolean loadFinished;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.tree.GuiCraftingTree'; members = @('CraftingTreeMath math;', 'BookmarkGrid grid;', 'int groupId;', 'CraftingTreeState uiState;', 'StatsPanel statsPanel;', 'boolean statsPanelVisible;', 'StatsSectionsMenu statsSectionsMenu;', 'getMousePosition();', 'searchField;', 'void onSearchTextChanged();', 'void searchGoTo(codechicken.nei.bookmark.tree.SearchResult, boolean);') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.tree.StatsSectionsMenu'; members = @('boolean visible;') },
    @{ jar = $neiJar; type = 'codechicken.nei.Widget'; members = @('int y;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.tree.CraftingTreeMath'; members = @('rootSlots;', 'items;', 'parentOf;', 'childrenOf;') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.chain.RecipeChainMath'; members = @('initialItems;', 'recipeIngredients;', 'recipeResults;', 'boolean isForeignBoxBoundary(codechicken.nei.bookmark.BookmarkItem);') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.tree.ItemTreeSlot'; members = @('long requestedAmount;', 'long producedAmount;', 'long containerAmount;', 'long leftAmount;', 'long multiplier;', 'boolean isFluidDisplay;', 'boolean isContainerItem;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.tree.CraftingTreeState'; members = @('CraftingTreeState> GROUP_STATES;', 'boolean useInventorySnapshot;', 'java.util.Set<codechicken.nei.bookmark.BookmarkItem> collapsedItems;', 'codechicken.nei.bookmark.tree.SearchResult activeSearchResult();', 'SearchResult searchItemResult;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.tree.CraftingTreeCanvas'; members = @('java.util.Map<codechicken.nei.bookmark.tree.ItemTreeSlot, java.awt.Point> pointByNode;', 'codechicken.nei.bookmark.tree.Camera camera;', 'void setViewport(int, int, int, int);', 'void startDrag(java.awt.geom.Point2D);', 'void drag(java.awt.geom.Point2D);', 'void endDrag();', 'void scroll(int, int, int, boolean, boolean);', 'codechicken.nei.bookmark.tree.ItemTreeSlot getNodeMouseOver(java.awt.geom.Point2D);', 'void draw(java.awt.geom.Point2D, java.util.Set<codechicken.nei.bookmark.BookmarkItem>, codechicken.nei.bookmark.tree.SearchResult, boolean, codechicken.nei.bookmark.tree.ItemTreeSlot, codechicken.nei.bookmark.tree.ItemTreeSlot);') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.tree.Camera'; members = @('int widgetX;', 'int widgetY;', 'int widgetW;', 'int widgetH;', 'float scrollX;', 'float scrollY;', 'float zoomLevel;') },
    @{ jar = $neiJar; type = 'codechicken.nei.NEIClientConfig'; members = @('boolean craftingTreeZoomWithoutModifier();', 'ConfigSet world;') },
    @{ jar = $neiJar; type = 'codechicken.nei.config.ConfigSet'; members = @('net.minecraft.nbt.NBTTagCompound nbt;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.BookmarkItem'; members = @('long getAmount();', 'long getAmount(long);', 'long getStackSize();', 'long getStackSize(long);', 'boolean emptyFactor();', 'int fluidCellAmount;', 'toJsonObject();', 'permutations;') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.Recipe$RecipeId'; members = @('getIngredients();', 'getHandlerName();', 'toJsonObject();', 'boolean isShapedRecipe();') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.Recipe$RecipeId'; members = @('of(codechicken.nei.recipe.IRecipeHandler, int, java.util.List<codechicken.nei.PositionedStack>);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.IRecipeHandler'; members = @('getIngredientStacks(int);', 'getResultStacks(int);', 'int numRecipes();', 'java.lang.String getHandlerId();', 'java.lang.String getRecipeName();') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.GuiRecipeTab'; members = @('public static codechicken.nei.recipe.HandlerInfo getHandlerInfo(codechicken.nei.recipe.IRecipeHandler);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.HandlerInfo'; members = @('public java.lang.String getHandlerName();', 'public java.lang.String getModName();') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.Recipe$RecipeId'; members = @('public static codechicken.nei.recipe.Recipe$RecipeId of(codechicken.nei.recipe.IRecipeHandler, int);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.Recipe'; members = @('public static codechicken.nei.recipe.Recipe of(codechicken.nei.recipe.IRecipeHandler, int);', 'getIngredients();', 'getResults();') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.Recipe$RecipeIngredient'; members = @('int getAmount();', 'int getChance();', 'getPermutations();', 'getItemStack();') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.RecipeHandlerRef'; members = @('IRecipeHandler handler;', 'int recipeIndex;', 'public static codechicken.nei.recipe.RecipeHandlerRef of(codechicken.nei.recipe.Recipe$RecipeId);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.Recipe'; members = @('of(java.util.List<?>, java.lang.String, java.util.List<?>);', 'void setCustomRecipeId(codechicken.nei.recipe.Recipe$RecipeId);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.Recipe$RecipeIngredient'; members = @('net.minecraft.item.ItemStack[] items;', 'int activeIndex;', 'int amount;', 'Recipe$RecipeIngredient of(codechicken.nei.PositionedStack);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.StackInfo'; members = @('itemStackToNBT(net.minecraft.item.ItemStack);', 'boolean isFluidDisplayItem(net.minecraft.item.ItemStack);', 'boolean isFluidContainer(net.minecraft.item.ItemStack);', 'net.minecraftforge.fluids.FluidStack getFluid(net.minecraft.item.ItemStack);') },
    @{ jar = $neiJar; type = 'codechicken.nei.guihook.IContainerInputHandler'; members = @('void onKeyTyped(net.minecraft.client.gui.inventory.GuiContainer, char, int);') },
    @{ jar = $neiJar; type = 'codechicken.nei.guihook.GuiContainerManager'; members = @('void addInputHandler(codechicken.nei.guihook.IContainerInputHandler);') },
    @{ jar = $neiJar; type = 'codechicken.nei.KeyManager'; members = @('int getKeyCode(java.lang.String);', 'boolean isKeyDown(java.lang.String);', 'boolean isHashDown(java.lang.String, int);') },
    @{ jar = $neiJar; type = 'codechicken.nei.util.NEIKeyboardUtils'; members = @('int unhash(int);') },
    @{ jar = $neiJar; type = 'codechicken.nei.api.ShortcutInputHandler'; members = @('boolean copyItemStackName(net.minecraft.item.ItemStack);', 'boolean copyItemStackID(net.minecraft.item.ItemStack);', 'boolean copyItemStackOreDictionary(net.minecraft.item.ItemStack);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.GuiCraftingRecipe'; members = @('boolean openRecipeGui(java.lang.String, java.lang.Object...);', 'public static java.util.ArrayList<codechicken.nei.recipe.ICraftingHandler> craftinghandlers;', 'public static java.util.ArrayList<codechicken.nei.recipe.ICraftingHandler> serialCraftingHandlers;') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.GuiUsageRecipe'; members = @('boolean openRecipeGui(java.lang.String, java.lang.Object...);') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.GuiRecipe'; members = @('net.minecraft.client.gui.GuiScreen firstGuiGeneral;', 'net.minecraft.client.gui.GuiScreen prevGui;', 'RecipeSearchField searchField;', 'ScrollContainer container;') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.widget.RecipeWidget'; members = @('getRecipeButtonsIfInit();') },
    @{ jar = $neiJar; type = 'codechicken.nei.recipe.GuiRecipeButton'; members = @('boolean contains(int, int);') },
    @{ jar = $neiJar; type = 'codechicken.nei.ItemPanels'; members = @('BookmarkPanel bookmarkPanel;') },
    @{ jar = $neiJar; type = 'codechicken.nei.BookmarkPanel'; members = @('BookmarkStorage storage;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.BookmarkStorage'; members = @('BookmarkGrid> namespaces;', 'java.io.File bookmarkFile;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.BookmarkGrid'; members = @('BookmarkGridGenerator gridGenerator;', 'boolean isDirty;') },
    @{ jar = $neiJar; type = 'codechicken.nei.bookmark.BookmarkGridGenerator'; members = @('gridMask;') },
    @{ jar = $forgeJar; type = 'cpw.mods.fml.common.Mod'; members = @('acceptedMinecraftVersions();', 'acceptableRemoteVersions();') },
    # Forge发布包签名使用原始混淆名adb；运行时由FML映射为Item，另由隔离实例核实。
    @{ jar = $forgeJar; type = 'cpw.mods.fml.common.registry.GameRegistry'; members = @('findUniqueIdentifierFor(adb);') },
    @{ jar = $forgeJar; type = 'cpw.mods.fml.common.gameevent.TickEvent$ClientTickEvent'; members = @('extends cpw.mods.fml.common.gameevent.TickEvent') }
    @{ jar = $backhandJar; type = 'xonin.backhand.api.core.IOffhandInventory'; members = @('int backhand$getOffhandSlot();') }
)
if ($NativeModsDirectory) {
    $nativeMods = (Resolve-Path -LiteralPath $NativeModsDirectory).Path
    $gtNativeJar = Join-Path $nativeMods 'gregtech-5.09.54.275.jar'
    $elevatorNativeJar = Join-Path $nativeMods 'OpenBlocks-1.12.24-GTNH.jar'
    $movementNativeJar = Join-Path $nativeMods 'OpenModsLibs-0.10.15.jar'
    $controllingNativeJar = Join-Path $nativeMods 'controlling-2.1.10.jar'
    $drawerNativeJar = Join-Path $nativeMods 'StorageDrawers-2.2.31-GTNH.jar'
    $barrelNativeJar = Join-Path $nativeMods 'JABBA-1.5.25.jar'
    $mui2Jar = Join-Path $nativeMods 'modularui2-2.3.96-1.7.10.jar'
    $checks += @(
        @{ jar = $gtNativeJar; type = 'gregtech.api.util.GTRecipe'; members = @('net.minecraftforge.fluids.FluidStack[] mFluidInputs;', 'net.minecraftforge.fluids.FluidStack[][] mAltFluidInputs;', 'int mEUt;', 'int mDuration;', 'boolean mEnabled;', 'boolean mNeedsEmptyOutput;', 'boolean isNBTSensitive;', 'boolean mCanBeBuffered;', 'recipeCategory;') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.recipe.RecipeCategory'; members = @('ALL_RECIPE_CATEGORIES;', 'unlocalizedName;', 'recipeMap;') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.implementations.MTEBasicMachine'; members = @('getRecipeMap();', 'int getOutputSlot();', 'int getInputSlot();', 'int mInputSlotCount;', 'net.minecraft.item.ItemStack[] mOutputItems;') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.recipe.RecipeMap'; members = @('java.lang.String unlocalizedName;', 'ALL_RECIPE_MAPS;', 'getAllRecipes();', 'boolean containsInput(net.minecraftforge.fluids.FluidStack);') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.util.GTRecipe$GTRecipe_WithAlt'; members = @('net.minecraft.item.ItemStack[][] mOreDictAlt;', 'int[] mOreDictIds;', 'getAltRepresentativeFluidInput(int);') },
        @{ jar = (Join-Path $nativeMods 'ServerUtilities-2.5.4.jar'); type = 'serverutils.data.ClaimedChunks'; members = @('boolean blockBlockInteractions(net.minecraft.entity.player.EntityPlayer, int, int, int, int);') },
        @{ jar = (Join-Path $nativeMods 'EnderStorage-1.8.9.jar'); type = 'codechicken.enderstorage.storage.liquid.TileEnderTank'; members = @('EnderLiquidStorage storage;', 'EnderLiquidStorage getStorage();') },
        @{ jar = (Join-Path $nativeMods 'EnderStorage-1.8.9.jar'); type = 'codechicken.enderstorage.storage.liquid.EnderLiquidStorage'; members = @('EnderLiquidStorage$Tank tank;') },
        @{ jar = (Join-Path $nativeMods 'extrautilities-1.2.12.jar'); type = 'com.rwtema.extrautils.tileentity.TileEntityDrum'; members = @('net.minecraftforge.fluids.FluidTank tank;', 'boolean sided;') },
        @{ jar = (Join-Path $nativeMods 'buildcraft-7.1.66.jar'); type = 'buildcraft.factory.TileTank'; members = @('buildcraft.core.lib.fluids.Tank tank;') },
        @{ jar = (Join-Path $nativeMods 'EnderIO-2.10.55.jar'); type = 'crazypants.enderio.machine.reservoir.TileReservoir'; members = @('BlockCoord[] multiblock;', 'SmartTank tank;', 'boolean isMaster();') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.api.fluids.FluidTankLongDelegate'; members = @('net.minecraftforge.fluids.IFluidTank tank;') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.api.fluids.FluidTanksHandler'; members = @('IFluidTankLong getFluidTank(int);') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.value.sync.FluidSlotSyncHandler'; members = @('net.minecraftforge.fluids.IFluidTank getFluidTank();', 'boolean isPhantom();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.screen.PanelManager'; members = @('getOpenPanels();', 'getTopMostPanel();', 'getMainPanel();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.screen.ModularPanel'; members = @('disablePanelsBelow();', 'getHovering();', 'float getScale();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.api.widget.IWidget'; members = @('Area getArea();', 'getChildren();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.widget.sizer.Area'; members = @('extends java.awt.Rectangle') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.api.layout.IViewport'; members = @('void getSelfAt(com.cleanroommc.modularui.api.layout.IViewportStack, com.cleanroommc.modularui.utils.HoveredWidgetList, int, int);', 'void getWidgetsAt(com.cleanroommc.modularui.api.layout.IViewportStack, com.cleanroommc.modularui.utils.HoveredWidgetList, int, int);', 'void transformChildren(com.cleanroommc.modularui.api.layout.IViewportStack);') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.screen.viewport.GuiViewportStack'; members = @('void pushViewport(com.cleanroommc.modularui.api.layout.IViewport, com.cleanroommc.modularui.widget.sizer.Area);', 'void popViewport(com.cleanroommc.modularui.api.layout.IViewport);') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.utils.HoveredWidgetList'; members = @('HoveredWidgetList(com.cleanroommc.modularui.utils.ObjectList<com.cleanroommc.modularui.screen.viewport.LocatedWidget>);') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.api.widget.Widget'; members = @('boolean isUnderMouse(com.gtnewhorizons.modularui.api.math.Pos2d);', 'int getLayer();', 'java.awt.Rectangle getRenderAbsoluteRectangle();') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.api.widget.IWidgetParent'; members = @('boolean forEachByLayer(com.gtnewhorizons.modularui.api.widget.IWidgetParent, java.util.function.Function<com.gtnewhorizons.modularui.api.widget.Widget, java.lang.Boolean>);', 'getChildren();') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.api.screen.Cursor'; members = @('getAllHovered();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.screen.GuiContainerWrapper'; members = @('ModularScreen getScreen();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.screen.ModularScreen'; members = @('IMuiScreen getScreenWrapper();', 'ModularContainer getContainer();', 'ModularSyncManager getSyncManager();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.widgets.slot.ModularSlot'; members = @('boolean isCanPut();', 'boolean isCanTake();', 'boolean isPhantom();', 'ItemSlotSH getSyncHandler();', 'boolean func_111238_b();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.value.sync.SyncHandler'; members = @('PanelSyncManager getSyncManager();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.value.sync.PanelSyncManager'; members = @('ModularContainer getContainer();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.value.sync.ItemSlotSH'; members = @('ModularSlot getSlot();', 'boolean isPhantom();', 'boolean isPlayerSlot();') },
        @{ jar = $gtNativeJar; type = 'gregtech.common.gui.modularui.util.MachineModularSlot'; members = @('extends com.cleanroommc.modularui.widgets.slot.ModularSlot') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.screen.ModularContainer'; members = @('ModularScreen getScreen();', 'ModularSyncManager getSyncManager();', 'EntityPlayer getPlayer();', 'boolean isClient();', 'boolean isClientOnly();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.value.sync.ModularSyncManager'; members = @('ModularContainer getContainer();', 'EntityPlayer getPlayer();', 'boolean isClient();', 'boolean isOpen();', 'boolean isClosed();', 'boolean isDisposed();') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.network.ModularNetwork'; members = @('ModularNetworkSide get(boolean);') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.network.ModularNetwork$ServerManager'; members = @('get(net.minecraft.entity.player.EntityPlayer);') },
        @{ jar = $mui2Jar; type = 'com.cleanroommc.modularui.network.ModularNetworkSide'; members = @('activeScreens;', 'inverseActiveScreens;', 'void closeContainer(int, boolean, net.minecraft.entity.player.EntityPlayer, boolean);') },
        @{ jar = $barrelNativeJar; type = 'mcp.mobius.betterbarrels.common.blocks.IBarrelStorage'; members = @('net.minecraft.item.ItemStack getStack(int);', 'int getAmount();', 'net.minecraft.item.ItemStack getItem();', 'boolean isCreative();') },
        @{ jar = $barrelNativeJar; type = 'mcp.mobius.betterbarrels.common.blocks.TileEntityBarrel'; members = @('boolean getLinked();', 'IBarrelStorage getStorage();', 'BarrelCoreUpgrades coreUpgrades;') },
        @{ jar = $barrelNativeJar; type = 'mcp.mobius.betterbarrels.common.blocks.BarrelCoreUpgrades'; members = @('boolean hasEnder;') },
        @{ jar = $drawerNativeJar; type = 'com.jaquadro.minecraft.storagedrawers.api.storage.IDrawer'; members = @('int getStoredItemCount();', 'net.minecraft.item.ItemStack getStoredItemPrototype();', 'boolean isVendingUnlimited();') },
        @{ jar = $drawerNativeJar; type = 'com.jaquadro.minecraft.storagedrawers.api.inventory.IDrawerInventory'; members = @('SlotType getInventorySlotType(int);', 'int getDrawerSlot(int);') },
        @{ jar = $drawerNativeJar; type = 'com.jaquadro.minecraft.storagedrawers.security.SecurityManager'; members = @('boolean hasAccess(com.mojang.authlib.GameProfile, com.jaquadro.minecraft.storagedrawers.api.storage.attribute.IProtectable);') },
        @{ jar = $drawerNativeJar; type = 'com.jaquadro.minecraft.storagedrawers.block.tile.TileEntityController'; members = @('SlotRecord> invSlotList;', 'StorageRecord> storage;') },
        @{ jar = $drawerNativeJar; type = 'com.jaquadro.minecraft.storagedrawers.block.tile.TileEntityController$SlotRecord'; members = @('BlockCoord coord;', 'int slot;') },
        @{ jar = $drawerNativeJar; type = 'com.jaquadro.minecraft.storagedrawers.block.tile.TileEntityController$StorageRecord'; members = @('IDrawerGroup storage;') },
        @{ jar = (Join-Path $nativeMods 'industrialcraft-2-2.2.828-experimental.jar'); type = 'ic2.core.Ic2Items'; members = @('public static net.minecraft.item.ItemStack cell;') },
        @{ jar = $neiJar; type = 'codechicken.nei.bookmark.BookmarkItem'; members = @('int groupId;', 'long multiplier;', 'net.minecraft.item.ItemStack itemStack;', 'codechicken.nei.recipe.Recipe$RecipeId recipeId;', 'codechicken.nei.bookmark.BookmarkItem$BookmarkItemType type;') },
        @{ jar = $neiJar; type = 'codechicken.nei.bookmark.BookmarkGroup'; members = @('RecipeChainDetails crafting;', 'BookmarkViewMode viewMode;', 'Recipe$RecipeId> collapsedRecipes;') },
        @{ jar = $neiJar; type = 'codechicken.nei.bookmark.BookmarkGrid'; members = @('BookmarkItem> bookmarkItems;', 'BookmarkGroup> groups;') },
        @{ jar = (Join-Path $nativeMods 'JABBA-1.5.25.jar'); type = 'mcp.mobius.betterbarrels.common.blocks.TileEntityBarrel'; members = @('powercrystals.minefactoryreloaded.api.IDeepStorageUnit') },
        @{ jar = (Join-Path $nativeMods 'StorageDrawers-2.2.31-GTNH.jar'); type = 'com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroupInteractive'; members = @('extends com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.interfaces.IConfigurationCircuitSupport'; members = @('int getCircuitSlot();', 'boolean allowSelectCircuit();') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.util.item.GhostCircuitItemStackHandler'; members = @('GhostCircuitItemStackHandler(gregtech.api.interfaces.metatileentity.IMetaTileEntity);', 'int getCircuitConfig();', 'void setCircuitConfig(int);') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.interfaces.metatileentity.IMetaTileEntity'; members = @('net.minecraft.item.ItemStack[] getRealInventory();', 'com.cleanroommc.modularui.utils.item.IItemHandlerModifiable getInventoryHandler();') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe'; members = @('protected final boolean hasInputFluidSlot;', 'protected final boolean hasOutputFluidSlot;', 'public int getCapacity();', 'net.minecraftforge.fluids.FluidTankInfo[] getTankInfo(net.minecraftforge.common.util.ForgeDirection);') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.implementations.MTEBasicMachine'; members = @('boolean isLiquidOutput(net.minecraftforge.common.util.ForgeDirection);', 'boolean canTankBeEmptied();', 'net.minecraftforge.fluids.FluidStack getDrainableStack();') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.implementations.MTEBasicTank'; members = @('FluidStackTank getFluidTank();') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.implementations.MTEBasicMachine'; members = @('int getInputSlot();', 'int getOutputSlot();', 'FluidStackTank getFluidOutputTank();') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.common.fluid.FluidStackTank'; members = @('net.minecraftforge.fluids.FluidStack getFluid();', 'net.minecraftforge.fluids.FluidStack drain(int, boolean);', 'int getRealCapacity();') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.CoverableTileEntity'; members = @('public final gregtech.common.covers.Cover getCoverAtSide(net.minecraftforge.common.util.ForgeDirection);') },
        @{ jar = $gtNativeJar; type = 'gregtech.common.covers.Cover'; members = @('public final boolean isGUIClickable();') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.gui.modularui.GTUIInfos'; members = @('public static void openGTTileEntityUI(gregtech.api.interfaces.tileentity.IHasWorldObjectAndCoords, net.minecraft.entity.player.EntityPlayer);') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.common.internal.wrapper.ModularUIContainer'; members = @('net.minecraft.item.ItemStack func_75144_a(int, int, int, net.minecraft.entity.player.EntityPlayer);') },
        @{ jar = (Join-Path $nativeMods 'modularui-1.3.4.jar'); type = 'com.gtnewhorizons.modularui.common.internal.wrapper.BaseSlot'; members = @('BaseSlot(com.gtnewhorizons.modularui.api.forge.IItemHandlerModifiable, int, boolean);') },
        @{ jar = $gtNativeJar; type = 'bartworks.common.tileentities.tiered.MTEGiantOutputHatch'; members = @('extends gregtech.api.metatileentity.implementations.MTEHatchOutput', 'public int getCapacity();') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.implementations.MTEHatchInput'; members = @('boolean isFluidInputAllowed(net.minecraftforge.fluids.FluidStack);') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.util.GTModHandler'; members = @('static boolean isSteam(net.minecraftforge.fluids.FluidStack);') },
        @{ jar = $gtNativeJar; type = 'gregtech.api.metatileentity.implementations.MTEHatchOutput'; members = @('boolean canStoreFluid(net.minecraftforge.fluids.FluidStack);', 'boolean isFluidLocked();', 'net.minecraftforge.fluids.Fluid getLockedFluid();', 'boolean outputsSteam();', 'boolean outputsLiquids();') },
        @{ jar = $elevatorNativeJar; type = 'openblocks.api.IElevatorBlock'; members = @('int getColor(net.minecraft.world.World, int, int, int);') },
        @{ jar = $elevatorNativeJar; type = 'openblocks.Config'; members = @('static int elevatorTravelDistance;', 'static boolean elevatorIgnoreBlocks;', 'static int elevatorMaxBlockPassCount;') },
        @{ jar = $elevatorNativeJar; type = 'openblocks.common.ElevatorBlockRules'; members = @('static final openblocks.common.ElevatorBlockRules instance;', 'openblocks.common.ElevatorBlockRules$Action getActionForBlock(net.minecraft.block.Block);') }
        @{ jar = $movementNativeJar; type = 'openmods.movement.PlayerMovementManager'; members = @('static boolean isCallbackInjected();') }
        @{ jar = $controllingNativeJar; type = 'com.blamejared.controlling.keybinding.ComboKeyBinding'; members = @('com.blamejared.controlling.keybinding.KeyModifier controlling$getKeyModifier();') }
        @{ jar = $controllingNativeJar; type = 'com.blamejared.controlling.keybinding.KeyModifier'; members = @('static boolean isKeyCodeModifier(int);') }
    )
}
$signatureText = [System.Collections.Generic.List[string]]::new()
$memberCount = 0
foreach ($check in $checks) {
    $signature = (& javap -p -classpath $check.jar $check.type 2>&1 | Out-String)
    if ($LASTEXITCODE -ne 0) { throw "Unable to inspect $($check.type): $signature" }
    $signatureText.Add($signature)
    foreach ($member in $check.members) {
        if (-not $signature.Contains($member)) { throw "API mismatch: $($check.type) -> $member" }
        $memberCount++
    }
}
$artifact = Join-Path $PSScriptRoot 'build\libs\better-auto-steve-0.1.3.jar'
if (-not (Test-Path -LiteralPath $artifact)) { throw 'Build the project before verifying its jar.' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($artifact)
$classCount = 0
try {
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -like '*.class') {
            if (-not $entry.FullName.StartsWith('org/betterautosteve/')) { throw "Unexpected bundled class: $($entry.FullName)" }
            $stream = $entry.Open()
            try {
                $header = [byte[]]::new(8)
                if ($stream.Read($header, 0, 8) -ne 8) { throw 'Truncated class.' }
                $major = [int]$header[6] * 256 + [int]$header[7]
                if ($major -ne 52) { throw "Expected Java 8 bytecode, got $major for $($entry.FullName)" }
                $classCount++
            } finally { $stream.Dispose() }
        }
        if ($entry.FullName -match '(?i)(mixins.*\.json|META-INF/services/cpw\.mods\.fml\.relauncher\.IFMLLoadingPlugin)') {
            throw 'Unexpected coremod or mixin entry.'
        }
    }
    if ($classCount -eq 0 -or $null -eq $archive.GetEntry('mcmod.info')) { throw 'Mod metadata or classes missing.' }
} finally { $archive.Dispose() }
$profile = [ordered]@{
    scope = 'Installed binary API shape and packaged bytecode only'
    minecraft = '1.7.10'
    targetPack = 'GTNH 2.9.1'
    nei = '2.8.175-GTNH'
    checkedMembers = $memberCount
    packagedClasses = $classCount
    bytecodeMajor = 52
    embeddedDependencies = $false
    gameRuntimeValidated = $false
    forgeSha256 = (Get-FileHash -LiteralPath $forgeJar -Algorithm SHA256).Hash
    neiSha256 = (Get-FileHash -LiteralPath $neiJar -Algorithm SHA256).Hash
    outputSha256 = (Get-FileHash -LiteralPath $artifact -Algorithm SHA256).Hash
}
$signatureText | Set-Content -LiteralPath (Join-Path $reportDirectory 'installed-api-signatures.txt') -Encoding utf8
$profile | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $reportDirectory 'compatibility-profile.json') -Encoding utf8
$profile | ConvertTo-Json
