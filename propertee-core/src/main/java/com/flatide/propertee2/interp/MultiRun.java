package com.flatide.propertee2.interp;

import com.flatide.propertee2.coop.Fiber;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One running {@code multi} block, as {@code STOP_THREAD} and {@code KILL_THREAD} see it (spec
 * v0.39.0): its workers by key, in spawn order. Touched only on the baton.
 */
final class MultiRun {

    /** One worker of the block. */
    static final class Slot {
        final String key;
        final int tid;
        final MultiRun block;
        Fiber fiber;                 // set when the worker is admitted; null while it waits for its turn
        volatile boolean ended;      // its entry is final: done, error or stopped (read by a host's request)
        boolean entryCalled;         // its function's call has begun — the call its `onstop` belongs to
        Object stopValue;            // what its `onstop` block returned
        String stopMessage;          // who asked for its stop, as the `onstop` block's name tells it
        Object progress;             // what PROGRESS last gave for it (spec v0.45.0); null until it has
        final List<MultiRun> nested = new ArrayList<>();   // the multi blocks it is running

        Slot(String key, int tid, MultiRun block) {
            this.key = key;
            this.tid = tid;
            this.block = block;
        }
    }

    final Map<String, Slot> slots = new LinkedHashMap<>();

    /** Ends a worker that has not started, set by the block: its entry reads "stopped", and it never runs. */
    Consumer<Slot> endUnstarted;
}
