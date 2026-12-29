package org.betterautosteve.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** 仅在物品身份与数量能唯一定位每一个原生输入槽时，接受书签替代。 */
final class NeiItemInputSlots {
    private static final class Slot {
        final Set<String> identities;
        final long quantity;
        final Map<String,Long> quantities;
        Slot(Set<String> identities,long quantity){this(quantities(identities,quantity),quantity);}
        Slot(Map<String,Long> quantities){this(quantities,uniformQuantity(quantities));}
        private Slot(Map<String,Long> quantities,long quantity){
            this.quantities=Collections.unmodifiableMap(new HashMap<>(quantities));
            this.identities=Collections.unmodifiableSet(new HashSet<>(quantities.keySet()));
            this.quantity=quantity;
        }
        @Override public boolean equals(Object value){
            if(!(value instanceof Slot)){return false;}
            Slot other=(Slot)value;
            return quantities.equals(other.quantities);
        }
        @Override public int hashCode(){return quantities.hashCode();}
    }

    private final List<Slot> slots=new ArrayList<Slot>();
    private final Map<Slot,Integer> occurrences=new HashMap<Slot,Integer>();

    void add(Set<String> identities,long quantity){
        Slot slot=new Slot(identities,quantity);
        slots.add(slot);
        occurrences.put(slot,occurrences.getOrDefault(slot,0)+1);
    }

    void add(Map<String,Long> quantities){
        if(quantities==null||quantities.isEmpty()||quantities.containsValue(null)
                ||quantities.values().stream().anyMatch(value->value<1)){
            throw new IllegalArgumentException("NEI 原生输入槽候选数量无效");
        }
        Slot slot=new Slot(quantities);
        slots.add(slot);
        occurrences.put(slot,occurrences.getOrDefault(slot,0)+1);
    }

    List<String> select(Map<String,Long> vector)throws ReflectiveOperationException {
        return select(vector,Collections.emptySet(),(representative,displayed)->false,"item-slot-selection");
    }
    List<String> select(Map<String,Long> vector,String scope)throws ReflectiveOperationException {
        return select(vector,Collections.emptySet(),(representative,displayed)->false,scope);
    }
    List<String> select(Map<String,Long> vector,Set<String> representatives,BiPredicate<String,String> matchesRepresentative)
            throws ReflectiveOperationException {
        return select(vector,representatives,matchesRepresentative,"item-slot-selection");
    }
    List<String> select(Map<String,Long> vector,Set<String> representatives,BiPredicate<String,String> matchesRepresentative,
            String scope)throws ReflectiveOperationException {
        if(vector.size()!=slots.size()){
            throw TreeCaptureDiagnostics.rejection("物品选择未逐一覆盖原生输入槽",
                    diagnostic(scope,vector,null,0,null));
        }
        List<Set<String>> remaining=new ArrayList<Set<String>>();
        Map<String,List<Integer>> owners=new HashMap<String,List<Integer>>();
        ArrayDeque<Integer> forced=new ArrayDeque<Integer>();
        for(int i=0;i<slots.size();i++){
            Slot slot=slots.get(i);
            Set<String> matches=new HashSet<String>();
            for(String identity:slot.identities){
                Long amount=vector.get(identity);
                long required=slot.quantities.get(identity);
                if(amount!=null&&amount==required&&matches.add(identity)){
                    owners.computeIfAbsent(identity,key->new ArrayList<Integer>()).add(i);
                }
                for(String representative:representatives){
                    if(vector.get(representative)!=null&&vector.get(representative)==required&&matchesRepresentative.test(representative,identity)
                            &&matches.add(representative)){
                        owners.computeIfAbsent(representative,key->new ArrayList<Integer>()).add(i);
                    }
                }
            }
            remaining.add(matches);
            if(matches.size()==1){forced.add(i);}
        }
        // 唯一的完整匹配必含一个只剩一项的槽。逐次移除必选身份，每条候选边最多处理两次。
        List<String> result=new ArrayList<String>(Collections.nCopies(slots.size(),(String)null));
        int assigned=0;
        while(!forced.isEmpty()){
            int slot=forced.remove();
            Set<String> choices=remaining.get(slot);
            if(choices.isEmpty()){
                throw TreeCaptureDiagnostics.rejection("原生输入槽争用同一物品",
                        diagnostic(scope,vector,remaining,assigned,result));
            }
            String chosen=choices.iterator().next();
            result.set(slot,chosen);
            assigned++;
            for(int owner:owners.get(chosen)){
                Set<String> rest=remaining.get(owner);
                rest.remove(chosen);
                if(rest.size()==1){forced.add(owner);}
            }
        }
        if(assigned!=slots.size()){
            throw TreeCaptureDiagnostics.rejection("原料槽身份或数量不符，或存在多种完整映射",
                    diagnostic(scope,vector,remaining,assigned,result));
        }
        return result;
    }

