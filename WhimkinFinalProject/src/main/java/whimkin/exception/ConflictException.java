package whimkin.exception;

/**
 * An edit conflicts with the current grove state or a domain rule.
 */
public class ConflictException extends WhimkinException {
    /**
     * Creates an exception with the supplied message.
     *
     * @param message description of the error or operation
     */
    public ConflictException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the supplied message and underlying cause.
     *
     * @param message description of the error or operation
     * @param cause underlying failure
     */
    public ConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}
