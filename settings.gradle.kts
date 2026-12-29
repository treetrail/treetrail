pluginManagement {
    // The convention plugins treetrail.* (see build.gradle.kts).
    includeBuild("build-logic")
}

plugins {
    // Downloads the JDKs for the test runs on Java 17 and 21 when they are not installed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "treetrail"

include("jsonpath-core")
include("jsonpath-jackson2")
include("jsonpath-jackson3")
include("jsonpath-gson")
include("jsonpath-jsonp")
include("jsonpath-migration")
include("jsonpath-assertj")
include("jsonpath-spring-test")
include("jsonpath-model-testkit")
include("jsonpath-jayway-functions")
include("openapi-overlay")
include("openapi-overlay-jackson3")
include("openapi-overlay-gradle-plugin")
include("jsonpath-rewrite")
include("jsonpath-benchmarks")
include("jsonpath-native-check")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
