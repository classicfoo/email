package com.classicfoo.email;
public final class ForegroundInboxRefreshTest {
    static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }
    public static void main(String[] args) {
        ForegroundInboxRefresh refresh = new ForegroundInboxRefresh();
        refresh.resumed();
        check(!refresh.ready(true,false),"cold start already loads inbox");
        refresh.paused();
        refresh.resumed();
        check(!refresh.ready(true,false),"transient pause does not refresh");
        refresh.paused();
        refresh.stopped();
        check(!refresh.ready(true,false),"never start background request");
        refresh.inboxRequestStarted();
        refresh.resumed();
        check(refresh.ready(true,false),"return requests fresh inbox after background activity");
        check(!refresh.ready(false,false),"do not replace reader or other folder");
        check(!refresh.ready(true,true),"defer during list load, compose or pending mutation");
        check(refresh.ready(true,false),"deferred request still pending");
        refresh.inboxRequestStarted();
        check(!refresh.ready(true,false),"one request per return");
        refresh.paused();
        refresh.stopped();
        refresh.resumed();
        check(refresh.ready(true,false),"repeat foreground return");
        refresh.reset();
        check(!refresh.ready(true,false),"disconnect clears old request");
        System.out.println("ForegroundInboxRefreshTest passed");
    }
}
