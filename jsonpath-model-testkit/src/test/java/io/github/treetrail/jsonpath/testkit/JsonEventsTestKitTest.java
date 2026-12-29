package io.github.treetrail.jsonpath.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.treetrail.jsonpath.InvalidJsonException;
import io.github.treetrail.jsonpath.JavaObjectModel;
import io.github.treetrail.jsonpath.JsonModel;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.streaming.JsonEvents;
import io.github.treetrail.jsonpath.streaming.NodeCounter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

class JsonEventsTestKitTest {

    @TestFactory
    Stream<DynamicTest> aCorrectReaderPassesEverything() {
        return tests(TreeEvents::new);
    }

    @Test
    void runsEveryQueryOfTheSuiteThatCanRunOnAStream() {
        assertThat(tests(TreeEvents::new)).hasSizeGreaterThan(450);
    }

    @Test
    void reportsAReaderThatDoesNotCount() {
        assertThat(failures(json -> new TreeEvents(json) {
                    @Override
                    public @Nullable Object readValue(NodeCounter counter) {
                        return super.readValue(() -> {});
                    }
                }))
                .containsExactly("counting nodes");
    }

    @Test
    void reportsAReaderThatDoesNotSkip() {
        assertThat(failures(json -> new TreeEvents(json) {
                    @Override
                    public void skipValue() {}
                }))
                .contains("skipping a value")
                .hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void reportsAReaderThatReadsOtherValues() {
        assertThat(failures(json -> new TreeEvents(json) {
                    @Override
                    public @Nullable Object readValue(NodeCounter counter) {
                        Object value = super.readValue(counter);
                        return Boolean.TRUE.equals(value) ? "true" : value;
                    }
                }))
                .contains("reading a value")
                .hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void reportsAReaderThatConfusesNames() {
        assertThat(failures(json -> new TreeEvents(json) {
                    @Override
                    public String memberName() {
                        return super.memberName().toUpperCase(java.util.Locale.ROOT);
                    }
                }))
                .contains("events", "skipping a value")
                .hasSizeGreaterThan(50);
    }

    @Test
    void reportsAReaderThatHidesThatTheInputEndsEarly() {
        assertThat(failures(json -> {
                    try {
                        return new TreeEvents(json);
                    } catch (InvalidJsonException e) {
                        return new TreeEvents("null");
                    }
                }))
                .containsExactly("input that ends early");
    }

    @Test
    void reportsADifferenceBetweenStreamAndTree() {
        List<String> failures = failures(List.of(DynamicTest.dynamicTest(
                        "other document",
                        () -> JsonEventsTestKit.assertSelectsLikeQuery(
                                JsonPath.compile("$[*]"),
                                "[1, 2]",
                                json -> new TreeEvents("[1, 2, 3]"),
                                JavaObjectModel::parse)))
                .stream());

        assertThat(failures).containsExactly("other document");
    }

    private static Stream<DynamicTest> tests(Function<String, TreeEvents> open) {
        return JsonEventsTestKit.streamingTests(open, JavaObjectModel::parse);
    }

    private static List<String> failures(Function<String, TreeEvents> open) {
        return failures(tests(open));
    }

    /** The names of the tests that fail. */
    private static List<String> failures(Stream<DynamicTest> tests) {
        List<String> failed = new ArrayList<>();
        tests.forEach(test -> {
            try {
                test.getExecutable().execute();
            } catch (Throwable e) {
                failed.add(test.getDisplayName());
            }
        });
        return failed;
    }

    /** Events of a tree that has been read before: what a reader has to do, in its simplest form. */
    private static class TreeEvents implements JsonEvents<@Nullable Object> {

        /** An event with its value, or with the member name; {@code end} is the index of the last event of the value. */
        private record Step(Event event, @Nullable Object value, int end) {}

        private final List<Step> steps = new ArrayList<>();
        private int at = -1;

        TreeEvents(String json) {
            add(JavaObjectModel.parse(json));
        }

        private void add(@Nullable Object value) {
            int start = steps.size();
            if (value instanceof Map<?, ?> object) {
                steps.add(new Step(Event.START_OBJECT, value, 0));
                object.forEach((name, member) -> {
                    steps.add(new Step(Event.MEMBER_NAME, name, 0));
                    add(member);
                });
                steps.add(new Step(Event.END_OBJECT, null, 0));
            } else if (value instanceof List<?> array) {
                steps.add(new Step(Event.START_ARRAY, value, 0));
                array.forEach(this::add);
                steps.add(new Step(Event.END_ARRAY, null, 0));
            } else {
                steps.add(new Step(Event.SCALAR, value, 0));
            }
            steps.set(start, new Step(steps.get(start).event(), value, steps.size() - 1));
        }

        @Override
        public JsonModel<@Nullable Object> model() {
            return JavaObjectModel.INSTANCE;
        }

        @Override
        public Event next() {
            return steps.get(++at).event();
        }

        @Override
        public String memberName() {
            return String.valueOf(steps.get(at).value());
        }

        @Override
        public @Nullable Object readValue(NodeCounter counter) {
            Step step = steps.get(at);
            for (; at <= step.end(); at++) {
                Event event = steps.get(at).event();
                if (event == Event.START_OBJECT || event == Event.START_ARRAY || event == Event.SCALAR) {
                    counter.count();
                }
            }
            at = step.end();
            return step.value();
        }

        @Override
        public void skipValue() {
            at = steps.get(at).end();
        }
    }
}
