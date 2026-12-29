/**
 * Queries over JSON that is read as a stream, for documents too large to load as a tree.
 *
 * <p><strong>Experimental:</strong> unlike the rest of the module, this package may change incompatibly in a minor
 * version. Changes are noted in the changelog.
 *
 * <p>{@link io.github.treetrail.jsonpath.streaming.StreamingQuery} runs a query over the
 * {@link io.github.treetrail.jsonpath.streaming.JsonEvents events} of a JSON parser and returns a
 * {@link io.github.treetrail.jsonpath.streaming.NodeCursor}, which finds the selected nodes one after the other.
 * How much of the document it has to hold meanwhile depends on the query, see
 * {@link io.github.treetrail.jsonpath.streaming.Buffering}.
 */
@NullMarked
package io.github.treetrail.jsonpath.streaming;

import org.jspecify.annotations.NullMarked;
