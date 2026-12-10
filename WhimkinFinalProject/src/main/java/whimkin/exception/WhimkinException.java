package whimkin.exception;

public class WhimkinException extends RuntimeException {
    public WhimkinException(String message) {
        super(message);
    }

    public WhimkinException(String message, Throwable cause) {
        super(message, cause);
    }
}
