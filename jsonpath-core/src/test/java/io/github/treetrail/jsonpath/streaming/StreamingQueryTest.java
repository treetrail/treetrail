package io.github.treetrail.jsonpath.streaming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.treetrail.jsonpath.EvaluationLimits;
import io.github.treetrail.jsonpath.JavaObjectModel;
import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.JsonPathEvaluationException;
import io.github.treetrail.jsonpath.JsonPathLimitExceededException;
import io.github.treetrail.jsonpath.testkit.JsonEventsTestKit;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

class StreamingQueryTest {

    private static final EvaluationLimits DEFAULT = EvaluationLimits.DEFAULT;

    @TestFactory
    Stream<DynamicTest> testKit() {
        return JsonEventsTestKit.streamingTests(TestEvents::of, JavaObjectModel::parse);
    }

    private static NodeCursor<Object> run(String query, String json) {
        return StreamingQuery.of(JsonPath.compile(query)).run(TestEvents.of(json.replace('\'', '"')));
    }

    private static List<String> paths(NodeCursor<?> cursor) {
        List<String> paths = new ArrayList<>();
        while (cursor.next()) {
            paths.add(cursor.path());
        }
        return paths;
    }

    /** Goes through all nodes without keeping them. */
    private static int drain(NodeCursor<?> cursor) {
        int count = 0;
        while (cursor.next()) {
            count++;
        }
        return count;
    }

    private static void check(String query, String json) {
        JsonEventsTestKit.assertSelectsLikeQuery(
                JsonPath.compile(query), json.replace('\'', '"'), TestEvents::of, JavaObjectModel::parse);
    }

    private static String nestedArrays(int depth) {
        return "[".repeat(depth) + "]".repeat(depth);
    }

    // ---- which queries run ----

