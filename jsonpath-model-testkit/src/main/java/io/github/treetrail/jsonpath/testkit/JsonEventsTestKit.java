package io.github.treetrail.jsonpath.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.treetrail.jsonpath.JsonKind;
import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.JsonPathLimitExceededException;
import io.github.treetrail.jsonpath.Node;
import io.github.treetrail.jsonpath.NormalizedPath;
import io.github.treetrail.jsonpath.streaming.Buffering;
import io.github.treetrail.jsonpath.streaming.JsonEvents;
import io.github.treetrail.jsonpath.streaming.JsonEvents.Event;
import io.github.treetrail.jsonpath.streaming.NodeCursor;
import io.github.treetrail.jsonpath.streaming.StreamingQuery;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DynamicTest;

/**
 * Tests for a {@link JsonEvents} implementation, as JUnit dynamic tests. Hand over a function that opens a reader on
 * JSON text, and one that parses JSON text into the same model:
 *
 * <pre>{@code
 * @TestFactory
 * Stream<DynamicTest> streaming() {
 *     return JsonEventsTestKit.streamingTests(json -> MyEvents.of(MyLibrary.parser(json)), MyLibrary::parse);
 * }
 * }</pre>
 *
 * <p><strong>Experimental,</strong> like the package {@link io.github.treetrail.jsonpath.streaming}.
 */
public final class JsonEventsTestKit {

    /** Far more than any test here needs; a reader that takes longer hangs. */
    private static final Duration TIME_LIMIT = Duration.ofSeconds(30);

    private static final String SAMPLE =
            "{\"a\": [1, {\"b\": null, \"c\": \"x\"}, []], \"d\": {}, \"e\": [[true], 2.5]}";

    private JsonEventsTestKit() {}

    /**
     * Returns tests of a {@link JsonEvents} implementation: the events of a document, reading and skipping values,
     * input that ends early, and for every query of the JSONPath Compliance Test Suite that can run on a stream, that a
     * {@link StreamingQuery} selects what {@link JsonPath#query(Object, JsonModel)} selects.
     *
     * @param open returns a reader on JSON text
     * @param parse parses JSON text into the model's node type
     */
    public static <N extends @Nullable Object> Stream<DynamicTest> streamingTests(
            Function<String, ? extends JsonEvents<N>> open, Function<String, N> parse) {
        Stream<DynamicTest> contract = Stream.of(
                DynamicTest.dynamicTest("events", () -> checkEvents(open)),
                DynamicTest.dynamicTest("reading a value", () -> checkReadValue(open, parse)),
                DynamicTest.dynamicTest("skipping a value", () -> checkSkipValue(open)),
                DynamicTest.dynamicTest("counting nodes", () -> checkCounter(open)),
                DynamicTest.dynamicTest("input that ends early", () -> checkTruncated(open)));
        Stream<DynamicTest> compliance = JsonModelTestKit.complianceCases().stream()
                .filter(test -> !test.invalidSelector())
                .filter(test -> Buffering.of(JsonPath.compile(test.selector())) != Buffering.WHOLE_DOCUMENT)
                .map(test -> DynamicTest.dynamicTest(
                        test.name() + " | " + test.selector(),
                        () -> assertSelectsLikeQuery(
                                JsonPath.compile(test.selector()),
                                Objects.requireNonNull(test.documentJson()),
                                open,
                                parse)));
        return Stream.concat(contract, compliance);
    }

