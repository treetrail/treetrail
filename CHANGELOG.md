# Changelog

All notable changes to Treetrail. Versions follow [Semantic Versioning](https://semver.org): from 1.0.0 on,
only a new major version changes the API incompatibly ([docs/support.md](docs/support.md#versioning)). Before
1.0, minor versions could, and this file says where they did.

## Unreleased

### Added

- New Gradle plugin `io.github.treetrail.openapi-overlay` (module `openapi-overlay-gradle-plugin`): applies
  overlays in a build, for example before openapi-generator, in an isolated class loader. It needs Gradle 8.4 or
  later ([README](README.md#openapi-overlays)). It is **not published yet**, neither on the Gradle Plugin Portal nor on
  Maven Central ([#143](https://github.com/treetrail/treetrail/issues/143)).
- **Experimental:** queries on documents that are too large to load. `StreamingQuery` runs a query while a Jackson 2,
  Jackson 3, Gson or JSON-P parser reads the document, and holds only what the query needs
  ([README](README.md#large-documents-as-a-stream)). `JsonEventsTestKit` tests adapters for other libraries. This API
  may still change in a minor version ([docs/support.md](docs/support.md#what-counts-as-api)).
- `jsonpath-core` and the adapters for Jackson 2, Jackson 3, Gson and JSON-P are now tested in a GraalVM native image. They
  work there without any configuration ([docs/support.md](docs/support.md#graalvm-native-image)).
- `jsonpath-spring-test` and `jsonpath-assertj` accept a compiled `JsonPath` wherever they take an expression, for
  queries with their own limits or with function extensions
  ([README](README.md#testing-with-assertj-and-spring),
  [#140](https://github.com/treetrail/treetrail/issues/140)).

### Changed

- The javadoc jars no longer contain the fonts that the JDK's `javadoc` adds, and shrink from about 4 MB to 0.1 to
  0.35 MB each. The pages use the browser's fonts.

### Fixed

- `match()` and `search()` no longer return false for a valid regular expression that exceeds a
  [limit](docs/conformance.md#limits), such as `.{1,20000}` or one with more than 100 nested groups: the result was
  wrong, and `!match(...)` selected nodes it should not. **Such queries now fail.** With the expression in the
  query, `JsonPath.compile` throws a `JsonPathSyntaxException`; if it comes from the document, the run throws a
  `JsonPathLimitExceededException`. Invalid expressions still give false, as RFC 9535 requires.
  ([#139](https://github.com/treetrail/treetrail/issues/139))
- Quantifiers above 2^31 − 1 are read like any other. They were taken for invalid; now they are too large, or
  valid if they repeat nothing, as in `(){9999999999}`.

## 1.1.0 – 2026-12-29

`match()` and `search()` now treat `^` and `$` as ordinary characters, as RFC 9485 defines them: check queries
that use them as anchors (see **Fixed**). With that, Treetrail has no known deviation from RFC 9535 apart
from its documented limits, and passes all 753 cases of the current Compliance Test Suite. New are OpenAPI
Overlays for Jackson 2 and 3, queries that return only values, and navigation with normalized paths. The Java API
of 1.0.0 is unchanged.

### Added

- `NormalizedPath` finds and navigates nodes, for example to change a document at the nodes a query selected:
  `resolve(document, model)` returns the node at a path (also if its value is JSON `null`), `parent()`,
  `lastStep()`, `isRoot()` and `startsWith(ancestor)` navigate, and paths are `Comparable` in document order,
  so that a reversed sort removes array elements and nested nodes safely.
- `NodeList.distinctPaths()`: the locations of the selected nodes, each once.
- `JsonPath.values(document)` and `values(document, model)` return the selected values without computing their
  locations: the same values as `query(...).values()`, with less time and memory
  ([#80](https://github.com/treetrail/treetrail/issues/80), [benchmarks](docs/benchmarks.md#values-only)).
  `exists` uses the same mode. Failures at a node keep their path: the query then runs again with locations.
- `JsonModelTestKit.complianceTests` also checks that `values` and `exists` agree with `query`.
- `JsonModelTestKit.contractTests` also checks that every node a query of the compliance suite selects is found
  again by its path.
- New module `openapi-overlay`: applies OpenAPI Overlays 1.0, 1.1 and 1.2 to Jackson 2 trees, with RFC 9535
  targets, validation that reports every problem, `OverlayOptions` (fail on targets that select nothing, lenient
  merging, evaluation limits), the changes each action made, JSON and YAML I/O, and a command line
  ([README](README.md#openapi-overlays)).
- New module `openapi-overlay-jackson3`: applies overlays to Jackson 3 trees with the same rules, changes and
  warnings, and reads and writes them with the settings of `OverlayDocuments`. Trees are converted node by node,
  keeping the type of every number and the scale of decimals ([#98](https://github.com/treetrail/treetrail/issues/98)).

### Changed

- The adapters are built and tested with, and bring, newer versions of their libraries: Jackson 2.23.1 instead
  of 2.22.3, Jackson 3.3.1 instead of 3.2.3 and Gson 2.15.0 instead of 2.14.0.

### Fixed

- `match()` and `search()` treat `^` and `$` as ordinary characters, as the I-Regexp grammar of
  [RFC 9485](https://www.rfc-editor.org/rfc/rfc9485) does, and no longer as anchors. `match(@, 'a$b')` now
  matches the string `a$b`, and `search(@, '^a')` finds a literal `^a`. **Check queries that use them as
  anchors:** in `match()`, which always compares the whole string, leave them out; `search(@, '^a')` becomes
  `match(@, 'a(.|\\n|\\r)*')`, or `match(@, 'a.*')` if the strings have no line breaks. This fixes the one
  deviation from the RFC that docs/conformance.md listed. The Compliance Test Suite expected anchors until
  [jsonpath-compliance-test-suite#125](https://github.com/jsonpath-standard/jsonpath-compliance-test-suite/pull/125)
  corrected it; the reading was confirmed in [#46](https://github.com/treetrail/treetrail/issues/46).
  ([#89](https://github.com/treetrail/treetrail/issues/89))

### Testing

- The JSONPath Compliance Test Suite is updated to `9c3681e` (2026-12-09): 753 instead of 706 cases. New are
  cases for name shorthands with a hyphen or a supplementary-plane character, trailing commas, escapes,
  comparisons of booleans with numbers, Unicode string ordering and length, `^` and `$` as ordinary characters,
  alternation in regular expressions, whitespace and malformed queries. Only `^` and `$` needed a change in
  Treetrail. [docs/jayway-vs-rfc9535.md](docs/jayway-vs-rfc9535.md) is measured on the new suite.
  ([#106](https://github.com/treetrail/treetrail/issues/106),
  [#130](https://github.com/treetrail/treetrail/issues/130))

### Documentation

- [docs/openapi-overlays.md](docs/openapi-overlays.md): writing RFC 9535 targets for OpenAPI Overlays, recipes,
  the merge rules, builds, and coming from other tools; a test checks every overlay on the page.
- [docs/support.md](docs/support.md#java): Java 17 stays the minimum for all 1.x releases; a higher minimum
  needs a new major version.
- [docs/support.md](docs/support.md#versioning): an element is deprecated in at least one minor release before a
  major version removes it.
- [docs/support.md](docs/support.md#versioning) and the Javadoc of `EvaluationLimits.DEFAULT`: the default limits
  and how visited nodes are counted are not part of the API; set limits explicitly to rely on them.
- [docs/support.md](docs/support.md#what-counts-as-api): the records and enums of the overlay modules may gain
  components and constants in a minor version, for example for a new version of the Overlay Specification.

## 1.0.0 – 2026-10-11

The first release with a stable API: from now on, only a new major version changes it incompatibly, and
[docs/support.md](docs/support.md#versioning) says what counts as API. New since 0.2.0: function extensions,
with Jayway JsonPath's aggregates as an optional module; node locations as typed `NormalizedPath`s and JSON
Pointers; `exists()` and `first()`, which stop at the first node; JSpecify nullness annotations; a testkit for
`JsonModel` implementations; and faster queries that allocate less.

Two changes are incompatible with 0.2.0:

- `Node.location()` is removed. It returned the location as untyped steps (`String` names and `Integer`
  indices); `node.normalizedPath().steps()` returns the same steps typed as `NormalizedPath.Name` and
  `NormalizedPath.Index`, and `NormalizedPath.toJsonPointer()` converts them to a JSON Pointer.
- `FindJaywayJsonPathExpressions.getVisitor()` in `jsonpath-rewrite` is final, because the recipe is now a
  `ScanningRecipe`. The recipe class was already final, so no code could override the method.

Everything else in the 0.2.0 API stays source and binary compatible; changes in behaviour are listed below.

### Added

- Nullness annotations: every package is `@NullMarked` ([JSpecify](https://jspecify.dev)), and values that can
  be `null` are `@Nullable`, for example JSON `null` in `JavaObjectModel` (now a `JsonModel<@Nullable Object>`,
  so `query(Object)` returns a `NodeList<@Nullable Object>`), `JsonModel.findMember` and
  `JsonModel.numberValue`. Kotlin and other null-aware tools see these types. The annotations come from
  `org.jspecify:jspecify` (one small jar without dependencies): Gradle puts it on the compile class path
  only, Maven also on the runtime class path; the module descriptors say `requires static transitive`.
  No change in behavior.
  ([#19](https://github.com/treetrail/treetrail/issues/19))
- `NormalizedPath`: a node's location as a value with typed steps (`Name`, `Index`), parsed from and printed
  as a normalized path, and converted to a JSON Pointer (RFC 6901) with `toJsonPointer()`.
  `Node.normalizedPath()` returns it. `JsonPath` has value semantics (`equals`/`hashCode` by expression and
  limits) and an `expression()` accessor. `Node.hashCode()` now hashes the path only, instead of hashing
  the value deeply and rebuilding the path string on every call.
  ([#14](https://github.com/treetrail/treetrail/issues/14))
- `JsonModel.jsonEquals(modelA, a, modelB, b)`: JSON value equality with the semantics of `==` in filters,
  also across models, for example a Jackson tree against plain Java objects. The migration module and the
  compliance tests now use it instead of their own implementations.
  ([#21](https://github.com/treetrail/treetrail/issues/21))
- Function extensions (RFC 9535, section 2.4): `FunctionExtension.value(...)`, `logical(...)` and `nodes(...)`
  declare a function with typed parameters; `JsonPath.compiler().withFunctions(...)` compiles queries that use
  it, type-checked like the built-in functions, which are written against the same types. Functions see
  arguments as `FunctionValue` (independent of the JSON model) and cannot create arrays or objects.
  ([#13](https://github.com/treetrail/treetrail/issues/13))
- `jsonpath-jayway-functions`: Jayway JsonPath's aggregates `min`, `max`, `sum`, `avg` and `stddev` as function
  extensions for filters, computed exactly with `BigDecimal`; `JaywayFunctions.compiler()`. Not RFC 9535.
  ([#13](https://github.com/treetrail/treetrail/issues/13))
- `JsonPath.exists(document)` and `JsonPath.first(document)` (also with a model): stop at the first node
  instead of selecting all of them. ([#12](https://github.com/treetrail/treetrail/issues/12))
- `jsonpath-model-testkit`: tests for your own `JsonModel` implementation. `JsonModelTestKit.complianceTests`
  runs all 706 cases of the JSONPath Compliance Test Suite through it, `contractTests` checks each method of
  `JsonModel`. JUnit dynamic tests, no Jackson dependency; the suite (BSD-2) is included. `complianceCases`
  returns the cases themselves, with the suite's tags, for runners of your own.
  ([#15](https://github.com/treetrail/treetrail/issues/15))

### Changed

- `FindJaywayJsonPathExpressions` (jsonpath-rewrite) also finds expressions in compile-time constants
  (`static final String`, also of other classes and built with `+`), assesses Spring's format templates such as
  `jsonPath("$.items[%d].name", 0)` with their arguments, covers `WebTestClient`'s `jsonPath(...)` and Kotlin
  sources. It is now a `ScanningRecipe`, so `getVisitor()` is final; the recipe class was already final.
  ([#18](https://github.com/treetrail/treetrail/issues/18))
- Faster queries: nodes pass through the segments one by one instead of in a list per segment, existence
  tests in filters (`[?@..x]`) and comparisons with singular queries stop at the first node, descendant
  segments compute each node's children once, literals are converted once per query, and the pattern of
  `match()`/`search()` is compiled once per query when it is a literal. On the benchmark documents:
  filter 8 %, descendant 14 %, regex 21 % (32 % on Jackson trees) and definite paths 31 % faster.
  ([#12](https://github.com/treetrail/treetrail/issues/12))
- Patterns that `match()`/`search()` read from documents are cached per call in the query (64 expressions
  or 40,000 instructions) instead of in one cache for all queries, so patterns from one query's documents
  can no longer evict those of another. Discarding the regex automata when their shared 8 MiB budget is
  full now also reaches the expressions that queries hold.
  ([#12](https://github.com/treetrail/treetrail/issues/12))
- Faster paths and regular expressions:
  - `NodeList.paths()` builds the path of a node from that of a selected ancestor, so `$..*` on a document
    5,000 levels deep takes 11 ms instead of 326 ms. `Node.path()` builds the text directly, without the
    steps of a `NormalizedPath` (`$.store.book[*].title` on 1,000 books: 111 to 75 µs).
  - The regex automaton reuses its working memory within a match instead of allocating it for every new
    state (a new 5,000-instruction automaton on 300 inputs: 168 to 11 MB allocated, 2.8 to 0.6 ms). Where
    its state budget runs out, matching continues from the current position instead of starting over.
  - `<=` and `>=` compare numbers and strings once instead of twice.
  - `NormalizedPath.hashCode()` hashes the path text, the same as `Node.hashCode()`.
  ([#26](https://github.com/treetrail/treetrail/issues/26))
- Cheaper queries and node lists, with the same API:
  - A visited node is one object: its value, its parent node and the step from there. Before, it took a
    second object for the location and a boxed `Integer` for array indices.
  - Wildcard and filter selectors and slices take the children of a node from the model one by one instead
    of building a list of them first; descendant segments share one stack for the whole walk.
  - `query()` returns the evaluator's list of nodes; `Node` objects are created when `get(i)`, iteration,
    `first()` or `single()` ask for them (equal to earlier ones, but not the same objects), and `values()`
    copies the values into one array.

  On the 1,000-book benchmark document as plain Java objects: wildcard 25.9 to 12.9 µs and 169 to 83 KB
  allocated, descendant 127.9 to 84.5 µs and 649 to 342 KB, regex 41.0 to 31.6 µs, filter 83.0 to 75.9 µs,
  definite paths 0.056 to 0.036 µs; on Jackson trees wildcard 31.2 to 15.9 µs. A `Node` or `NodeList` now
  keeps the queried document reachable through the parent links; the list `values()` returns does not.
  A model failure while producing a later child is now reported after the earlier children have been
  passed on, so `exists()` and `first()` can return before reaching it.
  ([#75](https://github.com/treetrail/treetrail/pull/75))
- A run that exceeds `maxResultSize` stops as soon as it selects one node too many; the message now says
  "Query selected more than N nodes, the limit".
- The CycloneDX SBOMs of a release are reproducible: their `metadata.timestamp` is the commit time instead of
  the build time, and they name neither the workflow run nor the Git remote of the clone, so two builds of the
  same commit produce identical files, in GitHub Actions as well as locally.
  ([#45](https://github.com/treetrail/treetrail/pull/45), [#82](https://github.com/treetrail/treetrail/pull/82))

### Removed

- `Node.location()`; use `node.normalizedPath().steps()` (see above).

### Fixed

- Unicode categories in regular expressions (`\p{L}`, `\p{Lu}` and so on) come from Unicode 16.0 on every
  Java version instead of from the JDK, so a query matches the same on Java 17, 21 and 25. Before, code
  points assigned after Unicode 13.0, such as U+0870, did not match `\p{L}` on Java 17.
  ([#24](https://github.com/treetrail/treetrail/issues/24))

### Testing

- Broader benchmarks (docs/benchmarks.md): Jackson trees as well as plain Java objects, a 10 MB document (this
  library 1.1× to 1.8× faster than Jayway JsonPath), bytes allocated per query (1.4× to 3.4× fewer than
  Jayway), and the other Java implementations of RFC 9535, SJF4J and ajp. A short benchmark run on pull
  requests fails if this library becomes more than 25 % slower than Jayway on a query. `-PjmhArgs` now
  replaces the `jmh` task's default options.
  ([#23](https://github.com/treetrail/treetrail/issues/23), [#49](https://github.com/treetrail/treetrail/pull/49))
- The differential test runs against jsonpath-rfc9535 2.0.1, which fixes all six bugs it had found in
  the reference ([#24](https://github.com/jg-rp/python-jsonpath-rfc9535/issues/24)–[#27](https://github.com/jg-rp/python-jsonpath-rfc9535/issues/27)).
  The list of known differences is now empty. The query generator no longer avoids those bugs: it writes
  Unicode escapes for control characters and other characters with hex digits in either case, shorthand
  names above U+FFFF, trailing commas, `-` after shorthand names and ordering comparisons with booleans.
  Against 2.0.0, the regenerated corpus differs on 299 of its 2000 queries; against 2.0.1, on none.
- The benchmarks run each library in its own JVM and in ten forks; a unit test now checks that both
  libraries select the same values. Running both libraries' queries in every benchmark JVM, and measuring
  with one fork, had made Jayway's wildcard time depend on which of two JIT states one JVM reached
  (about 49 or 69 µs). [docs/benchmarks.md](docs/benchmarks.md) has new numbers for all tables, measured
  in one run.
- Checks in every build: API compatibility with the last release (japicmp), a minimum line and branch
  coverage per module (JaCoCo), Error Prone and NullAway on every compilation, and formatting with
  palantir-java-format. Mutation testing with PIT runs every night and fails if the tests detect fewer
  than 85 % of the mutations of the core (87 % of 1,399 when it was added).
  ([#19](https://github.com/treetrail/treetrail/issues/19))
- A weekly workflow checks the JSONPath Compliance Test Suite for new cases; an update comes as a branch and
  an issue. ([#25](https://github.com/treetrail/treetrail/issues/25))

### Documentation

- [CONTRIBUTING.md](CONTRIBUTING.md), [docs/support.md](docs/support.md) with the versioning policy and the
  tested Java and library versions, and issue forms for bugs and feature requests.
  ([#25](https://github.com/treetrail/treetrail/issues/25))

## 0.2.0 – 2026-10-08

The first announced release. No breaking changes: the public API of 0.1.0 is unchanged, everything
below is an addition or a fix.

### Added

- `jsonpath-assertj`: AssertJ assertions on JSON text, comparing values as JSON values
  (`399`, `399L` and `399.0` all match `399`). ([#40](https://github.com/treetrail/treetrail/pull/40))
- `jsonpath-spring-test`: MockMvc and WebTestClient matchers that replace Spring's Jayway-based
  `jsonPath(...)`. Tested with Spring Framework 7; a one-time run with 6.2.19 passed as well.
  ([#40](https://github.com/treetrail/treetrail/pull/40))
- A strict JSON parser in the core, so JSON text can be queried without a JSON library:
  `JsonPath.queryJson(String)`, `JavaObjectModel.parse(String)`, `JavaObjectModel.jsonEquals(Object, Object)`
  and `InvalidJsonException`. ([#40](https://github.com/treetrail/treetrail/pull/40))

### Fixed

- Regular expressions taken from documents, as in `match(@.value, @.pattern)`, could make the regex
  caches retain hundreds of megabytes: 255 distinct patterns kept 411 MB, 781 MB with `search()` as well.
  The caches now hold about 10 MB at most. ([#41](https://github.com/treetrail/treetrail/issues/41),
  [#42](https://github.com/treetrail/treetrail/pull/42))
- Compiling a regular expression that repeats an empty group a huge number of times, such as
  `(){1390468697}`, took tens of seconds. Found by the fuzzer.
  ([#43](https://github.com/treetrail/treetrail/pull/43))
- `JsonPath.compile(null)` and `JavaObjectModel.parse(null)` throw a `NullPointerException` that names the
  parameter instead of failing inside the parser. ([#43](https://github.com/treetrail/treetrail/pull/43))

### Testing

- Fuzzing with Jazzer in every CI build and every night, property tests with jqwik, differential tests
  against `java.util.regex` and against Python's jsonpath-rfc9535, and a concurrency test. The
  differential test found five bugs in the reference implementation, and analysing them a sixth; all six
  are reported upstream ([#24](https://github.com/jg-rp/python-jsonpath-rfc9535/issues/24),
  [#25](https://github.com/jg-rp/python-jsonpath-rfc9535/issues/25),
  [#26](https://github.com/jg-rp/python-jsonpath-rfc9535/issues/26),
  [#27](https://github.com/jg-rp/python-jsonpath-rfc9535/issues/27)).
  ([#16](https://github.com/treetrail/treetrail/issues/16), [#43](https://github.com/treetrail/treetrail/pull/43))

## 0.1.0 – 2026-10-06

First release on Maven Central: `jsonpath-core` (RFC 9535, all 706 cases of the JSONPath Compliance Test
Suite, no dependencies, linear-time I-Regexp), adapters for Jackson 2, Jackson 3, Gson and Jakarta JSON-P,
`jsonpath-migration` (comparison with Jayway JsonPath) and `jsonpath-rewrite` (OpenRewrite recipe).
