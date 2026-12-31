package com.classicfoo.email;
public class HistoryCacheTest {
  static void check(boolean ok){if(!ok)throw new AssertionError();}
  public static void main(String[] args)throws Exception{
    HistoryCache<String> c=new HistoryCache<>(2);
    c.put("a","10","A");check("A".equals(c.get("a","10")));check(c.get("a","11")==null);check(c.get("a","")==null);
    c.put("a","9","old");check("A".equals(c.get("a","10")));c.put("a","11","new");check("new".equals(c.get("a","11")));
    c.put("b","1","B");c.get("a","11");c.put("c","1","C");check(c.get("b","1")==null);check("new".equals(c.get("a","11")));
    c.remove("a");check(c.get("a","11")==null);
    c.put("x","","no version");check(c.get("x","")==null);
    check(HistoryCache.newer("18446744073709551615","18446744073709551614"));
    check(!HistoryCache.newer("","2"));check(!HistoryCache.newer("bad","2"));
    HistoryCache<String> ttl=new HistoryCache<>(2,5);ttl.put("x","1","fresh");Thread.sleep(20);check(ttl.get("x","1")==null);
    System.out.println("History cache, expiry and LRU tests passed");
  }
}
