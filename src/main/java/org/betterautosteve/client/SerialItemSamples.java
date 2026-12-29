package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 样本页只读主背包和 NEI 目录；拖动状态仅存在此页。 */
final class SerialItemSamples {
    static final int CANDIDATE_COLUMNS=2,CANDIDATE_ROWS=2;
    static final int VISIBLE_CANDIDATES=CANDIDATE_COLUMNS*CANDIDATE_ROWS;
    NativeOutputItemPicker catalog;
    final boolean fluid;
    private Set<SerialRouteGraph.Candidate> collection;
    private Set<SerialRouteGraph.Candidate> fluids;
    final java.util.List<SerialRouteGraph.Candidate> candidates;
    private int candidateRow;
    private double candidateThumbOffset=-1;
    private boolean registeredCatalog;
    private String pendingQuery="";
    private boolean allResources;
    private boolean backpackOpen;
    private boolean searchFocused=true;
    private String filteredQuery="";
    private java.util.List<SerialRouteGraph.Candidate> filteredCandidates;
    private int scannedCandidates,draggedCell=-1;
    private String selectedSource="";
    private SerialRouteGraph.Candidate selectedCandidate;
    private Object selectedStack;
    private final ConfigurationClient.NativeUi ui;
    private final Object player;
    private final String playerId;
    private String selected, dragging;
    private final String originalSelection;
    private String originalAmount="";
    private Object draggedStack;
    private String contextTitle="";
    private String catalogFailure="",failedQuery="";
    private String error="";
    private final Map<String,Object> tooltipSamples=new LinkedHashMap<>();

    SerialItemSamples(ConfigurationClient.NativeUi ui, String playerId, String selected,boolean fluid,
            java.util.List<SerialRouteGraph.Candidate> candidates) throws ReflectiveOperationException {
        this.fluid=fluid;this.candidates=candidates;
        this.ui = ui;
        this.playerId = UUID.fromString(playerId).toString();
        player = currentPlayer();
        if (player == null || !this.playerId.equals(String.valueOf(ConfigurationClient.NativeUi.method(player.getClass(),
                new Class<?>[0], "getUniqueID", "func_110124_au").invoke(player)))) {
            throw new IllegalStateException("玩家背包身份已变化");
        }
        this.selected = selected;originalSelection=selected;
        registeredCatalog=fluid;
    }

    // 候选对象来自当前配方，搜索、滚动只改变视图，选择顺序独立保存。
    void preselect(List<SerialRouteGraph.Candidate> fluidOutputs,SerialRoute.CollectionOutput draft){
        collection=new LinkedHashSet<>();
        fluids=new LinkedHashSet<>(fluidOutputs);
        for(SerialRoute.Resource resource:draft.resources){
            SerialRouteGraph.Candidate match=null;
            for(SerialRouteGraph.Candidate candidate:candidates){
                if(isFluid(candidate)==resource.fluid&&candidate.identity.equals(resource.identity)){match=candidate;break;}
            }
            if(match==null){throw new IllegalArgumentException("请先移除不属于当前配方的旧资源："+resource.identity);}
            collection.add(match);
            preview(match);
        }
    }
    boolean multi(){return collection!=null;}
    boolean isFluid(SerialRouteGraph.Candidate value){return multi()?fluids.contains(value):fluid;}
    boolean chosen(SerialRouteGraph.Candidate value){return multi()?collection.contains(value):selectedCandidate==value;}
    int count(){return collection.size();}
    void toggle(SerialRouteGraph.Candidate value,boolean removeOnly){
        if(collection.remove(value)){
            preview(collection.isEmpty()?null:collection.iterator().next());
        }else if(!removeOnly){
            if(count()>=32){error("最多选择 32 种资源");return;}
            collection.add(value);preview(value);
        }
    }
    private void preview(SerialRouteGraph.Candidate value){
        selectedCandidate=value;selected=value==null?null:value.identity;
    }
    SerialRoute.Node apply(SerialRoute.Node draft,int recipeId){
        List<SerialRoute.Resource> rows=new ArrayList<>();
        for(SerialRouteGraph.Candidate value:collection){
            if(value.recipeId!=recipeId||!candidates.contains(value)){throw new IllegalArgumentException("请重新选择当前配方资源");}
            rows.add(new SerialRoute.Resource(isFluid(value),value.identity,value.amount));
        }
        // 旧版允许先点方块、后选流体。未关联任何流体的旧端口不能代替本次原生选格。
        boolean firstFluid=draft.collection.resources.stream().noneMatch(row->row.fluid)&&rows.stream().anyMatch(row->row.fluid);
        return SerialRoute.Node.collection(draft.id,new SerialRoute.CollectionOutput(rows,draft.collection.itemSlots,
                firstFluid?java.util.Collections.emptyList():draft.collection.fluidPorts));
    }
    private Object currentPlayer() throws ReflectiveOperationException {
        return NativeContainerConfigurationClient.field(ui.minecraft, "thePlayer", "field_71439_g");
    }

