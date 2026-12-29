package io.github.treetrail.jsonpath.spring;

import io.github.treetrail.jsonpath.JsonPath;

/**
 * JSONPath (RFC 9535) matchers for Spring MockMvc, the counterpart of
 * {@code MockMvcResultMatchers.jsonPath(...)}, which uses Jayway JsonPath.
 *
 * <pre>{@code
 * import static io.github.treetrail.jsonpath.spring.TreetrailResultMatchers.jsonPath;
 *
 * mockMvc.perform(get("/store"))
 *         .andExpect(jsonPath("$.store.bicycle.color").value("red"))
 *         .andExpect(jsonPath("$.store.book[?@.price < 10].title").values("Sayings of the Century", "Moby Dick"))
 *         .andExpect(jsonPath("$.store.music").doesNotExist());
 * }</pre>
 *
 * <p>Unlike Jayway, a query always selects a list of nodes, so {@code value(...)} means "exactly one node
 * with this value" and {@code values(...)} "exactly these values in this order". The response body is
 * read as UTF-8 and parsed with {@link io.github.treetrail.jsonpath.JavaObjectModel#parse(String)}.
 *
 * <p>A query runs within {@linkplain io.github.treetrail.jsonpath.EvaluationLimits limits}. A run that exceeds
 * one throws a {@link io.github.treetrail.jsonpath.JsonPathLimitExceededException}, whatever the check expects,
 * and not an {@link AssertionError}: the check was not completed, so it neither passed nor failed.
 */
public final class TreetrailResultMatchers {

    private TreetrailResultMatchers() {}

    /**
     * Returns matchers for the nodes the expression selects in the response body.
     *
     * @throws io.github.treetrail.jsonpath.JsonPathSyntaxException if {@code expression} is not a valid
     *         RFC 9535 query
     */
    public static JsonPathResultMatchers jsonPath(String expression) {
        return jsonPath(JsonPath.compile(expression));
    }

    /**
     * Returns matchers for the nodes a compiled query selects in the response body: for a query with its own
     * {@linkplain JsonPath#withLimits limits} or with function extensions.
     */
    public static JsonPathResultMatchers jsonPath(JsonPath path) {
        return new JsonPathResultMatchers(new JsonPathExpectation(path));
    }
}
