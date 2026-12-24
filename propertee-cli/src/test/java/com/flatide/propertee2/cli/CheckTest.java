package com.flatide.propertee2.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@code propertee2 --check} (0.54.0): read the script and do what a run does before its first
 * statement — parse, the load-time rules, the imports — then stop. Silent with exit 0 when the
 * script would run; otherwise exactly the run's error, on stderr, exit 1. (Usage errors exit the
 * JVM and are not tested in process.)
 */
class CheckTest {

    private record Run(int code, String out, String err) {}

    private Path dir;

    @BeforeEach void makeDir() throws IOException {
        dir = Files.createTempDirectory("check").toRealPath();
    }

    @AfterEach void removeDir() throws IOException {
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    private void write(String name, String source) throws IOException {
        Path p = dir.resolve(name);
        Files.createDirectories(p.getParent());
        Files.writeString(p, source);
    }

    private String path(String name) {
        return dir.resolve(name).toString();
    }

    private String masked(String s) {
        return s.replace(dir.toString(), "{DIR}");
    }

    private Run check(String file, Path moduleRoot) {
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int code = Main.check(file, moduleRoot, new PrintStream(errBuf, true, StandardCharsets.UTF_8));
        return new Run(code, "", errBuf.toString(StandardCharsets.UTF_8));
    }

    private Run run(String file, Path moduleRoot) {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int code = Main.run(file, Map.of(), List.of(), moduleRoot, false,
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8));
        return new Run(code, outBuf.toString(StandardCharsets.UTF_8), errBuf.toString(StandardCharsets.UTF_8));
    }

