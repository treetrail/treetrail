package io.github.treetrail.jsonpath.jsonp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.streaming.NodeCursor;
import io.github.treetrail.jsonpath.streaming.StreamingQuery;
import io.github.treetrail.jsonpath.testkit.JsonEventsTestKit;
import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.json.JsonNumber;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParser.Event;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

class JsonpEventsTest {

    @TestFactory
    Stream<DynamicTest> testKit() {
        return JsonEventsTestKit.streamingTests(json -> JsonpEvents.of(parser(json)), JsonpEventsTest::parse);
    }

    private static JsonParser parser(String json) {
        return Json.createParser(new StringReader(json));
    }

    private static JsonValue parse(String json) {
        try (JsonReader reader = Json.createReader(new StringReader(json))) {
            return reader.readValue();
        }
    }

    private static List<JsonValue> values(String query, JsonParser parser) {
        NodeCursor<JsonValue> cursor =
                StreamingQuery.of(JsonPath.compile(query)).run(JsonpEvents.of(parser));
        List<JsonValue> values = new ArrayList<>();
        while (cursor.next()) {
            values.add(cursor.value());
        }
        return values;
    }

    @Test
    void runsOnAPartOfADocument() {
        JsonParser parser = parser("{\"items\": [{\"id\": 1}, {\"id\": 2}], \"next\": {\"id\": 3}}");
        parser.next();
        assertThat(parser.next()).isEqualTo(Event.KEY_NAME);

        assertThat(values("$[*].id", parser))
                .extracting(value -> ((JsonNumber) value).intValue())
                .containsExactly(1, 2);

        assertThat(parser.next()).isEqualTo(Event.KEY_NAME);
        assertThat(parser.getString()).isEqualTo("next");
        assertThat(values("$.id", parser)).hasSize(1);
        assertThat(parser.next()).isEqualTo(Event.END_OBJECT);
    }

    @Test
    void readsFromAParserOverATree() {
        String json = "[{\"a\": 1}, {\"a\": {\"a\": [2, null]}}]";
        JsonParser parser =
                Json.createParserFactory(Map.of()).createParser(parse(json).asJsonArray());

        assertThat(values("$..a", parser)).containsExactly(parse("1"), parse("{\"a\": [2, null]}"), parse("[2, null]"));
    }

    @Test
    void reportsInvalidInput() {
        assertThatThrownBy(() -> values("$.a", parser("{\"a\": nul}"))).isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> values("$.a", parser("{\"b\": [1, 2"))).isInstanceOf(RuntimeException.class);
    }
}
