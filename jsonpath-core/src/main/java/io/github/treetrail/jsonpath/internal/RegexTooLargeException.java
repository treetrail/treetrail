package io.github.treetrail.jsonpath.internal;

/**
 * Thrown for a valid I-Regexp that exceeds a limit of this implementation. The caller turns it into an
 * exception of the API: the limit must not look like an expression that does not match.
 */
public final class RegexTooLargeException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String message;

    RegexTooLargeException(String limit) {
        super(null, null, false, false);
        this.message = "Regular expression is too large: more than " + limit;
    }

    @Override
    public String getMessage() {
        return message;
    }
}
