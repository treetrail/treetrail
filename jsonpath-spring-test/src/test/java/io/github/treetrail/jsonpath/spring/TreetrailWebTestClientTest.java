package io.github.treetrail.jsonpath.spring;

import static io.github.treetrail.jsonpath.spring.TreetrailWebTestClient.jsonPath;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.web.reactive.function.server.RequestPredicates.GET;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import io.github.treetrail.jsonpath.EvaluationLimits;
import io.github.treetrail.jsonpath.JsonPath;
import io.github.treetrail.jsonpath.JsonPathLimitExceededException;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.ServerResponse;

class TreetrailWebTestClientTest {

    private final WebTestClient client = WebTestClient.bindToRouterFunction(route(
                    GET("/store"),
                    request -> ServerResponse.ok()
                            .contentType(MediaType.APPLICATION_JSON)
                            .bodyValue(TreetrailResultMatchersTest.STORE)))
            .build();

    @Test
    void checksValuesOfTheResponseBody() {
        client.get()
                .uri("/store")
                .exchange()
                .expectBody()
                .consumeWith(jsonPath("$.store.bicycle.color").value("red"))
                .consumeWith(jsonPath("$.store.book[?@.price < 10].title").values("Sayings", "Moby Dick"))
                .consumeWith(jsonPath("$.store.book[*]").hasSize(3))
                .consumeWith(jsonPath("$.store.owner").value("Zoë"))
                .consumeWith(jsonPath("$.store.book[2].isbn").exists())
                .consumeWith(jsonPath("$.store.music").doesNotExist());
    }

    @Test
    void acceptsCompiledQueries() {
        JsonPath prices = JsonPath.compile("$..price").withLimits(EvaluationLimits.DEFAULT.withMaxResultSize(4));

        client.get()
                .uri("/store")
                .exchange()
                .expectBody()
                .consumeWith(jsonPath(prices).hasSize(4))
                .consumeWith(jsonPath(JsonPath.compile("$.store.music")).doesNotExist())
                .consumeWith(jsonPath(CompiledQueries.withFunctionExtension()).values("Sayings", "Sword"));
    }

    static Stream<Arguments> checksBeyondALimit() {
        return CompiledQueries.beyondALimit().flatMap(path -> {
            JsonPathBodyChecks checks = jsonPath(path);
            return Stream.of(
                            Map.entry("value", checks.value(1)),
                            Map.entry("values", checks.values()),
                            Map.entry("exists", checks.exists()),
                            Map.entry("doesNotExist", checks.doesNotExist()),
                            Map.entry("hasSize", checks.hasSize(0)))
                    .map(check -> Arguments.of(check.getKey(), path.limits(), check.getValue()));
        });
    }

    /** The run has no result, so no check may pass, not even one that expects no node, or fail as unmet. */
    @ParameterizedTest(name = "{0} with {1}")
    @MethodSource("checksBeyondALimit")
    void exceededLimitsStopEveryCheck(
            String name, EvaluationLimits limits, Consumer<EntityExchangeResult<byte[]>> check) {
        WebTestClient.BodyContentSpec body =
                client.get().uri("/store").exchange().expectBody();

        assertThatThrownBy(() -> body.consumeWith(check)).isInstanceOf(JsonPathLimitExceededException.class);
    }

    @Test
    void explainsMismatches() {
        assertThatThrownBy(() -> client.get()
                        .uri("/store")
                        .exchange()
                        .expectBody()
                        .consumeWith(jsonPath("$.store.bicycle.price").value(400)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("JSON path \"$.store.bicycle.price\": expected one node with value 400 but found "
                        + "[399] at [$['store']['bicycle']['price']]");
    }
}
