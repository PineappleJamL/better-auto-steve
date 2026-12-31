package org.betterautosteve.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.client.RemoteOp.Result;
import org.betterautosteve.client.RemoteWindow.Cell;
import org.betterautosteve.client.RemoteWindow.Frame;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.RemoteGtCarrier;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.network.ServerCraft;
import org.betterautosteve.task.WorkbenchSpace;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 每个实例仅承接一条已到站动作。第一个点击发出前锁定，不对未知结果再次派发。 */
final class RemoteActions {
    private enum Stage { START, FINISH, CIRCUIT_WAIT, EMPTY_GRID, PLACE, CRAFTED, RETURNS }
    private final RemoteWindow window;
    private final ArrayDeque<Click> queue=new ArrayDeque<>();
    private Stage stage=Stage.START;
    private RemoteOp op;
    private Result finished;
    private Click pending;
    private Cell fromCell,toCell;
    private int moving;
    private boolean opened,dispatched,failed,closed;
    private long moved;
    private int wait,previousCircuit,nextCircuit;
    private Object widget;
    private RemoteGtCarrier carriers;
    private final Stack[] expectedGrid=new Stack[9];
    private List<Integer> sources;
    private final String[] materials=new String[9];
    private int nextCell;
    private Object outputSample;
    private List<Stack> beforePickup;
    private List<Stack> expectedAdditions;
    private Stack expectedOutput;
    private RemoteProtocolClient.Query crafting;
    private boolean useWindow;

    RemoteActions(RemoteWindow window){this.window=window;}
    boolean dispatched(){return dispatched;}

