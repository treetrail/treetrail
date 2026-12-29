package io.github.treetrail.jsonpath;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.treetrail.jsonpath.streaming.Buffering;
import io.github.treetrail.jsonpath.streaming.TestEvents;
import io.github.treetrail.jsonpath.testkit.JsonEventsTestKit;
import org.junit.jupiter.api.Test;

/** Random queries on random documents select the same on a stream as on a tree. */
class StreamingRandomTest {

    @Test
    void agreesWithQuery() {
        int bounded = 0;
        int none = 0;
        for (long seed = 0; seed < 3_000; seed++) {
            RandomQueries random = new RandomQueries(seed);
            String json = TestJson.write(random.document());
            for (int i = 0; i < 10; i++) {
                JsonPath path;
                try {
                    path = JsonPath.compile(random.query());
                } catch (JsonPathSyntaxException e) {
                    continue; // damaged on purpose
                }
                Buffering buffering = Buffering.of(path);
                if (buffering == Buffering.WHOLE_DOCUMENT) {
                    continue;
                }
                JsonEventsTestKit.assertSelectsLikeQuery(path, json, TestEvents::of, JavaObjectModel::parse);
                if (buffering == Buffering.NONE) {
                    none++;
                } else {
                    bounded++;
                }
            }
        }
        assertThat(none).isGreaterThan(2_000);
        assertThat(bounded).isGreaterThan(2_000);
    }
}
