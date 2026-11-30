package com.flatide.propertee2.coop;

/**
 * One ProperTee logical thread == one Java virtual thread (design §1). The Java call
 * stack of this vthread IS the continuation: when its body parks mid-expression, the
 * whole stack is preserved and resumes exactly in place.
 */
public final class Fiber {
    final int id;
    final String name;
    final Thread vthread;          // the carrier-independent virtual thread

    volatile FiberState state = FiberState.NEW;
    long wakeNanos;                // valid while SLEEPING

    // Stopping one thread (spec v0.39.0). stopRequest is the strongest stop asked for — 0 none,
    // STOP, KILL — and stopHandled the one already thrown, so a STOP is thrown once and the
    // thread's `on stop` block runs; a KILL after it is thrown again and ends the block.
    volatile int stopRequest = 0;
    volatile int stopHandled = 0;
    volatile Runnable interrupter;  // ends the wait the fiber is in off the baton (a SHELL command)

    Fiber(int id, String name, Thread vthread) {
        this.id = id;
        this.name = name;
        this.vthread = vthread;
    }

    public int id() { return id; }
    public String name() { return name; }
    public FiberState state() { return state; }

    /** A stop asked for that has not been thrown yet: {@link ThreadStop#STOP}, {@link ThreadStop#KILL}, or 0. */
    public int pendingStop() { return stopRequest > stopHandled ? stopRequest : 0; }

    @Override public String toString() { return "f" + id + "(" + name + "," + state + ")"; }
}