    Result poll(RemoteOp action)throws Exception {
        if(failed||op!=null&&action!=op){throw new IllegalStateException("联机动作已中断或被替换，禁止重发");}
        if(action.kind!=Kind.CRAFT&&action.kind!=Kind.CIRCUIT&&action.kind!=Kind.INSTALL&&action.kind!=Kind.RETURN){throw new IllegalStateException("普通物流必须由服务器核验并执行");}
        op=action;
        try{return advance();}
        catch(Exception|LinkageError error){failed=true;throw error;}
    }
    // 只有尚未派发且整份请求无法编码时才允许走原生窗口。超时或服务器拒绝均不得重派。
    private Result backgroundCraft()throws Exception {
        if(crafting==null){
            ServerCraft request=new ServerCraft(op.item,op.recipe.recipeKey,op.craft.grid,op.recipe.output,
                    op.recipe.outputPerRun,op.recipe.returnsPerRun);
            if(!RemoteProtocol.fits(request)){useWindow=true;return null;}
            require(RemoteProtocolClient.ready(),"工作台会话不可用");
            if(op.craft.runs>1&&op.craft.grid.stream().anyMatch(item->item!=null&&WorkbenchTransaction.toolCandidateKey(item)!=null)){
                List<Stack> bag=window.bag();
                List<Integer> slots=op.craft.sources(bag);
                for(int i=0;i<9;i++){
                    if(op.craft.grid.get(i)!=null&&slots.get(i)<0){
                        require(++wait<=100,"背包尚未同步本次合成的工具或材料");
                        return null;
                    }
                }
                require(toolsReady(bag,slots,window.rawBag()),"工作台工具本次会损坏，剩余合成缺少可用材料或备用工具");
            }
            dispatched=true;
            crafting=RemoteProtocolClient.craft(request);
            return null;
        }
        RemoteProtocol.Snapshot reply=crafting.poll();
        if(reply==null){return null;}
        if(reply.status==RemoteProtocol.NO_SPACE){
            finished=RemoteMove.noSpace(reply,reply.rows);
            dispatched=false;
            return finished;
        }
        if(reply.status==RemoteProtocol.CRAFT_MISMATCH){
            finished=rejectedGrid(op,reply);
            dispatched=false;
            return finished;
        }
        if(reply.status==4&&reply.rows.isEmpty()&&reply.fluids.isEmpty()&&!reply.nativeCleanup){dispatched=false;}
        require(reply.status==1,reply.reason);
        require(reply.fluids.isEmpty()&&!reply.nativeCleanup,"工作台回执混入其它操作");
        Map<String,Contents> contents=new LinkedHashMap<>();
        finished=new Result(RemoteMove.bag(reply.rows,contents),Collections.emptyMap(),Collections.emptyMap(),contents,
                1,null,null,op.craft.grid);
        return finished;
    }
    static Result rejectedGrid(RemoteOp action,RemoteProtocol.Snapshot reply){
        require(action.kind==Kind.CRAFT&&action.craft!=null&&reply.status==RemoteProtocol.CRAFT_MISMATCH
                &&reply.fluids.isEmpty()&&!reply.nativeCleanup&&reply.reason!=null&&!reply.reason.isEmpty(),
                "工作台预演错配回执不完整");
        Map<String,Contents> contents=new LinkedHashMap<>();
        List<Stack> bag=RemoteMove.bag(reply.rows,contents);
        return action.craft.rejectedGrid(bag,contents);
    }
    private boolean toolsReady(List<Stack> bag,List<Integer> slots,List<Object> raw)throws ReflectiveOperationException {
        List<Stack> tools=new ArrayList<>();
        for(int i=0;i<9;i++){
            String item=op.craft.grid.get(i);
            if(item==null||WorkbenchTransaction.toolCandidateKey(item)==null){continue;}
            Stack returned=WorkbenchAdapter.previewReturn(raw.get(slots.get(i)));
            if(returned!=null){tools.add(returned);}
        }
        return op.craft.canFinishAfter(bag,slots,tools);
    }
    private Result advance()throws Exception {
        if(finished!=null){return close();}
        if(op.kind==Kind.CRAFT&&!useWindow){return backgroundCraft();}
        Frame frame;
        if(!opened){
            frame=window.open(op);
            if(frame==null){return null;}
            opened=true;
            require(frame.cursor.count==0,"请先放下光标上的物品");
        }else if(pending!=null){
            frame=window.pollClick();
            if(frame==null){return null;}
            pending.check(frame,true);
            pending=null;
        }else{frame=window.frame();}
        if(queue.isEmpty()){
            if(fromCell!=null){
                Cell from=frame.slot(fromCell.windowSlot),to=frame.slot(toCell.windowSlot);
                usable(from);usable(to);
                require(movedExactly(fromCell.stack,toCell.stack,moving,from.stack,to.stack),"原生搬运后来源或目标数量变化");
                fromCell=toCell=null;
            }
            switch(stage){
                case START:
                    if(op.kind==Kind.CIRCUIT){return circuit(frame);}
                    if(op.kind==Kind.CRAFT){return prepareCraft(frame);}
                    return item(frame);
                case FINISH:return complete(frame,null);
                case CIRCUIT_WAIT:return circuit(frame);
                case EMPTY_GRID:case RETURNS:return emptyGrid(frame);
                case PLACE:return place(frame);
                case CRAFTED:return crafted(frame);
                default:throw new IllegalStateException("未知的原生窗口动作");
            }
        }
        // 结果是上一刻排队的。相同产物也可能由另一份九宫格产生，点击前必须重新核对。
        if(stage==Stage.CRAFTED){checkPickup(frame,checkedGrid(frame));}
        pending=queue.removeFirst();
        pending.check(frame,false);
        if(fromCell!=null&&pending.cursor==0){
            Cell from=frame.slot(fromCell.windowSlot),to=frame.slot(toCell.windowSlot);
            usable(from);usable(to);
            require(from.stack.sameValue(fromCell.stack)&&to.stack.sameValue(toCell.stack)&&to.accepts(from.raw),
                    "原生搬运前来源、目标或放入许可变化");
        }
        dispatched=true;
        window.click(pending.slot,pending.button);
        return null;
    }
    private Result close()throws Exception {
        if(opened&&!closed){closed=window.close();if(!closed){return null;}}
        return finished;
    }
    private Result complete(Frame frame,String reason)throws Exception {
        require(frame.cursor.count==0,"操作结束时光标仍有物品");
        if(reason!=null&&dispatched){throw new IllegalStateException(reason);}
        finished=snapshot(frame,reason);
        return close();
    }
    // 窗口只在首次点击之前报告容量不足。关闭后仍由调度重新读取服务端背包。
    private Result needSpace(Frame frame)throws Exception {
        require(!dispatched&&stage==Stage.START&&pending==null&&queue.isEmpty()&&moved==0&&frame.cursor.count==0,
                "原生窗口已尝试操作，禁止重发");
        Result observed=snapshot(frame,null);
        finished=Result.noSpace(observed.bag,observed.contents);
        return close();
    }
    private RemoteGtCarrier carriers()throws Exception {
        if(carriers==null){carriers=new RemoteGtCarrier();}
        return carriers;
    }
    private void content(Map<String,Contents> contents,Stack stack,Object raw)throws Exception {
        if(stack.count==0||contents.containsKey(stack.item)){return;}
        Contents liquid=carriers().contents(raw);
        if(liquid!=null){liquid.record(contents,stack.item);}
    }
    private Result snapshot(Frame frame,String reason)throws Exception {
        Map<Integer,Stack> slots=new LinkedHashMap<>();
        Map<String,Long> fluids=new LinkedHashMap<>();
        Map<String,Contents> contents=new LinkedHashMap<>();
        List<Stack> bag=frame.bag;
        List<Object> raw=window.rawBag();
        require(bag.size()==36&&raw.size()==36,"未同步完整主背包");
        for(int n=0;n<36;n++){content(contents,bag.get(n),raw.get(n));}
        if(op.kind==Kind.INSTALL||op.kind==Kind.RETURN){
            for(Cell cell:frame.cells){
                if(cell.player||cell.phantom||!cell.enabled||cell.index<0||frame.machine(cell.index)!=cell){continue;}
                slots.put(cell.index,cell.stack);
                content(contents,cell.stack,cell.raw);
            }
        }
        return new Result(bag,slots,fluids,contents,moved,reason,null,
                op.kind==Kind.CRAFT?java.util.Arrays.asList(materials):Collections.emptyList());
    }
    private static void require(boolean ok,String message){
        if(!ok){throw new IllegalStateException(message);}
    }
    static boolean matches(Stack stack,String item,int count){
        return stack!=null&&stack.count==count&&(count==0||stack.item.equals(item));
    }
    static int room(Stack source,Stack destination){
        return WorkbenchSpace.room(source,destination);
    }
    private static Stack counted(Stack stack,int count,int limit){
        return new Stack(count==0?null:stack.item,count,stack.stackLimit,limit);
    }
    static boolean reserve(List<Stack> bag,Stack stack){
        return WorkbenchSpace.reserve(bag,stack);
    }

