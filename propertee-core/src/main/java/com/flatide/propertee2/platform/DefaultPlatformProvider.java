package com.flatide.propertee2.platform;

import com.flatide.propertee2.host.DirListing;
import com.flatide.propertee2.host.FileErrors;
import com.flatide.propertee2.value.LineReader;
import com.flatide.propertee2.value.TextEncoding;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;

/**
 * Unrestricted PlatformProvider with direct OS access.
 * Hosts can use this directly or extend it with restrictions
 * (allowed paths, read-only mode, etc.).
 */
public class DefaultPlatformProvider implements PlatformProvider {

    @Override
    public String getEnv(String name) {
        return System.getenv(name);
    }

    @Override
    public boolean fileExists(String path) {
        return new File(path).exists();
    }

    @Override
    public FileInfo fileInfo(String path) {
        File file = new File(path);
        if (!file.exists()) {
            throw new RuntimeException("File not found: " + path);
        }
        return new FileInfo(
            file.isDirectory() ? "dir" : "file",
            file.length(),
            file.lastModified()
        );
    }

    @Override
    public List<FileEntry> listDir(String path) {
        return listDir(path, null);
    }

    /**
     * The same listing as the CLI's provider (spec v0.27.0): a link that cannot be followed is a
     * "link", a directory has size 0, and an unreadable directory fails instead of listing empty.
     */
    @Override
    public List<FileEntry> listDir(String path, String pattern) {
        try {
            return fileEntries(DirListing.entries(path, pattern));
        } catch (IOException e) {
            throw new RuntimeException(FileErrors.message(e), e);
        }
    }

    /** The same names and types as the CLI's provider (spec v0.28.0): links are not followed. */
    @Override
    public List<FileEntry> listDirNames(String path, String pattern) {
        try {
            return fileEntries(DirListing.names(path, pattern));
        } catch (IOException e) {
            throw new RuntimeException(FileErrors.message(e), e);
        }
    }

    private static List<FileEntry> fileEntries(List<com.flatide.propertee2.host.PlatformProvider.DirEntry> entries) {
        List<FileEntry> out = new ArrayList<FileEntry>();
        for (com.flatide.propertee2.host.PlatformProvider.DirEntry e : entries) {
            out.add(new FileEntry(e.name(), e.type(), e.size()));
        }
        return out;
    }

    @Override
    public List<String> readLines(String path, int start, int count) {
        File file = new File(path);
        if (!file.isFile()) {
            throw new RuntimeException("File not found: " + path);
        }
        // The same reader as the CLI's provider (spec v0.43.0): a line of the window that is not
        // valid UTF-8 fails — a TextEncoding.Mismatch naming it, as this exception's cause — where
        // an InputStreamReader put U+FFFD in its place and went on.
        try (final InputStream in = new FileInputStream(file)) {
            return LineReader.window(new LineReader.Chunks() {
                @Override public int read(long offset, byte[] buf, int len) throws IOException {
                    return in.read(buf, 0, len);
                }
            }, TextEncoding.UTF_8, start, count);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read file: " + e.getMessage(), e);
        }
    }

    /**
     * The whole file as it is (READ_FILE, READ_JSON_FILE): its line terminators kept, and bytes
     * that are not valid UTF-8 a failure naming the line (spec v0.43.0). Until 0.57.0 the file was
     * put together from {@link #readLines}, which turned {@code \r\n} into {@code \n} and dropped
     * a final line terminator.
     */
    @Override
    public String readFile(String path) {
        File file = new File(path);
        if (!file.isFile()) {
            throw new RuntimeException("File not found: " + path);
        }
        try {
            return TextEncoding.UTF_8.decode(java.nio.file.Files.readAllBytes(file.toPath()));
        } catch (IOException e) {
            throw new RuntimeException("Failed to read file: " + e.getMessage(), e);
        }
    }

    @Override
    public void writeFile(String path, String content) {
        OutputStreamWriter writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(path), "UTF-8");
            writer.write(content);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write file: " + e.getMessage(), e);
        } finally {
            if (writer != null) {
                try { writer.close(); } catch (IOException ignore) {}
            }
        }
    }

    @Override
    public void writeLines(String path, List<String> lines) {
        OutputStreamWriter writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(path), "UTF-8");
            for (String line : lines) {
                writer.write(line);
                writer.write("\n");
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to write file: " + e.getMessage(), e);
        } finally {
            if (writer != null) {
                try { writer.close(); } catch (IOException ignore) {}
            }
        }
    }

    @Override
    public void appendFile(String path, String content) {
        OutputStreamWriter writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(path, true), "UTF-8");
            writer.write(content);
        } catch (IOException e) {
            throw new RuntimeException("Failed to append to file: " + e.getMessage(), e);
        } finally {
            if (writer != null) {
                try { writer.close(); } catch (IOException ignore) {}
            }
        }
    }

    @Override
    public void mkdir(String path) {
        File dir = new File(path);
        if (dir.exists()) {
            if (dir.isDirectory()) return;
            throw new RuntimeException("Path exists but is not a directory: " + path);
        }
        if (!dir.mkdirs()) {
            throw new RuntimeException("Failed to create directory: " + path);
        }
    }

    @Override
    public void deleteFile(String path) {
        File file = new File(path);
        if (!file.exists()) {
            throw new RuntimeException("File not found: " + path);
        }
        if (file.isDirectory()) {
            throw new RuntimeException("Cannot delete directory: " + path);
        }
        if (!file.delete()) {
            throw new RuntimeException("Failed to delete file: " + path);
        }
    }

    @Override
    public HttpResponse httpRequest(String method, String url, Map<String, String> headers, String body, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod(method != null ? method.toUpperCase() : "GET");
            int t = timeoutMs > 0 ? timeoutMs : 30000;
            conn.setConnectTimeout(t);
            conn.setReadTimeout(t);
            conn.setInstanceFollowRedirects(true);
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getKey() != null) conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            if (body != null && body.length() > 0) {
                conn.setDoOutput(true);
                byte[] payload = body.getBytes("UTF-8");
                OutputStream os = conn.getOutputStream();
                try {
                    os.write(payload);
                } finally {
                    os.close();
                }
            }
            int status = conn.getResponseCode();
            InputStream in = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
            String respBody = readStream(in);
            Map<String, String> respHeaders = new LinkedHashMap<String, String>();
            Map<String, List<String>> hf = conn.getHeaderFields();
            if (hf != null) {
                for (Map.Entry<String, List<String>> e : hf.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                        respHeaders.put(e.getKey(), e.getValue().get(0));
                    }
                }
            }
            return new HttpResponse(status, respBody, respHeaders);
        } catch (IOException e) {
            throw new RuntimeException("HTTP request failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readStream(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int read;
        try {
            while ((read = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
        } finally {
            in.close();
        }
        return new String(buffer.toByteArray(), "UTF-8");
    }
}
