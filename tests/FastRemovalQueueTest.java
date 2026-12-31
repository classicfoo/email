package com.classicfoo.email;
import java.util.*;
public final class FastRemovalQueueTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        FastRemovalQueue<String> q=new FastRemovalQueue<>();
        check(q.enqueue("a","first")&&q.enqueue("b","second")&&!q.enqueue("a","duplicate"));check(q.size()==2&&q.suppressed("a"));
        check(q.succeed("a").equals("first")&&q.suppressed("a"));q.clearConfirmedIfIdle();check(q.suppressed("a"));
        check(q.fail("b").equals("second")&&!q.suppressed("b"));q.clearConfirmedIfIdle();check(!q.suppressed("a"));
        check(FastRemovalQueue.restoreIndex(Arrays.asList("a","c"),"a","c",1)==1);
        check(FastRemovalQueue.restoreIndex(Arrays.asList("a","d"),"a","c",1)==1);
        check(FastRemovalQueue.restoreIndex(Arrays.asList("a"),"b","c",5)==1);q.reset();check(q.size()==0);
        System.out.println("FastRemovalQueueTest passed");
    }
}
