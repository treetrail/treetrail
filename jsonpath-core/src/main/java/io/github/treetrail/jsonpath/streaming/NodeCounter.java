package io.github.treetrail.jsonpath.streaming;

import io.github.treetrail.jsonpath.JsonPathLimitExceededException;

/**
 * Counts the nodes of a value while {@link JsonEvents#readValue} builds it, and stops it at the limit of
 * {@link StreamingQuery#withMaxBufferedNodes}.
 *
 * <p><strong>Experimental,</strong> like the whole package.
 */
public interface NodeCounter {

    /**
     * Counts one node: an object, an array or a scalar.
     *
     * @throws JsonPathLimitExceededException if the query would hold more nodes than it may
     */
    void count();
}
