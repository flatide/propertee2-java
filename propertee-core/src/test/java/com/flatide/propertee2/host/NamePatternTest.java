package com.flatide.propertee2.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.regex.PatternSyntaxException;
import org.junit.jupiter.api.Test;

/** The LIST_DIR / LIST_DIR_NAMES name pattern (spec v0.42.0): several globs in one, any of which may match. */
class NamePatternTest {

    /** One backslash, as a script's pattern holds it. */
    private static final String BS = String.valueOf((char) 92);

    @Test void aPatternWithoutASeparatorIsLeftAsItIs() {
        for (String one : List.of("*.txt", " a b ", "*.{png,jpg}", "[,;]", "a" + BS + ",b", "a" + BS + ";b", BS,
                "{a,b", "[a-,b", "")) {
            assertEquals(List.of(one), NamePattern.split(one), one);
        }
    }

    @Test void aCommaOrASemicolonSeparatesPatterns() {
        assertEquals(List.of("*.txt", "*.png"), NamePattern.split("*.txt,*.png"));
        assertEquals(List.of("*.txt", "*.png", "*.jpg"), NamePattern.split("*.txt;*.png,*.jpg"));
        assertEquals(List.of("a}b", "c"), NamePattern.split("a}b,c"));
    }

    @Test void spacesNextToASeparatorBelongToNeitherPattern() {
        assertEquals(List.of("a", "b", "c"), NamePattern.split("a , b ;  c"));
        // the ends of the whole pattern are not next to a separator
        assertEquals(List.of(" a", "b "), NamePattern.split(" a , b "));
        assertEquals(List.of("a b", "c d"), NamePattern.split("a b, c d"));
        // an escaped space is a character of the name
        assertEquals(List.of("a" + BS + " ", BS + " b"), NamePattern.split("a" + BS + " , " + BS + " b"));
    }

    @Test void nothingSeparatesInsideBracesOrASetOrAfterABackslash() {
        assertEquals(List.of("{a,b}", "{c;d}", "e"), NamePattern.split("{a,b},{c;d};e"));
        assertEquals(List.of("{a , b}", "c"), NamePattern.split("{a , b} ,c"));
        assertEquals(List.of("[,;]", "x"), NamePattern.split("[,;],x"));
        // in a set a backslash is a character, so the set ends at the bracket after it
        assertEquals(List.of("[" + BS + "]", "x"), NamePattern.split("[" + BS + "],x"));
        assertEquals(List.of("a" + BS + ",b", "c" + BS + ";d"), NamePattern.split("a" + BS + ",b;c" + BS + ";d"));
        // an escaped backslash, then a separator
        assertEquals(List.of("a" + BS + BS, "b"), NamePattern.split("a" + BS + BS + ",b"));
    }

    @Test void aPatternLeftEmptyComesBackEmpty() {
        assertEquals(List.of("a", "", "b"), NamePattern.split("a,,b"));
        assertEquals(List.of("a", ""), NamePattern.split("a,"));
        assertEquals(List.of("", "a"), NamePattern.split(";a"));
        assertEquals(List.of("", ""), NamePattern.split(" , "));
        assertEquals(List.of("a", "", "b"), NamePattern.split("a, ,b"));
    }

    @Test void aNameMatchesWhenAnyOnePatternMatches() {
        NamePattern images = new NamePattern("*.png, *.{jpg,jpeg}; icon.*");
        for (String name : List.of("a.png", ".png", "b.jpg", "c.jpeg", "icon.svg")) assertTrue(images.matches(name), name);
        for (String name : List.of("a.txt", "b.jpg ", "icon", "a.png.bak")) assertFalse(images.matches(name), name);
        assertTrue(new NamePattern("a" + BS + ",b.txt").matches("a,b.txt"));
        assertFalse(new NamePattern("a,b.txt").matches("a,b.txt"));
        assertTrue(new NamePattern("a,b.txt").matches("b.txt"));
    }

    @Test void aPatternThatIsNotWellFormedIsRefused() {
        assertThrows(PatternSyntaxException.class, () -> new NamePattern("*.txt,[a-"));
        assertThrows(PatternSyntaxException.class, () -> new NamePattern("{a,b;*.txt"));
    }
}