    @Test
    void classifiesQueries() {
        for (String query : List.of(
                "$",
                "$.a",
                "$.store.book[*].title",
                "$..id",
                "$..*",
                "$['a','b']",
                "$[0,0]",
                "$[1:5:2]",
                "$[::-1]",
                "$[5:1:-1]",
                "$[::0]",
                "$..[0]",
                "$.a..b[1:]")) {
            assertThat(Buffering.of(JsonPath.compile(query))).as(query).isEqualTo(Buffering.NONE);
        }
        for (String query : List.of(
                "$[?@.a]",
                "$..[?@.price < 10]",
                "$[-1]",
                "$[-3:]",
                "$[:-1]",
                "$[5:1:-2]",
                "$[0::-2]",
                "$[-1:-4:-2]",
                "$[?@[?@]]",
                "$[?length(@) > 1]",
                "$[?match(@.a, 'x.*')]",
                "$[?@[::-2]]")) {
            assertThat(Buffering.of(JsonPath.compile(query))).as(query).isEqualTo(Buffering.BOUNDED);
        }
        for (String query : List.of(
                "$[?@.price < $.limit]",
                "$[?$]",
                "$[?@[?$.x]]",
                "$[?count($..a) > 1]",
                "$[?!(@.a == $.b)]",
                "$[?@.a && (@.b || $.c)]",
                "$[?1 == $.a]",
                "$[::-2]",
                "$[-1::-2]",
                "$[:0:-3]",
                "$[-2:1:-2]",
                "$.a[1][::-2].b")) {
            JsonPath path = JsonPath.compile(query);
            assertThat(Buffering.of(path)).as(query).isEqualTo(Buffering.WHOLE_DOCUMENT);
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> StreamingQuery.of(path))
                    .withMessageContaining(path.toString());
        }
    }

    @Test
    void hasValueSemantics() {
        JsonPath path = JsonPath.compile("$[-1]");
        StreamingQuery query = StreamingQuery.of(path);

        assertThat(query.path()).isSameAs(path);
        assertThat(query.buffering()).isEqualTo(Buffering.BOUNDED);
        assertThat(query).hasToString(path.toString());
        assertThat(query)
                .isEqualTo(StreamingQuery.of(JsonPath.compile("$[-1]")))
                .hasSameHashCodeAs(StreamingQuery.of(path));
        assertThat(query.withMaxBufferedNodes(7).maxBufferedNodes()).isEqualTo(7);
        assertThat(query).isNotEqualTo(query.withMaxBufferedNodes(7)).isNotEqualTo(path);
        assertThat(query).isNotEqualTo(StreamingQuery.of(JsonPath.compile("$[-2]")));
        assertThatIllegalArgumentException().isThrownBy(() -> query.withMaxBufferedNodes(-1));
    }

    // ---- what is found ----

    @Test
    void findsNodesInDocumentOrder() {
        assertThat(paths(run("$..b", "{'a': {'b': 1}, 'b': 2}"))).containsExactly("$['a']['b']", "$['b']");
        assertThat(paths(run("$['b','a']", "{'a': 1, 'b': 2}"))).containsExactly("$['a']", "$['b']");
        assertThat(paths(run("$..[1]", "[[7, 8], 9]"))).containsExactly("$[0][1]", "$[1]");
        assertThat(paths(run("$[2,0,2]", "[1, 2, 3]"))).containsExactly("$[0]", "$[2]", "$[2]");
    }

    /** Every index and slice with small numbers, on arrays of every small length, alone and in combinations. */
    @Test
    void agreesWithQueryForAllSmallIndicesAndSlices() {
        List<String> selectors = new ArrayList<>();
        for (int i = -4; i <= 4; i++) {
            selectors.add("" + i);
        }
        String[] bounds = {"", "-4", "-2", "-1", "0", "1", "3"};
        for (String start : bounds) {
            for (String end : bounds) {
                for (String step : new String[] {"", "-3", "-2", "-1", "0", "2"}) {
                    selectors.add(start + ":" + end + ":" + step);
                }
            }
        }
        int checked = 0;
        for (int length = 0; length <= 7; length++) {
            StringBuilder json = new StringBuilder("[");
            for (int i = 0; i < length; i++) {
                json.append(i == 0 ? "" : ",")
                        .append("[")
                        .append(i)
                        .append(",{\"a\":[")
                        .append(i)
                        .append("]}]");
            }
            json.append(']');
            for (String selector : selectors) {
                for (String query :
                        List.of("$[" + selector + "]", "$[" + selector + ",-2,0]", "$..[" + selector + "]..[-1]")) {
                    if (Buffering.of(JsonPath.compile(query)) != Buffering.WHOLE_DOCUMENT) {
                        check(query, json.toString());
                        checked++;
                    }
                }
            }
        }
        assertThat(checked).isGreaterThan(5_000);
    }

    @Test
    void combinesFiltersWithOtherSegments() {
        check(
                "$.store.book[?@.price < 10].title",
                "{'store': {'book': [{'title': 'A', 'price': 8.95}, {'title': 'B', 'price': 12.99},"
                        + " {'price': 8.99, 'title': 'C'}]}}");
        check("$..[?@.x]..y", "{'a': {'x': 1, 'b': {'y': 2, 'x': 0, 'c': {'y': 3}}}}");
        check("$[?@.a == @.b]", "[{'a': [1, {'c': 1.0}], 'b': [1.0, {'c': 1}]}, {'a': 1}]");
        check("$..[?@.x, -1]..[?@ > 1, 0]", "[{'x': [1, 2, [3, 4]]}, [{'x': 5}, [6, 7]], 8]");
    }

    /** Many undecided routes to one node, more than are searched one by one, and several that are the same. */
    @Test
    void countsRoutesThatMeetAgain() {
        for (int depth : new int[] {4, 9, 13}) {
            String json = "[0,".repeat(depth) + "1" + "]".repeat(depth);
            for (String query :
                    List.of("$..[-1]..[*,*]", "$..[-1,-1]..[1,1]", "$..[-1]..[-1,1,*]", "$..[-2,-1]..[-1,*,0]")) {
                check(query, json);
            }
        }
    }

    @Test
    void findsEveryMemberOfTheSameName() {
        String json = "{'a': 1, 'b': 2, 'a': {'a': 3}}";

        assertThat(paths(run("$.a", json))).containsExactly("$['a']", "$['a']");
        assertThat(paths(run("$..a", json))).containsExactly("$['a']", "$['a']", "$['a']['a']");
    }

    @Test
    void returnsMatchesInsideATakenValueFromThatValue() {
        NodeCursor<Object> cursor = run("$..a", "{'a': {'a': {'a': 1}}, 'b': 2}");

        assertThat(cursor.next()).isTrue();
        Map<?, ?> outer = (Map<?, ?>) cursor.value();
        assertThat(cursor.next()).isTrue();
        assertThat(cursor.path()).isEqualTo("$['a']['a']");
        assertThat(cursor.value()).isSameAs(outer.get("a"));
        assertThat(cursor.next()).isTrue();
        assertThat(cursor.value()).isEqualTo(1);
        assertThat(cursor.next()).isFalse();
    }

    @Test
    void returnsNullForJsonNull() {
        NodeCursor<Object> cursor = run("$.a", "{'a': null}");

        assertThat(cursor.next()).isTrue();
        assertThat(cursor.value()).isNull();
        assertThat(cursor.next()).isFalse();
    }

    // ---- how it reads ----

    @Test
    void skipsWhatTheQueryCannotSelect() {
        TestEvents events =
                TestEvents.of("{\"x\": {\"deep\": [[[1, 2, 3]], {\"y\": [4, 5]}]}, \"a\": 1, \"z\": [6, 7]}");
        NodeCursor<Object> cursor = StreamingQuery.of(JsonPath.compile("$.a")).run(events);

        assertThat(events.nextCalls).as("nothing is read before next()").isZero();
        assertThat(paths(cursor)).containsExactly("$['a']");
        // { "x" { (skipped) "a" 1 (skipped) "z" [ (skipped) }
        assertThat(events.nextCalls).isEqualTo(8);
        assertThat(events.skipCalls).isEqualTo(3);
        assertThat(events.readCalls).isZero();
    }

    @Test
    void stopsReadingAtTheEndOfTheValue() {
        TestEvents events = TestEvents.of("[1] [2, 3]");
        StreamingQuery query = StreamingQuery.of(JsonPath.compile("$[*]"));

        assertThat(paths(query.run(events))).hasSize(1);
        assertThat(paths(query.run(events))).hasSize(2);
    }

    @Test
    void reportsHeldMatchesAsSoonAsTheyAreDecided() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < 10_000; i++) {
            json.append(i == 0 ? "" : ",")
                    .append("{\"a\": [")
                    .append(i)
                    .append(", ")
                    .append(i)
                    .append("]}");
        }
        json.append(']');
        for (String query : List.of("$[*].a[-1]", "$[?@.a[0] == 0].a", "$[*][?@[0] == 0]", "$[:-1]", "$[*].a[1::-2]")) {
            TestEvents events = TestEvents.of(json.toString());
            NodeCursor<Object> cursor =
                    StreamingQuery.of(JsonPath.compile(query)).run(events);

            assertThat(cursor.next()).as(query).isTrue();
            assertThat(events.offset()).as(query).isLessThan(100);
        }
    }

    /** A million elements, written while they are read: the query never holds more than one element, or three. */
    @Test
    void holdsOnlyWhatItNeeds() {
        int elements = 1_000_000;
        for (String expression : List.of("$[*].id", "$[?@.id == 7].id", "$[-2].id")) {
            // Each element has 4 nodes; [-2] needs the last three.
            StreamingQuery query = StreamingQuery.of(JsonPath.compile(expression))
                    .withMaxBufferedNodes(expression.contains("-2") ? 6 : 4);
            NodeCursor<Object> cursor =
                    query.run(new TestEvents(new RepeatingReader("{\"id\": 7, \"x\": [1]}", elements)));
            assertThat(drain(cursor)).as(expression).isEqualTo(expression.contains("-2") ? 1 : elements);
        }
    }

    /** An array of the same element many times. */
    private static final class RepeatingReader extends Reader {

        private final String element;
        private int left;
        private String chunk = "[";
        private int position;

        RepeatingReader(String element, int times) {
            this.element = element;
            this.left = times;
        }

        @Override
        public int read(char[] buffer, int offset, int length) {
            if (position == chunk.length()) {
                if (left < 0) {
                    return -1;
                }
                chunk = left == 0 ? "]" : element + (left == 1 ? "" : ",");
                position = 0;
                left--;
            }
            int n = Math.min(length, chunk.length() - position);
            chunk.getChars(position, position + n, buffer, offset);
            position += n;
            return n;
        }

        @Override
        public void close() {}
    }

    // ---- limits ----

    private static NodeCursor<Object> run(String query, EvaluationLimits limits, String json) {
        return StreamingQuery.of(JsonPath.compile(query).withLimits(limits)).run(TestEvents.of(json));
    }

    @Test
    void limitsHeldNodes() {
        StreamingQuery query = StreamingQuery.of(JsonPath.compile("$[?@.a]")).withMaxBufferedNodes(3);

        assertThat(paths(query.run(TestEvents.of("[{\"a\": 1}, {\"a\": 1, \"b\": 2}, {\"a\": 1}]"))))
                .hasSize(3);
        assertThatThrownBy(() -> paths(query.run(TestEvents.of("[{\"a\": 1}, {\"a\": [1, 2]}]"))))
                .isExactlyInstanceOf(JsonPathLimitExceededException.class)
                .hasMessage("Query has to hold more than 3 nodes, the limit");
        // What the caller asks for does not count.
        NodeCursor<Object> cursor =
                StreamingQuery.of(JsonPath.compile("$")).withMaxBufferedNodes(0).run(TestEvents.of("[1, 2, 3]"));
        assertThat(cursor.next()).isTrue();
        assertThat((List<?>) cursor.value()).hasSize(3);
    }

    @Test
    void limitsVisitedNodes() {
        String json = "[" + "0,".repeat(99) + "0]";

        assertThatThrownBy(() -> paths(run("$[*]", DEFAULT.withMaxVisitedNodes(50), json)))
                .isExactlyInstanceOf(JsonPathLimitExceededException.class)
                .hasMessage("Query visited more than 50 nodes");
        // Every node is reached by a number of routes that grows polynomially with its depth.
        assertThatThrownBy(() -> drain(run("$..*..*..*..*..*..*..*..*", DEFAULT, nestedArrays(500))))
                .isExactlyInstanceOf(JsonPathLimitExceededException.class);
    }

    @Test
    void countsTheWorkForUndecidedRoutes() {
        // Undecided indices give a node a number of items that grows with the square of its depth. If the work for
        // them did not count as visits, these documents of 2 KB would take hours with fewer than 1,000,000 visits.
        for (String query : List.of("$..[-1]..[-5]..[-3]..a.a", "$..[-5]..[-5]..a.a")) {
            assertTimeoutPreemptively(
                    Duration.ofSeconds(30),
                    () -> assertThatThrownBy(
                                    () -> drain(run(query, DEFAULT.withMaxVisitedNodes(1_000_000), nestedArrays(999))))
                            .isExactlyInstanceOf(JsonPathLimitExceededException.class)
                            .hasMessage("Query visited more than 1000000 nodes"),
                    query);
            check(query, nestedArrays(30));
        }
    }

    @Test
    void limitsResults() {
        NodeCursor<Object> cursor = run("$[0,0,1]", DEFAULT.withMaxResultSize(2), "[1, 2]");

        assertThat(cursor.next()).isTrue();
        assertThat(cursor.next()).isTrue();
        assertThatThrownBy(cursor::next)
                .isExactlyInstanceOf(JsonPathLimitExceededException.class)
                .hasMessage("Query selected more than 2 nodes, the limit");
    }

    @Test
    void limitsTheDepthOfReachedNodes() {
        EvaluationLimits limits = DEFAULT.withMaxDepth(10);

        assertThat(paths(run("$.a", limits, nestedArrays(50)))).isEmpty();
        assertThatThrownBy(() -> paths(run("$..x", limits, nestedArrays(50))))
                .isExactlyInstanceOf(JsonPathLimitExceededException.class);
        assertThatThrownBy(() -> paths(run("$..[?@.x]", limits, nestedArrays(50))))
                .isExactlyInstanceOf(JsonPathLimitExceededException.class);
        // The same documents pass and fail as for query().
        for (int max = 0; max <= 4; max++) {
            for (int depth = 1; depth <= 6; depth++) {
                String arrays = nestedArrays(depth);
                String objects = "{\"a\": ".repeat(depth) + "1" + "}".repeat(depth);
                for (String query : List.of(
                        "$..*",
                        "$..[0]",
                        "$[*][*][*]",
                        "$[0][0][0]",
                        "$[0:][0][*]",
                        "$[?@[0]]",
                        "$[?@[*]][0]",
                        "$..[?@[0]]",
                        "$.a.a.a",
                        "$[?@.a]..a",
                        "$[?@.a].a[*]")) {
                    JsonPath path = JsonPath.compile(query).withLimits(DEFAULT.withMaxDepth(max));
                    for (String json : List.of(arrays, objects)) {
                        boolean treeFails = fails(() -> path.query(JavaObjectModel.parse(json)));
                        assertThat(fails(() -> paths(StreamingQuery.of(path).run(TestEvents.of(json)))))
                                .as(query + " on " + json + " with limit " + max)
                                .isEqualTo(treeFails);
                    }
                }
            }
        }
    }

    private static boolean fails(Runnable run) {
        try {
            run.run();
            return false;
        } catch (JsonPathLimitExceededException e) {
            return true;
        }
    }

    @Test
    void handlesDeepDocumentsWithoutRecursion() {
        int depth = 50_000;
        NodeCursor<Object> cursor = run("$..[0]", DEFAULT.withMaxDepth(depth + 1), nestedArrays(depth));
        assertThat(drain(cursor)).isEqualTo(depth - 1);
    }

    @Test
    void stopsWhenTheThreadIsInterrupted() {
        String json = "[" + "0,".repeat(200_000) + "0]";
        NodeCursor<Object> cursor = run("$.x[*]", "{'x': " + json + "}");
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> paths(cursor)).isInstanceOf(JsonPathEvaluationException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    // ---- wrong use and failures ----

    @Test
    void needsACurrentNode() {
        NodeCursor<Object> cursor = run("$[0]", "[1]");

        assertThatIllegalStateException().isThrownBy(cursor::path);
        assertThatIllegalStateException().isThrownBy(cursor::value);
        assertThatIllegalStateException().isThrownBy(cursor::normalizedPath);
        assertThat(cursor.next()).isTrue();
        assertThat(cursor.value()).isEqualTo(1);
        assertThat(cursor.next()).isFalse();
        assertThatIllegalStateException().isThrownBy(cursor::path);
        assertThat(cursor.next()).isFalse();
    }

    @Test
    void staysFailedAfterAFailure() {
        NodeCursor<Object> cursor = run("$[*]", "[1, 2");

        assertThat(cursor.next()).isTrue();
        assertThat(cursor.next()).isTrue();
        assertThatThrownBy(cursor::next)
                .isExactlyInstanceOf(UncheckedIOException.class)
                .hasCauseInstanceOf(IOException.class);
        assertThatIllegalStateException().isThrownBy(cursor::next).withMessage("The query failed before");

        NodeCursor<Object> value = run("$[0]", "[[1, 2");
        assertThat(value.next()).isTrue();
        assertThatThrownBy(value::value).isExactlyInstanceOf(UncheckedIOException.class);
        assertThatIllegalStateException().isThrownBy(value::value);
        assertThatIllegalStateException().isThrownBy(value::next);
    }

    @Test
    void rejectsAReaderThatIsNotBeforeAValue() {
        TestEvents events = TestEvents.of("{\"a\": 1}");
        NodeCursor<Object> cursor = StreamingQuery.of(JsonPath.compile("$")).run(new Forwarding(events) {
            @Override
            public Event next() throws IOException {
                events.next();
                return events.next();
            }
        });

        assertThatIllegalStateException().isThrownBy(cursor::next).withMessageContaining("MEMBER_NAME");
    }

    @Test
    void namesThePlaceWhereTheModelFails() {
        JsonEvents<Object> events = new Forwarding(TestEvents.of("[1, {\"a\": 2}]")) {
            @Override
            public Object readValue(NodeCounter counter) throws IOException {
                Object value = super.readValue(counter);
                return value instanceof Map<?, ?> ? Map.of("a", new Object()) : value;
            }
        };
        NodeCursor<Object> cursor =
                StreamingQuery.of(JsonPath.compile("$[?@ == 1 || @.a].a.b")).run(events);

        assertThatThrownBy(cursor::next)
                .isExactlyInstanceOf(JsonPathEvaluationException.class)
                .hasMessageContaining("$[1]['a']")
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    private static class Forwarding implements JsonEvents<Object> {

        private final JsonEvents<Object> events;

        Forwarding(JsonEvents<Object> events) {
            this.events = events;
        }

        @Override
        public JsonModel<Object> model() {
            return events.model();
        }

        @Override
        public Event next() throws IOException {
            return events.next();
        }

        @Override
        public String memberName() throws IOException {
            return events.memberName();
        }

        @Override
        public Object readValue(NodeCounter counter) throws IOException {
            return events.readValue(counter);
        }

        @Override
        public void skipValue() throws IOException {
            events.skipValue();
        }
    }
}
