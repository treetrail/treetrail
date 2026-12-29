package io.github.treetrail.jsonpath.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.treetrail.jsonpath.EvaluationLimits;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.streaming.Buffering;
import io.github.treetrail.jsonpath.streaming.TestEvents;
import io.github.treetrail.jsonpath.testkit.ComplianceCase;
import io.github.treetrail.jsonpath.testkit.JsonModelTestKit;
import org.junit.jupiter.api.Test;

/** What a query on a stream holds; the selected nodes are tested through the public API. */
class StreamingEvaluatorTest {

    @Test
    void releasesEverythingItHeld() {
        int held = 0;
        for (ComplianceCase test : JsonModelTestKit.complianceCases()) {
            if (test.invalidSelector()) {
                continue;
            }
            JsonPath path = JsonPath.compile(test.selector());
            if (Buffering.of(path) == Buffering.WHOLE_DOCUMENT) {
                continue;
            }
            for (boolean takeValues : new boolean[] {false, true}) {
                StreamingEvaluator evaluator = new StreamingEvaluator(
                        QueryAccess.query(path),
                        TestEvents.of(test.documentJson()),
                        EvaluationLimits.DEFAULT,
                        Long.MAX_VALUE);
                while (evaluator.next()) {
                    if (takeValues) {
                        evaluator.value();
                    }
                    held += evaluator.bufferedNodes() > 0 ? 1 : 0;
                }
                assertThat(evaluator.bufferedNodes()).as(test.selector()).isZero();
            }
        }
        assertThat(held).isGreaterThan(50);
    }
}
