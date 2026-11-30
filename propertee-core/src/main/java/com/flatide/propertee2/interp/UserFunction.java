package com.flatide.propertee2.interp;

import com.flatide.propertee2.parser.ProperTeeParser.BlockContext;
import com.flatide.propertee2.parser.ProperTeeParser.ErrorHandlerContext;
import com.flatide.propertee2.parser.ProperTeeParser.ErrorHandlerStmtContext;
import com.flatide.propertee2.parser.ProperTeeParser.StatementContext;

import java.util.List;

/**
 * A user-defined function and its owning imported module ({@code null} for entry functions), with
 * the {@code on stop} block that ends its body ({@code null} when it has none, spec v0.39.0).
 */
record UserFunction(String name, List<String> params, BlockContext body, ModuleInstance owner,
                    ErrorHandlerContext onStop) {

    /** The {@code on stop} block a function body ends with, or {@code null}; the load checks placed it. */
    static ErrorHandlerContext onStopOf(BlockContext body) {
        List<StatementContext> stmts = body.statement();
        return !stmts.isEmpty() && LoadChecks.isOnStop(stmts.get(stmts.size() - 1))
                ? ((ErrorHandlerStmtContext) stmts.get(stmts.size() - 1)).errorHandler() : null;
    }
}
