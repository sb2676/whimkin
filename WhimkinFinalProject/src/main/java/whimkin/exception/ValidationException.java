package whimkin.exception;

/**
 * An input fails the application's validation rules.
 */
public class ValidationException extends WhimkinException {
    /**
     * Creates an exception with the supplied message.
     *
     * @param message description of the error or operation
     */
    public ValidationException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the supplied message and underlying cause.
     *
     * @param message description of the error or operation
     * @param cause underlying failure
     */
    public ValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
