# Releasing

Releases go to Maven Central under `io.github.treetrail` through
[.github/workflows/release.yml](../.github/workflows/release.yml). Pushing a tag `vX.Y.Z` builds and tests
everything, attests the files, waits for approval and publishes all thirteen library modules. The Gradle plugin goes
to the Gradle Plugin Portal afterwards, in [a workflow of its own](#the-gradle-plugin).

## What a release contains

For each of `jsonpath-core`, `jsonpath-jackson2`, `jsonpath-jackson3`, `jsonpath-gson`, `jsonpath-jsonp`,
`jsonpath-assertj`, `jsonpath-spring-test`, `jsonpath-migration`, `jsonpath-rewrite`, `jsonpath-model-testkit`,
`jsonpath-jayway-functions`, `openapi-overlay` and `openapi-overlay-jackson3`:

- the jar, the sources jar and the javadoc jar, each signed with GPG
- the POM and the Gradle module metadata
- a CycloneDX SBOM of the runtime dependencies (classifier `cyclonedx`, extension `json`)

The jars, POMs, module files and SBOMs are reproducible: two builds of the same commit produce identical
bytes, in GitHub Actions as well as locally. Only the javadoc jars also depend on the exact JDK build, whose
`javadoc` tool adds its own scripts and styles (not its fonts, which would add 4 MB to every module). The SBOM's `metadata.timestamp` is the commit time of `HEAD` (or
`SOURCE_DATE_EPOCH`, if set), not the build time, and its only external reference is the repository URL: it
does not name the Git remote of the clone or the workflow run that built it. Before publishing, the workflow
attests the build provenance of all files (SLSA, GitHub artifact attestations) and afterwards checks that the
published files are the attested ones. The GitHub release carries the same files. To verify a downloaded file:

```bash
gh attestation verify jsonpath-core-1.0.0.jar --repo treetrail/treetrail
```

## One-time setup

1. In the [Central Portal](https://central.sonatype.com), add and verify the namespace
   `io.github.treetrail`; the portal names a public repository to create in the `treetrail` GitHub
   organization for that.
2. Create the GitHub environment `maven-central` in this repository with you as required reviewer and a
   deployment rule for tags `v*`.
3. Add these environment secrets: `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD` (a Central
   Portal user token), `SIGNING_KEY` (the ASCII-armored private key), `SIGNING_KEY_ID` (the last eight
   characters of the key ID) and `SIGNING_KEY_PASSWORD`.

## Making a release

1. Make sure `main` is green, the README describes the release and `CHANGELOG.md` has a section for it with
   the release date.
2. Optionally run the workflow manually (Actions → Release → Run workflow): a dry run that builds and
   uploads the files as a workflow artifact, without publishing.
3. Tag and push: `git tag v1.0.0 && git push origin v1.0.0`.
4. Approve the `maven-central` deployment when the workflow asks.
5. Once the release is on Maven Central, set `treetrail.apiBaselineVersion` in `gradle.properties` to the new
   version and clear `treetrail.unreleasedModules` there and `acceptedApiChanges` in the modules' build files
   (`grep -r acceptedApiChanges */build.gradle.kts`), so that the API of every module is compared with the new
   release from then on.

## The Gradle plugin

The plugin `io.github.treetrail.openapi-overlay` (module `openapi-overlay-gradle-plugin`) goes to the
[Gradle Plugin Portal](https://plugins.gradle.org), not to Maven Central. **It is not published yet.**
[.github/workflows/publish-gradle-plugin.yml](../.github/workflows/publish-gradle-plugin.yml) publishes it, and only
when started by hand: a release does not publish the plugin, and a release without it is complete.

It comes after the release because the plugin resolves `openapi-overlay` in its own version from Maven Central; the
workflow checks that this version is there. It publishes the jar, the sources and javadoc jars, the POM and the Gradle
module metadata, and attests their build provenance first. The plugin has no runtime dependencies, so it has no SBOM.

One-time setup:

1. Log in to the Plugin Portal with the GitHub account that owns the `treetrail` organization, and create an API key in
   the profile, under "API Keys". The Portal reviews the first version by hand, which can take a few days, and
   may ask for proof that the plugin ID's prefix `io.github.treetrail` is yours.
2. Create the GitHub environment `gradle-plugin-portal` in this repository with you as required reviewer and a
   deployment rule for tags `v*`. Do this before the first run on a tag: GitHub creates a missing environment
   without these rules.
3. Add the environment secrets `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`.

Publishing the version of a release:

1. Optionally run the workflow on `main` (Actions → Publish Gradle plugin → Run workflow): a dry run that tests
   the plugin and uploads its files as a workflow artifact, without publishing.
2. Once the release is on Maven Central, run the workflow on the tag:
   `gh workflow run publish-gradle-plugin.yml --ref vX.Y.Z`.
3. Approve the `gradle-plugin-portal` deployment when the workflow asks.
4. After the first version, remove "not published yet" from the README, `docs/openapi-overlays.md` and this section, and
   name the version in the examples.

A published version cannot be replaced; a broken one is fixed with a new version. The plugin declares that it supports
the configuration cache, and the Portal rejects a later version that no longer declares it. `apiCompatibility` does
not cover the plugin: compare its API by hand until there is a published version to compare with.

## API compatibility

`./gradlew build` runs `apiCompatibility` in every module published to Maven Central: [japicmp](https://github.com/siom79/japicmp)
compares the module's public API with the release named by `treetrail.apiBaselineVersion` in `gradle.properties`
and fails on binary or source incompatible changes. The `internal` package is not exported and not compared.
What [docs/support.md](support.md#what-counts-as-api) calls experimental is not compared either; once it is stable, remove
it from the list `notApi` in the convention plugin.
Modules that are not in that release yet are listed in `treetrail.unreleasedModules` and skipped. A report is
written to `build/reports/api-compatibility/<module>.html`. The check is part of the convention plugin
`treetrail.published-conventions` in `build-logic`.

From 1.0 on, only a major release may break the API ([docs/support.md](support.md#versioning)). An intended
incompatible change for the next major release goes into `treetrail { acceptedApiChanges.add(...) }` in the
module's `build.gradle.kts`, in japicmp's exclude syntax
(`io.github.treetrail.jsonpath.JsonPath#compile(java.lang.String)`), together with a note in `CHANGELOG.md`. An
element may only be removed if a minor release has already shipped it as `@Deprecated`.

Maven Central releases cannot be changed or deleted. A broken release is fixed with a new version.
