package com.flatide.propertee2.interp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.flatide.propertee2.core.ScriptParser;
import com.flatide.propertee2.host.PlatformProvider;
import com.flatide.propertee2.interpreter.BuiltinFunctions;
import com.flatide.propertee2.interpreter.ProperTeeInterpreter;
import com.flatide.propertee2.parser.ProperTeeParser;
import com.flatide.propertee2.scheduler.Scheduler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * File encodings (spec v0.43.0) — what fixture 197 cannot pin: the bytes on disk, FILE_LINES'
 * runtime errors (they name the temporary path), the same behavior through the v1 provider
 * TeeBox runs on, and which of a provider's methods a call reaches.
 */
class FileEncodingTest {

    private static final Charset EUC_KR = Charset.forName("EUC-KR");
    private static final Charset MS949 = Charset.forName("x-windows-949");

    private Path dir;

    @BeforeEach void setUp() throws IOException { dir = Files.createTempDirectory("propertee2-encoding-"); }

    @AfterEach void tearDown() throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private String cli(String script) { return new Engine().run(script, Map.of("d", dir.toString())); }

    /** The same script through the v1 façade and the v1 DefaultPlatformProvider: TeeBox's path. */
    private String teebox(String script) {
        StringBuilder out = new StringBuilder();
        BuiltinFunctions.PrintFunction sink = args -> {
            for (Object a : args) out.append(a);
            out.append('\n');
        };
        BuiltinFunctions builtins = new BuiltinFunctions(sink, sink, "r", null,
                new com.flatide.propertee2.platform.DefaultPlatformProvider());
        ProperTeeParser.RootContext tree = ScriptParser.parse(script, new ArrayList<>());
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("d", dir.toString());
        ProperTeeInterpreter visitor = new ProperTeeInterpreter(props, sink, sink, 1000, "error", builtins);
        try {
            new Scheduler(visitor, null).run(visitor.createRootStepper(tree));
        } catch (RuntimeException e) {
            out.append("Runtime error: ").append(e.getMessage()).append('\n');   // as the CLI prints it
        }
        return out.toString();
    }

    @Test void bothProvidersReadAndWriteTheSameBytes() throws IOException {
        String script = """
                text = "한글 ABC\\r\\n둘째 줄\\n"
                PRINT(WRITE_FILE(d + "/k.txt", text, "EUC-KR").ok, UNWRAP(FILE_INFO(d + "/k.txt")).size)
                PRINT(UNWRAP(READ_FILE(d + "/k.txt", "euc-kr")) == text)
                PRINT(UNWRAP(READ_LINES(d + "/k.txt", "CP949")), UNWRAP(READ_LINES(d + "/k.txt", 2, 1, "CP949")))
                PRINT(APPEND_FILE(d + "/k.txt", "똠\\n", "CP949").ok, WRITE_LINES(d + "/l.txt", ["가", "나"], "EUC-KR").ok)
                loop n, line in FILE_LINES(d + "/k.txt", "MS949") do
                    PRINT(n, line)
                end
                PRINT(LEN(FILE_LINES(d + "/l.txt", "EUC-KR")), FILE_LINES(d + "/l.txt", "EUC-KR"))
                PRINT(REPLACE(READ_FILE(d + "/k.txt", "EUC-KR").value, d, ""))
                PRINT(REPLACE(READ_LINES(d + "/k.txt", 3, "US-ASCII").value, d, ""))
                PRINT(REPLACE(WRITE_FILE(d + "/l.txt", "a😀", "EUC-KR").value, d, ""))
                PRINT(REPLACE(APPEND_FILE(d + "/l.txt", "ü", "EUC-KR").value, d, ""))
                PRINT(READ_FILE(d + "/k.txt", "UTF-16").value, WRITE_FILE(d + "/n.txt", "x", "nope").value)
                PRINT(FILE_EXISTS(d + "/n.txt"))
                """;
        String expected = """
                true 18
                true
                [ '한글 ABC', '둘째 줄' ] [ '둘째 줄' ]
                true true
                1 한글 ABC
                2 둘째 줄
                3 똠
                2 [ '가', '나' ]
                READ_FILE() cannot read '/k.txt': line 3 is not valid EUC-KR
                READ_LINES() cannot read '/k.txt': line 3 is not valid US-ASCII
                WRITE_FILE() cannot write '/l.txt': '😀' (U+1F600) is not in EUC-KR
                APPEND_FILE() cannot write '/l.txt': 'ü' (U+00FC) is not in EUC-KR
                READ_FILE() unsupported encoding 'UTF-16' WRITE_FILE() unsupported encoding 'nope'
                false
                """;
        ByteArrayOutputStream k = new ByteArrayOutputStream();
        k.write("한글 ABC\r\n둘째 줄\n".getBytes(EUC_KR));
        k.write("똠\n".getBytes(MS949));

        assertEquals(expected, cli(script));
        assertArrayEquals(k.toByteArray(), Files.readAllBytes(dir.resolve("k.txt")));
        assertArrayEquals("가\n나\n".getBytes(EUC_KR), Files.readAllBytes(dir.resolve("l.txt")));   // the failed writes wrote nothing

        Files.delete(dir.resolve("k.txt"));
        Files.delete(dir.resolve("l.txt"));
        assertEquals(expected, teebox(script));
        assertArrayEquals(k.toByteArray(), Files.readAllBytes(dir.resolve("k.txt")));
        assertArrayEquals("가\n나\n".getBytes(EUC_KR), Files.readAllBytes(dir.resolve("l.txt")));
    }

