package io.github.treetrail.jsonpath.jackson2;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.io.JsonEOFException;
import com.fasterxml.jackson.core.util.JsonParserDelegate;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.streaming.JsonEvents;
import io.github.treetrail.jsonpath.streaming.NodeCounter;
import java.io.IOException;
import org.jspecify.annotations.Nullable;

/**
 * Reads the JSON for a {@link io.github.treetrail.jsonpath.streaming.StreamingQuery} from a Jackson 2 parser.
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
 * <p>The query runs on the value at the parser's current token: its first token, or the name of the member that has it. A
 * parser that has not read anything yet is moved to the first token. So a query can also run on a part of a document, and
 * on one document after the other. When the cursor has found all nodes, the parser is at the last token of the value.
 *
 * <p>Values are read with the {@link ObjectMapper} that created the parser and its settings, or with a default one if a
 * {@code JsonFactory} created it.
 *
 * <p><strong>Experimental,</strong> like the package {@link io.github.treetrail.jsonpath.streaming}.
 */
public final class Jackson2Events implements JsonEvents<JsonNode> {

    private static final ObjectReader DEFAULT_READER = singleValues(new ObjectMapper().reader());

    private final JsonParser parser;
    private final ObjectReader reader;
    private final CountingParser counting;
    private boolean started;

    private Jackson2Events(JsonParser parser) {
        this.parser = parser;
        this.reader = parser.getCodec() instanceof ObjectMapper mapper ? singleValues(mapper.reader()) : DEFAULT_READER;
        this.counting = new CountingParser(parser);
    }

    /** Returns the events of the value that {@code parser} is at. The caller closes the parser. */
    public static Jackson2Events of(JsonParser parser) {
        return new Jackson2Events(parser);
    }

    /** Values are read from the middle of a document, so more tokens follow, and there is no root to unwrap. */
    private static ObjectReader singleValues(ObjectReader reader) {
        return reader.without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.UNWRAP_ROOT_VALUE);
    }

    @Override
    public JsonModel<JsonNode> model() {
        return Jackson2Model.INSTANCE;
    }

    @Override
    public Event next() throws IOException {
        JsonToken token;
        if (started) {
            token = parser.nextToken();
        } else {
            started = true;
            token = parser.currentToken();
            if (token == null || token == JsonToken.FIELD_NAME) {
                token = parser.nextToken();
            }
        }
        if (token == null) {
            throw new JsonEOFException(parser, null, "The input ended where a JSON value was expected");
        }
        return switch (token) {
            case START_OBJECT -> Event.START_OBJECT;
            case END_OBJECT -> Event.END_OBJECT;
            case START_ARRAY -> Event.START_ARRAY;
            case END_ARRAY -> Event.END_ARRAY;
            case FIELD_NAME -> Event.MEMBER_NAME;
            case NOT_AVAILABLE ->
                throw new IllegalStateException(
                        "The parser is non-blocking and has no input: feed it the whole value first");
            default -> Event.SCALAR;
        };
    }

    @Override
    public String memberName() throws IOException {
        return parser.currentName();
    }

    @Override
    public JsonNode readValue(NodeCounter counter) throws IOException {
        counter.count();
        counting.counter = counter;
        return reader.readTree(counting);
    }

    @Override
    public void skipValue() throws IOException {
        parser.skipChildren();
    }

    /** Counts the values that a tree is built from. Not the first one, which has been read already. */
    private static final class CountingParser extends JsonParserDelegate {

        private NodeCounter counter = () -> {};

        CountingParser(JsonParser parser) {
            super(parser);
        }

        @Override
        public @Nullable JsonToken nextToken() throws IOException {
            JsonToken token = delegate.nextToken();
            if (token != null && (token.isStructStart() || token.isScalarValue())) {
                counter.count();
            }
            return token;
        }
    }
}