    Object backpack(int cell) throws ReflectiveOperationException {
        if (currentPlayer() != player || cell < 0 || cell >= 36) { return null; }
        Object inventory = NativeContainerConfigurationClient.field(player, "inventory", "field_71071_by");
        Object items = NativeContainerConfigurationClient.field(inventory, "mainInventory", "field_70462_a");
        if (items == null || Array.getLength(items) < 36) { throw new IllegalStateException("主背包布局不可用"); }
        int index = cell < 27 ? cell + 9 : cell - 27;
        return Array.get(items, index);
    }

    void pickBackpack(int cell) throws ReflectiveOperationException {
        Object stack = backpack(cell);
        if (stack == null) { return; }
        selectStack(stack);
    }

    void beginDrag(int cell) throws ReflectiveOperationException {
        NativeOutputItemPicker.Entry row = catalogRow(cell);
        if (row == null) { return; }
        dragging=fluid?(registeredCatalog?(String)row.stack:NeiPlanAdapter.configurationFluidSample(row.stack)):catalog.choose(cell);
        draggedStack=dragging==null?null:row.stack;
        draggedCell=dragging==null?-1:cell;
    }

    void release(boolean overSample) {
        if (overSample && dragging != null) {
            if(fluid){tooltipSamples.remove("fluid:"+dragging);}
            selected=dragging;selectedCandidate=null;selectedStack=registeredCatalog?null:draggedStack;
            selectedSource=registeredCatalog?"注册流体":"NEI 目录";
        }
        dragging = null;
        draggedStack = null;
        draggedCell=-1;
    }
    int draggedCell(){return draggedCell;}

