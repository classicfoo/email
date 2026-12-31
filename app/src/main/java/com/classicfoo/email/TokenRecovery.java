package com.classicfoo.email;

/** A single account-scoped token; concurrent 401s share one renewal. */
final class TokenRecovery {
    interface Renew { String fresh(String rejected) throws Exception; }
    private volatile String token;
    private volatile Renew renew;
    private String failedToken;
    private long failedAt;
    TokenRecovery(String token) { this.token=token; }
    String current() { return token; }
    void setRenew(Renew renew) { this.renew=renew; }
    synchronized String recover(String rejected) throws Exception {
        if (!token.equals(rejected)) return token;
        if (renew==null) return null;
        long now=System.nanoTime();
        // A failed refresh must not cause six metadata workers to race Google.
        if (rejected.equals(failedToken) && now-failedAt<5_000_000_000L) return null;
        try {
            String fresh=renew.fresh(rejected);
            if (fresh==null || fresh.isEmpty() || fresh.equals(rejected)) {
                failedToken=rejected; failedAt=System.nanoTime(); return null;
            }
            token=fresh; failedToken=null; return fresh;
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw e; }
        catch (Exception e) { failedToken=rejected; failedAt=System.nanoTime(); throw e; }
    }
}
