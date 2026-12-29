/**
 * OpenAPI Overlay (Overlay Specification 1.0, 1.1 and 1.2) for Jackson 2 trees, with RFC 9535 JSONPath targets.
 * For Jackson 3 trees, see the module {@code io.github.treetrail.openapi.overlay.jackson3}.
 *
 * <pre>{@code
 * Overlay overlay = Overlay.read(Path.of("codegen.overlay.yaml"));
 * JsonNode openApi = OverlayDocuments.read(Path.of("openapi.yaml"));
 * OverlayResult result = overlay.applyTo(openApi, OverlayOptions.DEFAULT.withFailOnNoMatch(true));
 * OverlayDocuments.write(result.document(), Path.of("build/openapi.yaml"));
 * }</pre>
 *
 * <p>{@link io.github.treetrail.openapi.overlay.Overlay} reads and validates an overlay,
 * {@link io.github.treetrail.openapi.overlay.OverlayDocuments} reads and writes JSON and YAML documents, and
 * {@link io.github.treetrail.openapi.overlay.OverlayCommand} applies overlays from the command line, for example
 * in a build before a code generator.
 *
 * <p>Treetrail creates the records of this package; they may gain components in a minor version. Read them through
 * their accessors.
 */
@NullMarked
package io.github.treetrail.openapi.overlay;

import org.jspecify.annotations.NullMarked;
