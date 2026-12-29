package io.github.treetrail.jsonpath.nativecheck;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import io.github.treetrail.jsonpath.JavaObjectModel;
import io.github.treetrail.jsonpath.gson.GsonEvents;
import io.github.treetrail.jsonpath.gson.GsonModel;
import io.github.treetrail.jsonpath.jackson2.Jackson2Events;
import io.github.treetrail.jsonpath.jackson2.Jackson2Model;
import io.github.treetrail.jsonpath.jackson3.Jackson3Events;
import io.github.treetrail.jsonpath.jackson3.Jackson3Model;
import io.github.treetrail.jsonpath.jsonp.JsonpEvents;
import io.github.treetrail.jsonpath.jsonp.JsonpModel;
import io.github.treetrail.jsonpath.testkit.JsonEventsTestKit;
import io.github.treetrail.jsonpath.testkit.JsonModelTestKit;
import jakarta.json.Json;
import jakarta.json.JsonValue;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;

/**
 * Runs the Compliance Test Suite and the contract tests of the test kit with every model and every reader, as a
 * program, so that it can be compiled to a native image. Exits with 1 if a test fails or too few ran.
 */
public final class NativeCheck {

    private static final com.fasterxml.jackson.databind.ObjectMapper JACKSON2 =
            new com.fasterxml.jackson.databind.ObjectMapper();
    private static final tools.jackson.databind.json.JsonMapper JACKSON3 =
            tools.jackson.databind.json.JsonMapper.shared();

    private NativeCheck() {}

    /** Runs the checks. */
    public static void main(String[] args) {
        Map<String, List<DynamicTest>> suites = new LinkedHashMap<>();
        suites.put(
                "Java objects",
                all(List.of(
                        JsonModelTestKit.complianceTests(JavaObjectModel.INSTANCE, JavaObjectModel::parse),
                        JsonModelTestKit.contractTests(JavaObjectModel.INSTANCE, JavaObjectModel::parse))));
        suites.put(
                "Jackson 2",
                all(List.of(
                        JsonModelTestKit.complianceTests(Jackson2Model.INSTANCE, NativeCheck::jackson2),
                        JsonModelTestKit.contractTests(Jackson2Model.INSTANCE, NativeCheck::jackson2),
                        JsonEventsTestKit.streamingTests(NativeCheck::jackson2Events, NativeCheck::jackson2))));
        suites.put(
                "Jackson 3",
                all(List.of(
                        JsonModelTestKit.complianceTests(Jackson3Model.INSTANCE, JACKSON3::readTree),
                        JsonModelTestKit.contractTests(Jackson3Model.INSTANCE, JACKSON3::readTree),
                        JsonEventsTestKit.streamingTests(
                                json -> Jackson3Events.of(JACKSON3.createParser(json)), JACKSON3::readTree))));
        suites.put(
                "Gson",
                all(List.of(
                        JsonModelTestKit.complianceTests(GsonModel.INSTANCE, JsonParser::parseString),
                        JsonModelTestKit.contractTests(GsonModel.INSTANCE, JsonParser::parseString),
                        JsonEventsTestKit.streamingTests(
                                json -> GsonEvents.of(new JsonReader(new StringReader(json))),
                                JsonParser::parseString))));
        suites.put(
                "JSON-P",
                all(List.of(
                        JsonModelTestKit.complianceTests(JsonpModel.INSTANCE, NativeCheck::jsonp),
                        JsonModelTestKit.contractTests(JsonpModel.INSTANCE, NativeCheck::jsonp),
                        JsonEventsTestKit.streamingTests(
                                json -> JsonpEvents.of(Json.createParser(new StringReader(json))),
                                NativeCheck::jsonp))));

        boolean passed = true;
        for (Map.Entry<String, List<DynamicTest>> suite : suites.entrySet()) {
            int failed = 0;
            for (DynamicTest test : suite.getValue()) {
                if (!passes(test)) {
                    failed++;
                }
            }
            int run = suite.getValue().size();
            System.out.println(suite.getKey() + ": " + run + " tests, " + failed + " failed");
            // An empty suite would pass without having checked anything.
            passed &= failed == 0 && run > 700;
        }
        String vm = System.getProperty("org.graalvm.nativeimage.imagecode") != null ? "native image" : "JVM";
        System.out.println((passed ? "Passed" : "Failed") + " on: " + vm);
        System.exit(passed ? 0 : 1);
    }

    private static List<DynamicTest> all(List<Stream<DynamicTest>> tests) {
        return tests.stream().flatMap(test -> test).toList();
    }

    private static boolean passes(DynamicTest test) {
        try {
            test.getExecutable().execute();
            return true;
        } catch (Throwable e) {
            System.out.println("FAILED " + test.getDisplayName() + ": " + e);
            return false;
        }
    }

    private static com.fasterxml.jackson.databind.JsonNode jackson2(String json) {
        try {
            return JACKSON2.readTree(json);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Jackson2Events jackson2Events(String json) {
        try {
            return Jackson2Events.of(JACKSON2.createParser(json));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonValue jsonp(String json) {
        try (jakarta.json.JsonReader reader = Json.createReader(new StringReader(json))) {
            return reader.readValue();
        }
    }
}
