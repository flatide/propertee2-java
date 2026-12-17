package com.flatide.propertee2.cli;

import com.flatide.propertee2.Parsing;
import com.flatide.propertee2.interp.Engine;
import com.flatide.propertee2.module.ModuleResolutionException;
import com.flatide.propertee2.task.SimpleTaskRunner;
import com.flatide.propertee2.value.JsonNull;
import com.flatide.propertee2.value.JsonParser;
import com.flatide.propertee2.value.TeeError;
import com.flatide.propertee2.value.TeeFormat;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;

/**
 * Command-line runner: {@code propertee2 [-p <json-object>] [script.tee]}.
 * Reads the script, runs it through the {@link Engine}, and prints its stdout; with no script file
 * it starts the interactive {@link Repl} on stdin. Host-injected built-in properties are supplied
 * as a JSON object via {@code -p} (LANGUAGE.md §Built-in Properties). {@code --result-only} prints
 * the script's result as JSON in place of its output; {@code --show-result} prints it after the
 * output. {@code --show-shell} shows what {@code SHELL} commands print, on stderr, while they run.
 * Both also apply to the scripts an interactive session runs and to the one {@code --dap} runs.
 * {@code --check} checks the script — its syntax, the load-time rules, its imports — without
 * running it.
 *
 * <p>Exit codes (spec v0.37.0): 0 = the run completed; 1 = it failed or was refused — a runtime error,
 * whether an {@code onerror} handler ran or not, a syntax error, a refusal at load, a module error, or
 * an input file that could not be read; 2 = bad command-line usage. A runtime error is still printed
 * on stdout, where it always was; until 0.46.0 it exited 0.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        Map<String, Object> props = Map.of();
        String file = null;
        boolean interactive = false;
        boolean resultOnly = false;
        boolean showResult = false;
        boolean showShell = false;
        boolean check = false;
        boolean dap = false;
        Path moduleRoot = null;
        java.util.List<String> scriptArgs = new java.util.ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (file != null) {
                // Everything after the script goes to the script as _ARGS (spec v0.20.0) —
                // option parsing stops at the file, like python.
                scriptArgs.add(a);
                continue;
            }
            switch (a) {
                case "-h", "--help" -> { usage(System.out); return; }
                case "-v", "--version" -> { System.out.println("propertee2 " + version()); return; }
                case "-p", "--props" -> {
                    if (i + 1 >= args.length) fail("missing JSON object after " + a);
                    props = parseProps(args[++i]);
                }
                case "-i", "--interactive" -> interactive = true;
                case "--result-only" -> resultOnly = true;
                case "--show-result" -> showResult = true;
                case "--show-shell" -> showShell = true;
                case "--check" -> check = true;
                case "--module-root" -> {
                    if (i + 1 >= args.length) fail("missing directory after --module-root");
                    moduleRoot = Path.of(args[++i]);
                }
                case "--dap" -> dap = true;
                default -> {
                    if (a.startsWith("-")) fail("unknown option: " + a);
                    file = a;
                }
            }
        }
        if (dap) {
            // Debug Adapter Protocol server on stdio (0.24.0) — spawned by the VS Code extension;
            // the script, its props and its arguments arrive in the DAP launch request.
            // --show-shell and --show-result (0.58.0) are read from this command line: an IDE
            // keeps them among the runtime's arguments, where its plain run finds them too.
            try {
                new Dap(System.in, System.out, showShell, showResult).run();
            } catch (IOException e) {
                System.err.println("propertee2: --dap: " + e.getMessage());
                System.exit(1);
            }
            return;
        }
        if (showResult && (resultOnly || check)) {
            fail("--show-result cannot be combined with --result-only or --check");
        }
        if (check && (file == null || interactive || resultOnly)) {
            fail("--check needs a script file and cannot be combined with -i or --result-only");
        }
        if (check) {
            int code = check(file, moduleRoot, System.err);
            if (code != 0) System.exit(code);
            return;
        }
        if (resultOnly && (file == null || interactive)) {
            fail("--result-only needs a script file and cannot be combined with -i");
        }
        if (file == null || interactive) {
            // Interactive REPL (0.18.0): bare `propertee2`, or `-i script.tee` (0.22.0) which runs
            // the script in the session first — with the debug statement live as a breakpoint —
            // then drops into the REPL sharing its state, like `python -i`. Prompts only when
            // stdin is a terminal, so `echo 'PRINT(1)' | propertee2` emits clean output.
            try {
                Path resolvedModuleRoot = moduleRoot != null ? moduleRoot
                        : file != null ? Path.of(file).toAbsolutePath().normalize().getParent()
                        : Path.of(".");
                Repl.run(props, scriptArgs,
                        new java.io.BufferedReader(new java.io.InputStreamReader(System.in, StandardCharsets.UTF_8)),
                        System.out, System.err, System.console() != null, version(), file,
                        resolvedModuleRoot, showShell, showResult);
            } catch (ModuleResolutionException e) {
                System.err.println("propertee2: " + e.getMessage());
                System.exit(1);
            } catch (IOException e) {
                System.err.println("propertee2: " + e.getMessage());
                System.exit(1);
            }
            return;
        }
        int code = run(file, props, scriptArgs, moduleRoot, resultOnly, showShell, showResult,
                System.out, System.err);
        if (code != 0) System.exit(code);
    }

    static int run(String file, Map<String, Object> props, java.util.List<String> scriptArgs,
                   Path configuredModuleRoot, boolean resultOnly, PrintStream out, PrintStream err) {
        return run(file, props, scriptArgs, configuredModuleRoot, resultOnly, false, false, out, err);
    }

    static int run(String file, Map<String, Object> props, java.util.List<String> scriptArgs,
                   Path configuredModuleRoot, boolean resultOnly, boolean showShell,
                   PrintStream out, PrintStream err) {
        return run(file, props, scriptArgs, configuredModuleRoot, resultOnly, showShell, false, out, err);
    }

    /**
     * Script mode; returns the exit code. By default the program's output streams to {@code out}
     * and a script runtime error is part of it (exit 1). With {@code resultOnly} (0.34.0) the
     * program's {@code PRINT} output is discarded and {@code out} receives only the run's result —
     * {@link Engine.Outcome#result()} as one line of JSON — while runtime diagnostics stay on
     * {@code err}; a runtime error then goes to {@code err} as well and exits 1. After a failure the
     * result is the value the script's {@code onerror} handler returned, when one ran, and nothing
     * otherwise. With {@code showShell} the output of {@code SHELL} commands is also written to
     * {@code err} while they run; {@code out} and what {@code SHELL} returns are the same either way.
     * With {@code showResult} (0.55.0) the run is the default one, and once it ends {@code out}
     * also receives the line {@code resultOnly} would print — the result as JSON, or after a failure
     * the value an {@code onerror} handler returned, when one ran.
     */
    static int run(String file, Map<String, Object> props, java.util.List<String> scriptArgs,
                   Path configuredModuleRoot, boolean resultOnly, boolean showShell, boolean showResult,
                   PrintStream out, PrintStream err) {

        String source = readScript(file, err);
        if (source == null) return 1;

        // SHELL works out of the box (0.19.0, like the v1 CLI): an in-process SimpleTaskRunner
        // executes commands via /bin/sh -c. The bare Engine keeps its UnsupportedTaskRunner
        // default — only the CLI wires this.
        SimpleTaskRunner taskRunner = new SimpleTaskRunner(showShell ? err : null);
        try {
            // Live sinks (like the v1 CLI): program output streams to stdout as it prints; runtime
            // diagnostics ([THREAD ERROR]/[MONITOR ERROR]/loop warnings) go to stderr, as in v1/js.
            Path entry = Path.of(file).toAbsolutePath().normalize();
            Path moduleRoot = configuredModuleRoot != null ? configuredModuleRoot : entry.getParent();
            // A failure is reported where it always was, before an `onerror` handler runs.
            PrintStream errors = resultOnly ? err : out;
            Engine.Outcome outcome = new Engine().setTaskRunner(taskRunner).setArgs(scriptArgs)
                    .setSourceId(entry.toString())
                    .setModuleResolver(new FileModuleResolver(moduleRoot))
                    .setFailureReporter(e -> errors.println("Runtime error: " + e.positioned()))
                    .execute(source, props, resultOnly ? line -> {} : out::println, err::println);
            if (resultOnly || showResult) {
                String problem = resultProblem(outcome.result());
                if (problem != null) {
                    err.println(problem);
                    return 1;
                }
                out.println(TeeFormat.json(outcome.result()));
            }
            return 0;
        } catch (Parsing.SyntaxException e) {
            // malformed input: a concise stderr line + nonzero exit (a script *runtime* error is in stdout)
            err.println("propertee2: " + file + ": " + e.getMessage());
            return 1;
        } catch (TeeError e) {
            // a script runtime error: on stdout, part of the output, or on stderr under --result-only.
            // When an `onerror` handler ran it was reported before the handler; under --result-only
            // (and --show-result) the handler's value is the result.
            if (e.handler() == null) (resultOnly ? err : out).println("Runtime error: " + e.positioned());
            else if (resultOnly || showResult) out.println(TeeFormat.json(e.handler().value()));
            return 1;
        } catch (ModuleResolutionException e) {
            err.println("propertee2: " + e.getMessage());
            return 1;
        } finally {
            taskRunner.shutdown();
        }
    }

    /**
     * Why a run's result cannot be printed as JSON, or null when it can. JSON has no form for
     * Infinity, -Infinity or NaN (spec v0.32.0), so such a result fails like a runtime error
     * rather than printing text that is not JSON.
     */
    static String resultProblem(Object result) {
        TeeFormat.NonFinite found = TeeFormat.firstNonFinite(result, "result");
        if (found == null) return null;
        return "propertee2: " + (found.path().equals("result")
                ? "the result is " + found.number()
                : "the result contains " + found.number() + " at " + found.path())
                + ", which JSON cannot represent";
    }

    /**
     * How the REPL, its debugger and the DAP server show a value a person asked for — an echoed
     * expression, a variable, a function's return value: as JSON, the way a script writes the
     * value ({@code {"test":"hello"}}, {@code "hello"}, {@code [1,2]}), so it can be read back
     * and pasted. Until 0.58.0 it was the form {@code PRINT} gives it, which leaves a string
     * bare and puts single quotes around one inside an array or an object.
     */
    static String show(Object value) {
        try {
            return TeeFormat.json(value);
        } catch (TeeFormat.NotJsonException e) {
            return TeeFormat.display(value);      // a host value JSON has no form for
        }
    }

    /**
     * {@code --check} (0.54.0): read the script and do what {@link #run} does before its first
     * statement — parse it, apply the load-time rules, resolve and check its imports
     * ({@link Engine#check}) — and nothing more. Prints nothing and returns 0 when the script would
     * run; otherwise the line the run would stop with, in the run's words, goes to {@code err}
     * (stdout stays empty, as under {@code --result-only}), and it returns 1.
     */
    static int check(String file, Path configuredModuleRoot, PrintStream err) {
        String source = readScript(file, err);
        if (source == null) return 1;
        try {
            Path entry = Path.of(file).toAbsolutePath().normalize();
            Path moduleRoot = configuredModuleRoot != null ? configuredModuleRoot : entry.getParent();
            new Engine().setSourceId(entry.toString())
                    .setModuleResolver(new FileModuleResolver(moduleRoot))
                    .check(source);
            return 0;
        } catch (Parsing.SyntaxException e) {
            err.println("propertee2: " + file + ": " + e.getMessage());
            return 1;
        } catch (TeeError e) {
            // a load-time refusal or an import's error: the run's `Runtime error:` line
            err.println("Runtime error: " + e.positioned());
            return 1;
        } catch (ModuleResolutionException e) {
            err.println("propertee2: " + e.getMessage());
            return 1;
        }
    }

    /** The script's text, or null after the line that says why it cannot be read went to {@code err}. */
    private static String readScript(String file, PrintStream err) {
        try {
            return Files.readString(Path.of(file), StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            err.println("propertee2: no such file: " + file);
        } catch (IOException e) {
            err.println("propertee2: cannot read " + file + ": " + e.getMessage());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseProps(String json) {
        Object parsed;
        try {
            parsed = JsonParser.parse(json);
        } catch (TeeError e) {
            fail("-p value is not valid JSON: " + e.getMessage());
            return Map.of();   // unreachable
        }
        if (!(parsed instanceof Map) || parsed instanceof JsonNull) fail("-p value must be a JSON object");
        // a numeral too large to represent is refused, as JSON_PARSE refuses it (spec v0.35.0)
        TeeFormat.NonFinite big = TeeFormat.firstNonFinite(parsed, "props");
        if (big != null) fail("-p value: " + big.path() + " is a number too large to represent");
        return (Map<String, Object>) parsed;
    }

    private static void fail(String message) {
        System.err.println("propertee2: " + message);
        usage(System.err);
        System.exit(2);
    }

    private static void usage(PrintStream out) {
        out.println("""
                usage: propertee2 [-p <json-object>] [--module-root <dir>] [--show-shell] [--show-result] [-i | --result-only | --check] [script.tee] [args...]

                  With no script file, starts an interactive REPL on stdin. In the REPL
                  (and under -i) a `debug` statement pauses the run and opens a pdb-style
                  debug> prompt in the paused scope.

                  Arguments after the script are passed to it as the _ARGS
                  string array (option parsing stops at the script path).

                  -p, --props <json>   host-injected built-in properties (a JSON object)
                  -i, --interactive    run the script in a REPL session, then stay in the
                                       REPL with its state (debug statements break)
                  --result-only        print only the script's result, as JSON: its top-level
                                       return value (else the final `result` global, else {}).
                                       PRINT output is discarded, stderr output is kept, and
                                       a runtime error, or a result JSON cannot hold (Infinity,
                                       NaN), goes to stderr with exit code 1; after a failure
                                       the result is what an `onerror` handler returned
                  --show-result        run as usual, then print the script's result as
                                       --result-only prints it, as the last line of stdout.
                                       Under -i and in the REPL, after each script the
                                       session runs. Not with --result-only or --check
                  --show-shell         show what SHELL commands print, on stderr, while they
                                       run, line by line. SHELL returns the same output as
                                       without it, and stdout is unchanged
                  --check              check the script without running it: its syntax, the
                                       load-time rules and its imports. Prints nothing when
                                       it would run; else the error the run would stop at,
                                       on stderr, with exit code 1

                  Exit codes: 0 the run completed, 1 it failed or was refused, 2 bad usage.
                  --module-root <dir>  root used to resolve imported module paths (defaults
                                       to the entry file's directory, or the current directory)
                  --dap                Debug Adapter Protocol server on stdio (for IDEs;
                                       the script arrives via the DAP launch request).
                                       --show-shell and --show-result apply to that script
                  -v, --version        print version and exit
                  -h, --help           print this help and exit""");
    }

    private static String version() {
        String v = Main.class.getPackage().getImplementationVersion();
        return v != null ? v : "0.1.0";
    }
}