    @Test void fileLinesFailsAtTheLineThatIsNotValid() throws IOException {
        Path mixed = dir.resolve("mixed.txt");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write("하나\n둘\n".getBytes(EUC_KR));
        bytes.write("똠\n넷\n".getBytes(MS949));
        Files.write(mixed, bytes.toByteArray());
        String loop = "loop n, line in FILE_LINES(d + \"/mixed.txt\", \"EUC-KR\") do\n    PRINT(n, line)\nend\n";
        String error = "FILE_LINES() cannot read '" + mixed + "': line 3 is not valid EUC-KR\n";
        for (boolean v1 : new boolean[] {false, true}) {
            assertEquals("1 하나\n2 둘\nRuntime error: Runtime Error at line 1:1: " + error, run(v1, loop));
            assertEquals("Runtime error: Runtime Error at line 1:7: " + error,
                    run(v1, "PRINT(LEN(FILE_LINES(d + \"/mixed.txt\", \"EUC-KR\")))\n"));
            assertEquals("4 넷\n", run(v1, "x = FILE_LINES(d + \"/mixed.txt\", \"CP949\")\nPRINT(LEN(x), x.4)\n"));
            // a name the runtime cannot use fails at the call, before the file is looked at
            assertEquals("Runtime error: Runtime Error at line 1:5: FILE_LINES() unsupported encoding 'UTF-16'\n",
                    run(v1, "x = FILE_LINES(d + \"/missing.txt\", \"UTF-16\")\n"));
            assertEquals("Runtime error: Runtime Error at line 1:5: FILE_LINES() cannot read '" + dir.resolve("missing.txt")
                    + "': no such file\n", run(v1, "x = FILE_LINES(d + \"/missing.txt\", \"EUC-KR\")\n"));
        }
    }

    private String run(boolean v1, String script) { return v1 ? teebox(script) : cli(script); }

    @Test void aFileThatIsNotThereFailsAsItDoesWithoutAnEncoding() {
        String script = """
                PRINT(READ_FILE(d + "/missing.txt", "EUC-KR").value == READ_FILE(d + "/missing.txt").value)
                PRINT(READ_LINES(d + "/missing.txt", "EUC-KR").value == READ_LINES(d + "/missing.txt").value)
                PRINT(REPLACE(READ_FILE(d + "/missing.txt", "EUC-KR").value, d, ""))
                PRINT(WRITE_FILE(d + "/no/dir.txt", "x", "EUC-KR").ok, APPEND_FILE(d + "/no/dir.txt", "x", "EUC-KR").ok)
                PRINT(READ_FILE(d, "EUC-KR").ok, READ_LINES(d, "EUC-KR").ok, WRITE_FILE(d, "x", "EUC-KR").ok)
                """;
        assertEquals("true\ntrue\nNo such file or directory: /missing.txt\nfalse false\nfalse false false\n", cli(script));
        assertEquals("true\ntrue\nFile not found: /missing.txt\nfalse false\nfalse false false\n", teebox(script));
    }