    /**
     * Asserts that a query selects the same nodes on a stream as on a tree, in document order, whichever values the
     * caller asks for. If the query has to hold {@linkplain Buffering#NONE nothing}, it must run with no buffer.
     *
     * @param path a query that can run on a stream
     * @param json the document, in which no object has two members of the same name
     * @param open returns a reader on JSON text
     * @param parse parses JSON text into the model's node type
     */
    public static <N extends @Nullable Object> void assertSelectsLikeQuery(
            JsonPath path, String json, Function<String, ? extends JsonEvents<N>> open, Function<String, N> parse) {
        JsonModel<N> model = open.apply(json).model();
        N document = parse.apply(json);
        List<Node<N>> expected = inDocumentOrder(path.query(document, model), document, model);
        List<String> expectedPaths = expected.stream().map(Node::path).toList();
        StreamingQuery query = StreamingQuery.of(path);
        if (query.buffering() == Buffering.NONE) {
            query = query.withMaxBufferedNodes(0);
        }
        // Values asked for: none, all, every other one. Each way leaves the reader elsewhere.
        for (int every = 0; every <= 2; every++) {
            String context = path + " on " + json + ", asking for " + new String[] {"no", "every", "every other"}[every]
                    + " value";
            NodeCursor<N> cursor = query.run(open.apply(json));
            List<String> paths = new ArrayList<>();
            while (cursor.next()) {
                int i = paths.size();
                paths.add(cursor.path());
                assertEquals(cursor.path(), cursor.normalizedPath().toString(), context);
                if (every > 0 && i % every == 0 && i < expected.size()) {
                    N value = cursor.value();
                    assertTrue(
                            JsonModel.jsonEquals(model, expected.get(i).value(), model, value),
                            () -> context + ": value at " + paths.get(i));
                    assertSame(value, cursor.value(), context);
                }
            }
            assertEquals(expectedPaths, paths, context);
            assertFalse(cursor.next(), context + ": next() after the end");
        }
    }

    /** Sorts nodes in the order in which their values start in the document; equal ones stay. */
    private static <N extends @Nullable Object> List<Node<N>> inDocumentOrder(
            List<Node<N>> nodes, N document, JsonModel<N> model) {
        Map<NormalizedPath, Integer> positions = new HashMap<>();
        number(NormalizedPath.root(), document, model, positions);
        List<Node<N>> sorted = new ArrayList<>(nodes);
        sorted.sort(Comparator.comparing(node -> Objects.requireNonNull(positions.get(node.normalizedPath()))));
        return sorted;
    }

    private static <N extends @Nullable Object> void number(
            NormalizedPath path, N value, JsonModel<N> model, Map<NormalizedPath, Integer> positions) {
        positions.put(path, positions.size());
        JsonKind kind = model.kind(value);
        if (kind == JsonKind.OBJECT) {
            for (Map.Entry<String, N> member : model.members(value)) {
                number(path.child(member.getKey()), member.getValue(), model, positions);
            }
        } else if (kind == JsonKind.ARRAY) {
            for (int i = 0; i < model.size(value); i++) {
                number(path.child(i), model.element(value, i), model, positions);
            }
        }
    }

    // ---- contract ----

    private static <N extends @Nullable Object> void checkEvents(Function<String, ? extends JsonEvents<N>> open)
            throws IOException {
        JsonEvents<N> events = open.apply(SAMPLE);
        List<String> read = new ArrayList<>();
        int depth = 0;
        do {
            Event event = events.next();
            read.add(event == Event.MEMBER_NAME ? events.memberName() : event.name());
            depth += change(event);
        } while (depth > 0);
        assertEquals(
                List.of(
                        "START_OBJECT a START_ARRAY SCALAR START_OBJECT b SCALAR c SCALAR END_OBJECT START_ARRAY END_ARRAY"
                                .split(" ")),
                read.subList(0, 12),
                "events");
        assertEquals(
                List.of(
                        "END_ARRAY d START_OBJECT END_OBJECT e START_ARRAY START_ARRAY SCALAR END_ARRAY SCALAR END_ARRAY"
                                .split(" ")),
                read.subList(12, read.size() - 1),
                "events");
        assertEquals("END_OBJECT", read.get(read.size() - 1));
        for (String scalar : List.of("1", "-2.5e3", "\"x\"", "true", "false", "null")) {
            assertEquals(Event.SCALAR, open.apply(scalar).next(), scalar);
        }
    }

    private static int change(Event event) {
        return switch (event) {
            case START_OBJECT, START_ARRAY -> 1;
            case END_OBJECT, END_ARRAY -> -1;
            default -> 0;
        };
    }

