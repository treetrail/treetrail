/**
 * JSONPath (RFC 9535) for Java.
 */
module io.github.treetrail.jsonpath {
    requires static transitive org.jspecify;

    exports io.github.treetrail.jsonpath;
    exports io.github.treetrail.jsonpath.streaming;
}
