package whimkin.exception;

/**
 * Base exception for errors reported by the Whimkin application.
 */
public class WhimkinException extends RuntimeException {
    /**
     * Creates an exception with the supplied message.
     *
     * @param message description of the error or operation
     */
    public WhimkinException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the supplied message and underlying cause.
     *
     * @param message description of the error or operation
     * @param cause underlying failure
     */
    public WhimkinException(String message, Throwable cause) {
        super(message, cause);
    }
}
