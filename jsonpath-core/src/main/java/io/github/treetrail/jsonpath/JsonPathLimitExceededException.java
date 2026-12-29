package io.github.treetrail.jsonpath;

/**
 * Thrown when running a query exceeds one of its {@link EvaluationLimits}, or when a regular expression that
 * {@code match()} or {@code search()} reads from the document is too large. The run has no result then; in
 * particular, it does not mean that nothing was found.
 */
public final class JsonPathLimitExceededException extends JsonPathEvaluationException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message which limit was exceeded
     */
    public JsonPathLimitExceededException(String message) {
        super(message);
    }
}
