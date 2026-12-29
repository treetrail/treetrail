// Checks that the library works in a GraalVM native image, without any configuration for it. Not published.
// src/main/resources/META-INF/native-image names what this program needs besides: the Compliance Test Suite, a file of
// the test kit, and the error messages of Parsson, which come from a resource bundle.
//
//   ./gradlew :jsonpath-native-check:run              the same checks on the JVM
//   ./gradlew :jsonpath-native-check:runNativeImage   builds the native image and runs it; needs GRAALVM_HOME

plugins {
    id("treetrail.java-conventions")
}

dependencies {
    implementation(project(":jsonpath-core"))
    implementation(project(":jsonpath-jackson2"))
    implementation(project(":jsonpath-jackson3"))
    implementation(project(":jsonpath-gson"))
    implementation(project(":jsonpath-jsonp"))
    implementation(project(":jsonpath-model-testkit"))
    implementation(platform(libs.junit.bom))
    implementation(libs.junit.jupiter.api)
    runtimeOnly(libs.parsson)
}

// A check, not a library.
tasks.withType<Javadoc>().configureEach { enabled = false }

val mainClassName = "io.github.treetrail.jsonpath.nativecheck.NativeCheck"

tasks.register<JavaExec>("run") {
    description = "Runs the checks of the native image on the JVM."
    group = "verification"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = mainClassName
}

val image = layout.buildDirectory.file("native/native-check")
val nativeImage = tasks.register<Exec>("nativeImage") {
    description = "Builds a native image of the checks with the native-image tool in GRAALVM_HOME."
    group = "verification"
    val graalvm = providers.environmentVariable("GRAALVM_HOME")
    val classpath = sourceSets.main.get().runtimeClasspath
    val output = image
    val main = mainClassName
    inputs.files(classpath)
    outputs.file(output)
    executable = graalvm.map { "$it/bin/native-image" }.getOrElse("native-image")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "--no-fallback",
            // Unknown classes and methods fail the build instead of the run.
            "--link-at-build-time=io.github.treetrail",
            "-Ob",
            "-cp", classpath.asPath,
            "-o", output.get().asFile.path,
            main,
        )
    })
}
tasks.register<Exec>("runNativeImage") {
    description = "Runs the checks as a native image."
    group = "verification"
    dependsOn(nativeImage)
    commandLine(image.get().asFile.path)
}
