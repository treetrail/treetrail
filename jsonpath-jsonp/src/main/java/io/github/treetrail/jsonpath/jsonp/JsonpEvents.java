package io.github.treetrail.jsonpath.jsonp;

import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.streaming.JsonEvents;
import io.github.treetrail.jsonpath.streaming.NodeCounter;
import jakarta.json.Json;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonBuilderFactory;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonParser;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Reads the JSON for a {@link io.github.treetrail.jsonpath.streaming.StreamingQuery} from a Jakarta JSON-P parser, of any
 * implementation.
 *
 * <pre>{@code
 * StreamingQuery query = StreamingQuery.of(JsonPath.compile("$.orders[*].id"));
 * try (JsonParser parser = Json.createParser(Files.newBufferedReader(file))) {
 *     NodeCursor<JsonValue> ids = query.run(JsonpEvents.of(parser));
 *     while (ids.next()) {
 *         System.out.println(ids.path() + ": " + ids.value());
 *     }
 * }
 * }</pre>
 *
 * <p>The query runs on the value that the parser reads next, which can be a part of a document. When the cursor has found
 * all nodes, the parser is at the last event of that value.
 *
 * <p>If reading fails, the cursor throws the exceptions of the JSON-P implementation, such as
 * {@link jakarta.json.stream.JsonParsingException}, which are unchecked.
 *
 * <p><strong>Experimental,</strong> like the package {@link io.github.treetrail.jsonpath.streaming}.
 */
public final class JsonpEvents implements JsonEvents<JsonValue> {

    private final JsonParser parser;
    /** What the parser read last; not every implementation can tell. */
    private JsonParser.@Nullable Event last;

    private @Nullable JsonBuilderFactory builders;

    private JsonpEvents(JsonParser parser) {
        this.parser = parser;
    }

    /** Returns the events of the value that {@code parser} reads next. The caller closes the parser. */
    public static JsonpEvents of(JsonParser parser) {
        return new JsonpEvents(Objects.requireNonNull(parser, "parser"));
    }

    @Override
    public JsonModel<JsonValue> model() {
        return JsonpModel.INSTANCE;
    }

    @Override
    public Event next() {
        return switch (advance()) {
            case START_OBJECT -> Event.START_OBJECT;
            case END_OBJECT -> Event.END_OBJECT;
            case START_ARRAY -> Event.START_ARRAY;
            case END_ARRAY -> Event.END_ARRAY;
            case KEY_NAME -> Event.MEMBER_NAME;
            default -> Event.SCALAR;
        };
    }

    private JsonParser.Event advance() {
        JsonParser.Event event = parser.next();
        last = event;
        return event;
    }

    @Override
    public String memberName() {
        return parser.getString();
    }

    /** An object or array being built, with its name in the object around it. */
    private record Open(
            @Nullable JsonObjectBuilder object,
            @Nullable JsonArrayBuilder array,
            @Nullable String name) {

        void add(@Nullable String member, JsonValue value) {
            if (object != null) {
                object.add(Objects.requireNonNull(member), value);
            } else {
                Objects.requireNonNull(array).add(value);
            }
        }

        JsonValue build() {
            return object != null
                    ? object.build()
                    : Objects.requireNonNull(array).build();
        }
    }

    @Override
    public JsonValue readValue(NodeCounter counter) {
        if (builders == null) {
            builders = Json.createBuilderFactory(Map.of());
        }
        // No recursion, so that deep values cannot overflow the stack; JsonParser.getValue() could not count.
        ArrayDeque<Open> open = new ArrayDeque<>();
        String name = null;
        JsonParser.Event event = Objects.requireNonNull(last, "Nothing was read");
        while (true) {
            JsonValue value = null;
            switch (event) {
                case START_OBJECT -> {
                    counter.count();
                    open.push(new Open(builders.createObjectBuilder(), null, name));
                }
                case START_ARRAY -> {
                    counter.count();
                    open.push(new Open(null, builders.createArrayBuilder(), name));
                }
                case KEY_NAME -> name = parser.getString();
                case END_OBJECT, END_ARRAY -> {
                    Open ended = open.pop();
                    value = ended.build();
                    name = ended.name();
                }
                default -> {
                    counter.count();
                    value = parser.getValue();
                }
            }
            if (value != null) {
                Open around = open.peek();
                if (around == null) {
                    return value;
                }
                around.add(name, value);
            }
            event = advance();
        }
    }

    @Override
    public void skipValue() {
        // Not with skipObject() and skipArray(): in Parsson up to 1.1.9 they do not return if the input ends early.
        if (last != JsonParser.Event.START_OBJECT && last != JsonParser.Event.START_ARRAY) {
            return;
        }
        for (int depth = 1; depth > 0; ) {
            switch (advance()) {
                case START_OBJECT, START_ARRAY -> depth++;
                case END_OBJECT, END_ARRAY -> depth--;
                default -> {
                    // inside the value
                }
            }
        }
    }
}
