package io.github.treetrail.jsonpath.streaming;

import io.github.treetrail.jsonpath.JsonPathEvaluationException;
import io.github.treetrail.jsonpath.JsonPathLimitExceededException;
import io.github.treetrail.jsonpath.NormalizedPath;
import io.github.treetrail.jsonpath.internal.Located;
import io.github.treetrail.jsonpath.internal.StreamingEvaluator;
import java.io.UncheckedIOException;
import org.jspecify.annotations.Nullable;

/**
 * The nodes that a {@link StreamingQuery} selects, found one after the other while the document is read.
 *
 * <pre>{@code
 * while (cursor.next()) {
 *     if (interesting(cursor.normalizedPath())) {
 *         process(cursor.value());
 *     }
 * }
 * }</pre>
 *
 * <p>Ask for the {@link #value()} only if you need it: a value that nobody asks for is not built, unless the query has to
 * hold it.
 *
 * <p>After an exception from {@link #next()} or {@link #value()}, the cursor cannot be used any more. Nodes found before
 * are valid, but there may be others.
 *
 * <p>Not thread-safe.
 *
 * <p><strong>Experimental,</strong> like the whole package.
 *
 * @param <N> the node type of the object model
 */
public final class NodeCursor<N extends @Nullable Object> {

    private final StreamingEvaluator evaluator;
    private boolean failed;

    NodeCursor(StreamingEvaluator evaluator) {
        this.evaluator = evaluator;
    }

    /**
     * Moves to the next selected node; returns false if there is none. The document has been read to its end then.
     *
     * @throws UncheckedIOException if reading fails, or the input ends or is not valid JSON (some JSON libraries throw
     *     exceptions of their own)
     * @throws JsonPathLimitExceededException if the run exceeds a limit
     * @throws JsonPathEvaluationException if a function extension fails on a node, or the thread is interrupted
     * @throws IllegalStateException if an earlier call failed
     */
    public boolean next() {
        begin();
        boolean found = evaluator.next();
        failed = false;
        return found;
    }

    /**
     * Returns the value of the current node; the same one if called again.
     *
     * @throws UncheckedIOException if reading fails, or the input ends or is not valid JSON
     * @throws JsonPathEvaluationException if the run exceeds a limit or fails on a node inside the value
     * @throws IllegalStateException if there is no current node, or an earlier call failed
     */
    // The value is null only for models whose N includes null, which NullAway cannot tell from the cast.
    @SuppressWarnings({"unchecked", "NullAway"})
    public N value() {
        location();
        begin();
        N value = (N) evaluator.value();
        failed = false;
        return value;
    }

    /**
     * Returns the normalized path of the current node (RFC 9535, section 2.7), for example
     * {@code $['store']['book'][0]}.
     *
     * @throws IllegalStateException if there is no current node
     */
    public String path() {
        return location().normalizedPath();
    }

    /**
     * Returns the location of the current node.
     *
     * @throws IllegalStateException if there is no current node
     */
    public NormalizedPath normalizedPath() {
        return location().toNormalizedPath();
    }

    private Located location() {
        Located location = evaluator.location();
        if (location == null) {
            throw new IllegalStateException("No current node: call next() first, and only go on if it returned true");
        }
        return location;
    }

    /** Marks the cursor as failed until the call has succeeded. */
    private void begin() {
        if (failed) {
            throw new IllegalStateException("The query failed before");
        }
        failed = true;
    }
}
