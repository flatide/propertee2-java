package com.flatide.propertee2.value;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * File encodings (spec v0.43.0): which names are taken, and that bytes and text are turned into
 * each other without anything being replaced. {@link LineReader}'s part — a file split into lines
 * before it is decoded — is here too.
 */
class TextEncodingTest {

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
        return out;
    }

    private static void assertMismatch(String message, Executable call) {
        assertEquals(message, assertThrows(TextEncoding.Mismatch.class, call).getMessage());
    }

    @Test void theNamesEveryRuntimeKnowsInAnyLetterCase() {
        for (String name : List.of("UTF-8", "UTF8", "utf-8", "US-ASCII", "ASCII", "ascii", "ISO-8859-1", "LATIN1",
                "latin1", "windows-1252", "Windows-1252", "CP1252", "EUC-KR", "euc-kr", "CP949", "cp949", "MS949", "ms949")) {
            assertNotNull(TextEncoding.of(name), name);
        }
        assertTrue(TextEncoding.of("utf8").isUtf8());
        assertTrue(TextEncoding.UTF_8.isUtf8());
        assertFalse(TextEncoding.of("EUC-KR").isUtf8());
        assertEquals("euc-kr", TextEncoding.of("euc-kr").label());      // a message calls it what the script did
    }

    /** The JDK gives the name CP949 to IBM's code page; a script means Windows'. */
    @Test void cp949IsTheWindowsCodePage() throws IOException {
        TextEncoding cp949 = TextEncoding.of("CP949");
        assertEquals("\\", cp949.decode(bytes(0x5C)));                  // IBM's 949 reads a won sign here
        assertArrayEquals(bytes(0x8C, 0x63), cp949.encode("똠"));         // a syllable Windows added to EUC-KR
        assertArrayEquals(cp949.encode("똠방각하"), TextEncoding.of("ms949").encode("똠방각하"));
        assertEquals("한글", cp949.decode(TextEncoding.of("EUC-KR").encode("한글")));   // it holds all of EUC-KR
        assertEquals(Charset.forName("x-windows-949"), cp949.charset());
        assertEquals(Charset.forName("x-windows-949"), TextEncoding.of("ms949").charset());
    }

    /** The list is closed (spec v0.44.0): the JDK knows many more charsets and names, and none is taken. */
    @Test void noOtherEncodingAndNoOtherNameIsTaken() {
        // other encodings, whether or not they keep ASCII as it is
        for (String name : List.of("Shift_JIS", "EUC-JP", "GBK", "GB18030", "Big5", "ISO-8859-15", "ISO-8859-2",
                "windows-1251", "windows-1250", "KOI8-R", "CP932", "CP950", "x-IBM949", "UTF-16", "UTF-16LE",
                "utf-16be", "UTF-32", "IBM037", "ISO-2022-KR", "ISO-2022-JP")) {
            assertNull(TextEncoding.of(name), name);
            assertTrue(Charset.isSupported(name), name);            // the JDK has it; the language does not
        }
        // the JDK's other names for the six
        for (String name : List.of("unicode-1-1-utf-8", "us", "646", "ISO646-US", "l1", "latin-1", "ISO8859-1",
                "ISO8859_1", "8859_1", "IBM819", "cp819", "ibm-1252", "cp5348", "euckr", "euc_kr", "ksc5601",
                "ks_c_5601-1987", "5601", "windows-949", "x-windows-949", "ms_949", "Cp1252 ")) {
            assertNull(TextEncoding.of(name), name);
        }
        for (String name : List.of("", " EUC-KR", "EUC-KR ", "no-such-encoding", "한글", "UTF_8", "utf 8")) {
            assertNull(TextEncoding.of(name), name);
        }
        // letter case is ASCII's: a character that only Unicode case mapping turns into a letter is not one
        assertNull(TextEncoding.of("a\u017Fcii"));                  // long s, whose upper case is S
        assertNull(TextEncoding.of("lat\u0131n1"));                 // dotless i, whose upper case is I
        assertNotNull(TextEncoding.of("LaTiN1"));
    }

    @Test void bytesThatAreNotValidNameTheirLine() throws IOException {
        TextEncoding eucKr = TextEncoding.of("EUC-KR");
        assertMismatch("line 1 is not valid EUC-KR", () -> eucKr.decode(bytes(0x8C, 0x63)));   // CP949's 똠
        assertMismatch("line 3 is not valid EUC-KR", () -> eucKr.decode(bytes('a', '\n', 'b', '\r', '\n', 0xC7)));
        // \r, \r\n and \n each end one line
        assertMismatch("line 4 is not valid EUC-KR", () -> eucKr.decode(bytes('a', '\r', 'b', '\r', '\n', 'c', '\n', 0xFF)));
        assertMismatch("line 2 is not valid UTF-8", () -> TextEncoding.UTF_8.decode(bytes('o', 'k', '\n', 0xC3, 0x28)));
        assertMismatch("line 1 is not valid ASCII", () -> TextEncoding.of("ASCII").decode(bytes('a', 0x80)));

        TextEncoding windows = TextEncoding.of("windows-1252");
        assertEquals("€", windows.decode(bytes(0x80)));
        for (int unassigned : new int[] {0x81, 0x8D, 0x8F, 0x90, 0x9D}) {
            assertMismatch("line 1 is not valid windows-1252", () -> windows.decode(bytes(unassigned)));
        }
    }

    @Test void latin1ReadsEveryByteAndWritesItBack() throws IOException {
        byte[] all = new byte[256];
        for (int i = 0; i < 256; i++) all[i] = (byte) i;
        TextEncoding latin1 = TextEncoding.of("ISO-8859-1");
        String text = latin1.decode(all);
        assertEquals(256, text.length());
        for (int i = 0; i < 256; i++) assertEquals(i, text.charAt(i));
        assertArrayEquals(all, latin1.encode(text));
        assertArrayEquals(all, TextEncoding.of("latin1").encode(text));
    }

    @Test void aCharacterTheEncodingLacksIsNamed() throws IOException {
        assertMismatch("'한' (U+D55C) is not in ISO-8859-1", () -> TextEncoding.of("ISO-8859-1").encode("ab한"));
        assertMismatch("'😀' (U+1F600) is not in EUC-KR", () -> TextEncoding.of("EUC-KR").encode("가😀나"));
        assertMismatch("'똠' (U+B620) is not in EUC-KR", () -> TextEncoding.of("EUC-KR").encode("똠방각하"));
        assertMismatch("'é' (U+00E9) is not in ascii", () -> TextEncoding.of("ascii").encode("café"));
        String half = assertThrows(TextEncoding.Mismatch.class,
                () -> TextEncoding.of("EUC-KR").encode("a\uD83D")).getMessage();    // half a surrogate pair
        assertTrue(half.endsWith("(U+D83D) is not in EUC-KR"), half);
        assertArrayEquals(new byte[0], TextEncoding.of("EUC-KR").encode(""));
        assertEquals("", TextEncoding.of("EUC-KR").decode(new byte[0]));
    }

    // ---- LineReader: lines of a file in an encoding --------------------------------------------

    /** A file that hands out at most {@code step} bytes a read, so lines and characters straddle reads. */
    private static LineReader.Chunks chunks(byte[] data, int step) {
        return (offset, buf, len) -> {
            if (offset >= data.length) return -1;
            int n = (int) Math.min(Math.min(len, step), data.length - offset);
            System.arraycopy(data, (int) offset, buf, 0, n);
            return n;
        };
    }

    @Test void aWindowReadsToTheEndOfWhatItIsGiven() throws IOException {
        TextEncoding eucKr = TextEncoding.of("EUC-KR");
        byte[] data = eucKr.encode("a\r\nb\rc\n한글\n\nlast");
        for (int step = 1; step <= 7; step++) {
            assertEquals(List.of("a", "b", "c", "한글", "", "last"),
                    LineReader.window(chunks(data, step), eucKr, 1, Long.MAX_VALUE), "step " + step);
            assertEquals(List.of("c", "한글"), LineReader.window(chunks(data, step), eucKr, 3, 2), "step " + step);
        }
        assertEquals(List.of(), LineReader.window(chunks(data, 4), eucKr, 7, 5));
        assertEquals(List.of(), LineReader.window(chunks(new byte[0], 4), eucKr, 1, 5));
        assertEquals(List.of("a"), LineReader.window(chunks(bytes('a', '\n'), 4), eucKr, 1, 5));   // no empty last line
    }

    @Test void aWindowLooksOnlyAtItsLines() throws IOException {
        byte[] data = bytes('o', 'k', '\n', 0xFF, '\n', 't', 'h', 'i', 'r', 'd', '\n', 0xFF);
        assertEquals(List.of("ok"), LineReader.window(chunks(data, 5), TextEncoding.UTF_8, 1, 1));
        assertEquals(List.of("third"), LineReader.window(chunks(data, 5), TextEncoding.UTF_8, 3, 1));
        assertEquals(List.of(), LineReader.window(chunks(data, 5), TextEncoding.UTF_8, 5, 1));
        assertMismatch("line 2 is not valid UTF-8", () -> LineReader.window(chunks(data, 5), TextEncoding.UTF_8, 1, 2));
        assertMismatch("line 4 is not valid UTF-8", () -> LineReader.window(chunks(data, 5), TextEncoding.UTF_8, 3, 9));
        assertEquals(List.of("ok", "ÿ", "third", "ÿ"),
                LineReader.window(chunks(data, 5), TextEncoding.of("ISO-8859-1"), 1, 9));
    }

    @Test void aByteOrderMarkIsUtf8sAndDroppedOnlyWhenAsked() throws IOException {
        byte[] data = bytes(0xEF, 0xBB, 0xBF, 'a', '\n', 'b');
        assertEquals(List.of("﻿a", "b"), LineReader.window(chunks(data, 4), TextEncoding.UTF_8, 1, 9));   // READ_LINES
        assertEquals(List.of("a", "b"), all(new LineReader(chunks(data, 4), data.length, 100, () -> { })));     // FILE_LINES
        assertEquals(List.of("ï»¿a", "b"), all(new LineReader(chunks(data, 4), data.length, 100, () -> { },
                TextEncoding.of("ISO-8859-1"), true)));
    }

    @Test void aSizeTheFileNoLongerHasIsATruncation() {
        byte[] data = bytes('a', '\n', 'b', '\n');
        LineReader reader = new LineReader(chunks(data, 4), data.length + 3, 100, () -> { });
        IOException e = assertThrows(IOException.class, () -> all(reader));
        assertEquals("the file was truncated while it was being read", e.getMessage());
    }

    private static List<String> all(LineReader reader) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String line = reader.next(); line != null; line = reader.next()) lines.add(line);
        return lines;
    }
}
