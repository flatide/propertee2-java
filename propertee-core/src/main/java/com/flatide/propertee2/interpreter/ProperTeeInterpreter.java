package com.flatide.propertee2.interpreter;

import com.flatide.propertee2.parser.ProperTeeParser;
import com.flatide.propertee2.coop.Coop;
import com.flatide.propertee2.host.DefaultPlatformProvider;
import com.flatide.propertee2.interp.DebugHandler;
import com.flatide.propertee2.interp.Interpreter;
import com.flatide.propertee2.module.ModuleResolver;
import com.flatide.propertee2.value.Values;
import com.flatide.propertee2.scheduler.SchedulerListener;
import com.flatide.propertee2.task.UnsupportedTaskRunner;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * v1 API surface (com.flatide.propertee2.interpreter.ProperTeeInterpreter) over the propertee2 cooperative engine.
 *
 * <p>v1's interpreter was a stepper visitor driven by the scheduler; propertee2 replaces that with a
 * recursive tree-walk over single-baton virtual-thread coroutines. This façade keeps v1's host-facing
 * shape — the same constructor, a public {@link #variables} globals map (a host injects e.g. {@code _SYS}
 * before the run and reads {@code result} after), {@link #createRootStepper}, and a {@link RootStepper}
 * exposing {@link RootStepper#hasExplicitReturn()} — while delegating execution to the engine. PRINT is
 * streamed live to the stdout {@link BuiltinFunctions.PrintFunction}; {@code [THREAD ERROR]} /
 * {@code [MONITOR ERROR]} / loop-limit warnings stream to the stderr one, and
 * {@code iterationLimitBehavior="warn"} stops the offending loop with a warning instead of failing
 * the run — both exactly as in v1.
 */
public class ProperTeeInterpreter {

    /** Program globals — injected before the run (e.g. {@code _SYS}) and read back after (e.g. {@code result}). */
    public Map<String, Object> variables = new LinkedHashMap<>();
    public BuiltinFunctions builtins;

    private final Map<String, Object> properties;
    private final int maxIterations;
    private final String iterationLimitBehavior;
    private final Coop coop = new Coop();      // per-interpreter runtime; a field so abort() has a target
    private volatile Interpreter running;      // the run's interpreter, for stopThread()
    private DebugHandler debugHandler;
    private ModuleResolver moduleResolver;
    private long fileLinesLoadLimit = com.flatide.propertee2.value.LazyLines.DEFAULT_LOAD_LIMIT;
    private int fileLinesMaxLine = com.flatide.propertee2.value.LazyLines.DEFAULT_MAX_LINE;
    private final java.util.Set<Integer> debugBreakLines = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Map<String, java.util.Set<Integer>> moduleDebugBreakLines =
            new java.util.concurrent.ConcurrentHashMap<>();

    public ProperTeeInterpreter(Map<String, Object> properties,
                                BuiltinFunctions.PrintFunction stdout,
                                BuiltinFunctions.PrintFunction stderr,
                                int maxIterations,
                                String iterationLimitBehavior,
                                BuiltinFunctions builtins) {
        this.properties = properties;
        this.maxIterations = maxIterations;
        this.iterationLimitBehavior = iterationLimitBehavior;
        this.builtins = builtins;
    }

    public RootStepper createRootStepper(ProperTeeParser.RootContext tree) {
        return new RootStepper(tree);
    }

    /**
     * Cooperatively abort the current run (or, if called before {@link #execute}, the coming one —
     * the request is latched). Thread-safe, callable from any thread. The aborted {@code execute}
     * throws {@link com.flatide.propertee2.runtime.ProperTeeAborted} — distinguishable from a script
     * error ({@link com.flatide.propertee2.runtime.ProperTeeError}). One interpreter = one logical
     * run: an aborted interpreter aborts any later {@code execute} immediately.
     */
    public void abort() {
        coop.abort();
    }

    /**
     * Stop ({@code kill} false) or kill one {@code multi} worker of the running run, as the script's
     * {@code STOP_THREAD}/{@code KILL_THREAD} would (spec v0.39.0). {@code threadId} is the id the
     * {@link SchedulerListener} saw. Thread-safe, callable from any thread. True when the request
     * was taken; false when that worker has ended, is the main thread (0) or is unknown, or no run
     * is going on — stop the whole run with {@link #abort}.
     */
    public boolean stopThread(int threadId, boolean kill) {
        Interpreter interp = running;
        return interp != null && interp.stopThread(threadId, kill);
    }

    /**
     * Attach a {@link DebugHandler} (host API, 0.26.0) — arms {@code debug} statements, line
     * breakpoints ({@link #debugBreakpoints()}) and stepping on this interpreter's run, exactly
     * as on the core engine: main logical thread and {@code multi} workers (never monitor
     * iterations), and the handler runs
     * <b>on the paused fiber holding the baton</b> (the whole run is frozen — see
     * {@link DebugHandler}). Attach before {@link #execute}. Because the handler runs on the
     * script's fiber, all {@link com.flatide.propertee2.interp.DebugFrame} access must happen
     * inside {@code onBreak}; a host serving remote debug clients relays commands to it via a
     * queue. {@link com.flatide.propertee2.interp.DebugFrame#quit()} unwinds {@link #execute}
     * with {@link com.flatide.propertee2.interp.DebugQuit} — deliberately NOT converted to
     * {@code ProperTeeError}/{@code ProperTeeAborted}, so a host can record an operator-ended
     * debug run distinctly from a script failure or a cancel.
     */
    public void setDebugHandler(DebugHandler handler) {
        this.debugHandler = handler;
    }

    /** Host module lookup used by {@code import}; TeeBox supplies a registry-backed resolver. */
    public void setModuleResolver(ModuleResolver moduleResolver) {
        this.moduleResolver = moduleResolver;
    }

    /**
     * FILE_LINES limits (spec v0.26.0), in bytes: the whole-use limit (64 MB by default — a larger
     * file can only be gone through with a loop) and the longest line (16 MB by default).
     * Non-positive keeps the current value.
     */
    public void setFileLinesLimits(long loadLimitBytes, int maxLineBytes) {
        if (loadLimitBytes > 0) this.fileLinesLoadLimit = loadLimitBytes;
        if (maxLineBytes > 0) this.fileLinesMaxLine = maxLineBytes;
    }

    /**
     * Live, mutable set of 1-based source lines that break before executing (only consulted
     * while a {@link DebugHandler} is attached). The interpreter created by {@link #execute}
     * adopts this very set, so mutations before or during the run — it is a concurrent set,
     * safe from any thread, e.g. an HTTP thread while the run is paused — take effect live.
     */
    public java.util.Set<Integer> debugBreakpoints() {
        return debugBreakLines;
    }

    /** Live, mutable breakpoints for one imported module's canonical source id. */
    public java.util.Set<Integer> debugBreakpoints(String sourceId) {
        return moduleDebugBreakLines.computeIfAbsent(java.util.Objects.requireNonNull(sourceId),
                ignored -> java.util.concurrent.ConcurrentHashMap.newKeySet());
    }

    /**
     * Run the program on the cooperative engine. Called by {@link com.flatide.propertee2.scheduler.Scheduler#run}.
     * A runtime error propagates (as in v1) for the host to catch. The listener receives logical-thread
     * lifecycle events: the program's main thread plus each {@code multi} worker (created/completed/error).
     */
    public Object execute(RootStepper stepper, SchedulerListener listener) {
        BuiltinFunctions.PrintFunction stdout = builtins.stdout;
        Interpreter.Sink sink = line -> { if (stdout != null) stdout.print(new Object[]{ line }); };
        // v1's second channel: [THREAD ERROR]/[MONITOR ERROR]/loop-limit warnings go to the host's
        // stderr print sink (a host like TeeBox tags its log lines by stream), never to stdout.
        BuiltinFunctions.PrintFunction stderr = builtins.stderr;
        Interpreter.Sink errSink = stderr != null ? line -> stderr.print(new Object[]{ line }) : sink;

        com.flatide.propertee2.host.PlatformProvider platform = builtins.platform != null
                ? new PlatformAdapter(builtins.platform)
                : new DefaultPlatformProvider();
        com.flatide.propertee2.task.TaskRunner taskRunner = builtins.taskRunner != null
                ? builtins.taskRunner
                : new UnsupportedTaskRunner();

        Interpreter interp;
        try {
            interp = new Interpreter(sink, properties, coop, platform, taskRunner, builtins.runId);
            running = interp;
        } catch (com.flatide.propertee2.value.TeeError e) {   // a prop holding Infinity or NaN (spec v0.36.0)
            throw new com.flatide.propertee2.runtime.ProperTeeError(e.positioned());
        }
        interp.setErrorSink(errSink);
        interp.setLoopLimit(maxIterations);
        interp.setLoopLimitWarns("warn".equals(iterationLimitBehavior));
        interp.setFileLinesLimits(fileLinesLoadLimit, fileLinesMaxLine);
        interp.setDebugHandler(debugHandler);              // no-op when null (normal execution)
        interp.setDebugBreakpoints(debugBreakLines);       // share the façade's live set
        moduleDebugBreakLines.forEach(interp::setDebugBreakpoints);
        for (Map.Entry<String, BuiltinFunctions.BuiltinFunction> e : builtins.custom.entrySet()) {
            final BuiltinFunctions.BuiltinFunction fn = e.getValue();
            interp.addRawBuiltin(e.getKey(), fn::call);          // cheap, on the baton (raw return)
        }
        for (Map.Entry<String, BuiltinFunctions.BuiltinFunction> e : builtins.blocking.entrySet()) {
            final BuiltinFunctions.BuiltinFunction fn = e.getValue();
            interp.addBlockingExternal(e.getKey(), fn::call);    // may block -> off the baton, Result-wrapped
        }
        // The program's root logical thread, as the host listener sees it (id 0).
        final com.flatide.propertee2.scheduler.ThreadContext main = new com.flatide.propertee2.scheduler.ThreadContext();
        main.id = 0;
        main.name = "main";
        main.state = com.flatide.propertee2.scheduler.ThreadState.RUNNING;

        // Surface multi worker threads to the host listener (created before each runs, completed/error after),
        // keyed by the worker's result-key name — so a host that observes a run sees alpha/beta/... threads.
        if (listener != null) {
            interp.setThreadObserver(new Interpreter.ThreadObserver() {
                private final java.util.Map<Integer, com.flatide.propertee2.scheduler.ThreadContext> ctxs =
                        new java.util.concurrent.ConcurrentHashMap<>();

                @Override public void created(int id, String name, Integer parentId, String resultKeyName) {
                    com.flatide.propertee2.scheduler.ThreadContext tc = new com.flatide.propertee2.scheduler.ThreadContext();
                    tc.id = id; tc.name = name; tc.parentId = parentId; tc.resultKeyName = resultKeyName;
                    tc.inThreadContext = true; tc.state = com.flatide.propertee2.scheduler.ThreadState.RUNNING;
                    ctxs.put(id, tc);
                    listener.onThreadCreated(tc);
                }
                @Override public void completed(int id, Object result) {
                    com.flatide.propertee2.scheduler.ThreadContext tc = ctxs.remove(id);   // free the worker context
                    if (tc == null) tc = new com.flatide.propertee2.scheduler.ThreadContext();
                    tc.state = com.flatide.propertee2.scheduler.ThreadState.COMPLETED; tc.result = result;
                    listener.onThreadCompleted(tc);
                }
                @Override public void error(int id, Throwable err) {
                    com.flatide.propertee2.scheduler.ThreadContext tc = ctxs.remove(id);   // free the worker context
                    if (tc == null) tc = new com.flatide.propertee2.scheduler.ThreadContext();
                    tc.state = com.flatide.propertee2.scheduler.ThreadState.ERROR; tc.error = err;
                    listener.onThreadError(tc);
                }
                // Another thread ended this one (spec v0.39.0): it ended, as STOPPED, not in an error.
                @Override public void stopped(int id, Object value) {
                    com.flatide.propertee2.scheduler.ThreadContext tc = ctxs.remove(id);   // free the worker context
                    if (tc == null) tc = new com.flatide.propertee2.scheduler.ThreadContext();
                    tc.state = com.flatide.propertee2.scheduler.ThreadState.STOPPED; tc.result = value;
                    listener.onThreadCompleted(tc);
                }
                // PROGRESS(value) (spec v0.45.0): the thread's progress, the main thread's under id 0.
                // The thread's context keeps it, so the event that ends the thread still carries it.
                @Override public void progress(int id, Object value) {
                    com.flatide.propertee2.scheduler.ThreadContext tc = id == 0 ? main : ctxs.get(id);
                    if (tc == null) return;
                    tc.progress = value;
                    listener.onThreadUpdated(tc);
                }
            });
        }

        // Inject host globals (e.g. _SYS) before the run, copied as props are: a Long past the
        // integer range becomes a decimal, so integer arithmetic never sees it (spec v0.33.0), and
        // Infinity or NaN is refused, as numbers are finite (spec v0.36.0).
        for (Map.Entry<String, Object> e : this.variables.entrySet()) {
            String nonFinite = Values.hostNonFinite(e.getValue(), e.getKey());
            if (nonFinite != null) {
                throw new com.flatide.propertee2.runtime.ProperTeeError(new com.flatide.propertee2.value.TeeError(nonFinite).positioned());
            }
            interp.globals().put(e.getKey(), Values.deepCopy(e.getValue()));
        }

        // Register the program's root logical thread with the host listener so it can observe the run
        // (the run-detail "threads"); fire created before the run so a poller sees it during execution.
        if (listener != null) listener.onThreadCreated(main);

        try {
            // The language's load-time refusal (spec v0.37.0) comes before the first statement.
            com.flatide.propertee2.value.TeeError refused =
                    com.flatide.propertee2.interp.LoadChecks.firstViolation(stepper.tree);
            if (refused != null) throw refused;
            interp.resolveModules(stepper.tree, moduleResolver);
            coop.run("main", () -> interp.run(stepper.tree));     // a TeeError here propagates to the host
        } catch (com.flatide.propertee2.value.TeeError e) {
            // v1 host contract: the position lives in the exception MESSAGE (v1's createError baked
            // "Runtime Error at line L:C: <msg>" in; hosts store e.getMessage() as errorMessage).
            // TeeError keeps it separate, so convert at the façade boundary (fidelity gap until 0.9.1).
            // A run whose `onerror` handler ran carries how it ended (spec v0.37.0); the
            // error was reported on the stderr channel before the handler started.
            com.flatide.propertee2.value.HandlerOutcome handler = e.handler();
            com.flatide.propertee2.runtime.ProperTeeError hostError = handler == null
                    ? new com.flatide.propertee2.runtime.ProperTeeError(e.positioned())
                    : new com.flatide.propertee2.runtime.ProperTeeError(e.positioned(),
                            com.flatide.propertee2.runtime.ProperTeeError.HandlerEnd.valueOf(handler.kind().name()),
                            handler.value(), handler.error() != null ? handler.error().positioned() : null);
            main.state = com.flatide.propertee2.scheduler.ThreadState.ERROR;
            main.error = hostError;
            if (listener != null) listener.onThreadError(main);
            throw hostError;
        } catch (com.flatide.propertee2.coop.AbortError e) {
            // Host-initiated cancel: surface as ProperTeeAborted (NOT a ProperTeeError) so the host
            // can record CANCELLED rather than FAILED; the main thread still reaches a terminal state.
            com.flatide.propertee2.runtime.ProperTeeAborted aborted =
                    new com.flatide.propertee2.runtime.ProperTeeAborted();
            main.state = com.flatide.propertee2.scheduler.ThreadState.ERROR;
            main.error = aborted;
            if (listener != null) listener.onThreadError(main);
            throw aborted;
        } catch (Throwable t) {
            // Includes interp.DebugQuit (DebugFrame.quit()) — rethrown raw, per setDebugHandler.
            main.state = com.flatide.propertee2.scheduler.ThreadState.ERROR;
            main.error = t;
            if (listener != null) listener.onThreadError(main);
            throw t;
        }

        stepper.hasExplicitReturn = interp.hasExplicitReturn();
        stepper.result = interp.returnValue();
        this.variables.clear();
        this.variables.putAll(interp.globals());                 // expose final globals so the host reads `result`

        main.state = com.flatide.propertee2.scheduler.ThreadState.COMPLETED;
        main.result = stepper.result;
        if (listener != null) listener.onThreadCompleted(main);
        return stepper.result;
    }

    /** Opaque run handle — in v1 a stepper, here just the parsed program plus the captured return status. */
    public class RootStepper {
        final ProperTeeParser.RootContext tree;
        boolean hasExplicitReturn = false;
        Object result = Values.emptyObject();

        RootStepper(ProperTeeParser.RootContext tree) { this.tree = tree; }

        public boolean hasExplicitReturn() { return hasExplicitReturn; }
    }
}
