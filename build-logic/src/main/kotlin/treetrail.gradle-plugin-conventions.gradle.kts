// Gradle plugins, published to the Gradle Plugin Portal (docs/releasing.md): the POM, and the metadata the Portal
// requires that is the same for every plugin. The module's `gradlePlugin { plugins { ... } }` adds the rest.

plugins {
    id("treetrail.library-conventions")
    // Applies java-gradle-plugin and maven-publish, and adds the sources and javadoc jars.
    id("com.gradle.plugin-publish")
}

gradlePlugin {
    vcsUrl = "$REPOSITORY_URL.git"
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom { treetrail(project) }
    }
}
