package com.flatide.propertee2.interp;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A loop goes over a copy of its collection (spec v0.48.0) and hands each element of the copy to the
 * loop variable. What the body puts into the variable is garbage at the next iteration: a loop that
 * reads a file into each row must not hold every file until it ends.
 */
class LoopMemoryTest {

    private static final int SIZE = 8 * 1024 * 1024;

    /** Each iteration puts a new text into the loop variable, twice the heap in all. */
    private static void run(String loop) {
        long heap = Runtime.getRuntime().maxMemory();
        assumeTrue(heap <= 2L << 30, "the texts would take too long to make");
        int rows = (int) (2 * heap / SIZE);
        Map<String, Object> array = Map.of("text", "x".repeat(SIZE), "rows", rows);
        List<String> out = new ArrayList<>();
        new Engine().run("""
                list = []
                object = {}
                n = 1
                loop n <= rows infinite do
                    list = PUSH(list, {"n": n})
                    object.$("k" + n) = {"n": n}
                    n = n + 1
                end
                total = 0
                %s infinite do
                    row.text = text + row.n
                    if LEN(row.text) > 0 then total = total + 1 end
                end
                PRINT(total)
                """.formatted(loop), array, out::add, out::add);
        assertEquals(List.of(String.valueOf(rows)), out);
    }

    @Test
    void aValueLoopKeepsNothingOfAPassedElement() {
        run("loop row in list");
        run("loop row in object");
    }

    @Test
    void aKeyValueLoopKeepsNothingOfAPassedElement() {
        run("loop i, row in list");
        run("loop k, row in object");
    }
}