    /** 每次服务器确认后同时复核实际槽和光标。合成结果点击会重算结果槽，由九宫格和产物单独核实。 */
    private static final class Click {
        final int slot,button,prior,after,cursor,remaining;
        final String identity;
        final Object nativeSlot;
        Click(Cell cell,int button,String identity,int prior,int after,int cursor,int remaining){
            slot=cell.windowSlot;nativeSlot=cell.slot;this.button=button;this.identity=identity;
            this.prior=prior;this.after=after;this.cursor=cursor;this.remaining=remaining;
        }
        void check(Frame frame,boolean done)throws Exception {
            Cell cell=frame.slot(slot);
            int amount=done?after:prior;
            require(cell!=null&&cell.enabled&&cell.slot==nativeSlot&&(amount<0||matches(cell.stack,identity,amount))
                    &&matches(frame.cursor,identity,done?remaining:cursor),"窗口槽 "+slot+" 或光标的物品或数量变化");
            if(!done&&cursor==0){require(cell.canTake(),"窗口槽 "+slot+" 不允许取出");}
        }
    }
    private static void usable(Cell cell){
        require(cell!=null&&cell.enabled&&!cell.phantom,"服务器未开放指定实体槽");
    }
    static boolean movedExactly(Stack from,Stack to,int amount,Stack left,Stack received){
        return NativeCatalystSlot.canMove(from,to,from.item,amount)
                &&left.slotLimit==from.slotLimit&&received.slotLimit==to.slotLimit
                &&(left.count==0||left.stackLimit==from.stackLimit)&&received.stackLimit==from.stackLimit
                &&matches(left,from.item,from.count-amount)&&matches(received,from.item,to.count+amount);
    }
    private Cell destination(Frame frame,Cell source,int minimum)throws Exception {
        Stack stack=source.stack;
        Cell best=null;
        for(int pass=0;pass<2;pass++){
            for(int i=0;i<frame.bag.size();i++){
                Cell cell=frame.bag(i);
                if(cell==null||!cell.enabled||cell.phantom||(pass==0)!=(cell.stack.count>0)){continue;}
                int free=room(stack,cell.stack);
                if(free<minimum||!cell.accepts(source.raw)){continue;}
                if(free>=stack.count){return cell;}
                if(best==null||free>room(stack,best.stack)){best=cell;}
            }
        }
        return best;
    }
    private int move(Cell source,Cell target,long max)throws Exception {
        usable(source);usable(target);
        Stack from=source.stack,to=target.stack;
        require(source.canTake()&&target.accepts(source.raw),"原生窗口拒绝取出或放入指定槽");
        int n=(int)Math.min(max,Math.min(from.count,room(from,to)));
        require(n>0,"目标槽没有可用空间");
        int half=(from.count+1)/2;
        if(n<from.count&&n!=half&&!source.accepts(source.raw)){
            require(n>=half,"原生输出槽禁止放回余量，无法精确取出指定件数");
            n=half;
        }
        fromCell=source;toCell=target;moving=n;
        int picked=n<=half?half:from.count;
        queue.add(new Click(source,picked==from.count?0:1,from.item,from.count,from.count-picked,0,picked));
        if(picked==n){
            queue.add(new Click(target,0,from.item,to.count,to.count+n,picked,0));
        }else if(n<picked-n){
            for(int k=0;k<n;k++){queue.add(new Click(target,1,from.item,to.count+k,to.count+k+1,picked-k,picked-k-1));}
            queue.add(new Click(source,0,from.item,from.count-picked,from.count-n,picked-n,0));
        }else{
            for(int k=0;k<picked-n;k++){
                queue.add(new Click(source,1,from.item,from.count-picked+k,from.count-picked+k+1,picked-k,picked-k-1));
            }
            queue.add(new Click(target,0,from.item,to.count,to.count+n,n,0));
        }
        return n;
    }
    static boolean returnMatches(RemoteOp op,Stack stack){
        return op.identity.equals(stack.item)&&(op.inputCleanup?stack.count==op.amount:stack.count>=op.amount);
    }
    private Result item(Frame frame)throws Exception {
        Cell machine=frame.machine(op.item.slot);
        if(machine==null){return complete(frame,"服务器未提供已绑定槽 "+op.item.slot);}
        boolean input=op.kind==Kind.INSTALL;
        Cell source=null,target=machine;
        if(input){
            for(int i=0;i<36;i++){
                Cell cell=frame.bag(i);
                if(cell!=null&&op.identity.equals(cell.stack.item)&&cell.canTake()){source=cell;break;}
            }
            if(source==null){return complete(frame,"背包中缺少本次投入物");}
            if(!matches(machine.stack,op.identity,op.installed)){return complete(frame,"已绑定催化剂槽的物品或数量变化");}
            if(room(source.stack,machine.stack)<op.amount){return complete(frame,"催化剂槽容量不足");}
        }else{
            if(!returnMatches(op,machine.stack)){
                return complete(frame,"机器中的催化剂已变化");
            }
            source=machine;
            target=destination(frame,source,Math.toIntExact(op.amount));
            if(target==null){
                if(machine.canTake()&&frame.bag.stream().noneMatch(stack->room(machine.stack,stack)>=op.amount)){
                    return needSpace(frame);
                }
                return complete(frame,"背包没有可接收物品的空间");
            }
        }
        op.catalystBefore=new ArrayList<>(frame.bag);
        moved=move(source,target,op.amount);
        stage=Stage.FINISH;
        return null;
    }