    private String diagnostic(String scope,Map<String,Long> vector,List<Set<String>> remaining,int assigned,List<String> result){
        StringBuilder detail=new StringBuilder("scope=").append(safeScope(scope)).append(" assigned=").append(assigned)
                .append(" slots=").append(slots.size()).append(' ');
        appendVector(detail,vector);
        detail.append(" slotMap=[");
        int shown=Math.min(slots.size(),8);
        for(int index=0;index<shown;index++){
            if(index>0){detail.append(';');}
            Slot slot=slots.get(index);
            detail.append("slot").append(index).append("={need=").append(slot.quantity<0?slot.quantities:slot.quantity)
                    .append(",candidates=").append(identitySummary(slot.identities,3));
            if(remaining!=null&&index<remaining.size()){
                detail.append(",matches=").append(identitySummary(remaining.get(index),3));
            }
            if(result!=null&&index<result.size()&&result.get(index)!=null){
                detail.append(",mapped=").append(TreeCaptureDiagnostics.identity(result.get(index)));
            }
            detail.append('}');
        }
        if(slots.size()>shown){detail.append(";omittedSlots=").append(slots.size()-shown);}
        return detail.append(']').toString();
    }

    private static void appendVector(StringBuilder detail,Map<String,Long> vector){
        detail.append("selected=[");
        if(vector!=null){
            List<String> identities=new ArrayList<String>(vector.keySet());Collections.sort(identities);
            int shown=Math.min(identities.size(),8);
            for(int index=0;index<shown;index++){
                if(index>0){detail.append(',');}
                String identity=identities.get(index);
                detail.append(TreeCaptureDiagnostics.identity(identity)).append('=').append(vector.get(identity));
            }
            if(identities.size()>shown){detail.append(",omitted=").append(identities.size()-shown);}
        }
        detail.append(']');
    }

    private static String identitySummary(Set<String> identities,int maximum){
        List<String> ordered=new ArrayList<String>(identities);Collections.sort(ordered);
        StringBuilder result=new StringBuilder("[");
        int shown=Math.min(ordered.size(),maximum);
        for(int index=0;index<shown;index++){
            if(index>0){result.append(',');}
            result.append(TreeCaptureDiagnostics.identity(ordered.get(index)));
        }
        if(ordered.size()>shown){result.append(",omitted=").append(ordered.size()-shown);}
        return result.append(']').toString();
    }

    private static String safeScope(String scope){
        if(scope==null||scope.isEmpty()){return "unknown";}
        String safe=scope.replace('\r','_').replace('\n','_').replace(' ','_');
        return safe.length()>48?safe.substring(0,48):safe;
    }

    int size(){return slots.size();}
    Set<String> identities(int index){return Collections.unmodifiableSet(slots.get(index).identities);}
    boolean offers(int index,String identity){return slots.get(index).identities.contains(identity);}
    boolean offers(int index,Predicate<String> matches){return slots.get(index).identities.stream().anyMatch(matches);}
    boolean matches(int index,Set<String> identities,long quantity){
        Slot slot=slots.get(index);
        return slot.quantity==quantity&&slot.identities.equals(identities)
                &&slot.quantities.values().stream().allMatch(value->value==quantity);
    }
    boolean same(NeiItemInputSlots other){return other!=null&&occurrences.equals(other.occurrences);}
    boolean sameInOrder(NeiItemInputSlots other){return other!=null&&slots.equals(other.slots);}

    private static Map<String,Long> quantities(Set<String> identities,long quantity){
        Map<String,Long> result=new HashMap<>();
        for(String identity:identities){result.put(identity,quantity);}
        return result;
    }

    private static long uniformQuantity(Map<String,Long> quantities){
        long found=-1;
        for(Long amount:quantities.values()){
            if(amount==null){return -1;}
            if(found<0){found=amount;}
            else if(found!=amount){return -1;}
        }
        return found;
    }
}
