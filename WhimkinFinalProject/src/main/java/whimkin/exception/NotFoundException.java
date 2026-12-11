package whimkin.exception;

/**
 * A requested grove, Whimkin, cottage, or undo entry does not exist.
 */
public class NotFoundException extends WhimkinException {
    /**
     * Creates an exception with the supplied message.
     *
     * @param message description of the error or operation
     */
    public NotFoundException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the supplied message and underlying cause.
     *
     * @param message description of the error or operation
     * @param cause underlying failure
     */
    public NotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