    private void selectStack(Object stack)throws ReflectiveOperationException {
        if(stack==null){return;}
        Object copy=NeiPlanAdapter.copySingleStack(stack);
        String identity=fluid?NeiPlanAdapter.configurationFluidSample(copy):(String)new PlayerInventoryReader().captureStack(copy).get("identity");
        if(identity!=null){tooltipSamples.remove((fluid?"fluid:":"item:")+identity);selected=identity;selectedStack=copy;selectedCandidate=null;selectedSource="背包取样";}
    }
    void candidate(int cell){
        SerialRouteGraph.Candidate value=candidateAt(cell);
        if(value==null){return;}
        selected=value.identity;selectedCandidate=value;selectedStack=null;selectedSource="";
    }
    SerialRouteGraph.Candidate candidateAt(int cell){
        int index=candidateRow*CANDIDATE_COLUMNS+cell;
        java.util.List<SerialRouteGraph.Candidate> visible=filteredCandidates==null?candidates:filteredCandidates;
        return cell<0||cell>=VISIBLE_CANDIDATES||index>=visible.size()?null:visible.get(index);
    }
    int lastCandidateRow(){return Math.max(0,candidateRows()-CANDIDATE_ROWS);}
    private int candidateRows(){
        int size=filteredCandidates==null?candidates.size():filteredCandidates.size();
        return (size+CANDIDATE_COLUMNS-1)/CANDIDATE_COLUMNS;
    }
    void scrollCandidates(int delta){candidateRow=Math.max(0,Math.min(lastCandidateRow(),candidateRow+delta));}
    ConfigurationGraphLayout.Rect candidateThumb(Layout layout){
        ConfigurationGraphLayout.Rect track=layout.candidateTrack();
        int last=lastCandidateRow();
        if(last==0){return track;}
        double height=Math.max(8*layout.unit,track.height*CANDIDATE_ROWS/candidateRows());
        return new ConfigurationGraphLayout.Rect(track.x,track.y+(track.height-height)*candidateRow/last,track.width,height);
    }
    void startCandidateScroll(Layout layout,double y){
        ConfigurationGraphLayout.Rect thumb=candidateThumb(layout);
        candidateThumbOffset=y>=thumb.y&&y<thumb.y+thumb.height?y-thumb.y:thumb.height/2;
        dragCandidateScroll(layout,y);
    }
    void dragCandidateScroll(Layout layout,double y){
        ConfigurationGraphLayout.Rect track=layout.candidateTrack();
        double travel=track.height-candidateThumb(layout).height;
        if(travel>0){
            int row=(int)Math.round((y-track.y-candidateThumbOffset)*lastCandidateRow()/travel);
            scrollCandidates(row-candidateRow);
        }
    }
    boolean draggingCandidateScroll(){return candidateThumbOffset>=0;}
    void stopCandidateScroll(){candidateThumbOffset=-1;}
    void contextTitle(String title){contextTitle=title==null?"":title;}
    String contextTitle(){return contextTitle.isEmpty()?(fluid?"流体样本":"物品样本"):contextTitle;}
    void amountPreview(String value){originalAmount=value==null?"":value;}
    String selectionDescription(){
        if(selected==null){return "先选择资源";}
        if(selectedCandidate!=null){return "配方单次 ×"+selectedCandidate.amount+(isFluid(selectedCandidate)?" mB":" 件");}
        if(selected.equals(originalSelection)&&originalAmount.isEmpty()){return "按配方自动分配";}
        if(selected.equals(originalSelection)){return "当前 ×"+originalAmount+(fluid?" mB":" 件");}
        return "默认 ×1"+(fluid?" mB":" 件");
    }
    String selectionSource(){
        if(selectedCandidate!=null){return "配方 "+(selectedCandidate.recipeId+1)+" · "+ConfigurationClient.resourceDisplay(selectedCandidate.recipeOutput).name;}
        return selected==null?"":selectedSource.isEmpty()?"当前节点":selectedSource;
    }
    boolean backpackOpen(){return backpackOpen;}
    void toggleBackpack(){backpackOpen=!backpackOpen;release(false);stopCandidateScroll();}
    boolean searchFocused(){return searchFocused;}
    void focusSearch(boolean value){searchFocused=value;}
    void scanCandidates(){
        String query=query().trim().toLowerCase(java.util.Locale.ROOT);
        if(!query.equals(filteredQuery)){
            filteredQuery=query;scannedCandidates=0;candidateRow=0;
            filteredCandidates=query.isEmpty()?null:new java.util.ArrayList<>();
        }
        if(filteredCandidates==null){return;}
        long start=System.nanoTime();
        for(int scanned=0;scannedCandidates<candidates.size()&&scanned<64&&(scanned==0||System.nanoTime()-start<2000000L);scanned++){
            SerialRouteGraph.Candidate candidate=candidates.get(scannedCandidates++);
            String searchText=ConfigurationClient.resourceDisplay(candidate.identity).name+" "+candidate.identity+" "+candidate.description(isFluid(candidate));
            if(searchText.toLowerCase(java.util.Locale.ROOT).contains(query)){filteredCandidates.add(candidate);}
        }
    }
    void searchKey(int key,char character){
        if(!searchFocused){return;}
        String previous=query();
        if(catalog==null){pendingQuery=NativeOutputItemPicker.editQuery(previous,key,character);}
        else{catalog.key(key,character);}
        if(!previous.equals(query())){
            release(false);stopCandidateScroll();
            if(!allResources){scanCandidates();}
        }
    }
    boolean candidateSearchPending(){return filteredCandidates!=null&&scannedCandidates<candidates.size();}
    SerialRouteGraph.Candidate selectedCandidate(){return selectedCandidate;}
    Object selectedStack(){return fluid?null:selectedStack;}
    String query(){return catalog==null?pendingQuery:catalog.query();}
    Object tooltipSample(Object tree,String identity){
        return tooltipSample(tree,identity,fluid);
    }
    Object tooltipSample(Object tree,String identity,boolean fluid){
        if(!fluid&&identity.equals(selected)&&selectedStack!=null){return selectedStack;}
        String key=(fluid?"fluid:":"item:")+identity;
        if(tooltipSamples.containsKey(key)){return tooltipSamples.get(key);}
        Object stack=null;
        try{
            if(fluid){
                if(identity.equals(selected)&&selectedStack!=null&&identity.equals(NeiPlanAdapter.configurationFluidSample(selectedStack))){
                    // NEI 显示物会丢掉部分流体标签；优先使用已核对过的真实载体或显示样本。
                    stack=NeiPlanAdapter.copySingleStack(selectedStack);
                }
                if(stack==null){stack=NeiSupplyCatalog.sample(tree,identity);}
                if(stack==null&&identity.endsWith(":null")){stack=GameDisplayNames.fluid(identity).stack;}
            }else{stack=NeiPlanAdapter.configurationSample(tree,identity);}
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            // 无法核对完整样本时，使用名称提示，避免伪造物品标签或模组说明。
        }
        if(tooltipSamples.size()>=64){tooltipSamples.remove(tooltipSamples.keySet().iterator().next());}
        tooltipSamples.put(key,stack);return stack;
    }
    boolean registeredCatalog(){return registeredCatalog;}
    boolean allResources(){return allResources;}
    void showAllResources(boolean value){allResources=value;release(false);stopCandidateScroll();}
    void changeCatalogPage(int delta){
        if(catalog==null){return;}
        int before=catalog.page();
        catalog.page(before+delta);
        if(before!=catalog.page()){release(false);}
    }
    String error(){return error;}
    void error(String message){error=message;}
    void scanCatalog(){
        if(!catalogFailure.isEmpty()&&failedQuery.equals(query())){return;}
        catalogFailure="";
        if(catalog==null){retryCatalog();if(catalog==null){return;}}
        try{catalog.scan();}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){catalogFailed(error);}
    }
    NativeOutputItemPicker.Entry catalogRow(int cell){
        if(catalog==null||!catalogFailure.isEmpty()){return null;}
        try{return catalog.row(cell);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){catalogFailed(error);return null;}
    }
    String catalogFailure(){return catalogFailure;}
    private void catalogFailed(Throwable error){
        release(false);catalogFailure=error.getMessage()==null?"资源列表暂不可用":error.getMessage();failedQuery=query();
    }
    void retryCatalog(){
        String query=query();
        try{
            NativeOutputItemPicker next=registeredCatalog?SerialRouteGraph.registeredFluids():NativeOutputItemPicker.open();
            next.query(query);catalog=next;catalogFailure="";failedQuery="";
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){catalogFailed(error);}
    }
    void toggleCatalog()throws ReflectiveOperationException {
        if(!fluid){return;}
        boolean next=!registeredCatalog;
        NativeOutputItemPicker nextCatalog=next?SerialRouteGraph.registeredFluids():NativeOutputItemPicker.open();
        nextCatalog.query(query());
        registeredCatalog=next;catalog=nextCatalog;catalogFailure="";failedQuery="";
    }
    String selected() { return selected; }
    Object draggedStack() { return draggedStack; }

    static ConfigurationGraphLayout.Rect area(ConfigurationGraphLayout graph){
        return new ConfigurationGraphLayout.Rect(8,8,
                Math.max(0,graph.screenWidth-16),Math.max(0,graph.screenHeight-16));
    }

    static final class Layout {
        final double x, y, unit;
        final double width, height;
        final boolean available;
        Layout(ConfigurationGraphLayout.Rect area, int scale) {
            this(area,scale,false);
        }
        Layout(ConfigurationGraphLayout.Rect area,int scale,boolean backpackOpen) {
            // 窄窗保持原生字号，展开背包只增加弹窗正文高度。
            height=backpackOpen?224:152;
            available=area.width>=266&&area.height>=height;
            unit=available?Math.min(scale,Math.min(area.width/266,area.height/height)):0;
            width=available?Math.floor(Math.min(396,area.width/unit)):266;
            x=area.x+Math.floor((area.width-width*unit)/2);
            y=area.y+Math.floor((area.height-height*unit)/2);
        }
        ConfigurationGraphLayout.Rect rect(double left,double top,double w,double h){
            return new ConfigurationGraphLayout.Rect(x+left*unit,y+top*unit,w*unit,h*unit);
        }
        private double previewLeft(){return Math.floor(width*0.62);}
        ConfigurationGraphLayout.Rect panel(){return rect(0,0,width,height);}
        ConfigurationGraphLayout.Rect treeTab(){return rect(8,18,86,16);}
        ConfigurationGraphLayout.Rect allTab(){return rect(98,18,76,16);}
        ConfigurationGraphLayout.Rect search(){return rect(36,37,width-44,16);}
        ConfigurationGraphLayout.Rect preview(){return rect(previewLeft(),56,width-previewLeft()-8,56);}
        ConfigurationGraphLayout.Rect sample(){return rect(previewLeft()+5,60,18,18);}
        ConfigurationGraphLayout.Rect candidate(int cell){
            double span=Math.floor((previewLeft()-23)/CANDIDATE_COLUMNS);
            return rect(8+cell%CANDIDATE_COLUMNS*span,56+cell/CANDIDATE_COLUMNS*26,span-3,24);
        }
        ConfigurationGraphLayout.Rect candidateTrack(){return rect(previewLeft()-12,56,6,50);}
        boolean inCandidateArea(double x,double y){return rect(8,56,previewLeft()-14,50).contains(x,y);}
        ConfigurationGraphLayout.Rect toggleCatalog(){return rect(previewLeft(),113,width-previewLeft()-8,12);}
        ConfigurationGraphLayout.Rect retryCatalog(){return rect(92,104,previewLeft()-100,16);}
        ConfigurationGraphLayout.Rect error(){return rect(8,height-21,width-156,16);}
        ConfigurationGraphLayout.Rect selectedName(){return rect(previewLeft()+26,62,width-previewLeft()-40,12);}
        ConfigurationGraphLayout.Rect selectedDetail(){return rect(previewLeft()+5,96,width-previewLeft()-18,12);}
        ConfigurationGraphLayout.Rect backpackToggle(){return rect(8,113,80,14);}
        ConfigurationGraphLayout.Rect backpack(int cell){return rect(8+cell%9*18,128+cell/9*18,18,18);}
        ConfigurationGraphLayout.Rect catalog(int cell){
            double span=Math.floor((previewLeft()-14)/4);
            return rect(8+cell%4*span,56+cell/4*24,span-2,23);
        }
        ConfigurationGraphLayout.Rect catalogIcon(int cell){
            ConfigurationGraphLayout.Rect tile=catalog(cell);
            return new ConfigurationGraphLayout.Rect(tile.x+3*unit,tile.y+unit,12*unit,12*unit);
        }
        ConfigurationGraphLayout.Rect catalogName(int cell){
            ConfigurationGraphLayout.Rect tile=catalog(cell);
            return new ConfigurationGraphLayout.Rect(tile.x+3*unit,tile.y+14*unit,tile.width-6*unit,8*unit);
        }
        ConfigurationGraphLayout.Rect confirm(){return rect(width-86,height-22,78,18);}
        ConfigurationGraphLayout.Rect cancel(){return rect(width-142,height-22,52,18);}
        ConfigurationGraphLayout.Rect previous(){return rect(92,104,19,16);}
        ConfigurationGraphLayout.Rect next(){return rect(previewLeft()-25,104,19,16);}
    }
}
