package com.flatide.propertee2.interpreter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flatide.propertee2.core.ScriptParser;
import com.flatide.propertee2.parser.ProperTeeParser;
import com.flatide.propertee2.scheduler.Scheduler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Drives the v1 façade exactly as TeeBox's ScriptExecutor does, over the propertee2 engine. */
class FacadeTest {

    private static String join(Object[] args) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < args.length; i++) { if (i > 0) b.append(' '); b.append(args[i]); }
        return b.toString();
    }

    @Test void streamsPrintAndExposesResultGlobal() {
        List<String> stdoutLines = new ArrayList<>();
        BuiltinFunctions.PrintFunction stdout = args -> stdoutLines.add(join(args));
        BuiltinFunctions.PrintFunction stderr = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "run-1", null, null);

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "PRINT(\"hello\")\nPRINT(_SYS.runId)\nresult = { \"a\": 1 }\n", new ArrayList<>());

        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 1000, "error", builtins);
        Map<String, Object> sys = new LinkedHashMap<>();
        sys.put("runId", "run-1");
        visitor.variables.put("_SYS", sys);                       // host-injected global, like TeeBox

        Scheduler scheduler = new Scheduler(visitor, null);
        ProperTeeInterpreter.RootStepper stepper = visitor.createRootStepper(tree);
        Object result = scheduler.run(stepper);

        assertEquals(List.of("hello", "run-1"), stdoutLines);     // streamed live, incl. injected _SYS
        assertFalse(stepper.hasExplicitReturn());
        assertEquals(Map.of("a", 1), visitor.variables.get("result"));   // result read-back

        // TeeBox's output selection: explicit return value, else the `result` global (value-model §8)
        Object outputData = stepper.hasExplicitReturn() ? result : visitor.variables.get("result");
        assertEquals(Map.of("a", 1), outputData);
        assertEquals(Map.of(), result);                           // no explicit return -> run() yields {}
    }

    /** v1 host contract: the exception MESSAGE carries the position (TeeBox stores getMessage()). */
    @Test void runtimeErrorReachesTheHostWithThePositionedV1Message() {
        BuiltinFunctions.PrintFunction sink = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "x = 1\nFAIL(\"upstream unreachable: giving up\")\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);

        com.flatide.propertee2.runtime.ProperTeeError e =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertEquals("Runtime Error at line 2:1: upstream unreachable: giving up", e.getMessage());
    }

    /** v1 host contract: [THREAD ERROR] lines stream to the stderr sink, never to stdout (TeeBox tags by stream). */
    @Test void threadErrorsStreamToTheStderrSink() {
        List<String> stdoutLines = new ArrayList<>();
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions.PrintFunction stdout = args -> stdoutLines.add(join(args));
        BuiltinFunctions.PrintFunction stderr = args -> stderrLines.add(join(args));
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "r", null, null);

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function boom() do\n" +
                "    FAIL(\"worker down\")\n" +
                "end\n" +
                "function fine() do\n" +
                "    return 7\n" +
                "end\n" +
                "multi r do\n" +
                "    thread a: fine()\n" +
                "    thread b: boom()\n" +
                "end\n" +
                "PRINT(\"after:\", r.a.value, r.b.ok)\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 1000, "error", builtins);
        new Scheduler(visitor).run(visitor.createRootStepper(tree));

        assertEquals(List.of("after: 7 false"), stdoutLines);
        assertEquals(List.of("[THREAD ERROR] Runtime Error at line 2:5: worker down"), stderrLines);
    }

    /** v1 iterationLimitBehavior="warn": the loop stops with a stderr warning; the run continues. */
    @Test void warnLoopsStopTheLoopWithAStderrWarningAndContinue() {
        List<String> stdoutLines = new ArrayList<>();
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions.PrintFunction stdout = args -> stdoutLines.add(join(args));
        BuiltinFunctions.PrintFunction stderr = args -> stderrLines.add(join(args));
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "r", null, null);

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "i = 0\nloop i < 10 do\n    i = i + 1\nend\nPRINT(\"i =\", i)\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 3, "warn", builtins);
        new Scheduler(visitor).run(visitor.createRootStepper(tree));

        assertEquals(List.of("i = 3"), stdoutLines);   // the loop ran exactly maxIterations times, as in v1
        assertEquals(List.of("Warning: Loop exceeded maximum iterations (3), stopping loop"), stderrLines);
    }

    @Test void explicitReturnAndCustomBuiltin() {
        BuiltinFunctions.PrintFunction sink = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);
        builtins.register("DOUBLE", args -> ((Integer) args.get(0)) * 2);   // raw host builtin (no Result wrapper)

        ProperTeeParser.RootContext tree = ScriptParser.parse("return DOUBLE(21)\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);
        Object result = new Scheduler(visitor).run(visitor.createRootStepper(tree));

        assertEquals(42, result);
    }

    /** Spec v0.33.0: a raw builtin's Long is an integer inside the range and the nearest decimal beyond it. */
    @Test void rawBuiltinLongsGetTheirIntegerBox() {
        BuiltinFunctions.PrintFunction sink = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);
        builtins.register("BYTES", args -> 5_498_058_138_880L);
        builtins.register("HUGE", args -> List.of(Long.MIN_VALUE, 7L));

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "h = HUGE()\nreturn [BYTES() + 1, h.1 + h.1, h.2]\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);
        Object result = new Scheduler(visitor).run(visitor.createRootStepper(tree));

        // Long.MIN_VALUE is past the range, so it is a decimal and its sum cannot wrap around
        assertEquals(List.of(5_498_058_138_881L, -1.8446744073709552e19, 7), result);
    }

    /** Spec v0.33.0: a host global gets the same integer box as a prop — a Long past the range is a decimal. */
    @Test void injectedGlobalLongsGetTheirIntegerBox() {
        BuiltinFunctions.PrintFunction sink = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "return [high + high, -low, nested.sizes.1 + 1, nested.sizes.2 + nested.sizes.2]\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);
        visitor.variables.put("high", Long.MAX_VALUE);
        visitor.variables.put("low", Long.MIN_VALUE);
        visitor.variables.put("nested", new LinkedHashMap<>(Map.of("sizes", List.of(5_498_058_138_880L, Long.MAX_VALUE))));
        Object result = new Scheduler(visitor).run(visitor.createRootStepper(tree));

        // the sum used to wrap around to -2 and the negation to stay Long.MIN_VALUE
        assertEquals(List.of(1.8446744073709552e19, 9.223372036854776e18, 5_498_058_138_881L, 1.8446744073709552e19), result);
    }

    /** Spec v0.36.0: numbers are finite, so the façade refuses a host's Infinity or NaN wherever it comes in. */
    @Test void hostInfinityAndNaNAreRefused() {
        BuiltinFunctions.PrintFunction sink = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);
        builtins.register("RATE", args -> List.of(1.5, Double.NaN));                 // raw host builtin
        ProperTeeParser.RootContext call = ScriptParser.parse("x = RATE()\n", new ArrayList<>());
        ProperTeeInterpreter visitor = new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);
        assertEquals("Runtime Error at line 1:5: RATE() result.2 is NaN, which ProperTee numbers cannot represent",
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(call))).getMessage());

        ProperTeeParser.RootContext tree = ScriptParser.parse("PRINT(1)\n", new ArrayList<>());
        ProperTeeInterpreter injected = new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);
        injected.variables.put("_SYS", new LinkedHashMap<>(Map.of("limit", Double.POSITIVE_INFINITY)));
        assertEquals("Runtime Error: _SYS.limit is Infinity, which ProperTee numbers cannot represent",
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(injected).run(injected.createRootStepper(tree))).getMessage());

        Map<String, Object> props = new LinkedHashMap<>();
        props.put("ratio", Double.NaN);
        ProperTeeInterpreter withProps = new ProperTeeInterpreter(props, sink, sink, 1000, "error", builtins);
        assertEquals("Runtime Error: ratio is NaN, which ProperTee numbers cannot represent",
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(withProps).run(withProps.createRootStepper(tree))).getMessage());
    }

    @Test void knownFunctionNamesCoverDispatchCatalogAndHostRegistrations() {
        BuiltinFunctions.PrintFunction sink = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);
        builtins.register("STREAM_FILE", args -> null);
        builtins.registerBlocking("THUMBNAIL", args -> null);

        java.util.Set<String> names = builtins.knownFunctionNames();
        // Interpreter-dispatched names (not in the catalog).
        assertEquals(true, names.containsAll(java.util.Set.of("PRINT", "PRINTF", "SLEEP", "FAIL", "UNWRAP",
                "STOP_THREAD", "KILL_THREAD", "PROGRESS")));
        // Catalog: pure, host-gated, and blocking builtins are all callable names.
        assertEquals(true, names.containsAll(java.util.Set.of("SUM", "TRUNC", "FORMAT", "TEXT", "ALIGN_RIGHT", "CONTAINS", "JSON_PARSE", "ENV", "SHELL", "HTTP_GET")));
        // Host registrations on this instance.
        assertEquals(true, names.containsAll(java.util.Set.of("STREAM_FILE", "THUMBNAIL")));
        // A typo is not a known name.
        assertEquals(false, names.contains("PRIN"));
    }

    // ---- host abort (0.16.0) ----------------------------------------------

    /** Calls visitor.abort() from a plain thread after a short delay, as a host cancel would. */
    private static void abortSoon(ProperTeeInterpreter visitor) {
        Thread killer = new Thread(() -> {
            try { Thread.sleep(100); } catch (InterruptedException ignored) { }
            visitor.abort();
        });
        killer.setDaemon(true);
        killer.start();
    }

    /** The empty-body infinite loop never reaches a statement yield — only the per-iteration checkpoint ends it. */
    @Test void abortEndsABusyInfiniteLoopAsProperTeeAborted() {
        BuiltinFunctions.PrintFunction sink = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);
        ProperTeeParser.RootContext tree = ScriptParser.parse("loop true infinite do\nend\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);
        Scheduler scheduler = new Scheduler(visitor);
        abortSoon(visitor);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                        () -> scheduler.run(visitor.createRootStepper(tree))));
    }

    @Test void abortWakesAScriptSleepEarly() {
        List<String> stdoutLines = new ArrayList<>();
        BuiltinFunctions.PrintFunction stdout = args -> stdoutLines.add(join(args));
        BuiltinFunctions.PrintFunction stderr = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "r", null, null);
        ProperTeeParser.RootContext tree = ScriptParser.parse("SLEEP(60000)\nPRINT(\"after\")\n", new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 1000, "error", builtins);
        Scheduler scheduler = new Scheduler(visitor);
        abortSoon(visitor);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                        () -> scheduler.run(visitor.createRootStepper(tree))));
        assertEquals(List.of(), stdoutLines);          // the statement after the sleep never ran
    }

    /**
     * Abort is not a script error: no [THREAD ERROR]/[MONITOR ERROR] lines, no final monitor tick —
     * but every announced worker still reaches a terminal listener state (a cancelled run must not
     * leave "running" thread entries behind in a host's run view).
     */
    @Test void abortedMultiReportsTerminalWorkersWithoutScriptErrorSurface() {
        List<String> stdoutLines = new ArrayList<>();
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions.PrintFunction stdout = args -> stdoutLines.add(join(args));
        BuiltinFunctions.PrintFunction stderr = args -> stderrLines.add(join(args));
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "r", null, null);

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function spin() do\n" +
                "    loop true infinite do\n" +
                "    end\n" +
                "    return 1\n" +
                "end\n" +
                "multi r do\n" +
                "    thread a: spin()\n" +
                "    thread b: spin()\n" +
                "monitor 60000\n" +
                "    PRINT(\"tick\")\n" +
                "end\n", new ArrayList<>());

        List<String> created = new ArrayList<>();
        List<String> terminal = new ArrayList<>();
        com.flatide.propertee2.scheduler.SchedulerListener listener = new com.flatide.propertee2.scheduler.SchedulerListener() {
            private String key(com.flatide.propertee2.scheduler.ThreadContext t) {
                return t.resultKeyName != null ? t.resultKeyName : t.name;
            }
            @Override public void onThreadCreated(com.flatide.propertee2.scheduler.ThreadContext t) { created.add(key(t)); }
            @Override public void onThreadUpdated(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadCompleted(com.flatide.propertee2.scheduler.ThreadContext t) { terminal.add(key(t)); }
            @Override public void onThreadError(com.flatide.propertee2.scheduler.ThreadContext t) { terminal.add(key(t)); }
        };

        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 1000, "error", builtins);
        Scheduler scheduler = new Scheduler(visitor, listener);
        abortSoon(visitor);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                        () -> scheduler.run(visitor.createRootStepper(tree))));

        assertEquals(List.of(), stdoutLines);          // no mid tick, and the guaranteed final tick was skipped
        assertEquals(List.of(), stderrLines);          // no [THREAD ERROR]/[MONITOR ERROR] — abort is not a script error
        assertTrue(created.containsAll(List.of("main", "a", "b")), "created: " + created);
        assertTrue(terminal.containsAll(created), "every announced thread must reach a terminal state — created: "
                + created + ", terminal: " + terminal);
    }

    /**
     * spec v0.19.0 `limit K` + abort: never-admitted pending workers unwind through the admission
     * chain (each dying worker admits the next, which aborts at its first checkpoint), so every
     * announced worker still reaches a terminal listener state and the parent is released.
     */
    @Test void abortedLimitMultiChainsTerminalStatesThroughPendingWorkers() {
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions.PrintFunction stdout = args -> {};
        BuiltinFunctions.PrintFunction stderr = args -> stderrLines.add(join(args));
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "r", null, null);

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function spin() do\n" +
                "    loop true infinite do\n" +
                "    end\n" +
                "    return 1\n" +
                "end\n" +
                "multi r limit 1 do\n" +
                "    thread a: spin()\n" +
                "    thread b: spin()\n" +
                "    thread c: spin()\n" +
                "end\n", new ArrayList<>());

        List<String> created = new ArrayList<>();
        List<String> terminal = new ArrayList<>();
        com.flatide.propertee2.scheduler.SchedulerListener listener = new com.flatide.propertee2.scheduler.SchedulerListener() {
            private String key(com.flatide.propertee2.scheduler.ThreadContext t) {
                return t.resultKeyName != null ? t.resultKeyName : t.name;
            }
            @Override public void onThreadCreated(com.flatide.propertee2.scheduler.ThreadContext t) { created.add(key(t)); }
            @Override public void onThreadUpdated(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadCompleted(com.flatide.propertee2.scheduler.ThreadContext t) { terminal.add(key(t)); }
            @Override public void onThreadError(com.flatide.propertee2.scheduler.ThreadContext t) { terminal.add(key(t)); }
        };

        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 1000, "error", builtins);
        Scheduler scheduler = new Scheduler(visitor, listener);
        abortSoon(visitor);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                        () -> scheduler.run(visitor.createRootStepper(tree))));

        assertEquals(List.of(), stderrLines);          // abort is not a script error, even for pending workers
        assertTrue(created.containsAll(List.of("main", "a", "b", "c")), "created: " + created);
        assertTrue(terminal.containsAll(created), "pending workers b/c were never admitted before the abort but "
                + "must still terminate — created: " + created + ", terminal: " + terminal);
    }

    /**
     * A worker still waiting for its `limit` seat when the run is aborted is admitted by the dying
     * one only to end: none of its statements run. Its first statement used to run in full — here
     * a PRINT and then a 60 s SLEEP per waiting worker, so one abort did not end the run.
     */
    @Test void abortedLimitMultiNeverStartsAWaitingWorkersBody() {
        List<String> stdoutLines = new ArrayList<>();
        BuiltinFunctions.PrintFunction stdout = args -> stdoutLines.add(join(args));
        BuiltinFunctions.PrintFunction stderr = args -> {};
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "r", null, null);

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function hold() do\n" +
                "    SLEEP(60000)\n" +
                "    return 0\n" +
                "end\n" +
                "function late(i) do\n" +
                "    PRINT(\"late\", i, \"started\")\n" +
                "    SLEEP(60000)\n" +
                "    return i\n" +
                "end\n" +
                "multi r limit 1 do\n" +
                "    thread a: hold()\n" +
                "    thread b: late(1)\n" +
                "    thread c: late(2)\n" +
                "end\n", new ArrayList<>());

        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 1000, "error", builtins);
        Scheduler scheduler = new Scheduler(visitor);
        abortSoon(visitor);
        long t0 = System.nanoTime();
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                        () -> scheduler.run(visitor.createRootStepper(tree))));
        long ms = (System.nanoTime() - t0) / 1_000_000L;

        assertEquals(List.of(), stdoutLines);          // neither waiting worker reached its first statement
        assertTrue(ms < 5_000, "one abort must end the run, took " + ms + "ms");
    }

    @Test void blockingHostBuiltinIsResultWrappedOffBaton() {
        java.util.List<String> out = new ArrayList<>();
        BuiltinFunctions.PrintFunction sink = a -> out.add(join(a));
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null, null);
        builtins.registerBlocking("DBL", args -> ((Integer) args.get(0)) * 2);    // return -> Result.ok(value)
        builtins.registerBlocking("BOOM", args -> { throw new RuntimeException("kaboom"); }); // throw -> Result.error

        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "a = DBL(21)\nb = BOOM()\nPRINT(a.ok)\nPRINT(a.value)\nPRINT(b.ok)\nPRINT(b.value)\n",
                new ArrayList<>());
        ProperTeeInterpreter visitor =
                new ProperTeeInterpreter(new LinkedHashMap<>(), sink, sink, 1000, "error", builtins);
        new Scheduler(visitor).run(visitor.createRootStepper(tree));

        assertEquals(List.of("true", "42", "false", "kaboom"), out);
    }

    // ---- a Java Error in a multi worker -------------------------------------

    /** Runs {@code script} and returns what each worker's listener saw last: key -> "completed" / "error". */
    private static Map<String, String> runObserved(ProperTeeInterpreter visitor, String script) {
        Map<String, String> ended = new LinkedHashMap<>();
        com.flatide.propertee2.scheduler.SchedulerListener listener = new com.flatide.propertee2.scheduler.SchedulerListener() {
            @Override public void onThreadCreated(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadUpdated(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadCompleted(com.flatide.propertee2.scheduler.ThreadContext t) {
                if (t.resultKeyName != null) ended.put(t.resultKeyName, "completed");
            }
            @Override public void onThreadError(com.flatide.propertee2.scheduler.ThreadContext t) {
                if (t.resultKeyName != null) ended.put(t.resultKeyName, "error");
            }
        };
        ProperTeeParser.RootContext tree = ScriptParser.parse(script, new ArrayList<>());
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(30),
                () -> new Scheduler(visitor, listener).run(visitor.createRootStepper(tree)));
        return ended;
    }

    /**
     * A Java Error out of a worker's body is that thread's error, like any other failure of the
     * body. The worker used to catch RuntimeException alone, so an Error — here a host function
     * whose class could not be initialized — escaped it: the entry stayed "running", nothing was
     * reported, and the run went on to complete.
     */
    @Test void aHostFunctionsJavaErrorInAWorkerIsThatThreadsError() {
        List<String> stdoutLines = new ArrayList<>();
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions[] built = new BuiltinFunctions[1];
        ProperTeeInterpreter visitor = facade(stdoutLines, stderrLines, built);
        built[0].registerBlocking("DRAW", args -> {
            throw new NoClassDefFoundError("Could not initialize class demo.Screen");
        });

        Map<String, String> ended = runObserved(visitor,
                "function draw(n) do\n" +
                "    return DRAW(n)\n" +
                "end\n" +
                "function twice(n) do\n" +
                "    return n * 2\n" +
                "end\n" +
                "multi r do\n" +
                "    thread a: draw(1)\n" +
                "    thread b: twice(2)\n" +
                "end\n" +
                "PRINT(r.a.status, r.a.ok, r.a.value)\n" +
                "PRINT(r.b.status, r.b.ok, r.b.value)\n");

        String message = "Runtime Error: NoClassDefFoundError: Could not initialize class demo.Screen";
        assertEquals(List.of("error false " + message, "done true 4"), stdoutLines);
        assertEquals(List.of("[THREAD ERROR] " + message), stderrLines);
        assertEquals(Map.of("a", "error", "b", "completed"), ended);
    }

    // ---- stopping a thread (spec v0.39.0) -----------------------------------

    /** A worker another thread ended reaches the listener as completed, in the STOPPED state, with its value. */
    @Test void aStoppedWorkerEndsAsStoppedForTheListener() {
        List<String> stdoutLines = new ArrayList<>();
        ProperTeeInterpreter visitor = facade(stdoutLines, new ArrayList<>(), new BuiltinFunctions[1]);
        Map<String, String> ended = new LinkedHashMap<>();
        com.flatide.propertee2.scheduler.SchedulerListener listener = new com.flatide.propertee2.scheduler.SchedulerListener() {
            @Override public void onThreadCreated(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadUpdated(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadCompleted(com.flatide.propertee2.scheduler.ThreadContext t) {
                if (t.resultKeyName != null) ended.put(t.resultKeyName, t.state + " " + t.result);
            }
            @Override public void onThreadError(com.flatide.propertee2.scheduler.ThreadContext t) {
                if (t.resultKeyName != null) ended.put(t.resultKeyName, t.state.name());
            }
        };
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function w() do\n" +
                "    SLEEP(5000)\n" +
                "    onstop do\n" +
                "        return 7\n" +
                "    end\n" +
                "end\n" +
                "function boss() do\n" +
                "    SLEEP(100)\n" +
                "    STOP_THREAD(\"a\")\n" +
                "    return 1\n" +
                "end\n" +
                "multi r do\n" +
                "    thread a: w()\n" +
                "    thread b: boss()\n" +
                "end\n" +
                "PRINT(r.a.status, r.a.value)\n", new ArrayList<>());
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(30),
                () -> new Scheduler(visitor, listener).run(visitor.createRootStepper(tree)));
        assertEquals(List.of("stopped 7"), stdoutLines);
        assertEquals(Map.of("a", "STOPPED 7", "b", "COMPLETED 1"), ended);
    }

    /**
     * A host stops one worker from outside the run (TeeBox's thread table): STOP runs its `onstop`
     * block, KILL does not, and one waiting for its turn never starts. The main thread, an ended
     * worker and an unknown id are refused.
     */
    @Test void aHostStopsOrKillsOneWorker() {
        List<String> stdoutLines = new java.util.concurrent.CopyOnWriteArrayList<>();
        ProperTeeInterpreter visitor = facade(stdoutLines, new ArrayList<>(), new BuiltinFunctions[1]);
        Map<String, Integer> ids = new java.util.concurrent.ConcurrentHashMap<>();
        com.flatide.propertee2.scheduler.SchedulerListener listener = new com.flatide.propertee2.scheduler.SchedulerListener() {
            @Override public void onThreadCreated(com.flatide.propertee2.scheduler.ThreadContext t) {
                if (t.resultKeyName != null) ids.put(t.resultKeyName, t.id);
            }
            @Override public void onThreadUpdated(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadCompleted(com.flatide.propertee2.scheduler.ThreadContext t) { }
            @Override public void onThreadError(com.flatide.propertee2.scheduler.ThreadContext t) { }
        };
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function w(name) do\n" +
                "    SLEEP(5000)\n" +
                "    PRINT(\"never: \" + name)\n" +
                "    onstop do\n" +
                "        PRINT(name, \"cleans up\")\n" +
                "        return name + \" stopped\"\n" +
                "    end\n" +
                "end\n" +
                "function quick() do\n" +
                "    return \"quick\"\n" +
                "end\n" +
                "multi r limit 2 do\n" +
                "    thread q: quick()\n" +
                "    thread a: w(\"a\")\n" +
                "    thread b: w(\"b\")\n" +
                "    thread c: w(\"c\")\n" +
                "end\n" +
                "loop k, e in r do\n" +
                "    PRINT(k, e.status, e.value)\n" +
                "end\n", new ArrayList<>());
        List<Boolean> taken = new java.util.concurrent.CopyOnWriteArrayList<>();
        Thread host = new Thread(() -> {
            try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            // q ended at once; a and b sleep; c waits for its turn
            taken.add(visitor.stopThread(ids.get("q"), false));
            taken.add(visitor.stopThread(0, false));
            taken.add(visitor.stopThread(99, false));
            taken.add(visitor.stopThread(ids.get("c"), false));
            taken.add(visitor.stopThread(ids.get("a"), false));
            taken.add(visitor.stopThread(ids.get("b"), true));
        });
        host.setDaemon(true);
        host.start();
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(4),
                () -> new Scheduler(visitor, listener).run(visitor.createRootStepper(tree)));
        assertEquals(List.of(false, false, false, true, true, true), taken);
        assertEquals(List.of("a cleans up", "q done quick", "a stopped a stopped",
                        "b stopped Stopped by the host", "c stopped Stopped by the host"),
                stdoutLines);
        assertFalse(visitor.stopThread(ids.get("a"), false), "the run is over");
    }

    /** A stop of the whole run ends every thread at once and runs no `onstop` block. */
    @Test void aStopOfTheRunRunsNoOnStopBlock() {
        List<String> stdoutLines = new ArrayList<>();
        ProperTeeInterpreter visitor = facade(stdoutLines, new ArrayList<>(), new BuiltinFunctions[1]);
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function w() do\n" +
                "    SLEEP(60000)\n" +
                "    onstop do\n" +
                "        PRINT(\"never\")\n" +
                "    end\n" +
                "end\n" +
                "multi r do\n" +
                "    thread a: w()\n" +
                "end\n", new ArrayList<>());
        abortSoon(visitor);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(tree))));
        assertEquals(List.of(), stdoutLines);
    }

    /** A Java Error that carries no message is named by its type, so the entry always says why. */
    @Test void aJavaErrorWithoutAMessageIsNamedByItsType() {
        List<String> stdoutLines = new ArrayList<>();
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions[] built = new BuiltinFunctions[1];
        ProperTeeInterpreter visitor = facade(stdoutLines, stderrLines, built);
        built[0].registerBlocking("DRAW", args -> {
            throw new StackOverflowError();
        });

        Map<String, String> ended = runObserved(visitor,
                "function draw(n) do\n" +
                "    return DRAW(n)\n" +
                "end\n" +
                "function twice(n) do\n" +
                "    return n * 2\n" +
                "end\n" +
                "multi r do\n" +
                "    thread a: draw(1)\n" +
                "    thread b: twice(2)\n" +
                "end\n" +
                "PRINT(r.a.status, r.a.ok, r.a.value)\n" +
                "PRINT(r.b.status, r.b.ok, r.b.value)\n");

        assertEquals(List.of("error false Runtime Error: StackOverflowError", "done true 4"), stdoutLines);
        assertEquals(List.of("[THREAD ERROR] Runtime Error: StackOverflowError"), stderrLines);
        assertEquals(Map.of("a", "error", "b", "completed"), ended);
    }

    // ---- onerror (spec v0.37.0) --------------------------------------------

    /**
     * Spec v0.45.0: every PROGRESS call reaches the listener as an update of the thread it is the
     * progress of — a worker's own, the main thread's under id 0, and from a monitor body the
     * thread's that runs the block. The event that ends a thread still carries its last progress.
     */
    @Test void progressReachesTheHostListener() {
        List<String> stdoutLines = new java.util.concurrent.CopyOnWriteArrayList<>();
        ProperTeeInterpreter visitor = facade(stdoutLines, new ArrayList<>(), new BuiltinFunctions[1]);
        Map<String, List<Object>> updates = new java.util.concurrent.ConcurrentHashMap<>();
        Map<String, String> ended = new java.util.concurrent.ConcurrentHashMap<>();
        Map<String, Integer> ids = new java.util.concurrent.ConcurrentHashMap<>();
        com.flatide.propertee2.scheduler.SchedulerListener listener = new com.flatide.propertee2.scheduler.SchedulerListener() {
            private String key(com.flatide.propertee2.scheduler.ThreadContext t) {
                return t.resultKeyName != null ? t.resultKeyName : t.name;
            }
            @Override public void onThreadCreated(com.flatide.propertee2.scheduler.ThreadContext t) {
                ids.put(key(t), t.id);
                assertEquals(null, t.progress);
            }
            @Override public void onThreadUpdated(com.flatide.propertee2.scheduler.ThreadContext t) {
                assertEquals(com.flatide.propertee2.scheduler.ThreadState.RUNNING, t.state);
                updates.computeIfAbsent(key(t), k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(t.progress);
            }
            @Override public void onThreadCompleted(com.flatide.propertee2.scheduler.ThreadContext t) {
                ended.put(key(t), t.state + " " + t.progress);
            }
            @Override public void onThreadError(com.flatide.propertee2.scheduler.ThreadContext t) {
                ended.put(key(t), t.state + " " + t.progress);
            }
        };
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "function work(n) do\n" +
                "    PROGRESS(n + \" started\")\n" +
                "    SLEEP(50)\n" +
                "    state = {\"n\": n, \"done\": true}\n" +
                "    PROGRESS(state)\n" +
                "    state.done = false\n" +
                "    return n\n" +
                "end\n" +
                "function quiet() do\n" +
                "    return 0\n" +
                "end\n" +
                "PROGRESS(\"starting\")\n" +
                "multi r do\n" +
                "    thread a: work(1)\n" +
                "    thread b: work(2)\n" +
                "    thread q: quiet()\n" +
                "    thread bad: PROGRESS()\n" +
                "monitor 20\n" +
                "    if r.a.status == \"done\" and r.b.status == \"done\" then\n" +
                "        PROGRESS(r.a.value.progress.n + r.b.value.progress.n)\n" +
                "    end\n" +
                "end\n" +
                "PROGRESS(100)\n", new ArrayList<>());
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10),
                () -> new Scheduler(visitor, listener).run(visitor.createRootStepper(tree)));

        assertEquals(0, ids.get("main"));
        assertTrue(ids.get("a") > 0 && ids.get("b") > 0, ids.toString());
        // the main thread: its own calls, and the one its block's monitor made for it
        assertEquals(List.of("starting", 3, 100), updates.get("main"));
        assertEquals(List.of("1 started", Map.of("n", 1, "done", true)), updates.get("a"));
        assertEquals(List.of("2 started", Map.of("n", 2, "done", true)), updates.get("b"));
        assertEquals(null, updates.get("q"));          // a thread that gives none is never updated
        assertEquals(null, updates.get("bad"));
        assertEquals("COMPLETED {n=1, done=true}", ended.get("a"));   // the copy: `state.done = false` came later
        assertEquals("COMPLETED {n=2, done=true}", ended.get("b"));
        assertEquals("COMPLETED null", ended.get("q"));
        assertEquals("ERROR null", ended.get("bad"));
        assertEquals("COMPLETED 100", ended.get("main"));
    }

    private static ProperTeeInterpreter facade(List<String> stdoutLines, List<String> stderrLines,
                                               BuiltinFunctions[] built) {
        BuiltinFunctions.PrintFunction stdout = args -> stdoutLines.add(join(args));
        BuiltinFunctions.PrintFunction stderr = args -> stderrLines.add(join(args));
        BuiltinFunctions builtins = new BuiltinFunctions(stdout, stderr, "r", null, null);
        built[0] = builtins;
        return new ProperTeeInterpreter(new LinkedHashMap<>(), stdout, stderr, 1000, "error", builtins);
    }

    /** The handler's value rides the ProperTeeError; the error was reported on stderr before it ran. */
    @Test void theHandlersValueRidesTheFailure() {
        List<String> stdoutLines = new ArrayList<>();
        List<String> stderrLines = new ArrayList<>();
        ProperTeeInterpreter visitor = facade(stdoutLines, stderrLines, new BuiltinFunctions[1]);
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "onerror e do\n    PRINT(\"handler\")\n    return {\"failed\": true}\nend\nFAIL(\"boom\")\n",
                new ArrayList<>());
        com.flatide.propertee2.runtime.ProperTeeError e =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertEquals("Runtime Error at line 5:1: boom", e.getMessage());
        assertTrue(e.handled());
        assertEquals(com.flatide.propertee2.runtime.ProperTeeError.HandlerEnd.RETURNED, e.handlerEnd());
        assertEquals(Map.of("failed", true), e.handlerResult());
        assertEquals(null, e.handlerError());
        assertEquals(List.of("handler"), stdoutLines);
        assertEquals(List.of("Runtime error: Runtime Error at line 5:1: boom"), stderrLines);
    }

    /** A failure without a handler is as before: not handled, nothing reported by the runtime. */
    @Test void withoutAHandlerTheFailureIsNotHandled() {
        List<String> stderrLines = new ArrayList<>();
        ProperTeeInterpreter visitor = facade(new ArrayList<>(), stderrLines, new BuiltinFunctions[1]);
        ProperTeeParser.RootContext tree = ScriptParser.parse("FAIL(\"boom\")\n", new ArrayList<>());
        com.flatide.propertee2.runtime.ProperTeeError e =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertFalse(e.handled());
        assertEquals(null, e.handlerEnd());
        assertEquals(null, e.handlerResult());
        assertEquals(List.of(), stderrLines);
    }

    /** The façade applies the language's load-time refusal before the first statement. */
    @Test void aLoadRuleIsRefusedBeforeTheFirstStatement() {
        List<String> stdoutLines = new ArrayList<>();
        ProperTeeInterpreter visitor = facade(stdoutLines, new ArrayList<>(), new BuiltinFunctions[1]);
        ProperTeeParser.RootContext tree = ScriptParser.parse("PRINT(\"never\")\nbreak\n", new ArrayList<>());
        com.flatide.propertee2.runtime.ProperTeeError e =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertEquals("Runtime Error at line 2:1: 'break' must be inside a loop", e.getMessage());
        assertEquals(List.of(), stdoutLines);
    }

    /**
     * A stop asked for before the error makes the run stopped, whatever the error — a stop can
     * itself make a call fail — and the handler does not run.
     */
    @Test void aStopBeforeTheErrorIsAStopAndSkipsTheHandler() {
        List<String> stdoutLines = new ArrayList<>();
        BuiltinFunctions[] built = new BuiltinFunctions[1];
        ProperTeeInterpreter visitor = facade(stdoutLines, new ArrayList<>(), built);
        built[0].register("STOP_NOW", args -> { visitor.abort(); return 1; });   // the host's Stop, mid-statement
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "onerror e do\n    PRINT(\"handler\")\nend\nx = STOP_NOW() + nope\n", new ArrayList<>());
        org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertEquals(List.of(), stdoutLines);
    }

    /** A stop asked for while the handler runs ends the handler; the run stays failed with the original error. */
    @Test void aStopDuringTheHandlerEndsItAndTheRunStaysFailed() {
        List<String> stdoutLines = new ArrayList<>();
        ProperTeeInterpreter visitor = facade(stdoutLines, new ArrayList<>(), new BuiltinFunctions[1]);
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "onerror e do\n    PRINT(\"handler\")\n    SLEEP(60000)\n    PRINT(\"never\")\nend\nFAIL(\"boom\")\n",
                new ArrayList<>());
        abortSoon(visitor);
        com.flatide.propertee2.runtime.ProperTeeError e =
                org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                        org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                                () -> new Scheduler(visitor).run(visitor.createRootStepper(tree))));
        assertEquals("Runtime Error at line 6:1: boom", e.getMessage());
        assertTrue(e.handled());
        assertEquals(com.flatide.propertee2.runtime.ProperTeeError.HandlerEnd.STOPPED, e.handlerEnd());
        assertEquals(Map.of(), e.handlerResult());
        assertEquals(List.of("handler"), stdoutLines);
    }

    /** An error in the handler: the host gets how it ended and that error, positioned. */
    @Test void aHandlerErrorReachesTheHost() {
        List<String> stderrLines = new ArrayList<>();
        ProperTeeInterpreter visitor = facade(new ArrayList<>(), stderrLines, new BuiltinFunctions[1]);
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "onerror e do\n    x = nope\nend\nFAIL(\"boom\")\n", new ArrayList<>());
        com.flatide.propertee2.runtime.ProperTeeError e =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertEquals("Runtime Error at line 4:1: boom", e.getMessage());
        assertEquals(com.flatide.propertee2.runtime.ProperTeeError.HandlerEnd.FAILED, e.handlerEnd());
        assertEquals(Map.of(), e.handlerResult());
        assertEquals("Runtime Error at line 2:9: Variable 'nope' is not defined", e.handlerError());
    }

    /**
     * A host builtin's exception is a runtime error at its call (spec v0.37.0): the handler runs,
     * and in the handler it is a handler error that keeps the original failure.
     */
    @Test void aHostBuiltinsExceptionIsARuntimeErrorTheHandlerSees() {
        List<String> stdoutLines = new ArrayList<>();
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions[] built = new BuiltinFunctions[1];
        ProperTeeInterpreter visitor = facade(stdoutLines, stderrLines, built);
        built[0].register("REFUSE", args -> { throw new IllegalArgumentException("REFUSE(): not allowed"); });
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "onerror e do\n    PRINT(\"handler:\", e.message)\nend\nx = 1 + REFUSE()\n", new ArrayList<>());
        com.flatide.propertee2.runtime.ProperTeeError e =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertEquals("Runtime Error at line 4:9: REFUSE(): not allowed", e.getMessage());
        assertEquals(com.flatide.propertee2.runtime.ProperTeeError.HandlerEnd.RETURNED, e.handlerEnd());
        assertEquals(List.of("handler: REFUSE(): not allowed"), stdoutLines);

        ProperTeeInterpreter again = facade(new ArrayList<>(), stderrLines, built);
        built[0].register("REFUSE", args -> { throw new IllegalArgumentException("REFUSE(): not allowed"); });
        ProperTeeParser.RootContext inHandler = ScriptParser.parse(
                "onerror e do\n    REFUSE()\nend\nFAIL(\"first\")\n", new ArrayList<>());
        com.flatide.propertee2.runtime.ProperTeeError h =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(again).run(again.createRootStepper(inHandler)));
        assertEquals("Runtime Error at line 4:1: first", h.getMessage());
        assertEquals(com.flatide.propertee2.runtime.ProperTeeError.HandlerEnd.FAILED, h.handlerEnd());
        assertEquals("Runtime Error at line 2:5: REFUSE(): not allowed", h.handlerError());

        ProperTeeInterpreter worker = facade(new ArrayList<>(), stderrLines, built);
        built[0].register("REFUSE", args -> { throw new IllegalArgumentException("REFUSE(): not allowed"); });
        stderrLines.clear();
        new Scheduler(worker).run(worker.createRootStepper(ScriptParser.parse(
                "multi do\n    thread bad: REFUSE()\nend\n", new ArrayList<>())));
        assertEquals(List.of("[THREAD ERROR] Runtime Error at line 2:17: REFUSE(): not allowed"), stderrLines);
    }

    /** A host builtin that stops the run and then throws: the stop came first, so it is a stop. */
    @Test void aHostBuiltinThatStopsTheRunAndThrowsIsAStop() {
        List<String> stderrLines = new ArrayList<>();
        BuiltinFunctions[] built = new BuiltinFunctions[1];
        ProperTeeInterpreter visitor = facade(new ArrayList<>(), stderrLines, built);
        built[0].register("HALT", args -> { visitor.abort(); throw new IllegalStateException("killed"); });
        ProperTeeParser.RootContext tree = ScriptParser.parse(
                "onerror e do\n    PRINT(\"handler\")\nend\nx = 1 + HALT()\n", new ArrayList<>());
        org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeAborted.class,
                () -> new Scheduler(visitor).run(visitor.createRootStepper(tree)));
        assertEquals(List.of(), stderrLines);

        ProperTeeInterpreter again = facade(new ArrayList<>(), stderrLines, built);
        built[0].register("HALT", args -> { again.abort(); throw new IllegalStateException("killed"); });
        ProperTeeParser.RootContext inHandler = ScriptParser.parse(
                "onerror e do\n    HALT()\n    PRINT(\"never\")\nend\nFAIL(\"first\")\n", new ArrayList<>());
        com.flatide.propertee2.runtime.ProperTeeError h =
                org.junit.jupiter.api.Assertions.assertThrows(com.flatide.propertee2.runtime.ProperTeeError.class,
                        () -> new Scheduler(again).run(again.createRootStepper(inHandler)));
        assertEquals("Runtime Error at line 5:1: first", h.getMessage());
        assertEquals(com.flatide.propertee2.runtime.ProperTeeError.HandlerEnd.STOPPED, h.handlerEnd());
        assertEquals(null, h.handlerError());
        assertEquals(List.of("Runtime error: Runtime Error at line 5:1: first"), stderrLines);
    }
}
