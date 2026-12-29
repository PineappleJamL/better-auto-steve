package org.betterautosteve.client;

import org.betterautosteve.BetterAutoSteveMod;
import org.betterautosteve.snapshot.SnapshotFiles;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.Logger;

/** 隔离验收入口启用后，只读采集玩家打开的第 18 组树。 */
public final class OriginalTreeReview {
    private static final String TREE="codechicken.nei.bookmark.tree.GuiCraftingTree";
    private static final String ROOT_ITEM="IC2:itemPartCircuit";
    private static final int GROUP=18;
    private final ClientAccess client;
    private final Path directory;
    private final Path bookmarkFile;
    private final Logger log;
    private final String bookmarkSha256;
    private boolean submitted;

    public OriginalTreeReview(Path directory,Path bookmarkFile,Logger log,String bookmarkSha256)throws ReflectiveOperationException {
        client=new ClientAccess();this.directory=directory;this.bookmarkFile=bookmarkFile;this.log=log;this.bookmarkSha256=bookmarkSha256;
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event){
        if(submitted||event.phase!=TickEvent.Phase.END){return;}
        try{
            Object screen=client.currentScreen();
            if(!isOriginalTree(screen)||!client.isSingleplayer()||!hasExpectedRoot(screen)){return;}
            collect(screen);
            submitted=true;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){
            submitted=true;
            log.error("event=original_tree_review_failed",failure);
        }
    }

    private static boolean isOriginalTree(Object screen)throws ReflectiveOperationException {
        if(screen==null||!TREE.equals(screen.getClass().getName())){return false;}
        Class<?> type=screen.getClass();
        if(ConfigurationClient.NativeUi.field(type,"groupId").getInt(screen)!=GROUP){return false;}
        Object math=ConfigurationClient.NativeUi.field(type,"math").get(screen);
        return math!=null&&!((List<?>)ConfigurationClient.NativeUi.field(math.getClass(),"rootSlots").get(math)).isEmpty();
    }

    private static boolean hasExpectedRoot(Object screen)throws ReflectiveOperationException {
        Object math=ConfigurationClient.NativeUi.field(screen.getClass(),"math").get(screen);
        List<?> roots=(List<?>)ConfigurationClient.NativeUi.field(math.getClass(),"rootSlots").get(math);
        if(roots.size()!=1){return false;}
        Object root=roots.get(0);
        Object preferred=ConfigurationClient.NativeUi.field(root.getClass(),"prefItem").get(root);
        if(preferred==null){return false;}
        Object stack=ConfigurationClient.NativeUi.field(preferred.getClass(),"itemStack").get(preferred);
        Object recipe=ConfigurationClient.NativeUi.field(preferred.getClass(),"recipeId").get(preferred);
        return recipe!=null&&"gt.recipe.circuitassembler".equals(ConfigurationClient.NativeUi.field(recipe.getClass(),"handlerName").get(recipe))
                &&(ROOT_ITEM.length()+":"+ROOT_ITEM+":0:null").equals(NeiPlanAdapter.recipeItemIdentity(stack));
    }

