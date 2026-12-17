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
import java.util.Map;

/**
 * The encoding of a text file (spec v0.43.0): UTF-8, or the one a script names as the last
 * argument of READ_FILE, READ_LINES, FILE_LINES, WRITE_FILE, WRITE_LINES or APPEND_FILE. It turns
 * a file's bytes into text and text into bytes, and replaces nothing on the way: bytes that are
 * not valid in it, and a character it has no bytes for, are a {@link Mismatch}.
 *
 * <p>The encodings are the six of the spec and their names its eleven, in any letter case; the
 * list is closed (spec v0.44.0), so no other charset of the JDK is taken and no other alias. All
 * six write ASCII text as ASCII's bytes, which is what lets {@link LineReader} split a file into
 * lines before decoding them.
 */
public final class TextEncoding {

    /** The default: what a file is when no encoding is named. */
    public static final TextEncoding UTF_8 = new TextEncoding("UTF-8", StandardCharsets.UTF_8);

    /**
     * Every name taken, in upper case, and the JDK's name for its charset. CP949 and MS949 are
     * Windows' code page, which the JDK calls x-windows-949: its own {@code Cp949} is IBM's code
     * page of that number, which reads the byte 0x5C as a won sign and has none of the Hangul
     * syllables Windows added to EUC-KR.
     */
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("UTF-8", "UTF-8"), Map.entry("UTF8", "UTF-8"),
            Map.entry("US-ASCII", "US-ASCII"), Map.entry("ASCII", "US-ASCII"),
            Map.entry("ISO-8859-1", "ISO-8859-1"), Map.entry("LATIN1", "ISO-8859-1"),
            Map.entry("WINDOWS-1252", "windows-1252"), Map.entry("CP1252", "windows-1252"),
            Map.entry("EUC-KR", "EUC-KR"),
            Map.entry("CP949", "x-windows-949"), Map.entry("MS949", "x-windows-949"));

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

    /** The encoding a script names, or null when it is not one of the names taken. */
    public static TextEncoding of(String name) {
        String charset = NAMES.get(asciiUpperCase(name));
        if (charset == null) return null;
        try {
            return new TextEncoding(name, Charset.forName(charset));
        } catch (IllegalArgumentException e) {            // a runtime image without jdk.charsets has no Korean ones
            return null;
        }
    }

    /** {@code name} with a-z as A-Z and nothing else changed: letter case is ASCII's, as the names are. */
    private static String asciiUpperCase(String name) {
        char[] chars = name.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] >= 'a' && chars[i] <= 'z') chars[i] -= 'a' - 'A';
        }
        return new String(chars);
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
}
