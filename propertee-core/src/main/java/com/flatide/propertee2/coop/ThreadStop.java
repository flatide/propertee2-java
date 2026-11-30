package com.flatide.propertee2.coop;

/**
 * One thread ended by another (spec v0.39.0, {@code STOP_THREAD}/{@code KILL_THREAD}), thrown on
 * that thread from a {@link Scheduler} stop point. An {@link Error}, as {@link AbortError} is, so no
 * script-error machinery absorbs it: the worker wrapper catches it and the entry reads
 * {@code "stopped"}. Stackless: it marks "this thread was ended", not a code location.
 */
public final class ThreadStop extends Error {
    public static final int STOP = 1;
    public static final int KILL = 2;

    private final int kind;

    ThreadStop(int kind) {
        super(kind == KILL ? "Thread killed" : "Thread stopped", null, false, false);
        this.kind = kind;
    }

    /** True for {@code KILL_THREAD}: the thread ends without its {@code on stop} block. */
    public boolean kill() { return kind == KILL; }
}