    private void collect(Object screen)throws ReflectiveOperationException {
        Map<String,Object> report=new LinkedHashMap<>();
        report.put("kind","original-tree-configuration-review");report.put("schemaVersion",1);
        report.put("executable",false);report.put("groupId",GROUP);
        report.put("bookmarkSha256",bookmarkSha256);report.put("neiVersion",BetterAutoSteveMod.SUPPORTED_NEI);
        report.put("javaVersion",System.getProperty("java.version"));
        Map<String,Object> validation=new LinkedHashMap<>();
        report.put("validation",validation);
        Map<Integer,String> checked=new LinkedHashMap<>();
        Object math=ConfigurationClient.NativeUi.field(screen.getClass(),"math").get(screen);
        int nodeCount=((List<?>)ConfigurationClient.NativeUi.field(math.getClass(),"items").get(math)).size();
        if(nodeCount<1||nodeCount>512){throw new IllegalStateException("原树节点超出诊断范围");}
        String snapshotId="original-tree-review";
        try{
            NeiPlanAdapter.RouteSelections result=new NeiPlanAdapter(null,checked::put).captureConfigurationRoutes(screen,snapshotId);
            validation.put("passed",true);validation.put("plan",result.plan.toData());
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){
            validation.put("passed",false);validation.put("failure",message(failure));
            if(failure instanceof ReflectiveOperationException){
                String detail=new TreeCaptureDiagnostics().report("整树配置回归",true,GROUP,snapshotId,
                        (ReflectiveOperationException)failure,System.nanoTime());
                if(detail!=null){validation.put("detail",detail);}
            }
        }
        List<Map<String,Object>> nodes=new ArrayList<>(nodeCount);
        for(int index=0;index<nodeCount;index++){
            Map<String,Object> row=new LinkedHashMap<>();row.put("index",index);
            String status=checked.getOrDefault(index,"NOT_REACHED");
            row.put("status","CHECKING".equals(status)?"REJECTED":status);nodes.add(row);
        }
        validation.put("nodes",nodes);
        boolean recipeEvidenceComplete=false;
        // 正式配置首错之后仍采集其它配方，后续离线复验不需要逐个打开。
        try{
            Map<String,Object> evidence=OriginalTreeRecipeEvidence.capture(screen);
            report.put("evidence",evidence);
            recipeEvidenceComplete=hasAllRecipeEvidence(evidence.get("recipeEvidence"))&&hasAllStackEvidence(evidence.get("stackTable"));
        }
        catch(ReflectiveOperationException|RuntimeException|LinkageError failure){report.put("evidenceFailure",message(failure));}

        final boolean allRecipesCaptured=recipeEvidenceComplete;
        Thread writer=new Thread(()->{
            try{
                String actual=hashBookmark();
                report.put("observedBookmarkSha256",actual);
                report.put("captureComplete",allRecipesCaptured&&bookmarkSha256.equals(actual));
            }catch(Exception failure){report.put("captureComplete",false);report.put("bookmarkHashFailure",message(failure));}
            for(int attempt=0;attempt<2;attempt++){
                try{
                    Path saved=SnapshotFiles.write(directory,report,16*1024*1024);
                    log.info("event=original_tree_review_written file={} configurationPassed={} evidenceComplete={}",
                            saved,validation.get("passed"),report.get("captureComplete"));
                    return;
                }catch(Exception failure){
                    log.warn("event=original_tree_review_write_failed attempt={}",attempt+1,failure);
                }
            }
        },"betterautosteve-original-tree-review-writer");
        writer.setDaemon(true);writer.start();
    }

    private static boolean hasAllRecipeEvidence(Object value){
        if(!(value instanceof List<?>)||((List<?>)value).size()!=18){return false;}
        java.util.Set<Object> recipes=new java.util.HashSet<>();
        for(Object entry:(List<?>)value){
            if(!(entry instanceof Map<?,?>)){return false;}
            Map<?,?> row=(Map<?,?>)entry;
            if(!(row.get("recipeKey") instanceof String)||!recipes.add(row.get("recipeKey"))
                    ||!(row.get("reference") instanceof Map<?,?>)||row.containsKey("referenceError")||row.containsKey("error")){
                return false;
            }
            Object projections=row.get("sameProjection");
            if(!(projections instanceof List<?>)||((List<?>)projections).isEmpty()){return false;}
            boolean foundMatch=false;
            for(Object projection:(List<?>)projections){
                if(!(projection instanceof Map<?,?>)||!(((Map<?,?>)projection).get("matches") instanceof List<?>)){return false;}
                for(Object match:(List<?>)((Map<?,?>)projection).get("matches")){
                    if(!(match instanceof Map<?,?>)||((Map<?,?>)match).containsKey("error")){return false;}
                    foundMatch=true;
                }
            }
            if(!foundMatch){return false;}
        }
        return true;
    }

    private static boolean hasAllStackEvidence(Object value){
        if(!(value instanceof List<?>)||((List<?>)value).isEmpty()){return false;}
        for(Object entry:(List<?>)value){
            if(!(entry instanceof Map<?,?>)||((Map<?,?>)entry).containsKey("fluidDisplayError")){return false;}
        }
        return true;
    }

    private String hashBookmark()throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream input=Files.newInputStream(bookmarkFile)){
            byte[] buffer=new byte[8192];long total=0;
            for(int read;(read=input.read(buffer))!=-1;){
                if((total+=read)>16*1024*1024){throw new java.io.IOException("原书签超出诊断读取上限");}
                digest.update(buffer,0,read);
            }
        }
        StringBuilder hash=new StringBuilder(64);
        for(byte value:digest.digest()){
            hash.append("0123456789ABCDEF".charAt(value>>>4&15));
            hash.append("0123456789ABCDEF".charAt(value&15));
        }
        return hash.toString();
    }

    private static String message(Throwable failure){
        String message=failure.getClass().getSimpleName()+": "+String.valueOf(failure.getMessage());
        return message.length()>1800?message.substring(0,1800):message;
    }
}
