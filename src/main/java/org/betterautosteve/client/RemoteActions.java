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
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.RemoteGtCarrier;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 每个实例仅承接一条已到站动作。第一个点击发出前锁定，不对未知结果再次派发。 */
final class RemoteActions {
    private enum Stage { START, FINISH, CIRCUIT_WAIT, CARRIER, LIQUID_WAIT, EMPTY_GRID, PLACE, CRAFTED, RETURNS }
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
    private Tank before;
    private Stack filled,carrier;
    private final Stack[] expectedGrid=new Stack[9];
    private List<Integer> sources;
    private final String[] materials=new String[9];
    private int nextCell;

    RemoteActions(Object minecraft,RemoteWindow window){this.window=window;}
    boolean dispatched(){return dispatched;}

    Result poll(RemoteOp action)throws Exception {
        if(failed||op!=null&&action!=op){throw new IllegalStateException("联机动作已中断或被替换，禁止重发");}
        op=action;
        try{return advance();}
        catch(Exception|LinkageError error){failed=true;throw error;}
    }
    private Result advance()throws Exception {
        if(finished!=null){return close();}
        if(op.kind==Kind.BAG){
            finished=snapshot(null,null,null);
            return finished;
        }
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
                    if(op.kind==Kind.READ){return complete(frame,null);}
                    if(op.kind==Kind.CIRCUIT){return circuit(frame);}
                    if(op.kind==Kind.CRAFT){return prepareCraft(frame);}
                    if(op.fluid!=null){return liquid(frame);}
                    return item(frame);
                case FINISH:return complete(frame,null);
                case CIRCUIT_WAIT:return circuit(frame);
                case CARRIER:return pressLiquid(frame);
                case LIQUID_WAIT:return confirmLiquid(frame);
                case EMPTY_GRID:case RETURNS:return emptyGrid(frame);
                case PLACE:return place(frame);
                case CRAFTED:return crafted(frame);
                default:throw new IllegalStateException("未知的原生窗口动作");
            }
        }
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
        finished=snapshot(frame,before,reason);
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
    private Result snapshot(Frame frame,Tank tank,String reason)throws Exception {
        Map<Integer,Stack> slots=new LinkedHashMap<>();
        Map<String,Long> fluids=new LinkedHashMap<>();
        Map<String,Contents> contents=new LinkedHashMap<>();
        List<Stack> bag=frame==null?window.bag():frame.bag;
        List<Object> raw=window.rawBag();
        require(bag.size()==36&&raw.size()==36,"未同步完整主背包");
        for(int n=0;n<36;n++){content(contents,bag.get(n),raw.get(n));}
        if(frame!=null&&op.fluid!=null&&reason==null){
            if(op.kind==Kind.READ){
                boolean input=op.amount==1;
                RemoteGt.Liquid liquid=RemoteGt.liquid(frame,input);
                if(liquid==null||!liquid.allowed){reason="未同步可用的原生液格或方向未开放";}
                else{tank=liquid.snapshot(op.fluid,op.identity,input).tanks.get(0);}
            }
            if(tank!=null&&tank.amountMb>0){fluids.put(tank.identity,(long)tank.amountMb);}
        }else if(frame!=null&&op.item!=null&&op.kind!=Kind.CRAFT&&op.kind!=Kind.CIRCUIT){
            for(Cell cell:frame.cells){
                if(cell.player||cell.phantom||!cell.enabled||cell.index<0||frame.machine(cell.index)!=cell){continue;}
                if(cell.stack.count>0&&!cell.canTake()&&op.kind==Kind.READ){continue;}
                slots.put(cell.index,cell.stack);
                content(contents,cell.stack,cell.raw);
            }
        }
        return new Result(bag,slots,fluids,contents,moved,reason,tank);
    }
    private static void require(boolean ok,String message){
        if(!ok){throw new IllegalStateException(message);}
    }
    static boolean matches(Stack stack,String item,int count){
        return stack!=null&&stack.count==count&&(count==0||stack.item.equals(item));
    }
    static int room(Stack source,Stack destination){
        if(source.count==0||destination.count>0&&!source.item.equals(destination.item)){return 0;}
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
        boolean input=op.kind==Kind.FEED||op.kind==Kind.INSTALL;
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
    static boolean fluidAmount(int n,int available,long request){return n>0&&n<=available&&n<=request;}
    private Result liquid(Frame frame)throws Exception {
        boolean input=op.kind==Kind.FLUID_FEED;
        RemoteGt.Liquid liquid=RemoteGt.liquid(frame,input);
        if(liquid==null||!liquid.allowed){return complete(frame,"原生窗口未开放对应液格");}
        if(!liquid.modern){return complete(frame,"旧版液格采用本地预测，无法核实服务端装液回执");}
        before=liquid.snapshot(op.fluid,op.identity,input).tanks.get(0);
        if(!input&&!op.identity.equals(before.identity)){return complete(frame,null);}
        if(input&&before.amountMb>0&&!op.identity.equals(before.identity)){return complete(frame,"输入罐内已有其它流体");}
        int available=input?before.capacityMb-before.amountMb:before.amountMb;
        if(available==0){return complete(frame,input?"输入罐已满":null);}
        Cell source=null;
        boolean space=false;
        for(int i=0;i<36;i++){
            Cell cell=frame.bag(i);
            if(cell==null||cell.stack.count==0||!cell.canTake()){continue;}
            RemoteGtCarrier.Change change=carriers().exchange(cell.raw,liquid.sample,op.identity,input,(int)Math.min((long)available,op.amount));
            if(change==null||!fluidAmount(change.amount,available,op.amount)||change.amount<=moved){continue;}
            Stack result=RemoteWindow.describe(change.after,64);
            if(result.count!=1||result.item.equals(cell.stack.item)){continue;}
            if(cell.stack.count>1&&(destination(frame,result,1)==null||!cell.accepts(cell.raw))){space=true;continue;}
            source=cell;carrier=cell.stack;filled=result;moved=change.amount;
        }
        if(source==null){return complete(frame,space?"背包没有放置交换后容器的空间":"没有能按本次用量安全操作的流体容器");}
        // 先在背包里拆出恰好一件，禁止原生控件把多件的返还物塞入满背包。
        int count=carrier.count,half=(count+1)/2;
        queue.add(new Click(source,count==1?0:1,carrier.item,count,count-half,0,half));
        for(int k=0;k<half-1;k++){
            queue.add(new Click(source,1,carrier.item,count-half+k,count-half+k+1,half-k,half-k-1));
        }
        stage=Stage.CARRIER;widget=liquid.widget;
        return null;
    }
    private Result pressLiquid(Frame frame)throws Exception {
        boolean input=op.kind==Kind.FLUID_FEED;
        RemoteGt.Liquid liquid=RemoteGt.liquid(frame,input);
        require(liquid!=null&&liquid.widget==widget&&liquid.allowed&&matches(frame.cursor,carrier.item,1)
                &&destination(frame,filled,1)!=null,"液格、容器或背包余位发生变化");
        Tank current=liquid.snapshot(op.fluid,op.identity,input).tanks.get(0);
        require(current.capacityMb==before.capacityMb&&current.amountMb==before.amountMb
                &&java.util.Objects.equals(current.identity,before.identity),"交换前罐内液体已变化");
        RemoteGt.press(widget,1);
        stage=Stage.LIQUID_WAIT;wait=0;
        return null;
    }
    private Result confirmLiquid(Frame frame)throws Exception {
        boolean input=op.kind==Kind.FLUID_FEED;
        RemoteGt.Liquid liquid=RemoteGt.liquid(frame,input);
        require(liquid!=null&&liquid.widget==widget,"原生液格在交换后变化");
        Tank current=liquid.snapshot(op.fluid,op.identity,input).tanks.get(0);
        long amount=before.amountMb+(input?moved:-moved);
        boolean old=matches(frame.cursor,carrier.item,1),updated=matches(frame.cursor,filled.item,1);
        require((old||updated)&&current.capacityMb==before.capacityMb
                &&(current.amountMb==0||op.identity.equals(current.identity))
                &&(current.amountMb==amount||current.amountMb==before.amountMb),"液格或光标同步结果与目标不符");
        if(old||current.amountMb!=amount){require(++wait<=200,"未收到容器与罐内液量的完整回执");return null;}
        Cell destination=destination(frame,filled,1);
        require(destination!=null,"容器交换后背包可用位置变化");
        queue.add(new Click(destination,0,filled.item,destination.stack.count,destination.stack.count+1,1,0));
        before=current;stage=Stage.FINISH;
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
        Cell target=destination(frame,result.stack,result.stack.count);
        require(target!=null&&result.canTake()&&target.accepts(result.raw),"合成结果无可接收位置或不可取出");
        queue.add(new Click(result,0,result.stack.item,result.stack.count,-1,0,result.stack.count));
        stage=Stage.CRAFTED;
        return null;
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