    /**
     * UTF-8 as the spec has it, from the CLI's provider and from TeeBox's alike: READ_FILE returns
     * the content as it is, and a file that is not valid UTF-8 is an error naming the line. Until
     * 0.57.0 the v1 provider put U+FFFD in place of such bytes and built READ_FILE from the lines.
     */
    @Test void utf8IsReadStrictlyAndExactlyThroughBothProviders() throws IOException {
        Files.write(dir.resolve("crlf.txt"), "a\r\nb\r\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("one.txt"), "v1.2.3\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("bom.json"), "﻿{\"k\": 7}\r\n".getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream mixed = new ByteArrayOutputStream();
        mixed.write("one\ntwo\n".getBytes(StandardCharsets.UTF_8));
        mixed.write("셋\n".getBytes(EUC_KR));
        mixed.write("four\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("mixed.txt"), mixed.toByteArray());
        String script = """
                PRINT(JSON_FORMAT(UNWRAP(READ_FILE(d + "/crlf.txt"))), JSON_FORMAT(UNWRAP(READ_FILE(d + "/one.txt", "UTF-8"))))
                PRINT(UNWRAP(READ_LINES(d + "/crlf.txt")), UNWRAP(READ_LINES(d + "/one.txt", "utf8")))
                PRINT(UNWRAP(READ_JSON_FILE(d + "/bom.json")).k, LEN(UNWRAP(READ_FILE(d + "/bom.json"))))
                PRINT(REPLACE(READ_FILE(d + "/mixed.txt").value, d, ""))
                PRINT(REPLACE(READ_LINES(d + "/mixed.txt").value, d, ""))
                PRINT(REPLACE(READ_JSON_FILE(d + "/mixed.txt").value, d, ""))
                PRINT(UNWRAP(READ_LINES(d + "/mixed.txt", 1, 2)), UNWRAP(READ_LINES(d + "/mixed.txt", 4)))
                PRINT(WRITE_FILE(d + "/copy.txt", UNWRAP(READ_FILE(d + "/crlf.txt"))).ok)
                """;
        String expected = """
                "a\\r\\nb\\r\\n" "v1.2.3\\n"
                [ 'a', 'b' ] [ 'v1.2.3' ]
                7 11
                READ_FILE() cannot read '/mixed.txt': line 3 is not valid UTF-8
                READ_LINES() cannot read '/mixed.txt': line 3 is not valid UTF-8
                READ_JSON_FILE() cannot read '/mixed.txt': line 3 is not valid UTF-8
                [ 'one', 'two' ] [ 'four' ]
                true
                """;
        assertEquals(expected, cli(script));
        assertArrayEquals(Files.readAllBytes(dir.resolve("crlf.txt")), Files.readAllBytes(dir.resolve("copy.txt")));
        Files.delete(dir.resolve("copy.txt"));
        assertEquals(expected, teebox(script));
        assertArrayEquals(Files.readAllBytes(dir.resolve("crlf.txt")), Files.readAllBytes(dir.resolve("copy.txt")));
    }

    /** A v1 provider written before readFile existed still serves READ_FILE, from its lines. */
    @Test void aV1ProviderWithoutAWholeFileReadGivesItsLines() throws IOException {
        Files.write(dir.resolve("crlf.txt"), "a\r\nb\r\n".getBytes(StandardCharsets.UTF_8));
        var real = new com.flatide.propertee2.platform.DefaultPlatformProvider();
        Class<?> v1 = com.flatide.propertee2.platform.PlatformProvider.class;
        // every method the real provider's, except readFile, which is left to the interface's default
        var linesOnly = (com.flatide.propertee2.platform.PlatformProvider) java.lang.reflect.Proxy.newProxyInstance(
                v1.getClassLoader(), new Class<?>[] {v1}, (proxy, method, args) -> method.getName().equals("readFile")
                        ? java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args)
                        : method.invoke(real, args));
        String path = dir.resolve("crlf.txt").toString();
        assertEquals("a\nb", linesOnly.readFile(path));
        assertEquals("a\r\nb\r\n", real.readFile(path));
    }

    @Test void theEncodingMustBeAString() {
        for (String call : List.of("READ_FILE(d, 5)", "READ_LINES(d, 1, 2, 3)", "WRITE_FILE(d, \"x\", 5)",
                "WRITE_LINES(d, [\"x\"], true)", "APPEND_FILE(d, \"x\", [])", "FILE_LINES(d, {})")) {
            String fn = call.substring(0, call.indexOf('('));
            assertEquals("Runtime error: Runtime Error at line 1:5: " + fn + "() requires a string argument\n",
                    cli("x = " + call + "\n"), call);
        }
        // in READ_LINES only a string in the last place is the encoding
        assertEquals("READ_LINES start must be a positive integer\n", cli("PRINT(READ_LINES(d, \"EUC-KR\", 1).value)\n"));
    }

    /**
     * UTF-8 — named or not — goes through the provider's own text methods, as it always has;
     * another encoding goes through its byte-level ones, so a provider that keeps files somewhere
     * else serves both.
     */
    @Test void anotherEncodingGoesThroughTheProvidersBytes() {
        InMemory provider = new InMemory();
        String script = """
                WRITE_FILE("/v/k.txt", "한글\\n", "EUC-KR")
                APPEND_FILE("/v/k.txt", "둘\\n", "EUC-KR")
                WRITE_LINES("/v/l.txt", ["가"], "CP949")
                PRINT(UNWRAP(READ_FILE("/v/k.txt", "EUC-KR")) == "한글\\n둘\\n", UNWRAP(READ_LINES("/v/k.txt", 2, "EUC-KR")))
                loop line in FILE_LINES("/v/l.txt", "CP949") do
                    PRINT(line)
                end
                PRINT(READ_FILE("/v/none.txt", "EUC-KR").value)
                """;
        assertEquals("true [ '둘' ]\n가\nNo such file or directory: /v/none.txt\n", new Engine().run(script, Map.of(), provider));
        assertArrayEquals("한글\n둘\n".getBytes(EUC_KR), provider.files.get("/v/k.txt"));
        assertArrayEquals("가\n".getBytes(EUC_KR), provider.files.get("/v/l.txt"));
        assertEquals(List.of(), provider.textCalls);

        String utf8 = """
                WRITE_FILE("/v/u.txt", "한글\\n")
                WRITE_FILE("/v/u.txt", "한글\\n", "UTF-8")
                APPEND_FILE("/v/u.txt", "둘\\n", "utf8")
                WRITE_LINES("/v/u.txt", ["가"], "UTF-8")
                PRINT(READ_FILE("/v/u.txt", "UTF-8").ok, READ_FILE("/v/u.txt").ok, READ_LINES("/v/u.txt", "UTF-8").ok)
                """;
        assertEquals("true true true\n", new Engine().run(utf8, Map.of(), provider));
        assertEquals(List.of("writeFile", "writeFile", "appendFile", "writeFile", "readFile", "readFile", "readLines"),
                provider.textCalls);
        assertFalse(provider.files.containsKey("/v/u.txt"));     // the text methods of this provider keep nothing
    }

    /** Files as byte arrays in a map; its text methods only record that they were called. */
    private static final class InMemory implements PlatformProvider {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        final List<String> textCalls = new ArrayList<>();

        @Override public String env(String name) { return null; }
        @Override public boolean fileExists(String path) { return files.containsKey(path); }
        @Override public void mkdir(String path) { }
        @Override public void writeFile(String path, String content) { textCalls.add("writeFile"); }
        @Override public void appendFile(String path, String content) { textCalls.add("appendFile"); }
        @Override public List<String> readLines(String path, long start, long count) {
            textCalls.add("readLines");
            return List.of();
        }
        @Override public String readFile(String path) {
            textCalls.add("readFile");
            return "";
        }
        @Override public FileStat fileInfo(String path) throws IOException {
            byte[] bytes = files.get(path);
            if (bytes == null) throw new NoSuchFileException(path);
            return new FileStat("file", bytes.length, 1);
        }
        @Override public List<DirEntry> listDir(String path) { return List.of(); }
        @Override public void deleteFile(String path) { files.remove(path); }
        @Override public HttpResponse httpRequest(String method, String url, Map<String, String> headers, String body, int timeoutMs) {
            return new HttpResponse(200, "", Map.of());
        }

        @Override public void writeBytes(String path, byte[] bytes, boolean append) {
            byte[] old = append ? files.getOrDefault(path, new byte[0]) : new byte[0];
            byte[] all = new byte[old.length + bytes.length];
            System.arraycopy(old, 0, all, 0, old.length);
            System.arraycopy(bytes, 0, all, old.length, bytes.length);
            files.put(path, all);
        }

        @Override public int readAt(String path, long offset, byte[] buf, int len) throws IOException {
            byte[] bytes = files.get(path);
            if (bytes == null) throw new NoSuchFileException(path);
            if (offset >= bytes.length) return -1;
            int n = (int) Math.min(len, bytes.length - offset);
            System.arraycopy(bytes, (int) offset, buf, 0, n);
            return n;
        }
    }
}
