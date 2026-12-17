package com.flatide.propertee2.interpreter;

import com.flatide.propertee2.host.PlatformProvider.DirEntry;
import com.flatide.propertee2.host.PlatformProvider.FileStat;
import com.flatide.propertee2.value.TextEncoding;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bridges a v1 {@link com.flatide.propertee2.platform.PlatformProvider} (what TeeBox supplies) to the engine's
 * {@code com.flatide.propertee2.host.PlatformProvider} so the ENV / file-I/O builtins use the host's
 * platform. Two impedance mismatches are handled here:
 * <ul>
 *   <li>v1 takes {@code int} line offsets; the engine uses {@code long} (and passes {@code Long.MAX_VALUE}
 *       for "to end of file"). A naive cast wraps to -1, which v1 reads as "zero lines" — so the cast is
 *       <em>saturated</em> to {@code Integer.MAX_VALUE}.</li>
 *   <li>v1 platform impls signal file errors with unchecked {@code RuntimeException} ("File not found:",
 *       "Failed to read file:", ...). The engine's file builtins only turn {@code IOException} into a
 *       script-level {@code Result.error}, so each file op translates {@code RuntimeException -> IOException}
 *       here (otherwise a missing file would fail the whole run instead of the builtin). One whose cause is
 *       a {@link TextEncoding.Mismatch} — a file that is not valid UTF-8 — is passed on as that, so the
 *       builtin reports it the way the spec words it (v0.43.0).</li>
 * </ul>
 */
final class PlatformAdapter implements com.flatide.propertee2.host.PlatformProvider {

    private final com.flatide.propertee2.platform.PlatformProvider v1;

    PlatformAdapter(com.flatide.propertee2.platform.PlatformProvider v1) { this.v1 = v1; }

    // env / fileExists never signal I/O failure in v1 (return a value), so they pass through untranslated.
    @Override public String env(String name) { return v1.getEnv(name); }
    @Override public boolean fileExists(String path) { return v1.fileExists(path); }

    @Override public void mkdir(String path) throws IOException { ioVoid(() -> v1.mkdir(path)); }
    @Override public void writeFile(String path, String content) throws IOException { ioVoid(() -> v1.writeFile(path, content)); }
    @Override public void appendFile(String path, String content) throws IOException { ioVoid(() -> v1.appendFile(path, content)); }
    @Override public void writeBytes(String path, byte[] bytes, boolean append) throws IOException {
        ioVoid(() -> v1.writeBytes(path, bytes, append));    // a file written in another encoding (spec v0.43.0)
    }
    @Override public void deleteFile(String path) throws IOException { ioVoid(() -> v1.deleteFile(path)); }

    @Override public List<String> readLines(String path, long start, long count) throws IOException {
        return io(() -> v1.readLines(path, saturate(start), saturate(count)));
    }

    @Override public String readFile(String path) throws IOException {
        return io(() -> v1.readFile(path));     // the host's whole-file read: content-exact where it can be
    }

    @Override public int readAt(String path, long offset, byte[] buf, int len) throws IOException {
        return io(() -> v1.readAt(path, offset, buf, len));   // FILE_LINES chunks go through the host's provider too
    }

    @Override public FileStat fileInfo(String path) throws IOException {
        return io(() -> {
            com.flatide.propertee2.platform.PlatformProvider.FileInfo fi = v1.fileInfo(path);
            return new FileStat(fi.type, fi.size, fi.modified);
        });
    }

    @Override public List<DirEntry> listDir(String path) throws IOException {
        return io(() -> entries(v1.listDir(path)));
    }

    @Override public List<DirEntry> listDir(String path, String pattern) throws IOException {
        return io(() -> entries(v1.listDir(path, pattern)));
    }

    @Override public List<DirEntry> listDirNames(String path, String pattern) throws IOException {
        return io(() -> entries(v1.listDirNames(path, pattern)));
    }

    private static List<DirEntry> entries(List<com.flatide.propertee2.platform.PlatformProvider.FileEntry> v1Entries) {
        List<DirEntry> out = new ArrayList<>();
        for (com.flatide.propertee2.platform.PlatformProvider.FileEntry e : v1Entries) {
            out.add(new DirEntry(e.name, e.type, e.size));
        }
        return out;
    }

    @Override
    public com.flatide.propertee2.host.PlatformProvider.HttpResponse httpRequest(
            String method, String url, Map<String, String> headers, String body, int timeoutMs) throws IOException {
        return io(() -> {
            com.flatide.propertee2.platform.PlatformProvider.HttpResponse r =
                    v1.httpRequest(method, url, headers, body, timeoutMs);
            Map<String, String> outHeaders = new LinkedHashMap<>();
            if (r.headers != null) outHeaders.putAll(r.headers);
            return new com.flatide.propertee2.host.PlatformProvider.HttpResponse(
                    r.status, r.body != null ? r.body : "", outHeaders);
        });
    }

    /** Saturating long->int so "to end of file" (Long.MAX_VALUE) stays a large positive count, not -1. */
    private static int saturate(long v) {
        if (v > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (v < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return (int) v;
    }

    @FunctionalInterface private interface IoSupplier<T> { T get(); }
    @FunctionalInterface private interface IoRunnable { void run(); }

    private static <T> T io(IoSupplier<T> op) throws IOException {
        try {
            return op.get();
        } catch (RuntimeException e) {                 // v1 file errors are RuntimeException -> Result.error
            if (e.getCause() instanceof TextEncoding.Mismatch mismatch) throw mismatch;
            throw new IOException(e.getMessage(), e);
        }
    }

    private static void ioVoid(IoRunnable op) throws IOException {
        try {
            op.run();
        } catch (RuntimeException e) {
            throw new IOException(e.getMessage(), e);
        }
    }
}