    private static <N extends @Nullable Object> void checkReadValue(
            Function<String, ? extends JsonEvents<N>> open, Function<String, N> parse) throws IOException {
        for (String json : List.of(SAMPLE, "[]", "{}", "1", "\"x\"", "true", "null")) {
            JsonEvents<N> events = open.apply(json);
            events.next();
            N value = events.readValue(() -> {});
            assertTrue(JsonModel.jsonEquals(events.model(), parse.apply(json), events.model(), value), json);
        }
        JsonEvents<N> events = open.apply(SAMPLE);
        toFirstMember(events);
        assertEquals(3, events.model().size(events.readValue(() -> {})), "elements of 'a'");
        assertAtSecondMember(events);
    }

    private static <N extends @Nullable Object> void checkSkipValue(Function<String, ? extends JsonEvents<N>> open)
            throws IOException {
        JsonEvents<N> events = open.apply(SAMPLE);
        toFirstMember(events);
        events.skipValue();
        assertAtSecondMember(events);
        assertEquals(Event.START_OBJECT, events.next());
        events.skipValue();
        assertEquals(Event.MEMBER_NAME, events.next(), "after skipping an empty object");
        assertEquals("e", events.memberName());
        assertEquals(Event.START_ARRAY, events.next());
        assertEquals(Event.START_ARRAY, events.next());
        assertEquals(Event.SCALAR, events.next());
        events.skipValue();
        assertEquals(Event.END_ARRAY, events.next(), "after skipping a scalar");
    }

    private static void toFirstMember(JsonEvents<?> events) throws IOException {
        assertEquals(Event.START_OBJECT, events.next());
        assertEquals(Event.MEMBER_NAME, events.next());
        assertEquals("a", events.memberName());
        assertEquals(Event.START_ARRAY, events.next());
    }

    private static void assertAtSecondMember(JsonEvents<?> events) throws IOException {
        assertEquals(Event.MEMBER_NAME, events.next(), "the event after the value");
        assertEquals("d", events.memberName());
    }

    private static <N extends @Nullable Object> void checkCounter(Function<String, ? extends JsonEvents<N>> open)
            throws IOException {
        int[] count = {0};
        JsonEvents<N> events = open.apply(SAMPLE);
        events.next();
        events.readValue(() -> count[0]++);
        assertEquals(12, count[0], "nodes of " + SAMPLE);

        JsonEvents<N> large = open.apply("[" + "0, ".repeat(100_000) + "0]");
        large.next();
        int[] counted = {0};
        JsonPathLimitExceededException thrown = assertThrows(
                JsonPathLimitExceededException.class,
                () -> large.readValue(() -> {
                    if (++counted[0] > 10) {
                        throw new JsonPathLimitExceededException("limit");
                    }
                }));
        assertEquals("limit", thrown.getMessage(), "the exception of the counter reaches the caller");
        assertEquals(11, counted[0], "nothing is read after the counter has stopped the reader");
    }

    private static <N extends @Nullable Object> void checkTruncated(Function<String, ? extends JsonEvents<N>> open) {
        for (String expression : List.of("$", "$.x", "$..*", "$.a[-1]", "$[?@.b]", "$..[?@ == 1]")) {
            StreamingQuery query = StreamingQuery.of(JsonPath.compile(expression));
            for (int length = 0; length < SAMPLE.length(); length++) {
                String json = SAMPLE.substring(0, length);
                for (boolean values : new boolean[] {false, true}) {
                    // Any exception will do: some libraries have their own.
                    assertTimeoutPreemptively(
                            TIME_LIMIT,
                            () -> assertThrows(
                                    RuntimeException.class,
                                    () -> {
                                        NodeCursor<N> cursor = query.run(open.apply(json));
                                        while (cursor.next()) {
                                            if (values) {
                                                cursor.value();
                                            }
                                        }
                                    },
                                    () -> expression + " did not notice that the input ends early: " + json));
                }
            }
        }
    }
}
