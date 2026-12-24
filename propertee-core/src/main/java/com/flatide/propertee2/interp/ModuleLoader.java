package com.flatide.propertee2.interp;

import com.flatide.propertee2.Parsing;
import com.flatide.propertee2.module.ModuleRequest;
import com.flatide.propertee2.module.ModuleResolutionException;
import com.flatide.propertee2.module.ModuleResolver;
import com.flatide.propertee2.module.ModuleSource;
import com.flatide.propertee2.parser.ProperTeeParser.FunctionDefContext;
import com.flatide.propertee2.parser.ProperTeeParser.FuncDefStmtContext;
import com.flatide.propertee2.parser.ProperTeeParser.ImportStmtContext;
import com.flatide.propertee2.parser.ProperTeeParser.RootContext;
import com.flatide.propertee2.parser.ProperTeeParser.StatementContext;
import com.flatide.propertee2.value.TeeError;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolve and validate every import before the entry's first side effect: the entry's, and those of
 * the modules it imports (spec v0.47.0), depth first in the order they are written. A module's own
 * checks come before its imports, as the entry's do.
 */
final class ModuleLoader {
    private final ModuleResolver resolver;
    private final Set<String> hiddenKeywords;
    private final Set<String> ignoredFunctions;
    /** Modules a session keeps from earlier snippets, by identity: an import of one gets that instance. */
    private final Map<String, ModuleInstance> kept;
    /** The host is asked once per request, so an import without a version means one version all through the run. */
    private final Map<ModuleRequest, ModuleSource> resolved = new HashMap<>();
    private final Map<String, ModuleInstance> loaded = new HashMap<>();
    /** Identities of the modules whose imports are being loaded, outermost first. */
    private final List<String> path = new ArrayList<>();

    private ModuleLoader(ModuleResolver resolver, Set<String> hiddenKeywords, Set<String> ignoredFunctions,
                         Map<String, ModuleInstance> kept) {
        this.resolver = resolver;
        this.hiddenKeywords = hiddenKeywords;
        this.ignoredFunctions = ignoredFunctions;
        this.kept = kept;
    }

    /** The entry's aliases with the modules they stand for; each module holds its own aliases. */
    static Map<String, ModuleInstance> load(RootContext entry, ModuleResolver resolver,
                                            Set<String> hiddenKeywords, Set<String> ignoredFunctions,
                                            Map<String, ModuleInstance> kept) {
        return new ModuleLoader(resolver, hiddenKeywords, ignoredFunctions, kept).imports(entry, null);
    }

    /** Load what one source imports. {@code importer}: the module it is, or {@code null} for the entry. */
    private Map<String, ModuleInstance> imports(RootContext root, ModuleInstance importer) {
        Map<String, ModuleInstance> aliases = new LinkedHashMap<>();
        for (ImportStmtContext imp : root.importStmt()) {
            if (resolver == null) throw at("import requires a module resolver", imp, importer);
            String alias = imp.alias.getText();
            if (aliases.containsKey(alias)) throw at("Duplicate import alias '" + alias + "'", imp, importer);

            ModuleSource source = resolve(imp, importer);
            String identity = source.identity();
            if (aliases.values().stream().anyMatch(m -> m.identity().equals(identity))) {
                throw at("Duplicate import of module '" + identity + "'", imp, importer);
            }
            int start = path.indexOf(identity);
            if (start >= 0) {
                List<String> cycle = new ArrayList<>(path.subList(start, path.size()));
                cycle.add(identity);
                throw at("Circular import: " + String.join(" -> ", cycle), imp, importer);
            }
            ModuleInstance instance = kept.get(identity);
            if (instance == null) instance = loaded.get(identity);
            if (instance == null) instance = module(source);
            aliases.put(alias, instance);
        }
        return aliases;
    }

    private ModuleSource resolve(ImportStmtContext imp, ModuleInstance importer) {
        String moduleId = imp.modulePath().getText();
        Integer version = parseVersion(imp, importer);
        ModuleRequest request = new ModuleRequest(moduleId, version);
        ModuleSource source = resolved.get(request);
        if (source != null) return source;
        try {
            source = resolver.resolve(request);
        } catch (ModuleResolutionException e) {
            throw at(e.getMessage(), imp, importer);
        } catch (RuntimeException e) {
            String detail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            throw at("Cannot resolve module '" + request.displayName() + "': " + detail, imp, importer);
        }
        if (source == null) throw at("Module '" + request.displayName() + "' was not found", imp, importer);
        if (!moduleId.equals(source.moduleId())) {
            throw at("Resolver returned module '" + source.moduleId() + "' for '" + moduleId + "'", imp, importer);
        }
        if (version != null && !version.equals(source.version())) {
            throw at("Resolver returned version '" + source.version() + "' for exact module '"
                    + request.displayName() + "'", imp, importer);
        }
        resolved.put(request, source);
        return source;
    }

    private ModuleInstance module(ModuleSource source) {
        RootContext root;
        try {
            root = Parsing.parse(source.source(), source.sourceId());
        } catch (Parsing.SyntaxException e) {
            throw new TeeError("Invalid module '" + source.identity() + "': " + e.getMessage(),
                    source.sourceId(), e.line(), e.column());
        }
        TeeError refused = LoadChecks.firstViolation(root, hiddenKeywords, ignoredFunctions);
        if (refused != null) {
            throw new TeeError(refused.getMessage(), source.sourceId(), refused.line(), refused.col());
        }
        ModuleInstance instance = new ModuleInstance(source);
        collectFunctions(instance, root);
        path.add(instance.identity());
        instance.aliases.putAll(imports(root, instance));
        path.remove(path.size() - 1);
        loaded.put(instance.identity(), instance);
        return instance;
    }

    private static Integer parseVersion(ImportStmtContext imp, ModuleInstance importer) {
        if (imp.version == null) return null;
        String text = imp.version.getText();
        if (!text.matches("[1-9][0-9]*")) {
            throw at("Module version must be a canonical positive integer", imp, importer);
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw at("Module version is out of range: " + text, imp, importer);
        }
    }

    private static void collectFunctions(ModuleInstance module, RootContext root) {
        for (StatementContext statement : root.statement()) {
            if (!(statement instanceof FuncDefStmtContext def)) continue;
            FunctionDefContext f = def.functionDef();
            String name = f.funcName.getText();
            if (name.matches("[A-Z][A-Z0-9_]*")) {
                throw at("Cannot define function '" + name
                        + "': all-uppercase names are reserved for built-in and host functions", f, module);
            }
            List<String> params = new ArrayList<>();
            if (f.parameterList() != null) {
                f.parameterList().ID().forEach(id -> params.add(id.getText()));
            }
            module.functions.put(name, new UserFunction(name, params, f.block(), module, UserFunction.onStopOf(f.block())));
        }
    }

    /**
     * An error at {@code ctx} in the source of {@code module}. It names that source, so the module can
     * be found; one in the entry ({@code null}) keeps the language's rendering without a source.
     */
    private static TeeError at(String message, org.antlr.v4.runtime.ParserRuleContext ctx, ModuleInstance module) {
        int line = ctx.getStart().getLine(), column = ctx.getStart().getCharPositionInLine();
        return module == null ? new TeeError(message, line, column)
                : new TeeError(message, module.source.sourceId(), line, column);
    }
}
