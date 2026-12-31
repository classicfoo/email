package com.classicfoo.email;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class TokenRecoveryTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        TokenRecovery s=new TokenRecovery("expired");
        check(s.recover("expired")==null);
        AtomicInteger calls=new AtomicInteger();
        s.setRenew(old->{check(old.equals("expired"));calls.incrementAndGet();Thread.sleep(30);return "new";});
        ExecutorService pool=Executors.newFixedThreadPool(6);
        try{
            @SuppressWarnings("unchecked") Future<String>[] f=new Future[6];
            for(int i=0;i<6;i++)f[i]=pool.submit(()->s.recover("expired"));
            for(Future<String> v:f)check("new".equals(v.get()));
            check(calls.get()==1 && "new".equals(s.current()));
        }finally{pool.shutdownNow();}
        TokenRecovery refused=new TokenRecovery("old");AtomicInteger attempts=new AtomicInteger();
        refused.setRenew(old->{attempts.incrementAndGet();return null;});
        check(refused.recover("old")==null&&refused.recover("old")==null&&attempts.get()==1);
        check("old".equals(refused.current()));
        TokenRecovery same=new TokenRecovery("old");same.setRenew(old->old);
        check(same.recover("old")==null);
        TokenRecovery exception=new TokenRecovery("old");exception.setRenew(old->{throw new java.io.IOException("offline");});
        try{exception.recover("old");throw new AssertionError();}catch(java.io.IOException expected){}
        check(exception.recover("old")==null);
        System.out.println("TokenRecoveryTest passed");
    }
}
