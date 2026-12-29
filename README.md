# Treetrail

JSONPath queries for Java that return the same results as other standard implementations, in any
language: Treetrail implements [RFC 9535](https://www.rfc-editor.org/rfc/rfc9535), the IETF standard
for JSONPath.

- **One kind of result:** every query returns a list of nodes, whether it selects one value or many,
  and every node carries its normalized path, for example `$['store']['book'][0]`. There is no
  configuration that changes what a query returns.
- **Works on the JSON tree you already have:** Jackson 2 and 3, Gson, JSON-P or plain Java objects,
  without conversion. The core needs nothing but the JDK and the JSpecify annotations (one small jar);
  other object models plug in through the small `JsonModel` interface.
- **Works on documents too large to load:** a streaming query reads the JSON as it goes and holds only what
  the query needs; see [Large documents as a stream](#large-documents-as-a-stream) (experimental).
- **Safe with untrusted queries:** regular expressions in `match()` and `search()` follow
  [I-Regexp (RFC 9485)](https://www.rfc-editor.org/rfc/rfc9485) and run on an automaton without
  backtracking, in time linear in the input: `(a*)*b` on 100,000 characters finishes in milliseconds.
  Every run has a budget of visited nodes and a depth limit; see
  [Queries from untrusted sources](#queries-from-untrusted-sources).
- **A way off Jayway JsonPath:** a comparison module reports every expression whose result would
  change, and an OpenRewrite recipe finds every expression in a code base; see
  [Coming from Jayway JsonPath](#coming-from-jayway-jsonpath).
- **Standard-conformant:** passes all 753 cases of the
  [JSONPath Compliance Test Suite](https://github.com/jsonpath-standard/jsonpath-compliance-test-suite)
  (commit `9c3681e`, 2026-12-09) on Java 17, 21 and 25; a single failing case fails the build.
  [docs/conformance.md](docs/conformance.md) lists deviations, decisions and limits.
- **Fast:** faster than Jayway JsonPath in every query benchmark: 1.5× to 4.6× on plain Java objects,
  2.0× to 4.2× on Jackson trees; see [docs/benchmarks.md](docs/benchmarks.md).
- **Java 17+**, a named JPMS module (`io.github.treetrail.jsonpath`), with [JSpecify](https://jspecify.dev)
  nullness annotations, so Kotlin sees which values can be `null`.

## Installation

Treetrail is on Maven Central. From 1.0.0 on, its API is stable and follows
[semantic versioning](https://semver.org): no 1.x release breaks code written against an earlier one.
[docs/support.md](docs/support.md#versioning) says what counts as API.

```kotlin
dependencies {
    implementation("io.github.treetrail:jsonpath-core:1.1.0")
    // or an adapter, which brings jsonpath-core along:
    implementation("io.github.treetrail:jsonpath-jackson2:1.1.0")
}
```

```xml
<dependency>
    <groupId>io.github.treetrail</groupId>
    <artifactId>jsonpath-core</artifactId>
    <version>1.1.0</version>
</dependency>
```

Modules: `jsonpath-core`, `jsonpath-jackson2`, `jsonpath-jackson3`, `jsonpath-gson`, `jsonpath-jsonp`,
`jsonpath-assertj`, `jsonpath-spring-test`, `jsonpath-migration`, `jsonpath-rewrite`, `jsonpath-model-testkit`,
`jsonpath-jayway-functions`, `openapi-overlay` and `openapi-overlay-jackson3` ([OpenAPI Overlays](#openapi-overlays)).
Every release is signed, ships a CycloneDX SBOM per module and has a build provenance attestation; see
[docs/releasing.md](docs/releasing.md#what-a-release-contains). Changes are listed in
[CHANGELOG.md](CHANGELOG.md).

## Usage

```java
JsonPath path = JsonPath.compile("$.store.book[?@.price < 10].title");

NodeList<Object> nodes = path.query(document);
nodes.values(); // ["Sayings of the Century", "Moby Dick"]
nodes.paths();  // ["$['store']['book'][0]['title']", "$['store']['book'][2]['title']"]
```

Each node's location is also available as a `NormalizedPath` with typed steps, and as a JSON Pointer
(RFC 6901) for libraries that address nodes that way:

```java
NormalizedPath location = nodes.get(0).normalizedPath();
location.steps();          // [Name[name=store], Name[name=book], Index[index=0], Name[name=title]]
location.toJsonPointer();  // "/store/book/0/title"
NormalizedPath.parse("$['store']['book'][0]['title']").equals(location); // true
```

`query(Object)` works on plain Java objects: `Map` for objects, `List` for arrays, `String`,
`Number`, `Boolean` and `null`. That is what most JSON libraries produce when asked for untyped
output, for example Jackson's `objectMapper.readValue(json, Object.class)`.

To ask only whether a query selects anything, or for the first node, use `exists` and `first`. They stop
at the first node instead of selecting all of them:

```java
JsonPath.compile("$..[?@.status == 'failed']").exists(document); // true or false
JsonPath.compile("$.store.book[*]").first(document);              // Optional<Node<Object>>
```

When only the values are needed, `values` returns them without computing the locations at all. It selects the
same values as `query(document).values()` but allocates nothing per visited node, which makes wildcards and
descendant segments faster ([benchmarks](docs/benchmarks.md#values-only)):

```java
List<Object> titles = JsonPath.compile("$.store.book[*].title").values(document);
```

A failure at a node, such as a value the model rejects, is reported with the node's path as by `query`: the query
then runs once more with locations to find it.

JSON text needs no JSON library: `queryJson` parses it with a small, strict parser built into the core
(`JavaObjectModel.parse`), which keeps exact numbers and rejects duplicate member names.

```java
List<Object> titles = JsonPath.compile("$.store.book[*].title").queryJson(responseBody).values();
```

### Jackson, Gson and other JSON libraries

Adapters let you query a library's own tree directly, without converting it. The query returns
the original nodes, so you can keep working with them.

| Module | Tree type | Model |
| --- | --- | --- |
| `jsonpath-jackson2` | `com.fasterxml.jackson.databind.JsonNode` | `Jackson2Model.INSTANCE` |
| `jsonpath-jackson3` | `tools.jackson.databind.JsonNode` | `Jackson3Model.INSTANCE` |
| `jsonpath-gson` | `com.google.gson.JsonElement` | `GsonModel.INSTANCE` |
| `jsonpath-jsonp` | `jakarta.json.JsonValue` (any JSON-P implementation) | `JsonpModel.INSTANCE` |

```java
JsonNode document = objectMapper.readTree(json);
NodeList<JsonNode> books = JsonPath.compile("$.store.book[?@.price < 10]")
        .query(document, Jackson2Model.INSTANCE);
```

Each adapter passes the full Compliance Test Suite with documents parsed by its own library at
default settings. For other object models, implement the ten abstract methods of `JsonModel<N>` and
call `query(document, model)`; override its default methods, such as `members()`, where your library
can answer faster.

`jsonpath-model-testkit` checks such a model: it runs all cases of the Compliance Test Suite through it,
with documents parsed by your library, and tests each method of `JsonModel`, for example the difference
between a missing member and a member that is JSON `null`. Add it as a test dependency:

```java
class MyModelTest {
    @TestFactory
    Stream<DynamicTest> complianceSuite() {
        return JsonModelTestKit.complianceTests(MyModel.INSTANCE, MyLibrary::parse);
    }

    @TestFactory
    Stream<DynamicTest> contract() {
        return JsonModelTestKit.contractTests(MyModel.INSTANCE, MyLibrary::parse);
    }
}
```

The built-in adapters run these tests too.

The core and the adapters work in a GraalVM native image without any configuration
([docs/support.md](docs/support.md#graalvm-native-image)).

Compiled queries are immutable and thread-safe. Compile once, reuse often.
Invalid queries throw a `JsonPathSyntaxException` with the position of the problem and an excerpt of
the expression. If the document contains a value the model rejects, the query throws a
`JsonPathEvaluationException` with the normalized path of the node and the original exception as cause.

### Large documents as a stream

A `StreamingQuery` runs while a parser reads the document, so the document never has to fit in memory. It finds the
nodes one after the other:

```java
StreamingQuery query = StreamingQuery.of(JsonPath.compile("$.orders[*].id"));
try (JsonParser parser = objectMapper.createParser(file)) {
    NodeCursor<JsonNode> ids = query.run(Jackson2Events.of(parser));
    while (ids.next()) {
        System.out.println(ids.path() + ": " + ids.value()); // $['orders'][0]['id']: 17
    }
}
```

**This API is experimental:** it is not in a release yet, and may change in a minor version after that.

- **Events from your library's parser:** `Jackson2Events`, `Jackson3Events`, `GsonEvents` and `JsonpEvents` read from
  the parser you hand over, also from the middle of a document, and return values as the library's own nodes. For
  another library, implement `JsonEvents`; `JsonEventsTestKit` in `jsonpath-model-testkit` checks it.
- **Document order:** the cursor finds the nodes that `query` selects, in the order in which they are in the document.
  For names in brackets (`$['b','a']`), several selectors, `..` and negative steps, RFC 9535 has another order.
- **What a query holds** depends on its syntax; `Buffering.of(path)` tells:

  | | Holds | Examples |
  | --- | --- | --- |
  | `NONE` | nothing | `$.orders[*].id`, `$..id`, `$[0:10]` |
  | `BOUNDED` | each value a filter tests, one at a time, and the last elements for indices from the end | `$.orders[?@.total > 100]`, `$[-1]` |
  | `WHOLE_DOCUMENT` | possibly everything, so `StreamingQuery.of` rejects it | `$.items[?@.price < $.limit]`, `$[::-2]` |

  A run stops with a `JsonPathLimitExceededException` instead of holding more than `withMaxBufferedNodes(...)`
  allows. `$..[?@.id]` tests every value in the document, the largest too: `$.orders[?@.id]` holds less.
- **Several gigabytes:** the limits below apply here too. A run on a document with tens of millions of values can reach
  the default for visited nodes; raise it with `JsonPath.withLimits`.

### Queries from untrusted sources

A query needs time and memory roughly in proportion to the nodes it visits, so every run counts
them: each node a selector produces, each node a descendant segment walks through and each node a
filter tests. Absolute queries inside filters, such as `$.limit` in `$.items[?@.price < $.limit]`,
are evaluated once per run, so nesting them does not multiply the work.

By default a run may visit 100,000,000 nodes, which took 1.8 seconds on the benchmark machine, and
walk or compare at most 1,000 levels deep, which also stops plain Java maps that contain themselves.
For queries from untrusted sources, set limits that fit your documents:

```java
JsonPath path = JsonPath.compile(untrustedExpression)
        .withLimits(EvaluationLimits.DEFAULT.withMaxVisitedNodes(1_000_000).withMaxResultSize(10_000));
```

A run that exceeds a limit throws a `JsonPathLimitExceededException`. A run on an interrupted thread
stops with a `JsonPathEvaluationException` and leaves the interrupt status set, so `Future.cancel(true)`
can bound a query by time. Compiling is bounded as well: filters nest at most 64 levels deep, and
regular expressions are limited in size; a query beyond that fails with a `JsonPathSyntaxException`.
Regular expressions may also come from the document, as in `match(@.value, @.pattern)`; one that is too
large stops the run with a `JsonPathLimitExceededException`. Each such call in a query keeps its own bounded
cache of compiled expressions, so documents read by one query cannot displace another query's, and the
automata of all expressions share about 8 MiB, however many different expressions documents contain (see
[docs/conformance.md](docs/conformance.md#limits)).

### Function extensions

RFC 9535 defines five functions (`length`, `count`, `match`, `search`, `value`) and allows more
(section 2.4). Declare one with its parameter and result types, and compile the queries that use it with a
compiler that knows it; there is no global registry:

```java
FunctionExtension startsWith = FunctionExtension.logical(
        "starts_with",
        List.of(FunctionType.VALUE, FunctionType.VALUE),
        args -> args.value(0).kind() == JsonKind.STRING && args.value(0).string().startsWith(args.value(1).string()));

JsonPath path = JsonPath.compiler().withFunctions(startsWith).compile("$.book[?starts_with(@.title, 'The')]");
```

Calls are type-checked when a query is compiled, as for the built-in functions. A function sees its
arguments as `FunctionValue`s, whatever JSON library the document comes from, and returns a value
(`FunctionValue.of(...)`, `nothing()`), a logical value or a list of node values. Queries that use an extension
only work where the extension exists, so they are not portable to other implementations.

`jsonpath-jayway-functions` provides Jayway JsonPath's aggregates `min`, `max`, `sum`, `avg` and `stddev` this
way, for filters such as `$.orders[?sum(@.items[*].price) > 100]`: `JaywayFunctions.compiler()` compiles
queries with them. They ease a migration from Jayway; they are not part of RFC 9535.

### Testing with AssertJ and Spring

`jsonpath-assertj` adds AssertJ assertions on JSON text. Values compare as JSON values, so `399`,
`399L` and `399.0` all match a JSON number `399`, and objects match regardless of member order.

```java
import static io.github.treetrail.jsonpath.assertj.JsonPathAssertions.assertThatJson;

assertThatJson(body).jsonPath("$.store.book[?@.price < 10].title").containsExactly("Sayings", "Moby Dick");
assertThatJson(body).jsonPath("$.store.bicycle.price").singleValue().isEqualTo(399);
assertThatJson(body).doesNotHaveJsonPath("$.store.music");
```

`jsonpath-spring-test` replaces Spring's Jayway-based `jsonPath(...)` matchers for MockMvc and
`WebTestClient`. It uses the Spring version of your project; it is tested with Spring Framework 7.0 and
also passed its tests once with 6.2.19, whose line no longer gets public security fixes.

```java
import static io.github.treetrail.jsonpath.spring.TreetrailResultMatchers.jsonPath;

mockMvc.perform(get("/store"))
        .andExpect(jsonPath("$.store.bicycle.color").value("red"))
        .andExpect(jsonPath("$.store.book[?@.price < 10].title").values("Sayings", "Moby Dick"))
        .andExpect(jsonPath("$.store.music").doesNotExist());

// WebTestClient: import static io.github.treetrail.jsonpath.spring.TreetrailWebTestClient.jsonPath;
webTestClient.get().uri("/store").exchange()
        .expectBody().consumeWith(jsonPath("$.store.bicycle.color").value("red"));
```

A query always selects a list of nodes, so `value(x)` means exactly one node with value `x` and
`values(...)` exactly these values in this order. Failures name the expression and show the values found
with their paths.

All of these methods also take a compiled `JsonPath`, for a query with its own limits or with
[function extensions](#function-extensions):

```java
JsonPath path = JsonPath.compile("$..missing")
        .withLimits(EvaluationLimits.DEFAULT.withMaxVisitedNodes(1_000));

assertThatJson(body).doesNotHaveJsonPath(path);
mockMvc.perform(get("/store")).andExpect(jsonPath(path).doesNotExist());
```

A query that exceeds a limit throws a `JsonPathLimitExceededException`, whatever the check expects, and not an
`AssertionError`: the check was not completed, so it neither passed nor failed.

## OpenAPI Overlays

`openapi-overlay` applies [OpenAPI Overlays](https://spec.openapis.org/overlay/latest.html) (versions 1.0, 1.1
and 1.2) to OpenAPI descriptions, or any other JSON or YAML document, as Jackson 2 trees, or as Jackson 3 trees with `openapi-overlay-jackson3`. An overlay is a list of
actions, each with an RFC 9535 query as its target, that update, remove or copy parts of a description: for
example to add what a code generator needs to a description you do not own, or to remove internal operations
before publishing one. The specification requires targets to be RFC 9535 queries; Treetrail evaluates them, so
overlays from the specification and from other standard tools work unchanged, and a typo in a target is an error
instead of a silent change of other nodes. Both modules are on Maven Central since 1.1.0.

```java
Overlay overlay = Overlay.read(Path.of("codegen.overlay.yaml"));
JsonNode openApi = OverlayDocuments.read(Path.of("openapi.yaml"));
OverlayResult result = overlay.applyTo(openApi, OverlayOptions.DEFAULT.withFailOnNoMatch(true));
OverlayDocuments.write(result.document(), Path.of("build/openapi.yaml"));
```

```yaml
overlay: 1.2.0
info: {title: Prepare the API for code generation, version: 1.0.0}
actions:
  - target: $.paths.*[?@['x-internal'] == true]        # operations marked internal
    remove: true
  - target: $.paths.*.*.parameters[?!@.schema && !@.content]
    update: {schema: {type: string}}
  - target: $..[?search(@.description, '')].description  # string descriptions only
    update: See the developer portal.
```

- **Validated before it runs:** `Overlay.read` checks the overlay against the specification of its version,
  including every rule of its JSON Schema, and compiles every query; `InvalidOverlayException.problems()` lists
  everything that is wrong, each with its location (`/actions/2/target`).
- **The specification's merge rules:** an update for objects merges recursively, arrays are concatenated,
  primitives replaced, any other combination is an error. The cases the specification leaves open, such as an
  action with both `update` and `copy`, are decided as the Javadoc of `Overlay.applyTo` says.
  `OverlayOptions.withLenientMerge(true)` replaces instead of failing, for overlays written for lenient tools.
- **Explainable:** `OverlayResult.changes()` says what each action did at which node; `warnings()` lists actions
  that changed nothing. `withFailOnNoMatch(true)` makes those errors, so that an overlay that no longer fits a
  changed description fails the build.
- **YAML as OpenAPI needs it:** only `true` and `false` are booleans (`NO` stays a country code), duplicate keys
  are rejected, decimals keep their digits, and descriptions up to 256 MiB are read.
- **On the command line:** `OverlayCommand` applies overlays, for example with Maven's `exec-maven-plugin`
  before `openapi-generator-maven-plugin`:
  `--overlay codegen.overlay.yaml --output target/openapi.yaml --strict src/main/openapi/openapi.yaml`.

With Jackson 3, `openapi-overlay-jackson3` applies the same overlays to `tools.jackson.databind.JsonNode` trees, with
the same rules, changes and warnings, and reads and writes documents with the same settings (it brings Jackson 2
along, which runs side by side with Jackson 3):

```java
tools.jackson.databind.JsonNode openApi = Jackson3OverlayDocuments.read(Path.of("openapi.yaml"));
Jackson3OverlayResult result = Jackson3Overlays.applyTo(overlay, openApi);
Jackson3OverlayDocuments.write(result.document(), Path.of("build/openapi.yaml"));
```

The Gradle plugin `io.github.treetrail.openapi-overlay` applies overlays in a build, for example before
[openapi-generator](https://openapi-generator.tech). **It is not published yet.**

```kotlin
plugins {
    id("org.openapi.generator") version "7.26.0"
    id("io.github.treetrail.openapi-overlay")
}

openApiOverlay {
    register("pets") {
        input = layout.projectDirectory.file("src/main/openapi/pets.yaml")
        overlays.from("src/main/openapi/codegen.overlay.yaml")
        failOnNoMatch = true   // an overlay that no longer fits the description fails the build
    }
}

openApiGenerate {
    generatorName = "java"
    // The output of applyPetsOverlay, which therefore runs first.
    inputSpec = tasks.named<io.github.treetrail.openapi.overlay.gradle.ApplyOverlay>("applyPetsOverlay")
        .flatMap { it.output }
}
```

Each entry gets a task `apply<Name>Overlay`, cacheable and compatible with the configuration cache, which writes
`build/openapi-overlay/<name>/<input file name>`; `applyOverlays` runs them all. The overlay library runs in its
own class loader (configuration `openApiOverlay`, by default the plugin's version of `openapi-overlay`), so its
Jackson does not meet the Jackson of other plugins. It is resolved from the project's repositories, which therefore need
`mavenCentral()`. The plugin needs Gradle 8.4 or later.

[docs/openapi-overlays.md](docs/openapi-overlays.md) shows how to write RFC 9535 targets, recipes for common
changes, how actions change a description, and what to watch for when coming from other tools.

It passes every example of the specification and every compliant set and schema test of
[OAI/Overlay-Specification](https://github.com/OAI/Overlay-Specification), except three schema tests whose
target is not an RFC 9535 query
([OAI/Overlay-Specification#415](https://github.com/OAI/Overlay-Specification/issues/415)).

## Coming from Jayway JsonPath

RFC 9535 standardizes JSONPath but differs from Jayway JsonPath in several places, for example:

| | Jayway JsonPath | RFC 9535 |
| --- | --- | --- |
| Result of `$.a.b` | a single value or a list, depending on the path and configuration | always a node list |
| Filters | `[?(@.price < 10)]` | `[?@.price < 10]` (parentheses optional) |
| Regular expressions | `=~ /regex/` with Java regex | `match()` and `search()` with I-Regexp |
| Functions | `min()`, `max()`, `sum()`, `avg()`, `length()`, ... at the end of a path | `length()`, `count()`, `match()`, `search()`, `value()` inside filters |
| Operators | `in`, `nin`, `subsetof`, `size`, `empty`, ... | `==`, `!=`, `<`, `<=`, `>`, `>=`, `&&`, `\|\|`, `!` |
| Write API | `set`, `put`, `add`, `delete` | queries only |

### Jayway idioms and their equivalents

| Jayway JsonPath | Treetrail |
| --- | --- |
| `MockMvcResultMatchers.jsonPath("$.a").value(1)` | `TreetrailResultMatchers.jsonPath("$.a").value(1)` from `jsonpath-spring-test` |
| `JsonPath.read(document, "$.a.b")` | `JsonPath.compile("$.a.b").query(document).single()` returns an `Optional<Node>`; `.map(Node::value)` gives the value. For a list of values, `JsonPath.compile("$.a[*]").values(document)` |
| `JsonPath.parse(json).read("$.a", Integer.class)` | No type mapping: cast the value of plain Java objects, or use your library's mapping, e.g. `objectMapper.treeToValue(node, Integer.class)` with `Jackson2Model` |
| `Option.ALWAYS_RETURN_LIST` | Always the case |
| `Option.DEFAULT_PATH_LEAF_TO_NULL` | `single()` is empty for a missing member and holds a node with a `null` value for JSON `null`; `.map(Node::value).orElse(null)` returns `null` in both cases |
| `Option.SUPPRESS_EXCEPTIONS` | Not needed: missing paths select nothing instead of throwing; only invalid expressions throw, when they are compiled |
| `$.items.length()` | `JsonPath.compile("$.items[*]").query(document).size()`, or `length(@.items)` inside a filter |
| `.min()`, `.max()`, `.sum()`, `.avg()` | Select the values and aggregate them in Java, e.g. with `values().stream()`. Inside filters, `jsonpath-jayway-functions` offers `min(@.prices[*])` and the others as function extensions; they are not RFC 9535 |
| `[?(@.name =~ /^a.*/i)]` | `[?match(@.name, '[aA].*')]` for a full match, `search()` for a substring; I-Regexp has no flags and no `\d`, `\w`, `\s` |
| `[?(@.size in ['S', 'M'])]` | `[?@.size == 'S' \|\| @.size == 'M']` |
| `JsonPath.parse(json).set("$.store.book[*].price", 0)` | Queries are read-only, but adapters return your library's own nodes: `query(document, Jackson2Model.INSTANCE)` and then `((ObjectNode) node.value()).put("price", 0)` on each selected book |
| `JsonPath.parse(json).delete("$.store.book[*].isbn")` | Select the parents (`$.store.book[*]`) and remove the member with your library, e.g. `((ObjectNode) node.value()).remove("isbn")` |

### Checking your expressions before you switch

The `jsonpath-migration` module runs your expressions with Jayway JsonPath and with this library
and reports every difference, with hints for rewriting Jayway-only syntax. Add it as a test
dependency; it uses the Jayway JsonPath version your project already depends on (tested with 2.10.0 and
3.0.0) and adds none of its own. Pass your application's Jayway `Configuration` so that options like
`DEFAULT_PATH_LEAF_TO_NULL` are taken into account.

```java
MigrationReport report = JaywayComparison.with(applicationConfiguration)
        .compareAllJson(List.of("$.store.book[?(@.price < 10)].title", "$.store.book.length()"), sampleJson);
System.out.println(report);
assertThat(report.differences()).isEmpty();
```

Each expression gets one outcome: `SAME`, `SAME_VALUES_DIFFERENT_ORDER`, `DIFFERENT_VALUES`,
`ONLY_JAYWAY_ACCEPTS` (with a rewrite hint), `ONLY_RFC_ACCEPTS`, `JAYWAY_FAILS_AT_RUNTIME` or
`BOTH_REJECT`. The report also flags paths where Jayway returns a single value instead of a list.

[docs/jayway-vs-rfc9535.md](docs/jayway-vs-rfc9535.md) compares Jayway JsonPath 3.0.0 with the
Compliance Test Suite case by case (`./gradlew jaywayReport` regenerates it). Jayway 2.10.0 gives exactly
the same results (`./gradlew jaywayReport2`).

### Finding every expression in a code base

The `jsonpath-rewrite` module contains the [OpenRewrite](https://docs.openrewrite.org) recipe
`io.github.treetrail.jsonpath.rewrite.FindJaywayJsonPathExpressions`. It finds expressions passed to
Jayway JsonPath (`JsonPath.read`, `JsonPath.compile`, `ReadContext.read`, the write API) and to
Spring's `jsonPath(...)` of MockMvc and `WebTestClient`, in Java and Kotlin sources, marks each call site
with an assessment and fills the data table `JsonPathExpressions` with one row per expression. Expressions
in compile-time constants are resolved, and Spring's format templates (`jsonPath("$.items[%d].name", 0)`)
are assessed with their arguments:

| Assessment | Meaning |
| --- | --- |
| `VALID` | Valid RFC 9535; verify results with `JaywayComparison` |
| `VALID_SINGLE_VALUE` | Valid RFC 9535, but Jayway returns a single value here: use `NodeList.single()` |
| `NOT_RFC_9535` | Jayway-only syntax, with a rewrite hint |
| `WRITE_API` | `set`, `put`, `delete`, ...: RFC 9535 defines queries only |
| `NOT_A_LITERAL` | Computed at runtime; check with `JaywayComparison` |

The recipe changes no code: whether a call can be migrated automatically depends on how its result
is used.

## Conformance

[docs/conformance.md](docs/conformance.md) describes the details: how numbers and strings are compared,
all limits, and what happens with documents that are not I-JSON, such as `NaN`, cycles in Java objects or
Java types other than `Map` and `List`.

## Testing

Besides the Compliance Test Suite, which runs against every JSON model on Java 17, 21 and 25:

- **Fuzzing** with [Jazzer](https://github.com/CodeIntelligenceTesting/jazzer): compiling expressions,
  querying documents, matching regular expressions and parsing JSON may only throw the documented
  exceptions and must finish each input within five seconds. Every CI build fuzzes each target for
  15 seconds, a nightly workflow for 10 minutes; `./gradlew :jsonpath-core:fuzz -PfuzzDuration=10m`
  runs it locally.
- **Property tests** with [jqwik](https://jqwik.net): every normalized path selects exactly its node,
  `$..*` visits each node once, compiling is deterministic, and comparisons are consistent across
  Java number types.
- **Differential tests:** 20,000 random regular expressions against `java.util.regex`, and 2,000 random
  queries against Python's [jsonpath-rfc9535](https://github.com/jg-rp/python-jsonpath-rfc9535). The
  latter found five bugs in the reference, and analysing them a sixth, listed in
  [scripts/differential/README.md](scripts/differential/README.md) and reported upstream.
- **Concurrency:** 16 threads share compiled queries while the regex automata are being built.
- **Mutation testing** with [PIT](https://pitest.org) every night: of 1,399 small changes to the core's
  bytecode, the tests detect 87 %; the run fails below 85 %. `./gradlew :jsonpath-core:pitest` runs it
  locally, the report is in `jsonpath-core/build/reports/pitest`.

## Building

```bash
./gradlew build
```

The build compiles with JDK 25 for Java 17 and runs the unit tests and the compliance suite on
Java 17, 21 and 25. Gradle downloads the JDKs it does not find.

The build also fails if a published module's API becomes incompatible with the last release (see
[docs/releasing.md](docs/releasing.md#api-compatibility)) or if a module's line or branch coverage falls below
its minimum (`treetrail { coverage(...) }` in the module's `build.gradle.kts`). The shared build configuration
is in `build-logic`, as convention plugins. Coverage reports are in `build/reports/jacoco/test/html` of each module.
Java sources are formatted with [palantir-java-format](https://github.com/palantir/palantir-java-format):
`./gradlew spotlessApply` formats them, and the build fails on unformatted code.

[CONTRIBUTING.md](CONTRIBUTING.md) explains how to report bugs and propose changes;
[docs/support.md](docs/support.md) lists the versioning policy and the tested Java and library versions.

## License

[Apache License 2.0](LICENSE). The Compliance Test Suite included in `jsonpath-model-testkit` is licensed
under BSD-2, see [NOTICE](NOTICE).
