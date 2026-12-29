package io.github.treetrail.jsonpath.spring;

import io.github.treetrail.jsonpath.EvaluationLimits;
import io.github.treetrail.jsonpath.FunctionExtension;
import io.github.treetrail.jsonpath.FunctionType;
import io.github.treetrail.jsonpath.JsonKind;
import io.github.treetrail.jsonpath.JsonPath;
import java.util.List;
import java.util.stream.Stream;

/** Compiled queries on {@link TreetrailResultMatchersTest#STORE} for the tests of both entry points. */
final class CompiledQueries {

    private CompiledQueries() {}

    /** Queries that exceed one limit each; those that would select nothing must not look like that. */
    static Stream<JsonPath> beyondALimit() {
        EvaluationLimits limits = EvaluationLimits.DEFAULT;
        return Stream.of(
                JsonPath.compile("$..missing").withLimits(limits.withMaxVisitedNodes(3)),
                JsonPath.compile("$..missing").withLimits(limits.withMaxDepth(2)),
                JsonPath.compile("$..price").withLimits(limits.withMaxResultSize(3)));
    }

    /** A query with a function extension, which selects the titles "Sayings" and "Sword". */
    static JsonPath withFunctionExtension() {
        FunctionExtension startsWith = FunctionExtension.logical(
                "starts_with",
                List.of(FunctionType.VALUE, FunctionType.VALUE),
                args -> args.value(0).kind() == JsonKind.STRING
                        && args.value(0).string().startsWith(args.value(1).string()));
        return JsonPath.compiler().withFunctions(startsWith).compile("$.store.book[?starts_with(@.title, 'S')].title");
    }
}
