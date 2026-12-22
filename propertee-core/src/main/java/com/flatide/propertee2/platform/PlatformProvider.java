package com.flatide.propertee2.platform;

import java.util.List;
import java.util.Map;

/**
 * Host-provided capability interface for OS resource access.
 * <p>
 * Pure language functions (string, map, JSON, type) are always available.
 * ENV and file I/O require a host to provide a PlatformProvider implementation.
 * Without one, these functions return "unsupported" errors.
 * <p>
 * Hosts can implement this interface to control access policies:
 * path restrictions, read-only mode, environment variable filtering, etc.
 */
public interface PlatformProvider {

    // --- Environment ---

    /** Returns environment variable value, or null if not set. */
    String getEnv(String name);

    // --- File query ---

    boolean fileExists(String path);

    FileInfo fileInfo(String path) ;

    List<FileEntry> listDir(String path) ;

    /**
     * LIST_DIR with a name pattern (spec v0.27.0): the entries whose names match {@code pattern} —
     * a glob, or several separated by {@code ,} or {@code ;} (spec v0.42.0) — or all of them when
     * it is null. The default filters {@link #listDir(String)}
     * so existing providers keep working; {@code DefaultPlatformProvider} matches while it reads.
     * LIST_DIR without a pattern still calls {@link #listDir(String)}; a provider that restricts
     * paths there overrides this and {@link #listDirNames} too, as it does {@link #readAt}.
     * A listing holds the hidden entries too: the built-in leaves out what the script's options do
     * not ask for (spec v0.46.0).
     */
    default List<FileEntry> listDir(String path, String pattern) {
        List<FileEntry> all = listDir(path);
        if (pattern == null) return all;
        com.flatide.propertee2.host.NamePattern matcher = new com.flatide.propertee2.host.NamePattern(pattern);
        List<FileEntry> out = new java.util.ArrayList<FileEntry>();
        for (FileEntry e : all) {
            if (matcher.matches(e.name)) out.add(e);
        }
        return out;
    }

    /**
     * LIST_DIR_NAMES (spec v0.28.0): each entry's name and its own type, sorted; {@code size} is not
     * used. A link is not followed — it is a "link" whatever it points to. The default takes the
     * entries from {@link #listDir(String, String)}, whose links are followed; a provider with direct
     * file access overrides it so that what links point to is never read, which is what makes a
     * large directory of links slow to list.
     */
    default List<FileEntry> listDirNames(String path, String pattern) {
        return listDir(path, pattern);
    }

    // --- File read ---

    /**
     * Read lines from file. start is 1-based, count limits lines returned. UTF-8; a line of the
     * window that is not valid UTF-8 is a failure, not a line with U+FFFD in it (spec v0.43.0) —
     * thrown with a {@code value.TextEncoding.Mismatch} as its cause, READ_LINES reports it as the
     * spec words it ({@code value.LineReader.window} reads a window that way).
     */
    List<String> readLines(String path, int start, int count) ;

    /**
     * Read a whole file as UTF-8, as it is (READ_FILE, READ_JSON_FILE). The default puts it
     * together from {@link #readLines} so an existing provider keeps working — every line
     * terminator comes back as {@code \n} and a final one is lost, which JSON does not mind; a
     * provider with direct file access overrides it with a real whole-file read, as
     * {@code DefaultPlatformProvider} does.
     */
    default String readFile(String path) {
        return String.join("\n", readLines(path, 1, Integer.MAX_VALUE));
    }

    /**
     * Up to {@code len} bytes of the file at {@code offset} into {@code buf} (FILE_LINES, spec
     * v0.26.0): the count read — fewer than {@code len} only at end of file — or -1 at or past the
     * end. Opened and closed inside the call. The default reads the file directly, failing with the
     * v1-style unchecked "Failed to read file: ..."; a provider that restricts paths overrides it.
     */
    default int readAt(String path, long offset, byte[] buf, int len) {
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(
                java.nio.file.Path.of(path), java.nio.file.StandardOpenOption.READ)) {
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(buf, 0, len);
            while (bb.hasRemaining()) {
                if (ch.read(bb, offset + bb.position()) < 0) break;
            }
            return bb.position() == 0 ? -1 : bb.position();
        } catch (java.nio.file.NoSuchFileException e) {
            throw new RuntimeException("File not found: " + path, e);     // as readLines and fileInfo say it
        } catch (java.io.IOException e) {
            throw new RuntimeException("Failed to read file: " + e.getMessage(), e);
        }
    }

    // --- File write ---

    void writeFile(String path, String content) ;

    void writeLines(String path, List<String> lines) ;

    void appendFile(String path, String content) ;

    /**
     * Write bytes as they are, replacing the file or — with {@code append} — adding to it
     * (WRITE_FILE, WRITE_LINES and APPEND_FILE with an encoding, spec v0.43.0: the runtime has
     * already turned the text into the encoding's bytes). The default writes the file directly,
     * failing with the v1-style unchecked "Failed to write file: ..."; a provider that restricts
     * paths overrides it, as it does {@link #readAt}, which is how such a file is read.
     */
    default void writeBytes(String path, byte[] bytes, boolean append) {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(path, append)) {
            out.write(bytes);
        } catch (java.io.IOException e) {
            throw new RuntimeException((append ? "Failed to append to file: " : "Failed to write file: ") + e.getMessage(), e);
        }
    }

    // --- File management ---

    void mkdir(String path) ;

    void deleteFile(String path) ;

    // --- HTTP ---

    /**
     * Perform an HTTP request. {@code headers} and {@code body} may be null/empty;
     * {@code timeoutMs <= 0} uses a host default. Returns the response (any HTTP status,
     * including 4xx/5xx). Throws on a transport-level failure (bad URL, DNS, connect, timeout).
     */
    HttpResponse httpRequest(String method, String url, Map<String, String> headers, String body, int timeoutMs);

    // --- Data classes ---

    class HttpResponse {
        public final int status;
        public final String body;
        public final Map<String, String> headers;

        public HttpResponse(int status, String body, Map<String, String> headers) {
            this.status = status;
            this.body = body;
            this.headers = headers;
        }
    }

    class FileInfo {
        public final String type;  // "file" or "dir"
        public final long size;
        public final long modified;

        public FileInfo(String type, long size, long modified) {
            this.type = type;
            this.size = size;
            this.modified = modified;
        }
    }

    class FileEntry {
        public final String name;
        public final String type;  // "file", "dir" or "link" (LIST_DIR: one that cannot be followed; LIST_DIR_NAMES: any)
        public final long size;

        public FileEntry(String name, String type, long size) {
            this.name = name;
            this.type = type;
            this.size = size;
        }
    }
}
