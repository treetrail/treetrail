package io.github.treetrail.jsonpath.internal;

import io.github.treetrail.jsonpath.JsonPath;
import java.util.Objects;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Gives the packages of this module the syntax tree of a {@link JsonPath}, which its API does not show.
 * {@code JsonPath} hands over the accessor when it is initialized, so it is there whenever a {@code JsonPath} is.
 */
public final class QueryAccess {

    private static volatile @Nullable Function<JsonPath, Ast.Query> accessor;

    private QueryAccess() {}

    /** Called once, by {@link JsonPath}. */
    public static void set(Function<JsonPath, Ast.Query> accessor) {
        QueryAccess.accessor = accessor;
    }

    /** Returns the syntax tree of a query. */
    public static Ast.Query query(JsonPath path) {
        return Objects.requireNonNull(accessor).apply(path);
    }
}