    /** {@code Main.main} with stdout and stderr of its own; only for invocations that exit 0. */
    private Run main(String... args) {
        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(outBuf, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(errBuf, true, StandardCharsets.UTF_8));
        try {
            Main.main(args);
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        return new Run(0, outBuf.toString(StandardCharsets.UTF_8), errBuf.toString(StandardCharsets.UTF_8));
    }

    /**
     * A script that would run is not run: nothing printed, no SHELL command, no file written; the
     * arguments after the script, {@code -p} and {@code --show-shell} change nothing.
     */
    @Test void aScriptThatWouldRunIsNotRun() throws IOException {
        write("ok.tee", "PRINT(\"printed\")\n"
                + "SHELL(\"touch " + path("shell-ran") + "\")\n"
                + "WRITE_FILE(\"" + path("written.txt") + "\", \"x\")\n"
                + "multi r do\n    thread a: SHELL(\"touch " + path("thread-ran") + "\")\nend\n"
                + "return 1 / 0\n");
        Run quiet = new Run(0, "", "");
        assertEquals(quiet, check(path("ok.tee"), null));
        assertEquals(quiet, main("--check", path("ok.tee")));
        assertEquals(quiet, main("--check", path("ok.tee"), "a", "-i", "--result-only"));
        assertEquals(quiet, main("--show-shell", "-p", "{\"x\": 1}", "--check", path("ok.tee")));
        for (String file : List.of("shell-ran", "written.txt", "thread-ran")) {
            assertFalse(Files.exists(dir.resolve(file)), file + " exists: the script ran");
        }
    }

    /**
     * Each way a script is refused before it starts: {@code --check} gives the run's own error text
     * on stderr — the run prints it on stdout or stderr, and nothing else — with the same exit code.
     */
    @Test void aRefusedScriptGetsTheRunsError() throws IOException {
        write("syntax.tee", "PRINT(\"before\")\nx = (1 +\n");
        write("load_rule.tee", "PRINT(\"before\")\nfunction f() do\n    return\n        1\nend\n");
        write("loose_break.tee", "PRINT(\"before\")\nbreak\n");
        write("on_error.tee", "PRINT(\"before\")\nonerror do\nend\n");
        write("missing.tee", "import nowhere as n\nPRINT(\"before\")\n");
        write("broken.tee", "import lib.broken as b\nPRINT(\"before\")\n");
        write("nested.tee", "import lib.nested as n\nPRINT(\"before\")\n");
        write("caps.tee", "import lib.caps as c\nPRINT(\"before\")\n");
        write("lib/broken.tee", "function f() do\n    x = (\nend\n");
        write("lib/nested.tee", "import lib.circle as c\n");
        write("lib/circle.tee", "import lib.nested as n\n");
        write("lib/caps.tee", "function LOUD() do\nend\n");
        String expecting = "{'(', '-', '{', '[', 'not', 'true', 'false', 'null', '::', ID, INTEGER, STRING}";
        Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("syntax.tee", "propertee2: {DIR}/syntax.tee: syntax error at 3:1 - mismatched input '<EOF>' expecting " + expecting + "\n");
        cases.put("load_rule.tee", "Runtime error: Runtime Error at line 3:5: The value of 'return' must start on the same line\n");
        cases.put("loose_break.tee", "Runtime error: Runtime Error at line 2:1: 'break' must be inside a loop\n");
        cases.put("on_error.tee", "Runtime error: Runtime Error at line 2:1: 'onerror' must come right after the imports\n");
        cases.put("missing.tee", "Runtime error: Runtime Error at line 1:1: Module 'nowhere' was not found\n");
        cases.put("broken.tee", "Runtime error: Runtime Error at {DIR}/lib/broken.tee line 3:1: Invalid module 'lib.broken': syntax error at 3:1 - mismatched input 'end' expecting " + expecting + "\n");
        cases.put("nested.tee", "Runtime error: Runtime Error at {DIR}/lib/circle.tee line 1:1: Circular import: lib.nested -> lib.circle -> lib.nested\n");
        cases.put("caps.tee", "Runtime error: Runtime Error at {DIR}/lib/caps.tee line 1:1: Cannot define function 'LOUD': all-uppercase names are reserved for built-in and host functions\n");
        cases.forEach((file, error) -> {
            Run checked = check(path(file), null);
            Run ran = run(path(file), null);
            assertEquals(1, checked.code(), file);
            assertEquals(error, masked(checked.err()), file);
            assertEquals(1, ran.code(), file);
            assertEquals(checked.err(), ran.out() + ran.err(), file + ": the run says the same");
        });
    }

    /** What a run cannot even read — the script, the module root — is reported as the run reports it. */
    @Test void unreadableInputIsReportedAsARunReportsIt() throws IOException {
        write("ok.tee", "PRINT(1)\n");
        Run checked = check(path("missing.tee"), null);
        assertEquals(new Run(1, "", "propertee2: no such file: " + path("missing.tee") + "\n"), checked);
        assertEquals(run(path("missing.tee"), null), checked);
        Path noRoot = dir.resolve("no-such-dir");
        Run badRoot = check(path("ok.tee"), noRoot);
        assertEquals(1, badRoot.code());
        assertTrue(badRoot.err().startsWith("propertee2: "), badRoot.err());
        assertEquals(run(path("ok.tee"), noRoot), badRoot);
    }

    /**
     * Imports are resolved where a run resolves them: from the entry's directory, or from
     * {@code --module-root}. A module's top level never runs, in a run or a check.
     */
    @Test void importsResolveWhereARunResolvesThem() throws IOException {
        write("app/main.tee", "import util as u\nPRINT(u::f())\n");
        write("app/util.tee", "PRINT(\"top level\")\nfunction f() do\n    return 1\nend\n");
        write("lib/util.tee", "function f() do\n    return (\nend\n");
        assertEquals(new Run(0, "", ""), check(path("app/main.tee"), null));
        Run other = check(path("app/main.tee"), dir.resolve("lib"));
        assertEquals(1, other.code());
        assertTrue(masked(other.err()).startsWith(
                "Runtime error: Runtime Error at {DIR}/lib/util.tee line 3:1: Invalid module 'util': syntax error"), other.err());
        assertEquals("1\n", run(path("app/main.tee"), null).out());
    }

    /** Errors only running finds are not reported: such a script passes the check and fails its run. */
    @Test void errorsFoundOnlyByRunningPassTheCheck() throws IOException {
        write("caps.tee", "function LOUD() do\nend\n");
        write("unknown.tee", "NO_SUCH_FUNCTION()\n");
        write("types.tee", "x = 1 + \"a\" - 2\n");
        for (String file : List.of("caps.tee", "unknown.tee", "types.tee")) {
            assertEquals(new Run(0, "", ""), check(path(file), null), file);
            Run ran = run(path(file), null);
            assertTrue(ran.code() == 1 && ran.out().startsWith("Runtime error: "), file + ": " + ran);
        }
    }

    @Test void helpShowsTheOption() {
        Run help = main("--check", "-h");
        assertTrue(help.out().contains("[--show-result] [-i | --result-only | --check]"), help.out());
        assertTrue(help.out().contains("  --check              check the script without running it"), help.out());
    }
}