    private Result circuit(Frame frame)throws Exception {
        require(op.amount>=0&&op.amount<=24&&frame.cursor.count==0,"编程电路编号或光标状态无效");
        Object current=RemoteGt.circuitWidget(frame);
        Integer value=RemoteGt.circuit(frame);
        if(value==null){return complete(frame,"无法核实 GT 虚拟电路控件");}
        if(stage==Stage.CIRCUIT_WAIT){
            require(widget==current,"虚拟电路控件已变化");
            if(value==previousCircuit){require(++wait<=200,"未收到虚拟电路设置回执");return null;}
            require(value==nextCircuit,"虚拟电路同步编号与预期不符");
        }
        if(value==(op.amount==0?-1:op.amount)){moved=1;return complete(frame,null);}
        int button=RemoteGt.direction(value,(int)op.amount);
        previousCircuit=value;nextCircuit=RemoteGt.nextCircuit(value,button);
        widget=current;wait=0;stage=Stage.CIRCUIT_WAIT;dispatched=true;
        RemoteGt.press(widget,button);
        return null;
    }
    private Result prepareCraft(Frame frame)throws Exception {
        Cell[] grid=RemoteGt.grid(frame);
        if(grid==null||op.recipe==null){return complete(frame,"无法核实工作台九宫格或结果槽");}
        List<Stack> copy=new ArrayList<>(frame.bag);
        for(int i=0;i<9;i++){
            Stack stack=grid[i].stack;
            if(stack.count>0&&!grid[i].canTake()){return complete(frame,"合成站拒绝取回第 "+(i+1)+" 格");}
            expectedGrid[i]=stack;
        }
        // 只在请求过长而必须使用窗口时预演。退回旧料不能为本批提供原本缺失的材料。
        List<Integer> slots=op.craft.sources(frame.bag);
        List<Stack> returns=new ArrayList<>();
        for(int i=0;i<9;i++){
            if(op.craft.grid.get(i)==null){continue;}
            int source=slots.get(i);
            if(source<0){return complete(frame,"背包缺少合成第 "+(i+1)+" 格可用材料");}
            Cell material=frame.bag(source);
            usable(material);
            require(material.canTake(),"背包材料槽拒绝取出");
            Stack returned=WorkbenchAdapter.previewReturn(material.raw);
            if(returned!=null){returns.add(returned);}
        }
        checkFixedReturns(returns,op.recipe.returnsPerRun);
        for(Stack stack:expectedGrid){if(!reserve(copy,stack)){return needSpace(frame);}}
        if(!windowSpace(copy,op.craft.sources(copy),op.recipe.output,Math.toIntExact(op.recipe.outputPerRun),returns)){
            return needSpace(frame);
        }
        stage=Stage.EMPTY_GRID;
        return emptyGrid(frame);
    }
    // 窗口先接收光标产物再退回格内物。没有同物堆时，按一份产物占一格预演，点击时复核真实堆叠上限。
    static boolean windowSpace(List<Stack> before,List<Integer> slots,String output,int count,List<Stack> returns){
        List<Stack> planned=WorkbenchSpace.afterInputs(before,slots);
        int limit=64;
        for(Stack stack:before){if(output.equals(stack.item)){limit=stack.stackLimit;break;}}
        for(Stack stack:returns){if(output.equals(stack.item)){limit=stack.stackLimit;break;}}
        require(count<=limit,"合成产物超过原生堆叠上限");
        return reserve(planned,new Stack(output,count,limit,64))&&returnSpace(planned,returns);
    }
    private Cell[] checkedGrid(Frame frame)throws Exception {
        Cell[] grid=RemoteGt.grid(frame);
        require(grid!=null&&frame.cursor.count==0,"合成窗口或光标状态已变化");
        for(int i=0;i<9;i++){
            Stack expected=expectedGrid[i];
            require(matches(grid[i].stack,expected.item,expected.count),"合成第 "+(i+1)+" 格发生变化");
        }
        return grid;
    }
    private Result emptyGrid(Frame frame)throws Exception {
        Cell[] cells=checkedGrid(frame);
        for(int i=0;i<9;i++){
            Cell cell=cells[i];
            if(cell.stack.count==0){continue;}
            Cell target=destination(frame,cell,1);
            require(target!=null,"背包空间不足，无法取回合成格物品");
            int n=move(cell,target,cell.stack.count);
            expectedGrid[i]=counted(cell.stack,cell.stack.count-n,cell.stack.slotLimit);
            return null;
        }
        if(stage==Stage.RETURNS){
            craftAdditions(beforePickup,frame.bag,Collections.emptyList(),expectedAdditions);
            moved=1;return complete(frame,null);
        }
        sources=op.craft.sources(frame.bag);
        for(int i=0;i<9;i++){
            if(op.recipe.grid.get(i)==null){continue;}
            int source=sources.get(i);
            if(source<0){return complete(frame,"背包缺少合成第 "+(i+1)+" 格可用材料");}
            materials[i]=frame.bag.get(source).item;
        }
        if(op.craft.runs>1){
            for(int i=0;i<9;i++){
                if(materials[i]!=null&&WorkbenchTransaction.toolCandidateKey(materials[i])!=null){usable(frame.bag(sources.get(i)));}
            }
            if(!toolsReady(frame.bag,sources,window.rawBag())){
                return complete(frame,"工作台工具本次会损坏，剩余合成缺少可用材料或备用工具");
            }
        }
        stage=Stage.PLACE;
        return place(frame);
    }
    private Result place(Frame frame)throws Exception {
        Cell[] cells=checkedGrid(frame);
        while(nextCell<9){
            int i=nextCell++;
            if(materials[i]==null){continue;}
            Cell from=frame.bag(sources.get(i));
            require(from!=null&&materials[i].equals(from.stack.item),"合成前背包材料已变化");
            move(from,cells[i],1);
            expectedGrid[i]=counted(from.stack,1,cells[i].stack.slotLimit);
            return null;
        }
        Cell result=cells[9];
        if(!matches(result.stack,op.recipe.output,(int)op.recipe.outputPerRun)){
            require(++wait<=100,"工作台结果与已选 NEI 配方不符");return null;
        }
        queue.add(new Click(result,0,result.stack.item,result.stack.count,-1,0,result.stack.count));
        stage=Stage.CRAFTED;
        return null;
    }
    private void checkPickup(Frame frame,Cell[] grid)throws Exception {
        Cell result=grid[9];
        require(result.canTake(),"合成结果不可取出");
        outputSample=result.raw;
        beforePickup=frame.bag;
        List<Stack> planned=outputSlots(frame,result.stack,false);
        expectedOutput=result.stack;
        expectedAdditions=previewReturns(grid);
        checkFixedReturns(expectedAdditions,op.recipe.returnsPerRun);
        require(returnSpace(planned,expectedAdditions),"背包没有接收合成返还物的空间");
    }
    // 复用退格容量计算，先合并再占空位。背包中多个半满堆可以共同接收一份产物。
    private List<Stack> outputSlots(Frame frame,Stack output,boolean commit)throws Exception {
        List<Stack> planned=new ArrayList<>(frame.bag);
        require(reserve(planned,output),"背包没有接收合成产物的空间");
        int left=output.count;
        for(int pass=0;pass<2;pass++){
            for(int i=0;i<planned.size();i++){
                Stack prior=frame.bag.get(i);
                if((pass==0)!=(prior.count>0)){continue;}
                int amount=planned.get(i).count-prior.count;
                if(amount==0){continue;}
                Cell cell=frame.bag(i);
                require(cell!=null&&cell.accepts(outputSample),"背包槽不允许接收合成产物");
                if(commit){queue.add(new Click(cell,0,output.item,prior.count,prior.count+amount,left,left-amount));}
                left-=amount;
            }
        }
        require(left==0,"合成产物数量未完整分配");
        return planned;
    }
    private static List<Stack> previewReturns(Cell[] grid)throws ReflectiveOperationException {
        List<Stack> returns=new ArrayList<>();
        for(int i=0;i<9;i++){
            if(grid[i].stack.count==0){continue;}
            Stack returned=WorkbenchAdapter.previewReturn(grid[i].raw);
            if(returned!=null){returns.add(returned);}
        }
        return returns;
    }
    // 按实际原料预览容器和工具。电动工具的两种损耗结果均必须放得下。
    static boolean returnSpace(List<Stack> bag,List<Stack> returns){
        return WorkbenchSpace.fits(bag,returns,null);
    }
    static void checkFixedReturns(List<Stack> returns,Map<String,Long> required){
        required.forEach((id,count)->{
            require(SerialRouteWorldPort.guaranteedReturn(returns,id)>=count,"合成固定返还物数量不足");
        });
    }
    // 原生取出可能直接把返还物放入背包，也可能留在格内。只冻结已核实的实际分支，收齐后再核一次。
    static List<Stack> craftAdditions(List<Stack> before,List<Stack> after,List<Stack> grid,List<Stack> expected){
        List<Stack> actual=new ArrayList<>();
        require(before.size()==after.size(),"合成期间背包布局变化");
        for(int i=0;i<before.size();i++){
            Stack old=before.get(i),now=after.get(i);
            require(old.slotLimit==now.slotLimit&&(old.count==0||old.item.equals(now.item)
                    &&old.stackLimit==now.stackLimit&&old.count<=now.count),"合成期间背包原物变化");
            if(now.count>old.count){actual.add(counted(now,now.count-old.count,now.slotLimit));}
        }
        for(Stack left:grid){if(left.count>0){actual.add(left);}}
        Map<String,Long> added=new LinkedHashMap<>();
        Map<String,Integer> limits=new LinkedHashMap<>();
        for(Stack stack:expected){
            checkLimit(limits,stack);
            if(stack.alternativeReturn!=null){checkLimit(limits,stack.alternativeReturn);}
        }
        for(Stack stack:actual){
            require(limits.getOrDefault(stack.item,0)==stack.stackLimit,"合成产物或返还物身份或堆叠上限不符");
            added.merge(stack.item,(long)stack.count,Math::addExact);
        }
        require(WorkbenchTransaction.matchesReturns(expected,added),"合成产物或返还物数量不符");
        return actual;
    }
    private static void checkLimit(Map<String,Integer> limits,Stack stack){
        if(stack.count==0){return;}
        Integer prior=limits.put(stack.item,stack.stackLimit);
        require(prior==null||prior==stack.stackLimit,"同身份返还物堆叠上限不符");
    }
    private Result crafted(Frame frame)throws Exception {
        Cell[] cells=RemoteGt.grid(frame);
        require(cells!=null&&matches(frame.cursor,op.recipe.output,(int)op.recipe.outputPerRun)
                &&frame.cursor.stackLimit==expectedOutput.stackLimit,"工作台没有返回预期产物");
        List<Stack> bag=outputSlots(frame,frame.cursor,true);
        for(int i=0;i<9;i++){
            Stack left=cells[i].stack;
            require(left.count==0||materials[i]!=null,"合成第 "+(i+1)+" 格出现无法核实的返还物");
            require(reserve(bag,left),"背包没有接收合成返还物的空间");
            expectedGrid[i]=left;
        }
        expectedAdditions=craftAdditions(beforePickup,frame.bag,java.util.Arrays.asList(expectedGrid),expectedAdditions);
        expectedAdditions.add(frame.cursor);
        stage=Stage.RETURNS;
        return null;
    }
}
