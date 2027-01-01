package com.classicfoo.email;

/** Main-thread lifecycle gate. Refresh once when returning from a stopped activity. */
final class ForegroundInboxRefresh {
    private boolean foreground, pending;

    void resumed() { foreground = true; }
    void paused() { foreground = false; }
    void stopped() { foreground = false; pending = true; }

    boolean ready(boolean inboxVisible, boolean busy) {
        return foreground && pending && inboxVisible && !busy;
    }

    // Any first-page inbox request started while foregrounded satisfies the return.
    void inboxRequestStarted() {
        if (foreground) pending = false;
    }

    void reset() { pending = false; }
}
