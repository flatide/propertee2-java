package com.flatide.propertee2.interp;

import com.flatide.propertee2.module.ModuleResolver;
import com.flatide.propertee2.module.ModuleSource;
import com.flatide.propertee2.task.SimpleTaskRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spec v0.39.0 — {@code STOP_THREAD}, {@code KILL_THREAD} and {@code on stop}: the corners the
 * conformance fixtures (181–188) cannot observe — real processes, host calls, modules, and the
 * load-time checks beyond the two fixtures.
 */
class StopThreadTest {

    /**
     * A stopped thread's SHELL command is killed with what it started, and the thread goes on to
     * its {@code on stop} block at once. {@code sh -c "sleep 30 & ...; wait"} runs the sleep as the
     * shell's child: killing the shell alone left it running.
     */
    @DisabledOnOs(OS.WINDOWS)
    @Test void aStoppedThreadsShellCommandIsKilledWithWhatItStarted(@TempDir Path dir) throws Exception {
        Path pidFile = dir.resolve("child.pid");
        SimpleTaskRunner runner = new SimpleTaskRunner();
        try {
            String out = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> new Engine().setTaskRunner(runner).run("""
                    function job() do
                        r = SHELL("sleep 30 & echo $! > '%s'; wait")
                        PRINT("never")
                        on stop do
                            PRINT("job stopped")
                        end
                    end
                    function boss() do
                        SLEEP(500)
                        STOP_THREAD("job")
                    end
                    t0 = MILTIME()
                    multi r do
                        thread job: job()
                        thread boss: boss()
                    end
                    PRINT(r.job.status, MILTIME() - t0 < 10000)
                    """.formatted(pidFile)));
            assertEquals("job stopped\nstopped true\n", out);
            long child = Long.parseLong(Files.readString(pidFile).trim());
            long deadline = System.currentTimeMillis() + 5000;
            while (ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false)
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertFalse(ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false),
                    "the command's child must not outlive the stop");
        } finally {
            runner.shutdown();
        }
    }

    /** A host function is let finish: the thread ends when it returns, and what it returned is dropped. */
    @Test void aStopReachesAThreadInAHostFunctionWhenTheCallReturns() {
        String out = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> new Engine()
                .registerExternal("SLOW", args -> {
                    try { Thread.sleep(600); } catch (InterruptedException e) { throw new RuntimeException(e); }
                    return "slow value";
                })
                .run("""
                        function job() do
                            v = SLOW()
                            PRINT("never")
                            on stop do
                                PRINT("stopped after", MILTIME() - ::t0 >= 500)
                            end
                        end
                        function boss() do
                            SLEEP(100)
                            STOP_THREAD("job")
                        end
                        t0 = MILTIME()
                        multi r do
                            thread job: job()
                            thread boss: boss()
                        end
                        PRINT(r.job.status, r.job.value)
                        """));
        assertEquals("stopped after true\nstopped {}\n", out);
    }

    /** An imported function as a thread's function has its `on stop` block too. */
    @Test void anImportedFunctionsOnStopRuns() {
        ModuleResolver modules = request -> "jobs".equals(request.displayName())
                ? new ModuleSource(request.moduleId(), request.version(), "module:jobs", """
                        function wait(name) do
                            SLEEP(5000)
                            on stop do
                                return name + " stopped"
                            end
                        end
                        """)
                : null;
        String out = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> new Engine().setModuleResolver(modules).run("""
                import jobs as jobs
                function boss() do
                    SLEEP(100)
                    STOP_THREAD("a")
                end
                multi r do
                    thread a: jobs::wait("a")
                    thread b: boss()
                end
                PRINT(r.a.status, r.a.value)
                """));
        assertEquals("stopped a stopped\n", out);
    }

    /** `on stop` stands only at the end of a function body; `on` takes `error` or `stop`. */
    @Test void onStopIsRefusedAnywhereButTheEndOfAFunction() {
        Map<String, String> refused = Map.of(
                "on stop do\nend\nPRINT(1)\n", "'on stop' must come at the end of a function",
                "function f() do\n    if true then\n        on stop do\n        end\n    end\nend\n",
                "'on stop' must come at the end of a function",
                "function f() do\n    multi r do\n    monitor 10\n        on stop do\n        end\n    end\nend\n",
                "'on stop' must come at the end of a function",
                "function f() do\n    PRINT(1)\n    on finish do\n    end\nend\n", "Expected 'error' or 'stop' after 'on'",
                "function f() do\n    on error do\n    end\nend\n", "'on error' must come right after the imports");
        refused.forEach((source, message) -> {
            String out = new Engine().run(source);
            assertTrue(out.contains(message), () -> "expected '" + message + "' for:\n" + source + "got: " + out);
            assertFalse(out.contains("\n1\n") || out.startsWith("1\n"), "a refused script runs nothing");
        });
        // the end of a function body, `on error` at the top beside it
        assertEquals("ran\n", new Engine().run("""
                on error do
                    PRINT("handler")
                end
                function f() do
                    PRINT("ran")
                    on stop do
                    end
                end
                f()
                """));
    }
}
