package com.flatide.propertee2.interp;

import com.flatide.propertee2.module.ModuleResolver;
import com.flatide.propertee2.module.ModuleSource;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Spec v0.45.0 — {@code PROGRESS}: the corners the conformance fixture (198) does not reach —
 * modules, a block without a result variable, and a monitor inside a monitor.
 */
class ProgressTest {

    /** The progress is the thread's, whichever module the function that gives it is in. */
    @Test void anImportedFunctionGivesTheProgressOfTheThreadItRunsIn() {
        ModuleResolver modules = request -> "jobs".equals(request.displayName())
                ? new ModuleSource(request.moduleId(), request.version(), "module:jobs", """
                        function note(text) do
                            PROGRESS("noted " + text)
                        end
                        function work(name) do
                            PROGRESS(name + " in the module")
                            return name
                        end
                        function watched() do
                            multi inner do
                                thread t: work("t")
                            monitor 20
                                PROGRESS("the module's monitor saw " + inner.t.status)
                            end
                            return "watched"
                        end
                        """)
                : null;
        String out = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> new Engine().setModuleResolver(modules).run("""
                import jobs as jobs
                function local() do
                    jobs::note("from a local function")
                    return "local"
                end
                multi r do
                    thread a: jobs::work("a")
                    thread b: local()
                    thread c: jobs::watched()
                monitor 20
                    if r.a.status == "done" and r.b.status == "done" and r.c.status == "done" then
                        PRINT(r.a.value.progress)
                        PRINT(r.b.value.progress)
                        PRINT(r.c.value.progress)
                    end
                end
                """));
        assertEquals("a in the module\nnoted from a local function\nthe module's monitor saw done\n", out);
    }

    /**
     * A monitor's PROGRESS is the progress of the thread that runs the block, however deep: a block
     * a monitor body runs has a monitor too, and its PROGRESS goes where the outer monitor's does.
     */
    @Test void aMonitorInsideAMonitorGivesTheSameThreadsProgress() {
        String out = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> new Engine().run("""
                function quick() do
                    return 1
                end
                function owner() do
                    multi outer do
                        thread q: quick()
                    monitor 20
                        multi inner do
                            thread q: quick()
                        monitor 20
                            PROGRESS("from the inner monitor")
                        end
                    end
                    return "owner"
                end
                multi r do
                    thread o: owner()
                monitor 20
                    if r.o.status == "done" then
                        PRINT(r.o.value.progress)
                    end
                end
                """));
        assertEquals("from the inner monitor\n", out);
    }

    /** A block without a result variable has nothing for its monitor to read; PROGRESS still works in it. */
    @Test void aBlockWithoutAResultVariableTakesProgressToo() {
        String out = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> new Engine().run("""
                function work() do
                    PRINT(PROGRESS(1))
                end
                multi do
                    thread a: work()
                monitor 20
                    PRINT(PROGRESS("ticked"))
                end
                PRINT(PROGRESS([1, 2, 3]))
                """));
        assertEquals("{}\n{}\n{}\n", out);
    }
}
