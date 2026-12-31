package com.classicfoo.email;
import java.util.LinkedHashMap;
import java.util.Map;

/** Small, account-scoped in-memory LRU; only reuse when Gmail's history ID matches. */
final class HistoryCache<T> {
    private static final class Entry<T> {
        final String version;final T value;final long created=System.nanoTime();
        Entry(String version,T value){this.version=version;this.value=value;}
    }
    private final int capacity;
    private final long ttlNanos;
    private final LinkedHashMap<String,Entry<T>> entries=new LinkedHashMap<>(16,0.75f,true);
    HistoryCache(int capacity){this(capacity,0);}
    HistoryCache(int capacity,long ttlMillis){if(capacity<1||ttlMillis<0)throw new IllegalArgumentException();this.capacity=capacity;this.ttlNanos=ttlMillis*1_000_000L;}
    synchronized T get(String id,String version){
        if(id==null||version==null||version.isEmpty())return null;
        Entry<T> e=entries.get(id);if(e!=null&&ttlNanos>0&&System.nanoTime()-e.created>ttlNanos){entries.remove(id);return null;}return e!=null&&version.equals(e.version)?e.value:null;
    }
    synchronized void put(String id,String version,T value){
        if(id==null||id.isEmpty()||version==null||version.isEmpty()||value==null)return;
        Entry<T> old=entries.get(id);
        if(old!=null&&newer(old.version,version))return;
        entries.put(id,new Entry<>(version,value));
        if(entries.size()>capacity){String oldest=entries.keySet().iterator().next();entries.remove(oldest);}
    }
    synchronized void remove(String id){entries.remove(id);}
    static boolean newer(String a,String b){
        try{return !a.isEmpty()&&!b.isEmpty()&&new java.math.BigInteger(a).compareTo(new java.math.BigInteger(b))>0;}
        catch(Exception ignored){return false;}
    }
}
