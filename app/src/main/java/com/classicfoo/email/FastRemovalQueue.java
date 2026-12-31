package com.classicfoo.email;

import java.util.*;

/** UI-thread bookkeeping for explicitly tapped, recoverable inbox actions. */
final class FastRemovalQueue<T> {
    private final Map<String,T> pending=new LinkedHashMap<>();
    private final Set<String> confirmed=new HashSet<>();
    boolean enqueue(String id,T entry){if(suppressed(id))return false;pending.put(id,entry);return true;}
    boolean suppressed(String id){return pending.containsKey(id)||confirmed.contains(id);}
    T succeed(String id){T entry=pending.remove(id);if(entry!=null)confirmed.add(id);return entry;}
    T fail(String id){return pending.remove(id);}
    Set<String> suppressedIds(){Set<String> ids=new HashSet<>(confirmed);ids.addAll(pending.keySet());return ids;}
    int size(){return pending.size();}
    void clearConfirmedIfIdle(){if(pending.isEmpty())confirmed.clear();}
    void reset(){pending.clear();confirmed.clear();}
    static int restoreIndex(List<String> ids,String previous,String next,int original){
        int after=ids.indexOf(next);if(!next.isEmpty()&&after>=0)return after;
        int before=ids.indexOf(previous);if(!previous.isEmpty()&&before>=0)return before+1;
        return Math.max(0,Math.min(original,ids.size()));
    }
}
