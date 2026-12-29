package io.github.treetrail.jsonpath.streaming;

import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.internal.QueryAccess;
import io.github.treetrail.jsonpath.internal.StreamingEvaluator;

/**
 * How much of a document a query has to hold in memory while it reads the document as a stream. This is a property
 * of the query alone. The constants are in ascending order.
 *
 * <p><strong>Experimental,</strong> like the whole package.
 */
public enum Buffering {

    /**
     * Nothing: whether a node is selected is known when the reader reaches it. Names, wildcards, indices and slices
     * counted from the start, and descendant segments with them: {@code $.store.book[*].title}, {@code $..id},
     * {@code $[0:10]}.
     */
    NONE,

    /**
     * Only values a selector has to look at first: each value a filter tests ({@code $.book[?@.price < 10]}), and the
     * last elements of an array for indices and slices counted from its end ({@code $[-1]}, {@code $[-3:]}).
     *
     * <p>Such a value can itself be large: {@code $..[?@.id]} also tests the members of the root, and so holds them
     * one after the other. A more specific query, such as {@code $..item[?@.id]}, holds less.
     * {@link StreamingQuery#withMaxBufferedNodes} sets a limit.
     */
    BOUNDED,

    /**
     * Possibly all of it, so the query cannot run on a stream: a filter with a query that starts at the root
     * ({@code $.item[?@.price < $.limit]}), whose result may come last in the document, and a slice such as
     * {@code $[::-2]}, which selects other elements depending on whether the length of the array is even.
     */
    WHOLE_DOCUMENT;

    /** Returns how much of a document the given query has to hold. */
    public static Buffering of(JsonPath path) {
        return StreamingEvaluator.buffering(QueryAccess.query(path));
    }
}
