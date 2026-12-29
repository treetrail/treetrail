package io.github.treetrail.jsonpath.streaming;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import io.github.treetrail.jsonpath.JavaObjectModel;
import io.github.treetrail.jsonpath.JsonModel;
import java.io.EOFException;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads plain Java objects from a Jackson parser, and counts what the query asks for. */
public final class TestEvents implements JsonEvents<Object> {

    private static final JsonFactory FACTORY = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(Integer.MAX_VALUE)
                    .build())
            .build();

    private final JsonParser parser;
    int nextCalls;
    int skipCalls;
    int readCalls;

    TestEvents(Reader json) {
        try {
            this.parser = FACTORY.createParser(json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static TestEvents of(String json) {
        return new TestEvents(new StringReader(json));
    }

    /** The position behind the token read last. */
    long offset() {
        return parser.currentLocation().getCharOffset();
    }

    @Override
    public JsonModel<Object> model() {
        return JavaObjectModel.INSTANCE;
    }

    @Override
    public Event next() throws IOException {
        nextCalls++;
        JsonToken token = parser.nextToken();
        if (token == null) {
            throw new EOFException();
        }
        return switch (token) {
            case START_OBJECT -> Event.START_OBJECT;
            case END_OBJECT -> Event.END_OBJECT;
            case START_ARRAY -> Event.START_ARRAY;
            case END_ARRAY -> Event.END_ARRAY;
            case FIELD_NAME -> Event.MEMBER_NAME;
            default -> Event.SCALAR;
        };
    }

    @Override
    public String memberName() throws IOException {
        return parser.currentName();
    }

    @Override
    public Object readValue(NodeCounter counter) throws IOException {
        readCalls++;
        return read(counter);
    }

    private Object read(NodeCounter counter) throws IOException {
        counter.count();
        switch (parser.currentToken()) {
            case START_OBJECT -> {
                Map<String, Object> object = new LinkedHashMap<>();
                while (parser.nextToken() != JsonToken.END_OBJECT) {
                    String name = parser.currentName();
                    parser.nextToken();
                    object.put(name, read(counter));
                }
                return object;
            }
            case START_ARRAY -> {
                List<Object> array = new ArrayList<>();
                while (parser.nextToken() != JsonToken.END_ARRAY) {
                    array.add(read(counter));
                }
                return array;
            }
            case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> {
                // Like the documents that tests compare with; Jackson rejects some exponents.
                return JavaObjectModel.parse(parser.getText());
            }
            case VALUE_TRUE, VALUE_FALSE -> {
                return parser.getBooleanValue();
            }
            case VALUE_NULL -> {
                return null;
            }
            default -> {
                return parser.getText();
            }
        }
    }

    @Override
    public void skipValue() throws IOException {
        skipCalls++;
        parser.skipChildren();
    }
}
