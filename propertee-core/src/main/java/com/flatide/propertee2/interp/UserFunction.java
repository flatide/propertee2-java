package com.flatide.propertee2.interp;

import com.flatide.propertee2.parser.ProperTeeParser.BlockContext;
import com.flatide.propertee2.parser.ProperTeeParser.StatementContext;
import com.flatide.propertee2.parser.ProperTeeParser.StopHandlerContext;
import com.flatide.propertee2.parser.ProperTeeParser.StopHandlerStmtContext;

import java.util.List;

/**
 * A user-defined function and its owning imported module ({@code null} for entry functions), with
 * the {@code onstop} block that ends its body ({@code null} when it has none, spec v0.39.0).
 */
record UserFunction(String name, List<String> params, BlockContext body, ModuleInstance owner,
                    StopHandlerContext onStop) {

    /** The {@code onstop} block a function body ends with, or {@code null}; the load checks placed it. */
    static StopHandlerContext onStopOf(BlockContext body) {
        List<StatementContext> stmts = body.statement();
        return !stmts.isEmpty() && stmts.get(stmts.size() - 1) instanceof StopHandlerStmtContext s
                ? s.stopHandler() : null;
    }
}
