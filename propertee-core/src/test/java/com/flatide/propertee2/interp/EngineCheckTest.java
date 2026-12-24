package com.flatide.propertee2.interp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flatide.propertee2.Parsing;
import com.flatide.propertee2.module.ModuleResolver;
import com.flatide.propertee2.module.ModuleSource;
import com.flatide.propertee2.value.TeeError;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * {@link Engine#check} (0.54.0): everything {@link Engine#execute} does before a script's first
 * statement, and nothing after it. A check passes exactly when a run would start, and refuses with
 * exactly the error that run would be refused with.
 */
class EngineCheckTest {

    private static final String OK = "ok";

    /** An error's kind and text, to compare a check with a start. */
    private static String check(Engine engine, String source) {
        try {
            engine.check(source);
            return OK;
        } catch (Parsing.SyntaxException e) {
            return "syntax: " + e.getMessage();
        } catch (TeeError e) {
            return "runtime: " + e.positioned();
        }
    }

    /** What a run of the source is refused with, else {@link #OK} (it started; its own errors do not count). */
    private static String start(Engine engine, String source) {
        StringBuilder printed = new StringBuilder();
        try {
            engine.execute(source, Map.of(), line -> printed.append(line), line -> printed.append(line));
            return OK;
        } catch (Parsing.SyntaxException e) {
            return "syntax: " + e.getMessage();
        } catch (TeeError e) {
            // a refusal comes before the first statement, so nothing was printed
            return printed.isEmpty() ? "runtime: " + e.positioned() : OK;
        }
    }

    /** A resolver serving {@code sources} by display name (source id {@code module:<name>}), counting its calls. */
    private static ModuleResolver modules(Map<String, String> sources, AtomicInteger calls) {
        return request -> {
            calls.incrementAndGet();
            String key = request.displayName();
            String source = sources.get(key);
            return source == null ? null
                    : new ModuleSource(request.moduleId(), request.version(), "module:" + key, source);
        };
    }

    /** Nothing runs: no statement, no host function, no thread; the result is not computed. */
    @Test void nothingRuns() {
        AtomicInteger called = new AtomicInteger();
        Engine engine = new Engine().registerExternal("TOUCH", args -> {
            called.incrementAndGet();
            return 1;
        });
        String source = "TOUCH()\nmulti r do\n    thread a: TOUCH()\nend\nloop x in [1, 2] do\n    TOUCH()\nend\nreturn 1 / 0\n";
        assertEquals(OK, check(engine, source));
        assertEquals(0, called.get());
    }

    /** Errors only running finds are not looked for: the check passes where the run fails at once. */
    @Test void errorsFoundOnlyByRunningAreNotReported() {
        for (String source : new String[]{
                "NO_SUCH_FUNCTION()\n",
                "x = no_such_function()\n",
                "function FOO() do\nend\n",
                "x = 1 + \"a\" - 2\n",
                "PRINT(undefined_variable)\n",
                "x = {}\nx.a.b = 1\n"}) {
            assertEquals(OK, check(new Engine(), source), source);
            assertTrue(new Engine().run(source).startsWith("Runtime error: "), source);
        }
    }

    @Test void aSyntaxErrorIsTheRunsSyntaxError() {
        String source = "x = (1 +\n";
        assertTrue(check(new Engine(), source).startsWith("syntax: syntax error at 2:1 - "));
        assertEquals(start(new Engine(), source), check(new Engine(), source));
    }

    /**
     * The imports are resolved, parsed and checked as a run's are: every error a start gives, the
     * check gives; a module's top level never runs, so it is not checked beyond its own rules.
     */
    @Test void importsAreCheckedAsARunChecksThem() {
        AtomicInteger calls = new AtomicInteger();
        Map<String, String> sources = Map.of(
                "good", "PRINT(\"top level\")\nFAIL_AT_ONCE()\nfunction f() do\n    return 1\nend\n",
                "broken", "function f() do\n    x = (\nend\n",
                "nested", "import good as g\nimport caps as c\n",
                "circle", "import circle as c\n",
                "loose", "break\n",
                "caps", "function FOO() do\nend\n",
                "blocked", "function f() do\n    SHELL(\"x\")\nend\n");
        Engine engine = new Engine().setModuleResolver(modules(sources, calls)).setIgnoredFunctions(Set.of("SHELL"));
        Map<String, String> cases = new LinkedHashMap<>();
        cases.put("import good as g\nPRINT(g::f())\n", OK);
        cases.put("import missing as m\n", "runtime: Runtime Error at line 1:1: Module 'missing' was not found");
        cases.put("import good as g\nimport good as g\n", "runtime: Runtime Error at line 2:1: Duplicate import alias 'g'");
        cases.put("import good.0 as g\n", "runtime: Runtime Error at line 1:1: Module version must be a canonical positive integer");
        cases.put("import broken as b\n", "runtime: Runtime Error at module:broken line 3:1: Invalid module 'broken': syntax error at 3:1 - mismatched input 'end' expecting {'(', '-', '{', '[', 'not', 'true', 'false', 'null', '::', ID, INTEGER, STRING}");
        cases.put("import nested as n\n", "runtime: Runtime Error at module:caps line 1:1: Cannot define function 'FOO': all-uppercase names are reserved for built-in and host functions");
        cases.put("import circle as c\n", "runtime: Runtime Error at module:circle line 1:1: Circular import: circle -> circle");
        cases.put("import loose as l\n", "runtime: Runtime Error at module:loose line 1:1: 'break' must be inside a loop");
        cases.put("import caps as c\n", "runtime: Runtime Error at module:caps line 1:1: Cannot define function 'FOO': all-uppercase names are reserved for built-in and host functions");
        cases.put("import blocked as b\n", "runtime: Runtime Error at module:blocked line 2:5: 'SHELL' is not available in this environment");
        cases.forEach((source, want) -> {
            assertEquals(want, check(engine, source), source);
            assertEquals(want, start(engine, source), source);
        });
        assertTrue(calls.get() > 0, "the check resolves the imports");
        // without a resolver an import is refused, as a run refuses it
        String refused = "runtime: Runtime Error at line 1:1: import requires a module resolver";
        assertEquals(refused, check(new Engine(), "import good as g\n"));
        assertEquals(refused, start(new Engine(), "import good as g\n"));
    }

    /**
     * The host restrictions are the load-time gate's: a blocked construct is refused even in a
     * branch that would never run, and the first violation in document order wins.
     */
    @Test void hostRestrictionsAreChecked() {
        Engine engine = new Engine().setHiddenKeywords(Set.of("multi")).setIgnoredFunctions(Set.of("SHELL"));
        String source = "if false then\n    SHELL(\"x\")\nend\nmulti r do\nend\n";
        String refused = "runtime: Runtime Error at line 2:5: 'SHELL' is not available in this environment";
        assertEquals(refused, check(engine, source));
        assertEquals(refused, start(engine, source));
        assertEquals(OK, check(new Engine(), source));
    }
}
