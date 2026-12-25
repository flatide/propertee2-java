package com.flatide.propertee2.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flatide.propertee2.interp.Engine;
import com.flatide.propertee2.module.ModuleSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Semantic conformance: run each fixture through the {@link Engine} and diff stdout against
 * {@code .expected} (design §10.1 PE). All 198 fixtures pass — including multi/thread/monitor and the
 * host tail, with the documented host injections (-p properties, ENV/file via the default platform,
 * external functions, hidden keywords / ignored functions) configured per fixture below.
 */
class ConformanceTest {

    /** All 198 fixtures now pass; nothing is deferred. */
    static final Set<String> PENDING = Set.of();

    /** Host-injected built-in properties (the {@code -p} flag) for fixtures that need them. */
    static final Map<String, Map<String, Object>> PROPS = Map.of(
            "34_builtin_properties", Map.of("width", 100, "height", 200, "name", "test"),
            "86_props_object", Map.of("a", 40, "b", 2));

    static List<String> allFixtures() {
        return Fixtures.ALL.stream().filter(n -> !PENDING.contains(n)).toList();
    }

    /**
     * The only fixture saved without a final newline (all 83 others end in one); a file artifact,
     * not a behavior difference, and the .expected files are not to be edited. Every OTHER fixture
     * is compared byte-for-byte, including its trailing newline.
     */
    private static final String NO_TRAILING_NEWLINE_ARTIFACT = "86_props_object";

    @ParameterizedTest(name = "{0}")
    @MethodSource("allFixtures")
    void matchesExpected(String name) throws IOException {
        String expected = Fixtures.expected(name);
        String actual = Set.of("85_file_io", "124_read_json_file", "125_read_file_write_json", "138_file_lines",
                        "140_list_dir_pattern", "196_list_dir_patterns", "197_file_encodings",
                        "199_list_dir_options").contains(name)
                ? runWithTempDir(name)
                : engineFor(name).run(Fixtures.source(name), PROPS.getOrDefault(name, Map.of()));
        if (name.equals(NO_TRAILING_NEWLINE_ARTIFACT)) {
            expected = stripOneTrailingNewline(expected);
            actual = stripOneTrailingNewline(actual);
        }
        assertEquals(expected, actual, () -> "stdout mismatch for " + name + ".tee");
    }

    /** Run a fixture that does file I/O against a fresh temp dir injected as the {@code testDir} property. */
    private static String runWithTempDir(String name) throws IOException {
        Path dir = Files.createTempDirectory("propertee2-" + name + "-");
        try {
            return engineFor(name).run(Fixtures.source(name), Map.of("testDir", dir.toString()));
        } finally {
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    /** Build the Engine with the host integration each fixture documents (conformance-tests.md). */
    private static Engine engineFor(String name) {
        Engine e = new Engine();
        switch (name) {
            case "130_args" -> e.setArgs(List.of("alpha", "beta", "42"));   // spec v0.20.0 _ARGS
            case "41_result_pattern" -> {
                e.registerExternal("GET_BALANCE", a -> switch ((String) a.get(0)) {
                    case "alice" -> 3000;
                    case "bob" -> 0;
                    default -> throw new RuntimeException("account not found");
                });
                e.registerExternal("DIVIDE_SAFE", a -> {
                    int x = ((Number) a.get(0)).intValue(), y = ((Number) a.get(1)).intValue();
                    if (y == 0) throw new RuntimeException("division by zero");
                    return x / y;
                });
            }
            case "71_async_external" -> {
                e.registerExternalAsync("SLOW_FETCH", a -> {
                    String n = (String) a.get(0);
                    if (n.equals("error")) throw new RuntimeException("fetch error: error");
                    return n + "_data";
                });
                e.registerExternalAsync("SLOW_COMPUTE", a -> ((Number) a.get(0)).intValue() * 10);
                e.registerExternalAsync("SLOW_TIMEOUT", a -> { throw new RuntimeException("timeout"); });
            }
            case "73_keyword_ignore" -> e.setHiddenKeywords(Set.of("if"));
            case "74_function_ignore" -> e.setIgnoredFunctions(Set.of("SHELL"));
            case "111_thread_ignored_function" -> e.setIgnoredFunctions(Set.of("blocked_fn"));
            case "112_load_reject_dead_branch" -> e.setIgnoredFunctions(Set.of("SHELL"));
            case "133_import_modules" -> e.setModuleResolver(request -> {
                if (!request.moduleId().equals("util.file")) return null;
                int version = request.version() != null ? request.version() : 2;
                if (version != 1 && version != 2) return null;
                String resource = "util/file." + version + ".tee";
                return new ModuleSource(request.moduleId(), version, "fixture:" + resource,
                        Fixtures.supportingSource(resource));
            });
            case "200_nested_imports" -> e.setModuleResolver(request -> {
                Integer version = request.version();
                if (version == null && request.moduleId().equals("shop.text")) version = 2;
                String resource = request.moduleId().replace('.', '/') + (version != null ? "." + version : "") + ".tee";
                return new ModuleSource(request.moduleId(), version, "fixture:" + resource,
                        Fixtures.supportingSource(resource));
            });
            default -> { }
        }
        return e;
    }

    private static String stripOneTrailingNewline(String s) {
        return s.endsWith("\n") ? s.substring(0, s.length() - 1) : s;
    }

    /**
     * {@link Engine#check} (0.54.0) over every fixture, with the fixture's host setup: a fixture it
     * refuses is one whose run is refused before its first statement — the run prints that same
     * error and nothing else. The load-time refusals among the fixtures (blocked constructs,
     * onerror/onstop placement, {@code return}) are refused; the rest pass.
     */
    @Test
    void checkAgreesWithTheRunOnEveryFixture() {
        int refused = 0;
        for (String name : allFixtures()) {
            try {
                engineFor(name).check(Fixtures.source(name));
            } catch (com.flatide.propertee2.value.TeeError e) {
                refused++;
                assertEquals("Runtime error: " + e.positioned() + "\n",
                        engineFor(name).run(Fixtures.source(name), PROPS.getOrDefault(name, Map.of())), name);
            }
        }
        assertEquals(true, refused >= 5, refused + " fixtures refused at load");
    }

    @Test
    void allFixturesCovered() {
        assertEquals(198, allFixtures().size());
        assertEquals(198, Fixtures.ALL.size());
    }
}
