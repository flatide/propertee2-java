package com.flatide.propertee2.value;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@code null} is the empty object, written the way JSON writes it (spec v0.41.0). What a host
 * can count on: {@link JsonNull#NULL} is one immutable empty {@code Map}, equal to {@code {}},
 * and only what writes a value out tells the two apart.
 */
class JsonNullTest {

    @Test void isAnEmptyObject() {
        assertTrue(JsonNull.NULL instanceof Map);
        assertTrue(JsonNull.NULL.isEmpty());
        assertEquals("object", Values.typeName(JsonNull.NULL));
        assertTrue(Values.valuesEqual(JsonNull.NULL, new LinkedHashMap<String, Object>()));
        assertTrue(Values.valuesEqual(new LinkedHashMap<String, Object>(), JsonNull.NULL));
        assertFalse(Values.valuesEqual(JsonNull.NULL, new ArrayList<Object>()));
        assertFalse(Values.valuesEqual(JsonNull.NULL, 0));
    }

    @Test void isWrittenNull() {
        assertEquals("null", TeeFormat.display(JsonNull.NULL));
        assertEquals("null", TeeFormat.json(JsonNull.NULL));
        Map<String, Object> holder = new LinkedHashMap<>();
        holder.put("a", JsonNull.NULL);
        holder.put("b", new LinkedHashMap<String, Object>());
        assertEquals("{ \"a\": null, \"b\": {} }", TeeFormat.display(holder));
        assertEquals("{\"a\":null,\"b\":{}}", TeeFormat.json(holder));
    }

    @Test void staysTheOneObjectAcrossCopies() {
        assertSame(JsonNull.NULL, Values.deepCopy(JsonNull.NULL));
        assertSame(JsonNull.NULL, Values.materialize(JsonNull.NULL));
        List<Object> list = new ArrayList<>(List.of(1, JsonNull.NULL));
        assertSame(JsonNull.NULL, ((List<?>) Values.deepCopy(list)).get(1));
        assertSame(JsonNull.NULL, ((List<?>) Values.materialize(list)).get(1));
        assertSame(JsonNull.NULL, JsonParser.parse("null"));
    }

    @Test void cannotBeWrittenInto() {
        assertThrows(UnsupportedOperationException.class, () -> JsonNull.NULL.put("a", 1));
    }
}
