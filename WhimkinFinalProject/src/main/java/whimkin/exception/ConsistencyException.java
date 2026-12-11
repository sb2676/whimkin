package whimkin.exception;

/**
 * An operation detected inconsistent state or could not confirm a database change.
 */
public class ConsistencyException extends WhimkinException {
    /**
     * Creates an exception with the supplied message.
     *
     * @param message description of the error or operation
     */
    public ConsistencyException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the supplied message and underlying cause.
     *
     * @param message description of the error or operation
     * @param cause underlying failure
     */
    public ConsistencyException(String message, Throwable cause) {
        super(message, cause);
    }
}
