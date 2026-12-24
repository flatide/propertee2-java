package com.flatide.propertee2.interp;

import com.flatide.propertee2.Parsing;
import com.flatide.propertee2.coop.Coop;
import com.flatide.propertee2.host.DefaultPlatformProvider;
import com.flatide.propertee2.host.PlatformProvider;
import com.flatide.propertee2.module.ModuleResolver;
import com.flatide.propertee2.parser.ProperTeeParser;
import com.flatide.propertee2.value.LazyLines;
import com.flatide.propertee2.value.TeeError;
import com.flatide.propertee2.value.Values;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Top-level entry point: parse a ProperTee script and run it as the ROOT fiber of a {@link Coop}
 * cooperative runtime (design §1 — the main program is one logical thread = one vthread). Returns
 * stdout; a {@link TeeError} surfaces as the v1 line
 * {@code Runtime error: Runtime Error at line L:C: <msg>}, appended after whatever was printed.
 *
 * <p>Optional host integration (chainable, configured before {@code run}): external functions
 * ({@link #registerExternal}/{@link #registerExternalAsync}) and hidden keywords / ignored
 * functions ({@link #setHiddenKeywords}/{@link #setIgnoredFunctions}).
 */
public final class Engine {

    private final Map<String, ExternalFunction> externals = new LinkedHashMap<>();
    private Set<String> hiddenKeywords = Set.of();
    private Set<String> ignoredFunctions = Set.of();
    private com.flatide.propertee2.task.TaskRunner taskRunner = new com.flatide.propertee2.task.UnsupportedTaskRunner();
    private ModuleResolver moduleResolver;
    private String sourceId = "<memory>";
    private java.util.function.Consumer<TeeError> failureReporter;
    private long fileLinesLoadLimit = LazyLines.DEFAULT_LOAD_LIMIT;
    private int fileLinesMaxLine = LazyLines.DEFAULT_MAX_LINE;

    /**
     * FILE_LINES limits (spec v0.26.0), in bytes: a file larger than {@code loadLimitBytes} can be
     * gone through with a loop but not used as a whole (64 MB by default); a line longer than
     * {@code maxLineBytes} fails the read (16 MB by default). Non-positive keeps the current value.
     */
    public Engine setFileLinesLimits(long loadLimitBytes, int maxLineBytes) {
        if (loadLimitBytes > 0) this.fileLinesLoadLimit = loadLimitBytes;
        if (maxLineBytes > 0) this.fileLinesMaxLine = maxLineBytes;
        return this;
    }

    /**
     * Where a failure is reported before the script's {@code onerror} handler runs (spec v0.37.0),
     * so its output follows the error. Without one, the line {@code Runtime error: <report>} goes to
     * the error sink. Either way the run then throws the error with {@link TeeError#handler()} set,
     * and a caller that prints errors itself skips that one.
     */
    public Engine setFailureReporter(java.util.function.Consumer<TeeError> reporter) {
        this.failureReporter = reporter;
        return this;
    }

    /** Host-specific module lookup used by {@code import}; absent by default. */
    public Engine setModuleResolver(ModuleResolver moduleResolver) {
        this.moduleResolver = moduleResolver;
        return this;
    }

    /** Stable identity for the entry source, used in module-aware diagnostics and debugging. */
    public Engine setSourceId(String sourceId) {
        this.sourceId = sourceId == null || sourceId.isBlank() ? "<memory>" : sourceId;
        return this;
    }

    /** Host process executor for SHELL (the v1 com.flatide.propertee2.task contract). Default: none (SHELL errors). */
    public Engine setTaskRunner(com.flatide.propertee2.task.TaskRunner taskRunner) {
        this.taskRunner = taskRunner != null ? taskRunner : new com.flatide.propertee2.task.UnsupportedTaskRunner();
        return this;
    }

    private List<String> args = List.of();

    /**
     * Positional invocation arguments for the script (spec v0.20.0): exposed as the {@code _ARGS}
     * string array. Applies to subsequent {@link #run} calls and {@link #session} openings. An
     * {@code _ARGS} property injected via props wins (the {@code _PROPS} precedence rule).
     */
    public Engine setArgs(List<String> args) {
        this.args = args == null ? List.of() : List.copyOf(args);
        return this;
    }

    /**
     * Register an external function (return value -> Result.ok, exception -> Result.error). Runs
     * through Coop.blocking — a host function may block, and the design unifies external registration
     * onto the single Coop.blocking contract (§3.1). Use {@link #registerPure} for a guaranteed
     * non-blocking function that may run on the baton.
     */
    public Engine registerExternal(String name, Function<List<Object>, Object> body) {
        externals.put(requireReplaceableName(name), new ExternalFunction(body, true));
        return this;
    }

    /** Alias of {@link #registerExternal} kept for v1 API familiarity (both honor the §3.1 contract). */
    public Engine registerExternalAsync(String name, Function<List<Object>, Object> body) {
        externals.put(requireReplaceableName(name), new ExternalFunction(body, true));
        return this;
    }

    /** Register a host function the host guarantees is non-blocking — runs in place, keeping the baton. */
    public Engine registerPure(String name, Function<List<Object>, Object> body) {
        externals.put(requireReplaceableName(name), new ExternalFunction(body, false));
        return this;
    }

    /**
     * Names dispatched by the interpreter itself, not via the builtin catalog: PRINT/PRINTF write to
     * the output sink, SLEEP suspends, FAIL/UNWRAP raise errors at the call site's position,
     * STOP_THREAD/KILL_THREAD end threads of the caller's multi block (spec v0.39.0), and PROGRESS
     * gives the calling thread's progress (spec v0.45.0).
     */
    public static final Set<String> INTERPRETER_DISPATCHED_NAMES =
            Set.of("PRINT", "PRINTF", "SLEEP", "FAIL", "UNWRAP", "STOP_THREAD", "KILL_THREAD", "PROGRESS");

    /**
     * Interpreter-dispatched names cannot be replaced by externals — registering one is a host-API
     * error (spec v0.13.0; previously PRINT/SLEEP were implementation-defined and FAIL/UNWRAP were
     * silently ignored).
     */
    public static String requireReplaceableName(String name) {
        if (INTERPRETER_DISPATCHED_NAMES.contains(name)) {
            throw new IllegalArgumentException("Cannot register an external function named '" + name
                    + "': interpreter-dispatched names (PRINT, PRINTF, SLEEP, FAIL, UNWRAP, STOP_THREAD, KILL_THREAD, PROGRESS) cannot be replaced");
        }
        return name;
    }

    /** Keywords made unavailable in this environment (using one is a runtime error). */
    public Engine setHiddenKeywords(Set<String> keywords) {
        this.hiddenKeywords = Set.copyOf(keywords);
        return this;
    }

    /** Function names made unavailable in this environment (calling one is a runtime error). */
    public Engine setIgnoredFunctions(Set<String> functions) {
        this.ignoredFunctions = Set.copyOf(functions);
        return this;
    }

    /**
     * Opt-in <b>static validation</b> of the configured restrictions (ProperTee issue #9): scan the
     * whole parse tree — dead branches included — and return one {@code "line L:C: 'X' is not
     * available in this environment"} entry per hidden-keyword construct / ignored-function call
     * (empty = clean). Syntax errors throw {@link Parsing.SyntaxException} as usual. Running the
     * script still enforces the same restrictions at runtime (backstop) — this pass just moves
     * detection before execution for sandboxing hosts.
     */
    public List<String> validate(String source) {
        return Validator.validate(Parsing.parse(source, sourceId), hiddenKeywords, ignoredFunctions);
    }

    /**
     * The language's load-time refusal, which comes before a script's first statement: the first
     * violation in document order of the spec v0.37.0 checks ({@link LoadChecks}) or of the host
     * restrictions (spec v0.14.0), else nothing.
     */
    static void refuseAtLoad(ProperTeeParser.RootContext root, Set<String> hiddenKeywords, Set<String> ignoredFunctions) {
        TeeError refused = LoadChecks.firstViolation(root, hiddenKeywords, ignoredFunctions);
        if (refused != null) throw refused;
    }

    /**
     * Check a script without running it (0.54.0; the CLI's {@code --check}): what
     * {@link #execute(String, Map, PlatformProvider, Interpreter.Sink, Interpreter.Sink) execute}
     * does before the first statement — parse, the load-time refusal with this engine's hidden
     * keywords and ignored functions, and the imports, resolved through its module resolver, parsed
     * and checked as a run's are — and nothing more. Returns normally when a run would start;
     * otherwise throws what that run would be refused with: {@link Parsing.SyntaxException} for a
     * syntax error, {@link TeeError} for anything else.
     *
     * <p>Nothing runs: no statement, no host function, no module's top level (which never runs
     * anyway), and no props are involved. Errors only running finds — an unknown function, an
     * all-uppercase function name in the script itself, a type error — are not looked for.
     */
    public void check(String source) {
        ProperTeeParser.RootContext root = Parsing.parse(source, sourceId);
        refuseAtLoad(root, hiddenKeywords, ignoredFunctions);
        ModuleLoader.load(root, moduleResolver, hiddenKeywords, ignoredFunctions, Map.of());
    }

    /** Run with no host-injected properties and the default platform. */
    public String run(String source) {
        return run(source, Map.of());
    }

    /** Run with host-injected built-in properties ({@code -p} / {@code _PROPS}) and the default platform. */
    public String run(String source, Map<String, Object> props) {
        return run(source, props, new DefaultPlatformProvider());
    }

    /** Run with explicit host integration (used by the conformance harness for ENV / file I/O). */
    public String run(String source, Map<String, Object> props, PlatformProvider platform) {
        StringBuilder out = new StringBuilder();
        Interpreter.Sink sink = line -> out.append(line).append('\n');   // buffer each line (conformance)
        try {
            run(source, props, platform, sink, sink);   // both channels merge in order (the fixtures' shape)
        } catch (TeeError e) {
            // an error the handler followed was reported before it ran, on the same buffer
            if (e.handler() == null) out.append("Runtime error: ").append(e.positioned()).append('\n');
        }
        return out.toString();
    }

    /** Run with live sinks and the default platform (the CLI's form). */
    public void run(String source, Map<String, Object> props, Interpreter.Sink out, Interpreter.Sink err) {
        execute(source, props, new DefaultPlatformProvider(), out, err);
    }

    /**
     * Run with live host sinks: program output ({@code PRINT}) on {@code out}; runtime diagnostics —
     * v1's stderr channel ({@code [THREAD ERROR]}, {@code [MONITOR ERROR]}, loop-limit warnings) —
     * on {@code err}. Lines are emitted in program order across both sinks (everything prints on the
     * baton). Unlike the buffered overloads, a script runtime error propagates as {@link TeeError}
     * for the caller to present.
     */
    public void run(String source, Map<String, Object> props, PlatformProvider platform,
                    Interpreter.Sink out, Interpreter.Sink err) {
        execute(source, props, platform, out, err);
    }

    /** {@link #execute(String, Map, PlatformProvider, Interpreter.Sink, Interpreter.Sink)} on the default platform. */
    public Outcome execute(String source, Map<String, Object> props, Interpreter.Sink out, Interpreter.Sink err) {
        return execute(source, props, new DefaultPlatformProvider(), out, err);
    }

    /**
     * Run exactly like {@link #run(String, Map, PlatformProvider, Interpreter.Sink, Interpreter.Sink)}
     * and report what the run left for its host (0.34.0 — the CLI's {@code --result-only}).
     */
    public Outcome execute(String source, Map<String, Object> props, PlatformProvider platform,
                           Interpreter.Sink out, Interpreter.Sink err) {
        ProperTeeParser.RootContext root = Parsing.parse(source, sourceId);
        // Load-time rejection (spec v0.14.0, v0.37.0): a script that names any blocked construct —
        // hidden keyword or ignored function, dead branches included — or breaks a load-time rule
        // does not run at all. Refuse before executing a single statement, failing on the first
        // violation in document order (the runtime checks stay as unreachable backstops).
        refuseAtLoad(root, hiddenKeywords, ignoredFunctions);
        Coop coop = new Coop();
        Interpreter interp = new Interpreter(out, props, coop, platform,
                externals, hiddenKeywords, ignoredFunctions, taskRunner);
        interp.resolveModules(root, moduleResolver);
        interp.setArgs(args);
        interp.setErrorSink(err);
        interp.setFailureReporter(failureReporter);
        interp.setFileLinesLimits(fileLinesLoadLimit, fileLinesMaxLine);
        coop.run("main", () -> interp.run(root));   // the program is the root logical thread
        return new Outcome(interp.hasExplicitReturn(), interp.returnValue(),
                Collections.unmodifiableMap(interp.globals()));
    }

    /**
     * What a completed run leaves for its host (0.34.0): whether the program ended in a top-level
     * {@code return}, that value (the empty object when it did not), and the final globals.
     */
    public record Outcome(boolean hasExplicitReturn, Object returnValue, Map<String, Object> globals) {
        /**
         * The run's result as hosts report it (value-model §8, and TeeBox's run result): the
         * top-level {@code return} value, else the final {@code result} global, else the empty
         * object — absence is {@code {}}, never Java null ("no implicit null").
         */
        public Object result() {
            if (hasExplicitReturn) return returnValue;                          // materialized at the return
            if (globals.containsKey("result")) return Values.materialize(globals.get("result"));
            return Values.emptyObject();
        }
    }

    /** Open a session with the default platform (the CLI REPL's form). */
    public Session session(Map<String, Object> props, Interpreter.Sink out, Interpreter.Sink err) {
        return session(props, new DefaultPlatformProvider(), out, err);
    }

    /** Open an interactive session with explicit host integration. */
    public Session session(Map<String, Object> props, PlatformProvider platform,
                           Interpreter.Sink out, Interpreter.Sink err) {
        return new Session(props, platform, out, err);
    }

    /**
     * An interactive session (host API, 0.18.0 — zero language change): one persistent interpreter
     * whose globals and user functions accumulate across successive {@link #eval} calls. Each
     * snippet runs as its own root fiber on one reusable {@link Coop}, so {@code SLEEP} /
     * {@code multi} / {@code thread} inside a snippet behave exactly as in a script. Restrictions,
     * externals, and the task runner are taken from the owning {@link Engine} at open time; the
     * load-time rejection gate (spec v0.14.0) applies per snippet.
     */
    public final class Session {
        private final Coop coop = new Coop();
        private final Interpreter interp;

        private Session(Map<String, Object> props, PlatformProvider platform,
                        Interpreter.Sink out, Interpreter.Sink err) {
            interp = new Interpreter(out, props, coop, platform,
                    externals, hiddenKeywords, ignoredFunctions, taskRunner);
            interp.setArgs(args);
            interp.setErrorSink(err);
            interp.setFailureReporter(failureReporter);
            interp.setFileLinesLimits(fileLinesLoadLimit, fileLinesMaxLine);
        }

        /**
         * Evaluate one snippet. Returns the value to echo — a trailing bare expression statement's
         * value, or a top-level {@code return}'s — and Java {@code null} when there is nothing to
         * echo (the ProperTee {@code null} value is the {@code JsonNull.NULL} singleton, never Java
         * null). Script runtime errors propagate as {@link TeeError}; the session stays usable —
         * statements that ran before the error keep their effects, like a script that failed midway.
         */
        public Object eval(String source) {
            return eval(source, false);
        }

        /**
         * {@link #eval(String)} with an optional entry pause (0.31.0): when {@code pauseAtEntry}
         * is true and a debug handler is attached, the debugger stops before the snippet's first
         * root statement — a restart-under-debugger without editing a {@code debug} statement in.
         * Re-importing an alias already bound in the session re-resolves the same module id
         * against its current stored content (fresh instance, empty module globals); a different
         * module id under the same alias is an error.
         */
        public Object eval(String source, boolean pauseAtEntry) {
            ProperTeeParser.RootContext root = Parsing.parse(source, sourceId);
            refuseAtLoad(root, hiddenKeywords, ignoredFunctions);
            Object[] echo = new Object[1];
            interp.resolveModules(root, moduleResolver);
            coop.run("repl", () -> echo[0] = interp.runSnippet(root, pauseAtEntry));
            return echo[0];
        }

        /**
         * The session's live globals, read or injected between snippets as with {@code
         * Interpreter.globals()}: pass an injected value through {@code Values.deepCopy} first, and
         * do not inject Infinity or NaN (spec v0.36.0).
         */
        public Map<String, Object> globals() { return interp.globals(); }

        /**
         * What the last {@link #eval} left for its host, as {@link Outcome#result} gives it for a
         * whole run (0.58.0 — {@code --show-result} under {@code -i} and {@code --dap}): the value
         * of the snippet's top-level {@code return}, else the session's {@code result} global,
         * else the empty object. Not the value {@link #eval} returns to be echoed, which is also a
         * trailing bare expression's.
         */
        public Object result() {
            if (interp.hasExplicitReturn()) return interp.returnValue();
            Map<String, Object> globals = interp.globals();
            return globals.containsKey("result") ? Values.materialize(globals.get("result")) : Values.emptyObject();
        }

        /**
         * Attach a {@link DebugHandler} (host API, 0.22.0): {@code debug} statements in snippets
         * become breakpoints on the main logical thread and {@code multi} workers (monitor
         * iterations stay excluded) — the handler runs on the paused fiber and the snippet resumes
         * when it returns. {@link DebugFrame#quit()} makes {@link #eval} throw {@link DebugQuit};
         * the session survives with all state from before the abort.
         */
        public Session setDebugHandler(DebugHandler handler) {
            interp.setDebugHandler(handler);
            return this;
        }

        /**
         * Live, mutable set of 1-based lines that break before executing (0.23.0) — line numbers
         * are each snippet's/loaded file's own. Only consulted while a debug handler is attached;
         * applies to main and worker code, never monitor iterations.
         */
        public java.util.Set<Integer> debugBreakpoints() { return interp.debugBreakpoints(); }

        /** Live breakpoints scoped to one imported module source id. */
        public java.util.Set<Integer> debugBreakpoints(String sourceId) {
            return interp.debugBreakpoints(sourceId);
        }
    }
}
