package io.github.treetrail.jsonpath.gson;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.streaming.NodeCursor;
import io.github.treetrail.jsonpath.streaming.StreamingQuery;
import io.github.treetrail.jsonpath.testkit.JsonEventsTestKit;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

class GsonEventsTest {

    @TestFactory
    Stream<DynamicTest> testKit() {
        return JsonEventsTestKit.streamingTests(json -> GsonEvents.of(reader(json)), JsonParser::parseString);
    }

    private static JsonReader reader(String json) {
        return new JsonReader(new StringReader(json));
    }

    private static List<JsonElement> values(String query, JsonReader reader) {
        NodeCursor<JsonElement> cursor =
                StreamingQuery.of(JsonPath.compile(query)).run(GsonEvents.of(reader));
        List<JsonElement> values = new ArrayList<>();
        while (cursor.next()) {
            values.add(cursor.value());
        }
        return values;
    }

    @Test
    void runsOnAPartOfADocument() throws IOException {
        JsonReader reader = reader("{\"items\": [{\"id\": 1}, {\"id\": 2}], \"id\": 3, \"next\": 4}");
        reader.beginObject();
        assertThat(reader.nextName()).isEqualTo("items");

        assertThat(values("$[*].id", reader)).extracting(JsonElement::getAsInt).containsExactly(1, 2);

        assertThat(reader.nextName()).isEqualTo("id");
        // A single scalar is read as well, whether its value is asked for or not.
        NodeCursor<JsonElement> cursor =
                StreamingQuery.of(JsonPath.compile("$")).run(GsonEvents.of(reader));
        assertThat(cursor.next()).isTrue();
        assertThat(cursor.next()).isFalse();
        assertThat(reader.nextName()).isEqualTo("next");
        assertThat(values("$", reader)).extracting(JsonElement::getAsInt).containsExactly(4);
        assertThat(reader.peek()).isEqualTo(JsonToken.END_OBJECT);
    }

    @Test
    void readsTheValuesOfJsonParser() {
        String json = "{\"a\": [1, 1.0, 1e400, 12345678901234567890, \"x\", true, null, {\"b\": []}]}";

        assertThat(values("$", reader(json))).containsExactly(JsonParser.parseString(json));
    }

    @Test
    void readsDeepValuesWithoutRecursion() {
        int depth = 100_000;
        JsonReader reader = reader("[".repeat(depth) + "]".repeat(depth));
        reader.setNestingLimit(depth);

        assertThat(values("$", reader)).hasSize(1);
    }

    @Test
    void leavesTheSyntaxToTheReader() {
        JsonReader lenient = reader("{a: 1}");
        lenient.setStrictness(Strictness.LENIENT);

        assertThat(values("$.a", lenient)).hasSize(1);
        assertThatThrownBy(() -> values("$.a", reader("{a: 1}"))).isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> values("$", reader(""))).isInstanceOf(UncheckedIOException.class);
    }

    @Test
    void readsAValueOnlyOnce() throws IOException {
        GsonEvents events = GsonEvents.of(reader("[1]"));
        assertThatIllegalStateException().isThrownBy(events::skipValue);
        events.next();
        events.skipValue();
        assertThatIllegalStateException().isThrownBy(() -> events.readValue(() -> {}));
    }
}
