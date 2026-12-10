package whimkin.exception;

public class ConsistencyException extends WhimkinException {
    public ConsistencyException(String message) {
        super(message);
    }

    public ConsistencyException(String message, Throwable cause) {
        super(message, cause);
    }
}
