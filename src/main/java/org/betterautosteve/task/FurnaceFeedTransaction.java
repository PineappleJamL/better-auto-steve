package org.betterautosteve.task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 由唯一Runtime在已持久pending之后派发的专用原炉投料契约，不授予产物或加工完成。 */
public final class FurnaceFeedTransaction {
    private FurnaceFeedTransaction() { }

    public static final class Request {
        public final TransferIntent transfer;
        public final FurnacePermit permit;
        public final List<WorkbenchTransaction.Stack> before;
        public final List<Integer> reserved;
        public final long runs;

        public Request(TransferIntent transfer,FurnacePermit permit,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,long runs) {
            if(transfer==null||permit==null||before==null||reserved==null||before.size()!=36||reserved.size()!=36||runs<1
                    ||transfer.kind!=TaskSession.Kind.FEED||!transfer.snapshotId.equals(permit.snapshotId)
                    ||!transfer.episode.equals(permit.episode)||transfer.bindingRevision!=permit.bindingRevision
                    ||!transfer.item.equals(permit.inputItem)||!transfer.target.toData().equals(permit.input.toData())
                    ||transfer.source.location!=TaskConfiguration.Location.PLAYER||transfer.source.slot>=36
                    ||!"player-main".equals(transfer.source.adapter)||transfer.source.adapterVersion!=1||transfer.source.side!=-1
                    ||!transfer.source.worldKey.equals(permit.worldKey)||transfer.source.dimension!=permit.station.dimension
                    ||transfer.targetBefore!=0||transfer.targetReserved!=0) {
                throw invalid("缺少同一pending、实际配置或完整背包基线");
            }
            long actual;
            try {actual=Math.multiplyExact(permit.inputConfiguration.actualQuantity(0),runs);}
            catch(ArithmeticException overflow){throw invalid("实际投入批次量溢出");}
            if(actual!=transfer.count){throw invalid("不能分段、补投或按树数量裁剪实际量");}
            boolean sourceConfigured=false;
            for(TaskConfiguration.Endpoint endpoint:permit.configuration().bindingsFor(permit.nodeId,TaskConfiguration.Role.BACKPACK)) {
                if(endpoint.toData().equals(transfer.source.toData())){sourceConfigured=true;}
            }
            if(!sourceConfigured){throw invalid("来源不是同一真实玩家的已配置背包槽");}
            List<WorkbenchTransaction.Stack> frozen=new ArrayList<WorkbenchTransaction.Stack>();
            List<Integer> privateCounts=new ArrayList<Integer>();
            for(int slot=0;slot<36;slot++) {
                WorkbenchTransaction.Stack value=before.get(slot);Integer count=reserved.get(slot);
                if(value==null||count==null||count<0||count>value.count){throw invalid("私人预留或完整背包无效");}
                frozen.add(value);privateCounts.add(count);
            }
            WorkbenchTransaction.Stack source=frozen.get(transfer.source.slot);
            if(!transfer.item.equals(source.item)||source.count!=transfer.sourceBefore||source.slotLimit!=transfer.sourceLimit
                    ||privateCounts.get(transfer.source.slot).longValue()!=transfer.sourceReserved
                    ||actual>Math.min(source.stackLimit,transfer.targetLimit)) {
                throw invalid("实际源栈、堆叠上限或私人预留不符");
            }
            this.transfer=transfer;this.permit=permit;this.before=Collections.unmodifiableList(frozen);
            this.reserved=Collections.unmodifiableList(privateCounts);this.runs=runs;
        }
        private static IllegalArgumentException invalid(String reason){return new IllegalArgumentException("原炉投料拒绝："+reason);}
    }
}
