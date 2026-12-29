package io.github.treetrail.jsonpath.streaming;

import io.github.treetrail.jsonpath.JsonModel;
import java.io.IOException;
import org.jspecify.annotations.Nullable;

/**
 * A JSON value read as a sequence of events, from the streaming parser of a JSON library. The adapters for the
 * libraries implement it; implement it yourself for another one.
 *
 * <p><strong>Experimental,</strong> like the whole package.
 *
 * <h2>Contract</h2>
 *
 * <p>The first {@link #next()} returns the first event of the value that a query runs on, which may be part of a larger
 * document. {@link #next()} is not called again after the last event of that value.
 *
 * <p>After {@link Event#START_OBJECT} or {@link Event#START_ARRAY}, {@link #readValue} or {@link #skipValue} may be called,
 * once, instead of reading the events inside the value; {@link #next()} then returns the event after the value. After
 * {@link Event#SCALAR}, a query always calls one of the two.
 *
 * <p>If the input ends inside the value or is not valid JSON, the methods throw an exception. An {@link IOException}
 * reaches the caller of the query as an {@link java.io.UncheckedIOException}, others as they are.
 *
 * <p>{@code JsonEventsTestKit} in the module {@code jsonpath-model-testkit} tests an implementation.
 *
 * @param <N> the node type of the object model that {@link #readValue} returns values in
 */
public interface JsonEvents<N extends @Nullable Object> {

    /** What the reader has just read. */
    enum Event {
        /** The start of an object: its members follow, then {@link #END_OBJECT}. */
        START_OBJECT,
        /** The name of a member, which {@link JsonEvents#memberName()} returns. The member's value follows. */
        MEMBER_NAME,
        /** The end of an object. */
        END_OBJECT,
        /** The start of an array: its elements follow, then {@link #END_ARRAY}. */
        START_ARRAY,
        /** The end of an array. */
        END_ARRAY,
        /** A string, number, boolean or null. */
        SCALAR
    }

    /** Returns the model of the values that {@link #readValue} returns. */
    JsonModel<N> model();

    /**
     * Reads the next event.
     *
     * @throws IOException if reading fails, or the input ends or is invalid
     */
    Event next() throws IOException;

    /**
     * Returns the member name read last, after {@link Event#MEMBER_NAME}.
     *
     * @throws IOException if reading fails
     */
    String memberName() throws IOException;

    /**
     * Reads the rest of the value that the last event began, and returns the whole value. Calls
     * {@link NodeCounter#count()} for each value in it, itself included, before creating that value, so that the
     * reader stops in time if the value is larger than the query may hold.
     *
     * @throws IOException if reading fails, or the input ends or is invalid
     */
    N readValue(NodeCounter counter) throws IOException;

    /**
     * Skips the rest of the value that the last event began.
     *
     * @throws IOException if reading fails, or the input ends or is invalid
     */
    void skipValue() throws IOException;
}
