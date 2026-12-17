package com.flatide.propertee2.value;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The encoding of a text file (spec v0.43.0): UTF-8, or the one a script names as the last
 * argument of READ_FILE, READ_LINES, FILE_LINES, WRITE_FILE, WRITE_LINES or APPEND_FILE. It turns
 * a file's bytes into text and text into bytes, and replaces nothing on the way: bytes that are
 * not valid in it, and a character it has no bytes for, are a {@link Mismatch}.
 *
 * <p>A name is one of the JDK's charset names or aliases, in any letter case. Only encodings in
 * which ASCII text is the same bytes as in ASCII are taken — that is what lets {@link LineReader}
 * split a file into lines before decoding them — so UTF-16, UTF-32, EBCDIC and the ISO-2022
 * family are not.
 */
public final class TextEncoding {

    /** The default: what a file is when no encoding is named. */
    public static final TextEncoding UTF_8 = new TextEncoding("UTF-8", StandardCharsets.UTF_8);

    /**
     * Names that mean a Windows code page everywhere but in the JDK, which gives them to IBM's
     * code page of the same number: its {@code Cp949} reads the byte 0x5C as a won sign and has
     * none of the Hangul syllables Windows added to EUC-KR.
     */
    private static final Map<String, String> WINDOWS = Map.of(
            "CP949", "x-windows-949",
            "CP932", "windows-31j",
            "CP950", "x-windows-950");

    private static final Map<Charset, Boolean> ASCII_AS_ASCII = new ConcurrentHashMap<>();

    /** Bytes that are not text in an encoding, or text an encoding cannot write; the message says which. */
    public static final class Mismatch extends IOException {
        public Mismatch(String message) { super(message); }
    }

    private final String label;
    private final Charset charset;

    private TextEncoding(String label, Charset charset) {
        this.label = label;
        this.charset = charset;
    }

    /** The encoding a script names, or null when this runtime cannot use it. */
    public static TextEncoding of(String name) {
        String windows = WINDOWS.get(name.toUpperCase(Locale.ROOT));
        Charset charset;
        try {
            charset = Charset.forName(windows != null ? windows : name);
        } catch (IllegalArgumentException e) {            // not a charset name, or not one this JDK has
            return null;
        }
        if (!ASCII_AS_ASCII.computeIfAbsent(charset, TextEncoding::asciiAsAscii)) return null;
        return new TextEncoding(name, charset);
    }

    /** The name as the script wrote it, which is what messages call the encoding. */
    public String label() { return label; }

    public Charset charset() { return charset; }

    public boolean isUtf8() { return charset.equals(StandardCharsets.UTF_8); }

    /** A decoder that fails on bytes that are not valid instead of replacing them. */
    public CharsetDecoder newDecoder() {
        return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
    }

    /** The text of a whole file. Fails with the first line that is not valid (lines end at \n, \r\n or \r). */
    public String decode(byte[] bytes) throws Mismatch {
        ByteBuffer in = ByteBuffer.wrap(bytes);
        try {
            return newDecoder().decode(in).toString();
        } catch (CharacterCodingException e) {
            throw new Mismatch("line " + lineAt(bytes, in.position()) + " is not valid " + label);
        }
    }

    /** The bytes of {@code text}. Fails with the first character the encoding has no bytes for. */
    public byte[] encode(String text) throws Mismatch {
        CharsetEncoder encoder = charset.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        CharBuffer in = CharBuffer.wrap(text);
        try {
            ByteBuffer out = encoder.encode(in);
            byte[] bytes = new byte[out.remaining()];
            out.get(bytes);
            return bytes;
        } catch (CharacterCodingException e) {
            int cp = text.codePointAt(Math.min(in.position(), text.length() - 1));
            throw new Mismatch("'" + new String(Character.toChars(cp)) + "' (U+"
                    + String.format("%04X", cp) + ") is not in " + label);
        }
    }

    /** The 1-based line the byte at {@code at} is on. */
    private static int lineAt(byte[] bytes, int at) {
        int line = 1;
        for (int i = 0; i < at && i < bytes.length; i++) {
            if (bytes[i] == '\n' || (bytes[i] == '\r' && !(i + 1 < bytes.length && bytes[i + 1] == '\n'))) line++;
        }
        return line;
    }

    /** Does the charset write each ASCII character as its own byte, and read it back? */
    private static boolean asciiAsAscii(Charset charset) {
        if (!charset.canEncode()) return false;
        try {
            StringBuilder ascii = new StringBuilder(128);
            for (char c = 0; c < 128; c++) ascii.append(c);
            ByteBuffer out = charset.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(ascii));
            if (out.remaining() != 128) return false;
            byte[] bytes = new byte[128];
            out.get(bytes);
            for (int i = 0; i < 128; i++) {
                if (bytes[i] != i) return false;
            }
            return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString().contentEquals(ascii);
        } catch (CharacterCodingException | RuntimeException e) {
            return false;
        }
    }
}
