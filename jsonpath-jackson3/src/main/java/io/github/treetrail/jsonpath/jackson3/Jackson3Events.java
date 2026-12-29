package io.github.treetrail.jsonpath.jackson3;

import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.streaming.JsonEvents;
import io.github.treetrail.jsonpath.streaming.NodeCounter;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.UnexpectedEndOfInputException;
import tools.jackson.core.util.JsonParserDelegate;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the JSON for a {@link io.github.treetrail.jsonpath.streaming.StreamingQuery} from a Jackson 3 parser.
 *
 * <pre>{@code
 * StreamingQuery query = StreamingQuery.of(JsonPath.compile("$.orders[*].id"));
 * try (JsonParser parser = jsonMapper.createParser(file)) {
 *     NodeCursor<JsonNode> ids = query.run(Jackson3Events.of(parser));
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
 * <p>Values are read with the mapper that created the parser and its settings, or with a default one if a
 * {@code TokenStreamFactory} created it. If reading fails, the cursor throws Jackson's own exceptions
 * ({@link tools.jackson.core.JacksonException}), which are unchecked.
 *
 * <p><strong>Experimental,</strong> like the package {@link io.github.treetrail.jsonpath.streaming}.
 */
public final class Jackson3Events implements JsonEvents<JsonNode> {

    /** Values are read from the middle of a document, so more tokens follow. */
    private static final ObjectReader DEFAULT_READER =
            JsonMapper.shared().reader().without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final JsonParser parser;
    private final CountingParser counting;
    private boolean started;

    private Jackson3Events(JsonParser parser) {
        this.parser = parser;
        this.counting = new CountingParser(parser);
    }

    /** Returns the events of the value that {@code parser} is at. The caller closes the parser. */
    public static Jackson3Events of(JsonParser parser) {
        return new Jackson3Events(parser);
    }

    @Override
    public JsonModel<JsonNode> model() {
        return Jackson3Model.INSTANCE;
    }

    @Override
    public Event next() {
        JsonToken token;
        if (started) {
            token = parser.nextToken();
        } else {
            started = true;
            token = parser.currentToken();
            if (token == null || token == JsonToken.PROPERTY_NAME) {
                token = parser.nextToken();
            }
        }
        if (token == null) {
            throw new UnexpectedEndOfInputException(parser, null, "The input ended where a JSON value was expected");
        }
        return switch (token) {
            case START_OBJECT -> Event.START_OBJECT;
            case END_OBJECT -> Event.END_OBJECT;
            case START_ARRAY -> Event.START_ARRAY;
            case END_ARRAY -> Event.END_ARRAY;
            case PROPERTY_NAME -> Event.MEMBER_NAME;
            case NOT_AVAILABLE ->
                throw new IllegalStateException(
                        "The parser is non-blocking and has no input: feed it the whole value first");
            default -> Event.SCALAR;
        };
    }

    @Override
    public String memberName() {
        return parser.currentName();
    }

    @Override
    public JsonNode readValue(NodeCounter counter) {
        counter.count();
        counting.counter = counter;
        // The context of a mapper reads one value and does not look at what follows.
        return parser.objectReadContext() instanceof DeserializationContext context
                ? context.readTree(counting)
                : DEFAULT_READER.readTree(counting);
    }

    @Override
    public void skipValue() {
        parser.skipChildren();
    }

    /** Counts the values that a tree is built from. Not the first one, which has been read already. */
    private static final class CountingParser extends JsonParserDelegate {

        private NodeCounter counter = () -> {};

        CountingParser(JsonParser parser) {
            super(parser);
        }

        @Override
        public @Nullable JsonToken nextToken() {
            JsonToken token = delegate.nextToken();
            if (token != null && (token.isStructStart() || token.isScalarValue())) {
                counter.count();
            }
            return token;
        }
    }
}
