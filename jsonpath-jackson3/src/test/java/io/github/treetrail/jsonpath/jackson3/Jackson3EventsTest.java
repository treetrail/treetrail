package io.github.treetrail.jsonpath.jackson3;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.JsonPathLimitExceededException;
import io.github.treetrail.jsonpath.streaming.NodeCursor;
import io.github.treetrail.jsonpath.streaming.StreamingQuery;
import io.github.treetrail.jsonpath.testkit.JsonEventsTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class Jackson3EventsTest {

    // Default settings on purpose: this is how most applications parse JSON.
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final JsonFactory FACTORY = new JsonFactory();

    @TestFactory
    Stream<DynamicTest> testKit() {
        return JsonEventsTestKit.streamingTests(json -> Jackson3Events.of(parser(json)), MAPPER::readTree);
    }

    private static JsonParser parser(String json) {
        return MAPPER.createParser(json);
    }

    private static List<JsonNode> values(String query, JsonParser parser) {
        NodeCursor<JsonNode> cursor = StreamingQuery.of(JsonPath.compile(query)).run(Jackson3Events.of(parser));
        List<JsonNode> values = new ArrayList<>();
        while (cursor.next()) {
            values.add(cursor.value());
        }
        return values;
    }

    @Test
    void runsOnAPartOfADocument() {
        JsonParser parser = parser("{\"skip\": [0], \"items\": [{\"id\": 1}, {\"id\": 2}], \"next\": {\"id\": 3}}");
        while (!"items".equals(parser.currentName())) {
            parser.nextToken();
        }
        assertThat(parser.currentToken()).isEqualTo(JsonToken.PROPERTY_NAME);

        assertThat(values("$[*].id", parser)).extracting(JsonNode::intValue).containsExactly(1, 2);

        assertThat(parser.currentToken()).isEqualTo(JsonToken.END_ARRAY);
        assertThat(parser.nextToken()).isEqualTo(JsonToken.PROPERTY_NAME);
        parser.nextToken();
        assertThat(values("$.id", parser)).extracting(JsonNode::intValue).containsExactly(3);
        assertThat(parser.nextToken()).isEqualTo(JsonToken.END_OBJECT);
    }

    @Test
    void runsOnOneDocumentAfterTheOther() {
        JsonParser lines = parser("{\"id\": 1}\n{\"id\": 2}\n");
        List<Integer> ids = new ArrayList<>();
        while (lines.nextToken() != null) {
            values("$.id", lines).forEach(id -> ids.add(id.intValue()));
        }

        assertThat(ids).containsExactly(1, 2);
    }

    @Test
    void readsValuesWithTheSettingsOfTheMapper() {
        JsonMapper mapper = JsonMapper.builder()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .build();

        assertThat(values("$[0]", mapper.createParser("[0.1]")).get(0).isBigDecimal())
                .isTrue();
        assertThat(values("$[0]", parser("[0.1]")).get(0).isDouble()).isTrue();
    }

    @Test
    void readsFromAParserWithoutAMapper() {
        String json = "[{\"a\": 1}, {\"a\": [2, 3]}]";

        assertThat(values("$[?@.a == 1]", FACTORY.createParser(ObjectReadContext.empty(), json)))
                .hasSize(1);
        assertThat(values("$[*].a", FACTORY.createParser(ObjectReadContext.empty(), json)))
                .hasSize(2);
    }

    @Test
    void ignoresAWrapperThatTheMapperExpects() {
        JsonMapper mapper = JsonMapper.builder()
                .enable(DeserializationFeature.UNWRAP_ROOT_VALUE)
                .build();

        assertThat(values("$.a", mapper.createParser("{\"a\": {\"b\": 1}}")))
                .containsExactly(MAPPER.readTree("{\"b\": 1}"));
    }

    @Test
    void stopsReadingAtTheLimit() {
        NodeCursor<JsonNode> cursor = StreamingQuery.of(JsonPath.compile("$[?@.a]"))
                .withMaxBufferedNodes(100)
                .run(Jackson3Events.of(parser("[{\"a\": [" + "0, ".repeat(1_000) + "0]}]")));

        assertThatThrownBy(cursor::next).isExactlyInstanceOf(JsonPathLimitExceededException.class);
    }

    @Test
    void reportsInvalidInput() {
        assertThatThrownBy(() -> values("$", parser(""))).isInstanceOf(JacksonException.class);
        assertThatThrownBy(() -> values("$.a", parser("{\"a\": nul}"))).isInstanceOf(JacksonException.class);
        assertThatThrownBy(() -> values("$.a", parser("{\"b\": [1, 2"))).isInstanceOf(JacksonException.class);
    }
}
