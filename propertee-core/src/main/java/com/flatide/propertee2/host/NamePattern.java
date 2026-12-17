package com.flatide.propertee2.host;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;

/**
 * The name pattern of LIST_DIR / LIST_DIR_NAMES: one glob (spec v0.27.0), or several separated by
 * {@code ,} or {@code ;} (spec v0.42.0), where a name matches when any one of them matches it. Each
 * glob is read by this file system's own matcher ({@code getPathMatcher("glob:")}), as a single
 * pattern always was, so matching ignores case where the file system does.
 */
public final class NamePattern {

    private final List<PathMatcher> matchers = new ArrayList<>();

    /**
     * The matcher for {@code pattern}.
     *
     * @throws java.util.regex.PatternSyntaxException when one of its patterns is not well formed
     */
    public NamePattern(String pattern) {
        for (String one : split(pattern)) {
            matchers.add(FileSystems.getDefault().getPathMatcher("glob:" + one));
        }
    }

    /** Whether the entry name matches one of the patterns. */
    public boolean matches(String name) {
        return matches(Path.of(name));
    }

    /** As {@link #matches(String)}, for a path that is one name — {@code Path.getFileName()}. */
    public boolean matches(Path name) {
        for (PathMatcher m : matchers) {
            if (m.matches(name)) return true;
        }
        return false;
    }

    /**
     * The patterns {@code pattern} holds, in order. A {@code ,} or {@code ;} separates two patterns
     * unless it follows a backslash or stands inside {@code [...]} or {@code {...}}, read as the
     * glob reads them: a backslash takes the next character, a set runs to the first {@code ]}, and
     * braces do not nest. Spaces next to a separator belong to neither pattern. A pattern without a
     * separator comes back as it is; one left empty comes back as "".
     */
    public static List<String> split(String pattern) {
        List<String> out = new ArrayList<>();
        StringBuilder one = new StringBuilder();
        int kept = 0;               // the length of `one` without the spaces a separator may follow
        boolean inBraces = false;
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\') {
                one.append(c);
                if (i + 1 < pattern.length()) one.append(pattern.charAt(++i));
                kept = one.length();
            } else if (c == '[') {
                int close = pattern.indexOf(']', i + 1);
                int end = close < 0 ? pattern.length() : close + 1;
                one.append(pattern, i, end);
                i = end - 1;
                kept = one.length();
            } else if (!inBraces && (c == ',' || c == ';')) {
                one.setLength(kept);
                out.add(one.toString());
                one.setLength(0);
                kept = 0;
                while (i + 1 < pattern.length() && pattern.charAt(i + 1) == ' ') i++;
            } else {
                if (c == '{') inBraces = true;
                else if (c == '}') inBraces = false;
                one.append(c);
                if (c != ' ' || inBraces) kept = one.length();
            }
        }
        out.add(one.toString());
        return out;
    }
}
