package com.flatide.propertee2.value;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the lines of the first {@code limit} bytes of a file one chunk at a time (FILE_LINES,
 * spec v0.26.0). It holds no open file: each chunk is fetched through a {@link Chunks} callback
 * that opens, checks, reads and closes, so a loop suspended between chunks — at a statement
 * switch, a SLEEP, a debugger pause — keeps no descriptor, and nothing needs closing however the
 * loop ends. Memory is one chunk plus the current line. Lines end at \n, \r\n or \r; a leading
 * UTF-8 BOM is dropped; a final line without a terminator still counts.
 *
 * <p>The file is split into lines byte by byte and each line is decoded on its own, in UTF-8 or
 * the {@link TextEncoding} given (spec v0.43.0) — every encoding it takes writes \n and \r as
 * those bytes and nothing else with them. READ_LINES reads its window the same way
 * ({@link #window}), to the end of the file rather than to a size known beforehand.
 */
public final class LineReader {
    public static final int CHUNK = 64 * 1024;
    /** A {@code limit} that means the whole file, however long it turns out to be. */
    public static final long TO_END = Long.MAX_VALUE;

    /** Fetches up to {@code len} bytes at {@code offset} into {@code buf}: the count, or -1 at end of file. */
    @FunctionalInterface
    public interface Chunks {
        int read(long offset, byte[] buf, int len) throws IOException;
    }

    /** Runs once after the last byte has been read (a final consistency check). */
    @FunctionalInterface
    public interface Check {
        void run() throws IOException;
    }

    private final Chunks chunks;
    private final long limit;
    private final int maxLine;
    private final Check atEnd;
    private final byte[] buf;
    private long offset;
    private int pos, lim;
    private boolean eof;
    private byte[] line = new byte[256];
    private int lineLen;
    private long lineNo;
    private final TextEncoding encoding;
    private final boolean dropBom;
    private final CharsetDecoder decoder;

    /** The UTF-8 lines of the first {@code limit} bytes, without a leading BOM (FILE_LINES). */
    public LineReader(Chunks chunks, long limit, int maxLine, Check atEnd) {
        this(chunks, limit, maxLine, atEnd, TextEncoding.UTF_8, true);
    }

    /**
     * The lines of the first {@code limit} bytes in {@code encoding}; {@code limit} of
     * {@link #TO_END} reads until the chunks run out. A BOM is UTF-8's, so {@code dropBom} does
     * nothing for another encoding.
     */
    public LineReader(Chunks chunks, long limit, int maxLine, Check atEnd, TextEncoding encoding, boolean dropBom) {
        this.chunks = chunks;
        this.limit = limit;
        this.maxLine = maxLine;
        this.atEnd = atEnd;
        this.encoding = encoding;
        this.dropBom = dropBom && encoding.isUtf8();
        this.decoder = encoding.newDecoder();
        // A small file needs no 64 KB buffer: many workers streaming small files at once would
        // otherwise hold far more buffer than file.
        this.buf = new byte[(int) Math.max(1, Math.min(CHUNK, limit))];
    }

    /** The next line, or null after the last one. */
    public String next() throws IOException {
        return scan(true) ? decode() : null;
    }

    /** Passes over the next line without decoding it — it need not be valid; false after the last one. */
    public boolean skip() throws IOException {
        if (!scan(false)) return false;
        lineNo++;
        return true;
    }

    /**
     * A window of lines (READ_LINES): the lines before {@code start} (1-based) are passed over,
     * then up to {@code count} are decoded. Reads to the end of what {@code chunks} gives, and no
     * further than the window needs.
     */
    public static List<String> window(Chunks chunks, TextEncoding encoding, long start, long count) throws IOException {
        LineReader reader = new LineReader(chunks, TO_END, Integer.MAX_VALUE - 8, () -> { }, encoding, false);
        List<String> lines = new ArrayList<>();
        for (long n = 1; n < start; n++) {
            if (!reader.skip()) return lines;
        }
        String line;
        while (lines.size() < count && (line = reader.next()) != null) lines.add(line);
        return lines;
    }

    /** Reads up to the next line's end; with {@code keep} its bytes are collected for {@link #decode}. False at the end. */
    private boolean scan(boolean keep) throws IOException {
        lineLen = 0;
        boolean any = false;
        while (true) {
            if (pos == lim && !refill()) return any;
            any = true;
            int start = pos;
            while (pos < lim) {
                byte b = buf[pos];
                if (b == '\n' || b == '\r') {
                    if (keep) append(start, pos - start);
                    pos++;
                    if (b == '\r') {                       // \r\n is one terminator
                        if (pos == lim) refill();
                        if (pos < lim && buf[pos] == '\n') pos++;
                    }
                    return true;
                }
                pos++;
            }
            if (keep) append(start, pos - start);
        }
    }

    private boolean refill() throws IOException {
        if (eof) return false;
        if (offset == limit) {
            eof = true;
            pos = lim = 0;
            atEnd.run();
            return false;
        }
        int n = chunks.read(offset, buf, (int) Math.min(buf.length, limit - offset));
        if (n <= 0) {
            if (limit != TO_END) throw new IOException("the file was truncated while it was being read");
            eof = true;
            pos = lim = 0;
            atEnd.run();
            return false;
        }
        offset += n;
        pos = 0;
        lim = n;
        return true;
    }

    private void append(int from, int n) throws IOException {
        if (n == 0) return;
        if (lineLen + n > maxLine) {
            throw new IOException("line " + (lineNo + 1) + " is longer than " + maxLine + " bytes");
        }
        if (lineLen + n > line.length) {
            byte[] grown = new byte[Math.min(maxLine, Math.max(line.length * 2, lineLen + n))];
            System.arraycopy(line, 0, grown, 0, lineLen);
            line = grown;
        }
        System.arraycopy(buf, from, line, lineLen, n);
        lineLen += n;
    }

    private String decode() throws IOException {
        lineNo++;
        int from = 0;
        if (dropBom && lineNo == 1 && lineLen >= 3 && (line[0] & 0xFF) == 0xEF && (line[1] & 0xFF) == 0xBB
                && (line[2] & 0xFF) == 0xBF) {
            from = 3;                                      // a BOM is not part of the first line
        }
        try {
            return decoder.decode(ByteBuffer.wrap(line, from, lineLen - from)).toString();
        } catch (CharacterCodingException e) {
            throw new TextEncoding.Mismatch("line " + lineNo + " is not valid " + encoding.label());
        }
    }
}
