package com.flatide.propertee2.value;

import java.util.AbstractMap;
import java.util.Map;
import java.util.Set;

/**
 * {@code null}: the empty object, written the way JSON writes it (spec v0.41.0; a seventh type
 * from v0.8.0 until then). It is a {@code Map} with no entries, so everything that takes an object
 * takes it and finds it empty — {@code LEN}, {@code KEYS}, a loop, {@link Values#valuesEqual}
 * against {@code {}}, {@link Values#typeName}. Only what writes a value out tells the two apart:
 * {@link TeeFormat#display} and {@link TeeFormat#json} write {@code null}.
 *
 * <p>A singleton, and immutable: {@link Values#deepCopy} passes it through, which is how it stays
 * {@code null} across assignment, arguments, returns and containers, and a host can still compare
 * with {@code ==}. A member written into it cannot go into this object, so the interpreter puts an
 * ordinary object in the place that held it; a {@code put} that reaches here is a bug, and throws.
 *
 * <p><b>"No implicit null":</b> the language never makes this value — a missing argument, a bare
 * {@code return}, a function without one and an object a built-in builds are {@code {}}. It comes
 * in only through the {@code null} literal or through data (JSON, host values).
 */
public final class JsonNull extends AbstractMap<String, Object> {
    public static final JsonNull NULL = new JsonNull();

    private JsonNull() {}

    @Override public Set<Map.Entry<String, Object>> entrySet() { return Set.of(); }

    @Override public String toString() { return "null"; }
}
