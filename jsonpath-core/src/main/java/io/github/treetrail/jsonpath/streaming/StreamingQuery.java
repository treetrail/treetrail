package io.github.treetrail.jsonpath.streaming;

import io.github.treetrail.jsonpath.EvaluationLimits;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.internal.QueryAccess;
import io.github.treetrail.jsonpath.internal.StreamingEvaluator;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A query that runs while a document is read, without loading the document as a tree.
 *
 * <pre>{@code
 * StreamingQuery query = StreamingQuery.of(JsonPath.compile("$.orders[*].id"));
 * try (JsonParser parser = objectMapper.createParser(file)) {
 *     NodeCursor<JsonNode> ids = query.run(Jackson2Events.of(parser));
 *     while (ids.next()) {
 *         System.out.println(ids.path() + ": " + ids.value());
 *     }
 * }
 * }</pre>
 *
 * <p>The cursor finds the nodes that {@link JsonPath#query(Object, io.github.treetrail.jsonpath.JsonModel) query} selects,
 * each as often, but in document order: a node before the nodes inside it, and otherwise in the order in which the
 * values start in the text. The order of RFC 9535 differs for some queries. {@code $['b','a']} selects {@code b} first
 * wherever it is, and {@code $..id} selects an {@code id} of the root before those inside other members.
 *
 * <p>If an object has several members of the same name, the cursor finds each of them, as the reader reaches it, except
 * inside values that it holds (see {@link Buffering}): those have the members that the JSON library keeps.
 *
 * <p>The {@link JsonPath#limits() limits} of the query apply. Values that the query skips do not count towards them.
 *
 * <p>Instances are immutable and thread-safe; a cursor is neither.
 *
 * <p><strong>Experimental,</strong> like the whole package.
 */
public final class StreamingQuery {

    private static final long DEFAULT_MAX_BUFFERED_NODES = 10_000_000;

    private final JsonPath path;
    private final long maxBufferedNodes;

    private StreamingQuery(JsonPath path, long maxBufferedNodes) {
        this.path = path;
        this.maxBufferedNodes = maxBufferedNodes;
    }

    /**
     * Returns a query that runs on a stream.
     *
     * @throws IllegalArgumentException if the query may need the {@linkplain Buffering#WHOLE_DOCUMENT whole document};
     *     load the document and use {@link JsonPath#query(Object, io.github.treetrail.jsonpath.JsonModel)} then
     */
    public static StreamingQuery of(JsonPath path) {
        if (Buffering.of(path) == Buffering.WHOLE_DOCUMENT) {
            throw new IllegalArgumentException(
                    "Cannot run on a stream, because a filter with a query from the root ($) or a"
                            + " slice that depends on the length of the array may need the whole document: " + path);
        }
        return new StreamingQuery(path, DEFAULT_MAX_BUFFERED_NODES);
    }

    /**
     * Returns this query with another limit for the nodes that a run may hold at the same time, because a filter has to
     * test them or because it is not known yet whether they are selected; see {@link Buffering#BOUNDED}. Values that the
     * caller asks for with {@link NodeCursor#value()} do not count if the query did not hold them anyway. The default is
     * not part of the API; it is {@code 10,000,000} at present.
     *
     * @throws IllegalArgumentException if {@code max} is negative
     */
    public StreamingQuery withMaxBufferedNodes(long max) {
        if (max < 0) {
            throw new IllegalArgumentException("Maximum number of buffered nodes must not be negative: " + max);
        }
        return new StreamingQuery(path, max);
    }

    /** Returns how many nodes a run may hold at the same time. */
    public long maxBufferedNodes() {
        return maxBufferedNodes;
    }

    /** Returns the query, with its {@link EvaluationLimits limits}. */
    public JsonPath path() {
        return path;
    }

    /** Returns how much of a document this query has to hold: {@link Buffering#NONE} or {@link Buffering#BOUNDED}. */
    public Buffering buffering() {
        return Buffering.of(path);
    }

    /**
     * Runs the query on the value that {@code events} reads next. Nothing is read before the first
     * {@link NodeCursor#next()}, and nothing after the end of the value. The caller closes the parser behind the events.
     *
     * @param <N> the node type of the object model
     */
    public <N extends @Nullable Object> NodeCursor<N> run(JsonEvents<N> events) {
        Objects.requireNonNull(events, "events");
        return new NodeCursor<>(
                new StreamingEvaluator(QueryAccess.query(path), events, path.limits(), maxBufferedNodes));
    }

    /** Two streaming queries are equal if their queries and limits are. */
    @Override
    public boolean equals(@Nullable Object o) {
        return o instanceof StreamingQuery other
                && path.equals(other.path)
                && maxBufferedNodes == other.maxBufferedNodes;
    }

    @Override
    public int hashCode() {
        return 31 * path.hashCode() + Long.hashCode(maxBufferedNodes);
    }

    /** Returns the expression of the query. */
    @Override
    public String toString() {
        return path.toString();
    }
}
