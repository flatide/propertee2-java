package com.flatide.propertee2.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The REPL loop: continuation, echo, error recovery. Non-interactive (no prompts), as when piped. */
class ReplTest {

    private record Run(String out, String err) {}

    private Run repl(String input) throws IOException {
        return repl(input, Map.of());
    }

    private Run repl(String input, Map<String, Object> props) throws IOException {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        Repl.run(props, new BufferedReader(new StringReader(input)),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8),
                false, "test");
        return new Run(outBuf.toString(StandardCharsets.UTF_8), errBuf.toString(StandardCharsets.UTF_8));
    }

    @Test void statePersistsAndExpressionsEcho() throws IOException {
        Run r = repl("x = 10\nx + 5\nPRINT(x)\n");
        assertEquals("15\n10\n", r.out());        // echo of x+5, then PRINT output; no echo for assignment/PRINT
        assertEquals("", r.err());
    }

    /**
     * 0.58.0: a value a person asked for is shown as JSON — what a script writes — not in the form
     * PRINT gives it, which left a string bare and put single quotes around one inside a container
     * ({ "test": 'hello' }).
     */
    @Test void valuesAreEchoedAsJson() throws IOException {
        Run r = repl("a = {\"test\": \"hello\"}\na\n[\"x\", 1, true, 1.5]\n\"str\"\nnull\n{}\n"
                + "{\"k\": {\"n\": [1, \"two\"]}, \"q\": \"a \\\"b\\\"\"}\nPRINT(a, \"str\")\n");
        assertEquals("{\"test\":\"hello\"}\n"
                + "[\"x\",1,true,1.5]\n"
                + "\"str\"\n"
                + "null\n"                                              // {} is not echoed; null is
                + "{\"k\":{\"n\":[1,\"two\"]},\"q\":\"a \\\"b\\\"\"}\n"
                + "{ \"test\": 'hello' } str\n", r.out());             // PRINT is the language's, and unchanged
        assertEquals("", r.err());
    }

    @Test void theDebuggerShowsValuesAsJsonToo() throws IOException {
        String script = tempScript("""
                function greet(name, tags) do
                    return {"hello": name}
                end
                g = "top"
                debug
                x = greet("Ann", ["a", "b"])
                PRINT("end")
                """);
        // :globals at the debug statement; two steps into greet for :vars and two expressions;
        // :r steps out and shows what greet returned. The "at line ..." step lines are left out.
        Run r = replPreload(":globals\n:s\n:s\n:vars\ntags\nname + \"!\"\n:r\n:c\n", script);
        assertEquals("debug at line 5:1\n"
                + "g = \"top\"\n"
                + "name = \"Ann\"\n"
                + "tags = [\"a\",\"b\"]\n"
                + "[\"a\",\"b\"]\n"
                + "\"Ann!\"\n"
                + "greet returned {\"hello\":\"Ann\"}\n"
                + "end\n", r.out().replaceAll("(?m)^at line.*\\n", ""));
        assertEquals("", r.err());
    }

    /** --show-result in a session (0.58.0): each script it runs is followed by the line script mode prints. */
    @Test void showResultFollowsEachScriptTheSessionRuns() throws IOException {
        String returns = tempScript("PRINT(\"one\")\nreturn [1, \"a\"]\n");
        String global = tempScript("result = {\"n\": 2}\n\"not echoed\"\n");
        String neither = tempScript("x = 3\nx\n");
        String handled = tempScript("onerror e do\n    return {\"failed\": e.message}\nend\nnope + 1\n");
        String fails = tempScript("PRINT(\"before\")\nnope + 1\n");
        String input = ":run " + global + "\n:run " + handled + "\n:run " + fails + "\n\"typed\"\nx\n";

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        Repl.run(Map.of(), java.util.List.of(), new BufferedReader(new StringReader(input)),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8),
                false, "test", returns, java.nio.file.Path.of("."), false, true);
        assertEquals("one\n[1,\"a\"]\n"                                   // the -i script: its top-level return
                + "{\"n\":2}\n"                                          // the result global, not the trailing expression
                + "Runtime error: Runtime Error at line 4:1: Variable 'nope' is not defined\n"
                + "{\"failed\":\"Variable 'nope' is not defined\"}\n"    // what the onerror handler returned
                + "before\nRuntime error: Runtime Error at line 2:1: Variable 'nope' is not defined\n"   // a failure adds nothing
                + "\"typed\"\n"                                          // typed input is echoed as ever
                + "Runtime error: Runtime Error at line 1:1: Variable 'x' is not defined\n",
                outBuf.toString(StandardCharsets.UTF_8));
        assertEquals("", errBuf.toString(StandardCharsets.UTF_8));

        // a return belongs to the run that made it: the next script, which has none, gives the
        // result global, and one with neither gives {}
        outBuf.reset();
        Repl.run(Map.of(), java.util.List.of(), new BufferedReader(new StringReader(":run " + neither + "\n")),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8),
                false, "test", returns, java.nio.file.Path.of("."), false, true);
        assertEquals("one\n[1,\"a\"]\n{}\n", outBuf.toString(StandardCharsets.UTF_8));
        // and without the option a script's trailing expression is echoed, as typed input's is
        assertEquals("3\n", replPreload("", neither).out());
    }

    @Test void unclosedBlockContinuesUntilEnd() throws IOException {
        Run r = repl("function f(n) do\n    return n * 2\nend\nf(21)\n");
        assertEquals("42\n", r.out());
        assertEquals("", r.err());
    }

    @Test void blankLineAbandonsAnUnfinishedInput() throws IOException {
        Run r = repl("if true then\n\n1 + 1\n");   // blank line escapes the continuation
        assertEquals("2\n", r.out());              // the session goes on
        assertEquals(true, r.err().contains("syntax error"));
    }

    @Test void runtimeErrorPrintsAndSessionContinues() throws IOException {
        Run r = repl("nope + 1\n\"still\" + \" alive\"\n");
        assertEquals(true, r.out().startsWith("Runtime error: Runtime Error at line 1:"));
        assertEquals(true, r.out().endsWith("\"still alive\"\n"));       // a string is echoed as JSON writes it
        assertEquals("", r.err());
    }

    @Test void definiteSyntaxErrorReportsWithoutContinuation() throws IOException {
        Run r = repl("x = )\n7\n");
        assertEquals("7\n", r.out());
        assertEquals(true, r.err().contains("syntax error"));
    }

    @Test void exitCommandStopsTheLoop() throws IOException {
        Run r = repl("1 + 1\n:exit\n99\n");
        assertEquals("2\n", r.out());              // nothing after :exit runs
    }

    @Test void propsAreInjected() throws IOException {
        Run r = repl("width * 2\n", Map.of("width", 100));
        assertEquals("200\n", r.out());
    }

    @Test void shellWorksOutOfTheBox() throws IOException {
        // 0.19.0: the CLI wires an in-process SimpleTaskRunner, so SHELL succeeds without a host
        Run r = repl("r = SHELL(\"echo from-repl\")\nr.value\n");
        assertEquals("\"from-repl\"\n", r.out());
        assertEquals("", r.err());
    }

    // ---- the debugger (0.22.0): debug breaks in the REPL / :run / -i --------------------------

    private Run replPreload(String input, String preload) throws IOException {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        Repl.run(Map.of(), new BufferedReader(new StringReader(input)),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8),
                false, "test", preload);
        return new Run(outBuf.toString(StandardCharsets.UTF_8), errBuf.toString(StandardCharsets.UTF_8));
    }

    /** The confirmation {@code :load} prints (0.34.0): it loads without running. */
    private static String loaded(String path) {
        return "loaded " + path + " — :run runs it, :debug pauses at its first statement\n";
    }

    private String tempScript(String source) throws IOException {
        java.nio.file.Path f = java.nio.file.Files.createTempFile("repl-debug", ".tee");
        f.toFile().deleteOnExit();
        java.nio.file.Files.writeString(f, source, StandardCharsets.UTF_8);
        return f.toString();
    }

    @Test void debugPromptEvaluatesInThePausedFrameAndContinues() throws IOException {
        // Typed function, then a call that breaks inside it: the prompt reads/writes the local
        // frame (with multi-line continuation), and :c resumes with the mutation applied.
        Run r = repl("""
                function f(a) do
                    b = a + 1
                    debug
                    return b
                end
                f(1)
                b
                if b == 2 then
                b = 99
                end
                :c
                """);
        assertEquals("debug at line 3:5\n2\n99\n", r.out());
        assertEquals("", r.err());
    }

    @Test void debugQuitAbortsTheRunButKeepsTheSession() throws IOException {
        String script = tempScript("g = 2\ndebug\ng = 3\n");
        Run r = repl("g = 1\n:run " + script + "\n:q\ng\n");
        assertEquals("debug at line 2:1\ndebug: run aborted; session state kept\n2\n", r.out());
        assertEquals("", r.err());
    }

    @Test void runRunsAFileIntoTheSession() throws IOException {
        String script = tempScript("x = 7\nfunction dbl(n) do\n    return n * 2\nend\n");
        Run r = repl(":run " + script + "\ndbl(x)\n");
        assertEquals("14\n", r.out());
        assertEquals("", r.err());
    }

    @Test void varsDumpsThePausedFunctionFrame() throws IOException {
        String script = tempScript("function f(a) do\n    b = a * 2\n    debug\n    return b\nend\ntop = f(3)\n");
        Run r = repl(":run " + script + "\n:vars\n:c\ntop\n");
        assertEquals("debug at line 3:5\na = 3\nb = 6\n6\n", r.out());
        assertEquals("", r.err());
    }

    @Test void preloadRunsTheScriptThenDropsIntoTheReplWithItsState() throws IOException {
        // `propertee2 -i script.tee`: the debugger is live during the preload, and the REPL
        // afterwards shares the script's globals.
        String script = tempScript("seed = 5\ndebug\nseed = seed + 1\n");
        Run r = replPreload("seed\n:c\nseed\n", script);
        assertEquals("debug at line 2:1\n5\n6\n", r.out());
        assertEquals("", r.err());
    }

    @Test void argsFlowIntoThePreloadAndTheSession() throws IOException {
        // `propertee2 -i script.tee alpha 42` — _ARGS visible in the preload and afterwards
        String script = tempScript("PRINT(\"from script:\", _ARGS.1)\n");
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        Repl.run(Map.of(), java.util.List.of("alpha", "42"),
                new BufferedReader(new StringReader("_ARGS.2\n")),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8),
                false, "test", script);
        assertEquals("from script: alpha\n\"42\"\n", outBuf.toString(StandardCharsets.UTF_8));   // _ARGS holds strings
        assertEquals("", errBuf.toString(StandardCharsets.UTF_8));
    }

    @Test void eofAtTheDebugPromptResumesTheRun() throws IOException {
        String script = tempScript("debug\nPRINT(\"after\")\n");
        Run r = replPreload(":run " + script + "\n", null);
        assertEquals("debug at line 1:1\nafter\n", r.out());
        assertEquals("", r.err());
    }

    // ---- 0.23.0: stepping, :where, line breakpoints -------------------------------------------

    private static final String STEP_SCRIPT = """
            function inner(n) do
                x = n * 2
                return x
            end
            a = 1
            debug
            b = inner(a)
            PRINT(b)
            """;

    @Test void stepNextThenIntoWalksTheScriptWithWhere() throws IOException {
        String script = tempScript(STEP_SCRIPT);
        Run r = repl(":run " + script + "\n:n\n:s\n:vars\n:w\n:c\n");
        assertEquals("""
                debug at line 6:1
                at line 7:1: b = inner(a)
                at line 2:5: x = n * 2
                n = 1
                top level → inner (called at 7:5)
                at line 2:5: x = n * 2
                2
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void stepOutReturnsToTheCaller() throws IOException {
        String script = tempScript(STEP_SCRIPT);
        Run r = repl(":run " + script + "\n:s\n:s\n:r\n:c\n");
        // debug@6 -> :s stops at 7, :s enters inner (line 2), :r runs to the caller's next
        // statement — echoing what inner returned on the way (0.29.0)
        assertEquals("""
                debug at line 6:1
                at line 7:1: b = inner(a)
                at line 2:5: x = n * 2
                inner returned 2
                at line 8:1: PRINT(b)
                2
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void stepOverAcrossACallEchoesItsReturn() throws IOException {
        String script = tempScript(STEP_SCRIPT);
        Run r = repl(":run " + script + "\n:n\n:n\n:c\n");
        // The second :n runs b = inner(a) to completion; its crossed return is echoed (0.29.0).
        assertEquals("""
                debug at line 6:1
                at line 7:1: b = inner(a)
                inner returned 2
                at line 8:1: PRINT(b)
                2
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void breakpointSetAfterLoadFiresOnRunAndDeletes() throws IOException {
        String script = tempScript("x = 1\nx = x + 1\nPRINT(x)\n");
        // load (nothing runs), set a breakpoint by line, run into it, then delete it and re-run
        Run r = repl(":load " + script + "\n:b 2\n:run\nx\n:c\n:bd 2\n:run\n");
        assertEquals(loaded(script) + """
                breakpoint added at line 2
                breakpoint at line 2:1: x = x + 1
                1
                2
                breakpoint deleted at line 2
                2
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void breakpointListAndClearAll() throws IOException {
        Run r = repl(":b\n:b 5\n:b 3\n:b\n:bd\n:b\n");
        assertEquals("""
                (no breakpoints)
                breakpoint added at line 5
                breakpoint added at line 3
                breakpoints: 3, 5
                all breakpoints deleted
                (no breakpoints)
                """, r.out());
        assertEquals("", r.err());
    }

    // ---- 0.31.0: :run / :debug re-execution -------------------------------------------------

    @Test void runReexecutesTheLastLoadedScript() throws IOException {
        String script = tempScript("::hits = ::hits + 1\nPRINT(::hits)\n");
        // seed the global, load once, then :run twice without repeating the path
        Run r = repl("::hits = 0\n:load " + script + "\n:run\n:run\n");
        assertEquals(loaded(script) + "1\n2\n", r.out());       // :load itself runs nothing
        assertEquals("", r.err());
    }

    @Test void runTakesAnExplicitPathAndRemembersIt() throws IOException {
        String a = tempScript("PRINT(\"a\")\n");
        String b = tempScript("PRINT(\"b\")\n");
        Run r = repl(":load " + a + "\n:run " + b + "\n:run\n");   // :run b, then :run defaults to b
        assertEquals(loaded(a) + "b\nb\n", r.out());
        assertEquals("", r.err());
    }

    @Test void runWithNoLoadedScriptReports() throws IOException {
        Run r = repl(":run\n");
        assertEquals("", r.out());
        assertEquals(true, r.err().contains("no script loaded yet"));
    }

    @Test void debugPausesTheLoadedScriptAtItsFirstStatement() throws IOException {
        String script = tempScript("x = 1\nx = x + 1\nPRINT(x)\n");
        // :debug stops before line 1; :vars shows nothing yet, :c runs to completion
        Run r = repl(":load " + script + "\n:debug\n:vars\n:c\n");
        assertEquals(loaded(script) + """
                at line 1:1: x = 1
                (no locals — top level; use :globals)
                2
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void debugReRunSteppingWalksFromEntry() throws IOException {
        String script = tempScript("a = 2\nb = a + 3\nPRINT(b)\n");
        // pause at line 1, step to 2, step to 3, then continue
        Run r = repl(":debug " + script + "\n:n\n:n\n:c\n");
        assertEquals("""
                at line 1:1: a = 2
                at line 2:1: b = a + 3
                at line 3:1: PRINT(b)
                5
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void listShowsTheLoadedScriptWithLineNumbers() throws IOException {
        String script = tempScript("x = 1\nfunction f(n) do\n    return n\nend\nPRINT(f(x))\n");
        Run r = repl(":load " + script + "\n:list\n");
        assertEquals(loaded(script) + """
                 1  x = 1
                 2  function f(n) do
                 3      return n
                 4  end
                 5  PRINT(f(x))
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void listMarksBreakpointLinesAndTakesAnExplicitPath() throws IOException {
        String script = tempScript("a = 1\na = a + 1\nPRINT(a)\n");
        Run r = repl(":b 2\n:list " + script + "\n");
        assertEquals("""
                breakpoint added at line 2
                 1  a = 1
                 2* a = a + 1
                 3  PRINT(a)
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void listWithNoLoadedScriptReports() throws IOException {
        Run r = repl(":list\n");
        assertEquals("", r.out());
        assertEquals(true, r.err().contains("no script loaded yet"));
    }

    @Test void listDoesNotChangeTheReRunTarget() throws IOException {
        String a = tempScript("PRINT(\"a\")\n");
        String b = tempScript("PRINT(\"b\")\n");
        // load a, peek at b with :list, then :run must still default to a
        Run r = repl(":load " + a + "\n:list " + b + "\n:run\n");
        assertEquals(loaded(a) + """
                 1  PRINT("b")
                a
                """, r.out());
        assertEquals("", r.err());
    }

    // ---- :list at the debug> prompt ------------------------------------------------------------

    @Test void listAtTheDebugPromptShowsTheLinesAroundThePausedOne() throws IOException {
        StringBuilder source = new StringBuilder();
        for (int i = 1; i <= 30; i++) {
            source.append(i == 15 || i == 30 ? "debug" : "x" + i + " = " + i).append('\n');
        }
        String script = tempScript(source.toString());
        Run r = repl(":run " + script + "\n:list\n:c\n:l\n:c\n");
        assertEquals("""
                debug at line 15:1
                10   x10 = 10
                11   x11 = 11
                12   x12 = 12
                13   x13 = 13
                14   x14 = 14
                15 > debug
                16   x16 = 16
                17   x17 = 17
                18   x18 = 18
                19   x19 = 19
                20   x20 = 20
                debug at line 30:1
                25   x25 = 25
                26   x26 = 26
                27   x27 = 27
                28   x28 = 28
                29   x29 = 29
                30 > debug
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void listAllAtTheDebugPromptShowsTheWholeSourceWithItsBreakpoints() throws IOException {
        String script = tempScript(STEP_SCRIPT);
        Run r = repl(":b 2\n:b 7\n:run " + script + "\n:c\n:list all\n:bd\n:c\n");
        assertEquals("""
                breakpoint added at line 2
                breakpoint added at line 7
                debug at line 6:1
                breakpoint at line 7:1: b = inner(a)
                 1   function inner(n) do
                 2*      x = n * 2
                 3       return x
                 4   end
                 5   a = 1
                 6   debug
                 7*> b = inner(a)
                 8   PRINT(b)
                all breakpoints deleted
                2
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void listAtTheDebugPromptShowsTheInputAFunctionWasTypedIn() throws IOException {
        // the pause is inside f, so the listing is the input that defined f, not the call
        Run r = repl("""
                function f(a) do
                    b = a + 1
                    debug
                    return b
                end
                x = 1
                f(x)
                :l
                :c
                """);
        assertEquals("""
                debug at line 3:5
                 1   function f(a) do
                 2       b = a + 1
                 3 >     debug
                 4       return b
                 5   end
                2
                """, r.out());
        assertEquals("", r.err());
    }

    @Test void listAtTheDebugPromptInsideAnImportedFunctionShowsTheModule(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws IOException {
        java.nio.file.Files.writeString(root.resolve("calc.tee"),
                "function twice(n) do\n    debug\n    return n * 2\nend\n", StandardCharsets.UTF_8);
        java.nio.file.Path script = root.resolve("main.tee");
        java.nio.file.Files.writeString(script,
                "import calc as c\nx = 1\nPRINT(c::twice(x))\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        // line 2 is a breakpoint of the script; the module's own line 2 is not one
        Repl.run(Map.of(), java.util.List.of(),
                new BufferedReader(new StringReader(":b 2\n:run " + script + "\n:l\n:c\n:l\n:c\n")),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8),
                false, "test", null, root);
        assertEquals("""
                breakpoint added at line 2
                breakpoint at line 2:1: x = 1
                 1   import calc as c
                 2*> x = 1
                 3   PRINT(c::twice(x))
                debug at line 2:5
                 1   function twice(n) do
                 2 >     debug
                 3       return n * 2
                 4   end
                2
                """, outBuf.toString(StandardCharsets.UTF_8));
        assertEquals("", errBuf.toString(StandardCharsets.UTF_8));
    }

    @Test void listAtTheDebugPromptTakesOnlyAll() throws IOException {
        Run r = repl("debug\n:list 3\n:c\n");
        assertEquals("debug at line 1:1\n", r.out());
        assertEquals("propertee2: usage: :list [all]\n", r.err());
    }

    // ---- 0.34.0: :load only loads -------------------------------------------------------------

    @Test void loadOnlyLoadsAndRunRunsTheLoadedScript() throws IOException {
        String script = tempScript("PRINT(\"ran\")\nx = 7\n");
        // :load prints just its confirmation — no script output, no globals — until :run
        Run r = repl(":load " + script + "\nx\n:run\nx\n");
        assertEquals(loaded(script)
                + "Runtime error: Runtime Error at line 1:1: Variable 'x' is not defined\n"
                + "ran\n7\n", r.out());
        assertEquals("", r.err());
    }

    @Test void loadReportsASyntaxErrorButKeepsTheTarget() throws IOException {
        String script = tempScript("PRINT(\"ran\")\nx = )\n");
        // the check fails without running anything, and :list still defaults to the file
        Run r = repl(":load " + script + "\n:list\n");
        assertEquals(" 1  PRINT(\"ran\")\n 2  x = )\n", r.out());
        assertEquals(true, r.err().startsWith("propertee2: " + script + ": syntax error at 2:5"));
    }

    @Test void loadWithoutAPathReportsUsage() throws IOException {
        Run r = repl(":load\n");
        assertEquals("", r.out());
        assertEquals("propertee2: usage: :load <file>\n", r.err());
    }
}
