# Versions and support

## Versioning

Treetrail follows [Semantic Versioning](https://semver.org). From 1.0.0 on, the API is stable: code written
and compiled against a 1.x release keeps compiling and working with every later 1.x release. Minor versions
add features, patch versions fix bugs, and an incompatible change needs a new major version. Before 1.0, minor
versions could change the API; [CHANGELOG.md](../CHANGELOG.md) says where they did.

Nothing is removed without warning: an element that a major version removes is deprecated (`@Deprecated`, with
the replacement in its Javadoc and in the changelog) in at least one minor release before.

Every build compares the API of the published modules with the last release and fails on binary or source
incompatible changes ([docs/releasing.md](releasing.md#api-compatibility)).

### What counts as API

- The public and protected types and members in the API package of each published module: the package its
  module descriptor exports, for example `io.github.treetrail.jsonpath` in `jsonpath-core` and
  `io.github.treetrail.jsonpath.jackson2` in `jsonpath-jackson2`. `jsonpath-migration`, `jsonpath-rewrite` and
  `jsonpath-spring-test` have no module descriptor, only an automatic module name, and one package each.
- The Maven coordinates (`io.github.treetrail:jsonpath-*` and `io.github.treetrail:openapi-overlay*`) and the
  module names.
- For the Gradle plugin, from its first published version on: the plugin ID `io.github.treetrail.openapi-overlay`, the
  extension and the configuration `openApiOverlay`, the task names `apply<Name>Overlay` and `applyOverlays`, the default
  output, and the types `OverlaySpec`, `ApplyOverlay` and `OpenApiOverlayPlugin`.
- Java 17 as the minimum: every 1.x release runs on Java 17; a higher minimum needs a new major version.
- Which nodes a query selects, as RFC 9535 defines it. A change counts as a fix if the old result contradicted
  RFC 9535, and is listed under **Fixed** in the changelog.
- `JsonModel` is meant to be implemented: methods added to it are default methods. `FunctionValue` and
  `FunctionArguments` are implemented only by Treetrail and may gain methods in a minor version.
- The records of `openapi-overlay` and `openapi-overlay-jackson3`, such as `OverlayAction` and `OverlayResult`, are
  created only by Treetrail. They may gain components, and their `Kind` enums constants, in a minor version, for
  example for a new version of the Overlay Specification. Their accessors stay; code that calls their
  constructors or takes them apart in record patterns may need a change then.

Not API, and free to change in any release:

- `io.github.treetrail.jsonpath.internal`, which `jsonpath-core` does not export.
- **Streaming, which is experimental:** the package `io.github.treetrail.jsonpath.streaming` in `jsonpath-core`, and
  `Jackson2Events`, `Jackson3Events`, `GsonEvents`, `JsonpEvents` and `JsonEventsTestKit` in the other modules. They may
  change incompatibly in a minor version, which the changelog says, until a later version declares them stable.
- In the Gradle plugin, `ApplyOverlayWork`, which is public only because Gradle requires it, and the values of
  `ApplyOverlay.getOverlayOrder()`.
- The text of exception messages, of `toString()` and of migration hints. Code that needs details of an error
  can use the exception's type and accessors, such as `JsonPathSyntaxException.position()`.
- Speed and memory use, and the order of object members in models that have none, such as `HashMap`.
- The cases of the Compliance Test Suite that `jsonpath-model-testkit` runs: it ships the suite's current
  version, whose new cases can fail a model that passed before.
- The Unicode version behind `\p{...}` in regular expressions; a new one is noted in the changelog.
- The values of `EvaluationLimits.DEFAULT` and how a run counts visited nodes. A change is noted in the
  changelog; code that relies on particular limits sets them with `withLimits(...)`.

## Supported releases

Fixes, including security fixes, go into the latest release. There are no maintenance branches.

## Java

Java 17 or later, for all 1.x releases: raising the minimum Java version needs a new major version. Every build
runs the tests on Java 17, 21 and 25.

## GraalVM native image

`jsonpath-core` and the adapters for Jackson 2, Jackson 3, Gson and JSON-P work in a native image without any
configuration. A workflow compiles the Compliance Test Suite with all of them to a native executable, on GraalVM 25, and
runs it when the library changes and every week. Eclipse Parsson, a JSON-P implementation, needs its resource
bundle `org.eclipse.parsson.messages` in the image; without it, invalid JSON fails with a Java `Error`
instead of a `JsonParsingException`. The other modules are not tested in a native image.

## Libraries

`jsonpath-jackson2`, `jsonpath-jackson3`, `jsonpath-gson`, `jsonpath-jsonp` and `jsonpath-assertj` depend on
their library at the tested version. If your project declares another version, your build tool picks one:
Gradle the highest, Maven the one declared nearest to your project. `jsonpath-spring-test`,
`jsonpath-migration` and `jsonpath-model-testkit` bring no Spring, Jayway JsonPath or JUnit of their own and
use your project's version. `jsonpath-jayway-functions` needs only the core.

| Module | Library | Tested with |
| --- | --- | --- |
| `jsonpath-jackson2` | Jackson Databind 2.x | 2.23 |
| `jsonpath-jackson3` | Jackson Databind 3.x | 3.3 |
| `jsonpath-gson` | Gson | 2.15 |
| `jsonpath-jsonp` | Jakarta JSON Processing API 2.1 | Parsson 1.1 as the implementation |
| `jsonpath-assertj` | AssertJ | 3.27 |
| `jsonpath-spring-test` | Spring Framework | 7.1; its tests also passed once with 6.2.19 |
| `jsonpath-migration` | Jayway JsonPath | 2.10 and 3.0 |
| `jsonpath-model-testkit` | JUnit Jupiter | 6.1 |
| `jsonpath-rewrite` | OpenRewrite | rewrite-bom 8.90 |
| `openapi-overlay` | Jackson Databind and Jackson YAML (SnakeYAML) 2.x | 2.23 |
| `openapi-overlay-jackson3` | Jackson Databind 3.x, and what `openapi-overlay` needs | 3.3 |

Other versions of the same major line are likely to work but are not tested. Dependabot proposes updates
of the tested versions every week.

The Gradle plugin `io.github.treetrail.openapi-overlay` runs on Gradle 8.4 or later; its tests run on 8.4 (with Java 17),
8.14 (with Java 21) and 9.9 (with Java 25). A higher minimum Gradle version is noted in the changelog and comes at
the earliest with a new minor version.
