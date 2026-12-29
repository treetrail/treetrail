package io.github.treetrail.jsonpath.jackson2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.JsonPathLimitExceededException;
import io.github.treetrail.jsonpath.streaming.NodeCursor;
import io.github.treetrail.jsonpath.streaming.StreamingQuery;
import io.github.treetrail.jsonpath.testkit.JsonEventsTestKit;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

class Jackson2EventsTest {

    // Default settings on purpose: this is how most applications parse JSON.
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonFactory FACTORY = new JsonFactory();

    @TestFactory
    Stream<DynamicTest> testKit() {
        return JsonEventsTestKit.streamingTests(json -> Jackson2Events.of(parser(json)), json -> {
            try {
                return MAPPER.readTree(json);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private static JsonParser parser(String json) {
        try {
            return MAPPER.createParser(json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<JsonNode> values(String query, JsonParser parser) {
        NodeCursor<JsonNode> cursor = StreamingQuery.of(JsonPath.compile(query)).run(Jackson2Events.of(parser));
        List<JsonNode> values = new ArrayList<>();
        while (cursor.next()) {
            values.add(cursor.value());
        }
        return values;
    }

    @Test
    void runsOnAPartOfADocument() throws IOException {
        JsonParser parser = parser("{\"skip\": [0], \"items\": [{\"id\": 1}, {\"id\": 2}], \"next\": {\"id\": 3}}");
        while (!"items".equals(parser.currentName())) {
            parser.nextToken();
        }
        assertThat(parser.currentToken()).isEqualTo(JsonToken.FIELD_NAME);

        assertThat(values("$[*].id", parser)).extracting(JsonNode::intValue).containsExactly(1, 2);

        assertThat(parser.currentToken()).isEqualTo(JsonToken.END_ARRAY);
        assertThat(parser.nextToken()).isEqualTo(JsonToken.FIELD_NAME);
        parser.nextToken();
        assertThat(values("$.id", parser)).extracting(JsonNode::intValue).containsExactly(3);
        assertThat(parser.nextToken()).isEqualTo(JsonToken.END_OBJECT);
    }

    @Test
    void runsOnOneDocumentAfterTheOther() throws IOException {
        JsonParser lines = parser("{\"id\": 1}\n{\"id\": 2}\n");
        List<Integer> ids = new ArrayList<>();
        while (lines.nextToken() != null) {
            values("$.id", lines).forEach(id -> ids.add(id.intValue()));
        }

        assertThat(ids).containsExactly(1, 2);
    }

    @Test
    void readsValuesWithTheSettingsOfTheMapper() throws IOException {
        ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

        assertThat(values("$[0]", mapper.createParser("[0.1]")).get(0).isBigDecimal())
                .isTrue();
        assertThat(values("$[0]", parser("[0.1]")).get(0).isDouble()).isTrue();
    }

    @Test
    void readsFromAParserWithoutAMapper() throws IOException {
        String json = "[{\"a\": 1}, {\"a\": [2, 3]}]";

        assertThat(values("$[?@.a == 1]", FACTORY.createParser(json))).hasSize(1);
        assertThat(values("$[*].a", FACTORY.createParser(json))).hasSize(2);
    }

    @Test
    void ignoresAWrapperThatTheMapperExpects() throws IOException {
        ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.UNWRAP_ROOT_VALUE);

        assertThat(values("$.a", mapper.createParser("{\"a\": {\"b\": 1}}")))
                .containsExactly(MAPPER.readTree("{\"b\": 1}"));
    }

    @Test
    void stopsReadingAtTheLimit() {
        NodeCursor<JsonNode> cursor = StreamingQuery.of(JsonPath.compile("$[?@.a]"))
                .withMaxBufferedNodes(100)
                .run(Jackson2Events.of(parser("[{\"a\": [" + "0, ".repeat(1_000) + "0]}]")));

        assertThatThrownBy(cursor::next).isExactlyInstanceOf(JsonPathLimitExceededException.class);
    }

    @Test
    void rejectsANonBlockingParserWithoutInput() throws IOException {
        JsonParser parser = FACTORY.createNonBlockingByteArrayParser();

        assertThatIllegalStateException().isThrownBy(() -> values("$", parser)).withMessageContaining("non-blocking");
    }

    @Test
    void reportsInvalidInput() {
        assertThatThrownBy(() -> values("$", parser(""))).isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> values("$.a", parser("{\"a\": nul}"))).isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> values("$.a", parser("{\"b\": [1, 2"))).isInstanceOf(UncheckedIOException.class);
    }
}
