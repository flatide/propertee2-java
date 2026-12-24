package com.flatide.propertee2.interp;

import com.flatide.propertee2.module.ModuleSource;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One per-run imported module instance: immutable code plus isolated mutable globals. Every source that
 * imports the module and version gets this one (spec v0.47.0).
 */
final class ModuleInstance {
    final ModuleSource source;
    final Map<String, Object> globals = new LinkedHashMap<>();
    final Map<String, UserFunction> functions = new LinkedHashMap<>();
    /** What the module itself imports, under the aliases its own source gives them. */
    final Map<String, ModuleInstance> aliases = new LinkedHashMap<>();

    ModuleInstance(ModuleSource source) {
        this.source = source;
    }

    String identity() {
        return source.identity();
    }

    /** These modules and all they import, directly or through another, by identity; none of {@code except}. */
    static Map<String, ModuleInstance> reachable(Collection<ModuleInstance> from, Collection<ModuleInstance> except) {
        Map<String, ModuleInstance> found = new LinkedHashMap<>();
        collect(from, except, found);
        return found;
    }

    private static void collect(Collection<ModuleInstance> from, Collection<ModuleInstance> except,
                                Map<String, ModuleInstance> found) {
        for (ModuleInstance module : from) {
            if (!except.contains(module) && found.putIfAbsent(module.identity(), module) == null) {
                collect(module.aliases.values(), except, found);
            }
        }
    }
}
