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
    private boolean opened,dispatched,failed,closed;
    private long moved;
    private int wait,previousCircuit,nextCircuit;
    private Object widget;
    private RemoteGtCarrier carriers;
    private final Stack[] expectedGrid=new Stack[9];
    private List<Integer> sources;
    private final String[] materials=new String[9];
    private int nextCell;

    RemoteActions(RemoteWindow window){this.window=window;}
    boolean dispatched(){return dispatched;}

    Result poll(RemoteOp action)throws Exception {
        if(failed||op!=null&&action!=op){throw new IllegalStateException("联机动作已中断或被替换，禁止重发");}
        if(action.kind!=Kind.CRAFT&&action.kind!=Kind.CIRCUIT&&action.kind!=Kind.INSTALL&&action.kind!=Kind.RETURN){throw new IllegalStateException("普通物流必须由服务器核验并执行");}
        op=action;
        try{return advance();}
        catch(Exception|LinkageError error){failed=true;throw error;}
    }
    private Result advance()throws Exception {
        if(finished!=null){return close();}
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
        if(stage==Stage.CRAFTED){checkPickup(frame,checkedGrid(frame)[9]);}
        pending=queue.removeFirst();
        pending.check(frame,false);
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
        return new Result(bag,slots,fluids,contents,moved,reason);
    }
    private static void require(boolean ok,String message){
        if(!ok){throw new IllegalStateException(message);}
    }
    static boolean matches(Stack stack,String item,int count){
        return stack!=null&&stack.count==count&&(count==0||stack.item.equals(item));
    }
    static int room(Stack source,Stack destination){
        if(source.count==0||destination.count>0&&(!source.item.equals(destination.item)
                ||source.stackLimit!=destination.stackLimit)){return 0;}
        return Math.max(0,Math.min(source.stackLimit,destination.slotLimit)-destination.count);
    }
    private static Stack counted(Stack stack,int count,int limit){
        return new Stack(count==0?null:stack.item,count,stack.stackLimit,limit);
    }
    static boolean reserve(List<Stack> bag,Stack stack){
        int left=stack.count;
        for(int pass=0;pass<2&&left>0;pass++){
            for(int i=0;i<bag.size()&&left>0;i++){
                Stack entry=bag.get(i);
                if((pass==0)!=(entry.count>0)){continue;}
                int n=Math.min(left,room(stack,entry));
                if(n>0){bag.set(i,counted(stack,entry.count+n,entry.slotLimit));left-=n;}
            }
        }
        return left==0;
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
    private Cell destination(Frame frame,Stack stack,int minimum)throws Exception {
        Cell best=null;
        for(int pass=0;pass<2;pass++){
            for(int i=0;i<frame.bag.size();i++){
                Cell cell=frame.bag(i);
                if(cell==null||!cell.enabled||cell.phantom||(pass==0)!=(cell.stack.count>0)){continue;}
                int free=room(stack,cell.stack);
                if(free>=Math.max(minimum,stack.count)){return cell;}
                if(free>=minimum&&(best==null||free>room(stack,best.stack))){best=cell;}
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
            if(machine.stack.count>0&&!op.identity.equals(machine.stack.item)){return complete(frame,"已绑定输入槽被其它物品占用");}
        }else{
            if(!op.identity.equals(machine.stack.item)){return complete(frame,null);}
            source=machine;
            target=destination(frame,source.stack,1);
            if(target==null){return complete(frame,"背包没有可接收物品的空间");}
        }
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
            if(stack.count>0&&(!grid[i].canTake()||!reserve(copy,stack))){
                return complete(frame,"无法把九宫格原物全部退回背包，请先腾出空间");
            }
            expectedGrid[i]=stack;
        }
        stage=Stage.EMPTY_GRID;
        return emptyGrid(frame);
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
            Cell target=destination(frame,cell.stack,1);
            require(target!=null,"背包空间不足，无法取回合成格物品");
            int n=move(cell,target,cell.stack.count);
            expectedGrid[i]=counted(cell.stack,cell.stack.count-n,cell.stack.slotLimit);
            return null;
        }
        if(stage==Stage.RETURNS){moved=1;return complete(frame,null);}
        sources=WorkbenchTransaction.selectGrid(op.recipe.grid,op.recipe.candidates,frame.bag,Collections.nCopies(36,0));
        for(int i=0;i<9;i++){
            if(op.recipe.grid.get(i)==null){continue;}
            int source=sources.get(i);
            if(source<0){return complete(frame,"背包缺少合成第 "+(i+1)+" 格可用材料");}
            materials[i]=frame.bag.get(source).item;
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
    private void checkPickup(Frame frame,Cell result)throws Exception {
        Cell target=destination(frame,result.stack,result.stack.count);
        require(target!=null&&result.canTake()&&target.accepts(result.raw),"合成结果无可接收位置或不可取出");
        int tools=0;
        for(int i=0;i<materials.length;i++){
            if(materials[i]!=null&&op.recipe.reuses(i,materials[i])){tools++;}
        }
        require(returnSpace(frame.bag,target.index,tools,op.recipe.returnsPerRun),"背包没有接收合成返还物的空间");
    }
    // 工具耐久或容器 NBT 可能改变。结果落格之外，为无法证明可合堆的返还物留独立空位。
    static boolean returnSpace(List<Stack> bag,int target,int tools,Map<String,Long> returns){
        int free=0;
        for(int i=0;i<bag.size();i++){if(i!=target&&bag.get(i).count==0){free++;}}
        free-=tools;
        for(Map.Entry<String,Long> entry:returns.entrySet()){
            long count=entry.getValue();
            if(count<0){return false;}
            int limit=1;
            for(int i=0;i<bag.size()&&count>0;i++){
                Stack actual=bag.get(i);
                if(i==target||!entry.getKey().equals(actual.item)){continue;}
                limit=actual.stackLimit;
                count-=Math.min(count,Math.max(0,Math.min(limit,actual.slotLimit)-actual.count));
            }
            // 未知单格上限按一件预留，已有同一完整身份时使用实测堆叠上限。
            if(count>0){
                long needed=1+(count-1)/limit;
                if(needed>free){return false;}
                free-=(int)needed;
            }
        }
        return free>=0;
    }
    private Result crafted(Frame frame)throws Exception {
        Cell[] cells=RemoteGt.grid(frame);
        require(cells!=null&&matches(frame.cursor,op.recipe.output,(int)op.recipe.outputPerRun),"工作台没有返回预期产物");
        List<Stack> bag=new ArrayList<>(frame.bag);
        Cell target=destination(frame,frame.cursor,frame.cursor.count);
        require(target!=null,"背包没有接收合成产物的空间");
        bag.set(target.index,counted(frame.cursor,target.stack.count+frame.cursor.count,target.stack.slotLimit));
        for(int i=0;i<9;i++){
            Stack left=cells[i].stack;
            require(left.count==0||materials[i]!=null&&left.count==1
                    &&(op.recipe.reuses(i,materials[i])||op.recipe.returnsPerRun.containsKey(left.item)
                        ||nativeReturn(materials[i],left.item)),"合成第 "+(i+1)+" 格出现无法核实的返还物");
            require(reserve(bag,left),"背包没有接收合成返还物的空间");
            expectedGrid[i]=left;
        }
        queue.add(new Click(target,0,frame.cursor.item,target.stack.count,target.stack.count+frame.cursor.count,
                frame.cursor.count,0));
        stage=Stage.RETURNS;
        return null;
    }
    private boolean nativeReturn(String original,String actual)throws Exception {
        // 配方未声明的容器返还只能由本次原料的原生接口证明。
        return original.equals(actual)&&op.recipe.reusableInputs.contains(original);
    }
}



