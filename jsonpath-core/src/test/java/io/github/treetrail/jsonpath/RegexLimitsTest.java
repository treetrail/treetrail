package io.github.treetrail.jsonpath;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Valid regular expressions beyond a limit: {@code match()} and {@code search()} must not answer false for
 * them, which {@code !} would turn into true (issue #139).
 */
class RegexLimitsTest {

    /** Each expression matches "ab.cd" as a whole. */
    private static final List<Map.Entry<String, String>> TOO_LARGE = List.of(
            Map.entry(".{1,20000}", "more than 20000 automaton instructions"),
            Map.entry(".{1,9999999999}", "more than 20000 automaton instructions"),
            Map.entry("(".repeat(101) + ".*" + ")".repeat(101), "more than 100 nested groups"));

    private static final List<String> TESTS = List.of("match", "!match", "search", "!search");

    /** Every way to run a query. */
    private static final Map<String, Consumer<Run>> RUNS = Map.of(
            "query", run -> run.path().query(run.document()),
            "values", run -> run.path().values(run.document()),
            "exists", run -> run.path().exists(run.document()),
            "first", run -> run.path().first(run.document()));

    private record Run(JsonPath path, Object document) {}

    static Stream<Arguments> tooLarge() {
        return TOO_LARGE.stream()
                .flatMap(entry -> TESTS.stream().map(test -> Arguments.of(test, entry.getKey(), entry.getValue())));
    }

    @ParameterizedTest
    @MethodSource("tooLarge")
    void failToCompileInTheQuery(String test, String regexp, String limit) {
        String query = "$[?" + test + "(@, '" + regexp + "')]";

        assertThatExceptionOfType(JsonPathSyntaxException.class)
                .isThrownBy(() -> JsonPath.compile(query))
                .satisfies(e -> {
                    assertThat(e.reason()).isEqualTo("Regular expression is too large: " + limit);
                    assertThat(e.position()).isEqualTo(query.indexOf('\''));
                });
    }

    @ParameterizedTest
    @MethodSource("tooLarge")
    void stopTheRunIfTheyComeFromTheDocument(String test, String regexp, String limit) {
        JsonPath path = JsonPath.compile("$[?" + test + "(@.value, @.pattern)]");
        Object document = List.of(Map.of("value", "ab.cd", "pattern", regexp));

        RUNS.forEach((name, run) -> {
            // Twice: the second run finds the pattern in the cache.
            for (int i = 0; i < 2; i++) {
                assertThatThrownBy(() -> run.accept(new Run(path, document)))
                        .as(name)
                        .isInstanceOf(JsonPathLimitExceededException.class)
                        .hasMessage("Regular expression is too large: " + limit);
            }
        });
    }

    @Test
    void stopTheRunWithoutEvaluationLimitsToo() {
        JsonPath path = JsonPath.compile("$[?match(@.value, @.pattern)]").withLimits(EvaluationLimits.NONE);

        assertThatThrownBy(() -> path.query(List.of(Map.of("value", "a", "pattern", "a{20000}"))))
                .isInstanceOf(JsonPathLimitExceededException.class);
    }

    @Test
    void matchUpToTheLimits() {
        String nested = "(".repeat(100) + ".*" + ")".repeat(100);

        // 19,999 instructions and the final one.
        assertThat(JsonPath.compile("$[?match(@, 'a{19999}')]").values(List.of("a".repeat(19_999))))
                .hasSize(1);
        assertThat(JsonPath.compile("$[?match(@, '" + nested + "')]").values(List.of("ab.cd")))
                .hasSize(1);
        assertThat(JsonPath.compile("$[?match(@.value, @.pattern)]")
                        .values(List.of(
                                Map.of("value", "a".repeat(19_999), "pattern", "a{19999}"),
                                Map.of("value", "ab.cd", "pattern", nested))))
                .hasSize(2);
    }

    /** RFC 9535, sections 2.4.6 and 2.4.7: false for a pattern that is not an I-Regexp, however large it is. */
    @ParameterizedTest
    @ValueSource(strings = {"(", "a**", "a{3,2}", "a{9999999999,3}", "(a{1000}){1000}(", "(?:a){9999999999}"})
    void invalidExpressionsStillGiveFalse(String regexp) {
        Object document = List.of(Map.of("value", "a", "pattern", regexp));

        for (String test : List.of("match", "search")) {
            for (String argument : List.of("'" + regexp + "'", "@.pattern")) {
                String call = test + "(@.value, " + argument + ")";
                assertThat(JsonPath.compile("$[?" + call + "]").values(document))
                        .as(call)
                        .isEmpty();
                assertThat(JsonPath.compile("$[?!" + call + "]").values(document))
                        .as("!" + call)
                        .hasSize(1);
            }
        }
    }

    @Test
    void doNotMatterIfTheFunctionDoesNotNeedThem() {
        String pattern = "a{20000}";
        List<Object> document = new ArrayList<>();
        document.add(Map.of("value", 1, "pattern", pattern));
        document.add(Map.of("pattern", pattern));

        // The first argument is not a string, so the result is false whatever the pattern is.
        assertThat(JsonPath.compile("$[?match(@.value, @.pattern)]").values(document))
                .isEmpty();
        assertThat(JsonPath.compile("$[?!match(@.value, @.pattern)]").values(document))
                .hasSize(2);
    }
}
