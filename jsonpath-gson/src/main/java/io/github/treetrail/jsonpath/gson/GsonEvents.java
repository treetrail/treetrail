package io.github.treetrail.jsonpath.gson;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.ToNumberPolicy;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.streaming.JsonEvents;
import io.github.treetrail.jsonpath.streaming.NodeCounter;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Reads the JSON for a {@link io.github.treetrail.jsonpath.streaming.StreamingQuery} from a Gson reader.
 *
 * <pre>{@code
 * StreamingQuery query = StreamingQuery.of(JsonPath.compile("$.orders[*].id"));
 * try (JsonReader reader = new JsonReader(Files.newBufferedReader(file))) {
 *     NodeCursor<JsonElement> ids = query.run(GsonEvents.of(reader));
 *     while (ids.next()) {
 *         System.out.println(ids.path() + ": " + ids.value());
 *     }
 * }
 * }</pre>
 *
 * <p>The query runs on the value that the reader reads next, which can be a part of a document. When the cursor has found
 * all nodes, the reader is behind that value.
 *
 * <p>Values are like those of {@link com.google.gson.JsonParser}. What the reader accepts as JSON is up to its
 * {@linkplain JsonReader#setStrictness strictness}.
 *
 * <p><strong>Experimental,</strong> like the package {@link io.github.treetrail.jsonpath.streaming}.
 */
public final class GsonEvents implements JsonEvents<JsonElement> {

    private final JsonReader reader;
    /** The first token of the value whose event was returned last, while the reader is still before it. */
    private @Nullable JsonToken pending;

    private @Nullable String name;

    private GsonEvents(JsonReader reader) {
        this.reader = reader;
    }

    /** Returns the events of the value that {@code reader} reads next. The caller closes the reader. */
    public static GsonEvents of(JsonReader reader) {
        return new GsonEvents(Objects.requireNonNull(reader, "reader"));
    }

    @Override
    public JsonModel<JsonElement> model() {
        return GsonModel.INSTANCE;
    }

    @Override
    public Event next() throws IOException {
        if (pending == JsonToken.BEGIN_OBJECT) {
            reader.beginObject();
        } else if (pending == JsonToken.BEGIN_ARRAY) {
            reader.beginArray();
        } else if (pending != null) {
            reader.skipValue();
        }
        pending = null;
        JsonToken token = reader.peek();
        switch (token) {
            case NAME -> {
                name = reader.nextName();
                return Event.MEMBER_NAME;
            }
            case END_OBJECT -> {
                reader.endObject();
                return Event.END_OBJECT;
            }
            case END_ARRAY -> {
                reader.endArray();
                return Event.END_ARRAY;
            }
            case END_DOCUMENT -> throw new EOFException("The input ended where a JSON value was expected");
            default -> {
                pending = token;
                return switch (token) {
                    case BEGIN_OBJECT -> Event.START_OBJECT;
                    case BEGIN_ARRAY -> Event.START_ARRAY;
                    default -> Event.SCALAR;
                };
            }
        }
    }

    @Override
    public String memberName() {
        return Objects.requireNonNull(name, "No member name was read");
    }

    @Override
    public JsonElement readValue(NodeCounter counter) throws IOException {
        JsonElement current = begin(takePending(), counter);
        // The objects and arrays around the current one; no recursion, so that deep values cannot overflow the stack.
        ArrayDeque<JsonElement> outer = new ArrayDeque<>();
        while (true) {
            if (current instanceof JsonObject || current instanceof JsonArray) {
                if (reader.hasNext()) {
                    JsonElement value;
                    if (current instanceof JsonObject object) {
                        String member = reader.nextName();
                        value = begin(reader.peek(), counter);
                        object.add(member, value);
                    } else {
                        value = begin(reader.peek(), counter);
                        ((JsonArray) current).add(value);
                    }
                    outer.push(current);
                    current = value;
                    continue;
                }
                if (current instanceof JsonObject) {
                    reader.endObject();
                } else {
                    reader.endArray();
                }
            }
            if (outer.isEmpty()) {
                return current;
            }
            current = outer.pop();
        }
    }

    /** Reads a scalar, or the start of an object or array. */
    private JsonElement begin(JsonToken token, NodeCounter counter) throws IOException {
        counter.count();
        return switch (token) {
            case BEGIN_OBJECT -> {
                reader.beginObject();
                yield new JsonObject();
            }
            case BEGIN_ARRAY -> {
                reader.beginArray();
                yield new JsonArray();
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            case NUMBER -> new JsonPrimitive(ToNumberPolicy.LAZILY_PARSED_NUMBER.readNumber(reader));
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> {
                reader.nextNull();
                yield JsonNull.INSTANCE;
            }
            default -> throw new IllegalStateException("Not the start of a value: " + token);
        };
    }

    @Override
    public void skipValue() throws IOException {
        takePending();
        reader.skipValue();
    }

    private JsonToken takePending() {
        JsonToken token = pending;
        if (token == null) {
            throw new IllegalStateException("The last event did not begin a value");
        }
        pending = null;
        return token;
    }
}
