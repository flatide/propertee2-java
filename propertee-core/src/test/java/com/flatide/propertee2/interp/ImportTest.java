package com.flatide.propertee2.interp;

import com.flatide.propertee2.module.ModuleRequest;
import com.flatide.propertee2.module.ModuleResolver;
import com.flatide.propertee2.module.ModuleSource;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImportTest {

    private static ModuleResolver modules(Map<String, String> sources) {
        return request -> {
            String key = request.displayName();
            String source = sources.get(key);
            if (source == null) return null;
            return new ModuleSource(request.moduleId(), request.version(), "module:" + key, source);
        };
    }

    @Test void importSkipsTopLevelAndExposesOnlyFunctions() {
        String out = new Engine().setModuleResolver(modules(Map.of("util.file", """
                PRINT("module top level")
                function greet(name) do
                    return "hello " + name
                end
                """))).run("""
                import util.file as file
                PRINT(file::greet("Ada"))
                """);

        assertEquals("hello Ada\n", out);
    }

    @Test void moduleGlobalsAreIsolatedAndInitIsExplicit() {
        String out = new Engine().setModuleResolver(modules(Map.of("counter", """
                function init(n) do
                    ::n = n
                end
                function bump() do
                    ::n = ::n + 1
                    return helper()
                end
                function helper() do
                    return ::n
                end
                """))).run("""
                import counter as c
                n = 100
                c::init(4)
                PRINT(c::bump())
                PRINT(n)
                """);

        assertEquals("5\n100\n", out);
    }

    @Test void argumentsAndReturnsAreCopiedAcrossModuleBoundary() {
        String out = new Engine().setModuleResolver(modules(Map.of("mut", """
                function touch(a) do
                    a.1 = 9
                    return a
                end
                """))).run("""
                import mut as m
                a = [1, 2]
                b = m::touch(a)
                b.2 = 8
                PRINT(a)
                PRINT(b)
                """);

        assertEquals("[ 1, 2 ]\n[ 9, 8 ]\n", out);
    }

    @Test void exactVersionIsPassedToResolver() {
        AtomicReference<ModuleRequest> seen = new AtomicReference<>();
        String out = new Engine().setModuleResolver(request -> {
            seen.set(request);
            return new ModuleSource(request.moduleId(), request.version(), "tool.2", """
                    function version() do return 2 end
                    """);
        }).run("import tool.file.2 as tool\nPRINT(tool::version())");

        assertEquals(new ModuleRequest("tool.file", 2), seen.get());
        assertEquals("2\n", out);
    }

    /** Spec v0.47.0: a module imports too, sees its own aliases only, and passes nothing on. */
    @Test void aModuleImportsAnotherAndKeepsItsAliasesToItself() {
        Map<String, String> sources = Map.of(
                "outer", """
                        import inner as i
                        PRINT("outer top level")
                        function f(list) do
                            changed = i::touch(list)
                            changed.2 = "outer"
                            return [list, changed]
                        end
                        function entrys() do return e::anything() end
                        """,
                "inner", """
                        PRINT("inner top level")
                        function touch(list) do
                            list.1 = "inner"
                            return list
                        end
                        """);
        Engine engine = new Engine().setModuleResolver(modules(sources));

        assertEquals("[ [ 1, 2 ], [ 'inner', 'outer' ] ]\n",
                engine.run("import outer as o\nPRINT(o::f([1, 2]))\n"));
        assertEquals("Runtime error: Runtime Error at line 2:1: Unknown module alias 'i'\n",
                engine.run("import outer as o\ni::touch([1])\n"));
        assertEquals("Runtime error: Runtime Error at module:outer line 8:29: Unknown module alias 'e'\n",
                engine.run("import outer as o\nimport inner as e\no::entrys()\n"));
    }

    /** One instance of a module and version in a run, whoever imports it; another version is another module. */
    @Test void everyImporterSharesTheModule() {
        Map<String, String> sources = Map.of(
                "config", """
                        function init(v) do ::v = v end
                        function get() do return ::v end
                        """,
                "config.1", "function get() do return \"version 1\" end\n",
                "report", """
                        import config as settings
                        import config.1 as old
                        function make() do return settings::get() + ", " + old::get() end
                        function change(v) do settings::init(v) end
                        """);

        assertEquals("/etc/app, version 1\n/tmp\n", new Engine().setModuleResolver(modules(sources)).run("""
                import report as r
                import config as c
                c::init("/etc/app")
                PRINT(r::make())
                r::change("/tmp")
                PRINT(c::get())
                """));
    }

    /** The host is asked once for a name: an import without a version is one version all through the run. */
    @Test void aRunAsksTheHostOnceForEachImport() {
        List<String> asked = new ArrayList<>();
        Engine engine = new Engine().setModuleResolver(request -> {
            asked.add(request.displayName());
            String source = request.moduleId().equals("util")
                    ? "function version() do return " + asked.size() + " end\n"
                    : "import util as u\nfunction version() do return u::version() end\n";
            int version = request.version() != null ? request.version() : 7;
            return new ModuleSource(request.moduleId(), version, "module:" + request.moduleId(), source);
        });

        assertEquals("2 2 2\n", engine.run("""
                import a as a
                import b as b
                import util as u
                PRINT(a::version(), b::version(), u::version())
                """));
        assertEquals(List.of("a", "util", "b"), asked);
        // the active version, named by its number, is that same module
        assertEquals("Runtime error: Runtime Error at line 2:1: Duplicate import of module 'util.7'\n",
                engine.run("import util as u\nimport util.7 as v\n"));
    }

    @Test void errorsInTheImportsOfAModuleNameThatModule() {
        Map<String, String> sources = Map.of(
                "missing", "import nowhere as n\n",
                "lead", "import b as b\n",
                "twice", "import leaf as a\nimport leaf as b\n",
                "alias", "import leaf as a\nimport missing as a\n",
                "broken", "import syntax as s\n",
                "syntax", "function f( do\n",
                "leaf", "function f() do return 1 end\n",
                "b", "\nimport c as c\n",
                "c", "import leaf as l\n import b as b\n");
        Engine engine = new Engine().setModuleResolver(modules(sources));
        Map.of("missing", "module:missing line 1:1: Module 'nowhere' was not found",
                "twice", "module:twice line 2:1: Duplicate import of module 'leaf'",
                "alias", "module:alias line 2:1: Duplicate import alias 'a'",
                "b", "module:c line 2:2: Circular import: b -> c -> b",
                "lead", "module:c line 2:2: Circular import: b -> c -> b"   // the circle, not the way to it
        ).forEach((module, error) -> assertEquals("Runtime error: Runtime Error at " + error + "\n",
                engine.run("import " + module + " as x\nPRINT(\"must not run\")\n")));
        assertTrue(engine.run("import broken as x\n")
                .startsWith("Runtime error: Runtime Error at module:syntax line 1:13: Invalid module 'syntax': "));
    }

    /** A worker reads the snapshot of a module only another module imports, and cannot write it. */
    @Test void aWorkerReadsTheSnapshotOfAModuleItReachesThroughAnother() {
        String out = new Engine().setModuleResolver(modules(Map.of(
                "state", """
                        function set(x) do ::x = x end
                        function get() do return ::x end
                        """,
                "middle", """
                        import state as s
                        function set(x) do s::set(x) end
                        function get() do return s::get() end
                        function both() do
                            multi r do
                                thread a: s::get()
                                thread b: get()
                            end
                            return [r.a.value, r.b.value]
                        end
                        """))).run("""
                import middle as m
                m::set(1)
                multi r do
                    thread read: m::get()
                    thread inside: m::both()
                    thread write: m::set(2)
                    m::set(3)
                end
                PRINT(r.read.value, r.inside.value, r.write.status, m::get())
                """);

        assertTrue(out.startsWith("[THREAD ERROR] Runtime Error at module:state line 1:20: "), out);
        assertTrue(out.endsWith("1 [ 1, 1 ] error 3\n"), out);
    }

    @Test void entryImportErrorsKeepThePathFreeCompatibilityFormat() {
        String out = new Engine().setSourceId("/abs/entry.tee").run("import missing as m\n");
        assertEquals("Runtime error: Runtime Error at line 1:1: import requires a module resolver\n", out);

        String duplicate = new Engine().setSourceId("/abs/entry.tee")
                .setModuleResolver(modules(Map.of(
                        "one", "function value() do return 1 end\n",
                        "two", "function value() do return 2 end\n")))
                .run("import one as m\nimport two as m\n");
        assertEquals("Runtime error: Runtime Error at line 2:1: Duplicate import alias 'm'\n", duplicate);

        String resolution = new Engine().setSourceId("/abs/entry.tee")
                .setModuleResolver(request -> {
                    throw new com.flatide.propertee2.module.ModuleResolutionException(
                            "Module path escapes module root: " + request.displayName());
                })
                .run("import escape as m\n");
        assertEquals("Runtime error: Runtime Error at line 1:1: Module path escapes module root: escape\n",
                resolution);
    }

    @Test void workerReadsModuleSnapshotAndCannotWriteIt() {
        String out = new Engine().setModuleResolver(modules(Map.of("state", """
                function init() do ::x = 1 end
                function read() do return ::x end
                function write() do ::x = 2 return ::x end
                """))).run("""
                import state as s
                s::init()
                multi r do
                    thread a: s::read()
                    thread b: s::write()
                end
                PRINT(r.a.value)
                PRINT(r.b.status)
                """);

        assertTrue(out.contains("1\n"), out);
        assertTrue(out.endsWith("error\n"), out);
        assertTrue(out.contains("module:state line 3:"), out);
    }

    @Test void debuggerIdentifiesImportedSourceAndStillExcludesMonitor() {
        List<String> breaks = new ArrayList<>();
        Engine.Session session = new Engine()
                .setSourceId("entry.tee")
                .setModuleResolver(modules(Map.of("worker", """
                        function run() do
                            debug
                            return 7
                        end
                        """)))
                .session(Map.of(), ignored -> {}, ignored -> {})
                .setDebugHandler(frame -> breaks.add(frame.sourceId() + ":" + frame.line()
                        + ":" + frame.threadId()));

        session.eval("""
                import worker as w
                multi r do
                    thread x: w::run()
                monitor 1
                    debug
                end
                """);

        assertEquals(List.of("module:worker:2:1"), breaks);
    }

    @Test void sourceTextOfAStopInAnImportedFunctionIsTheModule() {
        String module = "function run() do\n    debug\n    return 7\nend\n";
        List<String> texts = new ArrayList<>();
        Engine.Session session = new Engine().setModuleResolver(modules(Map.of("worker", module)))
                .session(Map.of(), ignored -> {}, ignored -> {})
                .setDebugHandler(frame -> texts.add(frame.sourceText()));

        session.eval("import worker as w\nw::run()\n");

        assertEquals(List.of(module), texts);
    }

    @Test void rejectedSessionImportDoesNotPartiallyInstallEarlierAliases() {
        List<String> output = new ArrayList<>();
        Engine.Session session = new Engine().setModuleResolver(modules(Map.of(
                        "first", "function value() do return 1 end\n",
                        "second", "function value() do return 2 end\n",
                        "third", "function value() do return 3 end\n")))
                .session(Map.of(), output::add, ignored -> {});

        session.eval("import first as one\n");
        assertThrows(com.flatide.propertee2.value.TeeError.class,
                () -> session.eval("import second as two\nimport third as one\n"));
        session.eval("import second as two\nPRINT(two::value())\n");

        assertEquals(List.of("2"), output);
        assertThrows(com.flatide.propertee2.value.TeeError.class,
                () -> session.eval("import first as another\n"));
    }

    @Test void reImportingTheSameAliasRebindsToCurrentContentWithFreshGlobals() {
        List<String> output = new ArrayList<>();
        Map<String, String> sources = new java.util.HashMap<>();
        sources.put("util", """
                function init(n) do
                    ::n = n
                end
                function get() do
                    return ::n
                end
                """);
        Engine.Session session = new Engine()
                .setModuleResolver(request ->
                        sources.containsKey(request.displayName())
                                ? new ModuleSource(request.moduleId(), request.version(),
                                        "module:" + request.displayName(), sources.get(request.displayName()))
                                : null)
                .session(Map.of(), output::add, ignored -> {});

        // First run: initialize the module global, read it back.
        session.eval("import util as u\nu::init(10)\nPRINT(u::get())\n");
        // Edit the module's stored content, then re-import the same alias: the re-run must see the
        // NEW content (a renamed function) and start from EMPTY module globals.
        sources.put("util", """
                function tag() do
                    return "v2"
                end
                function get() do
                    ::calls = 1
                    return ::calls
                end
                """);
        session.eval("import util as u\nPRINT(u::tag())\nPRINT(u::get())\n");

        assertEquals(List.of("10", "v2", "1"), output);   // v2 content runs; globals start fresh
    }

    /** Whatever the order of the imports, no module keeps the old one of a module loaded again. */
    @Test void aSessionLeavesNoOldInstanceBehind() {
        List<String> output = new ArrayList<>();
        Map<String, String> sources = new java.util.HashMap<>(Map.of(
                "config", "function get() do return \"old\" end\n",
                "report", "import config as c\nfunction get() do return c::get() end\n",
                "summary", "import report as r\nfunction get() do return r::get() end\n"));
        Engine.Session session = new Engine().setModuleResolver(request -> modules(sources).resolve(request))
                .session(Map.of(), output::add, ignored -> {});
        String script = "import summary as s\nimport config as c\nPRINT(c::get(), s::get())\n";

        session.eval("import report as report\nimport config as c\n");
        session.eval(script);
        sources.put("config", "function get() do return \"new\" end\n");
        session.eval(script);
        session.eval(script);
        session.eval("PRINT(report::get())\n");

        assertEquals(List.of("old old", "new new", "new new", "new"), output);
    }

    /** In a session a module imported later joins the ones already there, its globals with them. */
    @Test void aSessionHasOneInstanceOfAModuleToo() {
        List<String> output = new ArrayList<>();
        Map<String, String> sources = new java.util.HashMap<>(Map.of(
                "util", """
                        function init(n) do ::n = n end
                        function get() do return ::n end
                        """,
                "one", "import util as u\nfunction get() do return u::get() end\n",
                "two", "import util as u\nfunction get() do return u::get() end\n"));
        Engine.Session session = new Engine().setModuleResolver(request -> modules(sources).resolve(request))
                .session(Map.of(), output::add, ignored -> {});

        session.eval("import util as u\nu::init(1)\nimported = true\n");
        session.eval("import one as one\nPRINT(one::get())\n");
        session.eval("import two as two\nu::init(2)\nPRINT(one::get(), two::get())\n");
        // re-importing a module gives its new content to the modules that use it
        sources.put("util", "function init(n) do ::n = n end\nfunction get() do return \"new \" + ::n end\n");
        session.eval("import util as u\nu::init(3)\nPRINT(one::get(), two::get(), u::get())\n");
        // a rejected snippet changes nothing
        assertThrows(com.flatide.propertee2.value.TeeError.class,
                () -> session.eval("import util as u\nimport nowhere as n\n"));
        session.eval("PRINT(one::get(), u::get())\n");

        assertEquals(List.of("1", "2 2", "new 3 new 3 new 3", "new 3 new 3"), output);
    }
}
