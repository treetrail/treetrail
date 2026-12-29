package io.github.treetrail.jsonpath.benchmarks;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.jackson2.Jackson2Events;
import io.github.treetrail.jsonpath.jackson2.Jackson2Model;
import io.github.treetrail.jsonpath.streaming.NodeCursor;
import io.github.treetrail.jsonpath.streaming.StreamingQuery;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * From JSON text to the selected values: a query on a stream, and the same query after loading the document as a tree.
 * Unlike in the other benchmarks, reading the text is included. The document is the bookstore with 92,000 books, about
 * 10 MB, read with Jackson 2.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
public class StreamingBenchmark {

    @Param({"definite", "wildcard", "filter", "descendant"})
    public String query;

    @Param({"92000"})
    public int books;

    private final ObjectMapper mapper = new ObjectMapper();
    private byte[] json = {};
    private JsonPath path = JsonPath.compile("$");
    private StreamingQuery streaming = StreamingQuery.of(path);

    @Setup
    public void setup() {
        json = Documents.json(books).getBytes(StandardCharsets.UTF_8);
        path = JsonPath.compile(Queries.rfc9535(query));
        streaming = StreamingQuery.of(path);
    }

    @Benchmark
    public List<JsonNode> stream() throws IOException {
        List<JsonNode> values = new ArrayList<>();
        try (JsonParser parser = mapper.createParser(json)) {
            NodeCursor<JsonNode> cursor = streaming.run(Jackson2Events.of(parser));
            while (cursor.next()) {
                values.add(cursor.value());
            }
        }
        return values;
    }

    @Benchmark
    public List<JsonNode> tree() throws IOException {
        return path.values(mapper.readTree(json), Jackson2Model.INSTANCE);
    }
}
