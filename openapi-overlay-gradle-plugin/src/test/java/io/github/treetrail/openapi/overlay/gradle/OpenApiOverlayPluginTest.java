package io.github.treetrail.openapi.overlay.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the plugin registers, checked without running a build. */
class OpenApiOverlayPluginTest {

    @Test
    void registersATaskPerEntryWithConventions() {
        Project project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("io.github.treetrail.openapi-overlay");
        @SuppressWarnings("unchecked")
        NamedDomainObjectContainer<OverlaySpec> specs = (NamedDomainObjectContainer<OverlaySpec>)
                project.getExtensions().getByName("openApiOverlay");

        specs.register("petstore", spec -> {
            spec.getInput().set(project.file("src/main/openapi/petstore.yaml"));
            spec.getOverlays().from("a.overlay.yaml", "b.overlay.json");
        });
        ApplyOverlay task = (ApplyOverlay) project.getTasks().getByName("applyPetstoreOverlay");

        assertThat(task.getGroup()).isEqualTo("openapi");
        assertThat(task.getInput().get().getAsFile()).isEqualTo(project.file("src/main/openapi/petstore.yaml"));
        assertThat(task.getOutput().get().getAsFile())
                .isEqualTo(project.file("build/openapi-overlay/petstore/petstore.yaml"));
        assertThat(task.getOverlays()).containsExactly(project.file("a.overlay.yaml"), project.file("b.overlay.json"));
        assertThat(task.getFailOnNoMatch().get()).isFalse();
        assertThat(task.getLenientMerge().get()).isFalse();
        assertThat(project.getTasks()
                        .getByName("applyOverlays")
                        .getTaskDependencies()
                        .getDependencies(null))
                .extracting(Task::getName)
                .containsExactly("applyPetstoreOverlay");
    }

    @Test
    void theOverlayOrderTellsApartFilesWithTheSameName(@TempDir Path directory) throws IOException {
        Path a = Files.writeString(Files.createDirectory(directory.resolve("a")).resolve("overlay.yaml"), "a: 1");
        Path b = Files.writeString(Files.createDirectory(directory.resolve("b")).resolve("overlay.yaml"), "b: 1");
        Project project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("io.github.treetrail.openapi-overlay");
        ApplyOverlay task = project.getTasks()
                .register("direct", ApplyOverlay.class, t -> t.getOverlays().from(a, b))
                .get();

        List<String> order = task.getOverlayOrder();
        assertThat(order).hasSize(2).doesNotHaveDuplicates().allMatch(hash -> hash.matches("[0-9a-f]{64}"));

        task.getOverlays().setFrom(b, a);
        assertThat(task.getOverlayOrder()).containsExactly(order.get(1), order.get(0));

        // Fails only when the task runs, with a message that names the file.
        task.getOverlays().setFrom(a, directory.resolve("missing.yaml"));
        assertThat(task.getOverlayOrder()).containsExactly(order.get(0), "");
    }

    @Test
    void theLibraryVersionIsThePluginsVersion() {
        // Which dependency the configuration gets is checked by the functional tests, which resolve it.
        assertThat(OpenApiOverlayPlugin.version()).isEqualTo(System.getProperty("treetrail.version"));
    }

    @Test
    void taskNames() {
        assertThat(OpenApiOverlayPlugin.taskName("petstore")).isEqualTo("applyPetstoreOverlay");
        assertThat(OpenApiOverlayPlugin.taskName("p")).isEqualTo("applyPOverlay");
    }
}
