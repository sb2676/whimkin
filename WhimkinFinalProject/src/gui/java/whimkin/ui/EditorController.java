package whimkin.ui;

import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javafx.application.Platform;
import whimkin.app.BackendExecutor;

/** The GUI's single entry point for backend calls, including application open/close. */
public final class EditorController implements AutoCloseable {
    private final BackendExecutor backend = new BackendExecutor(Platform::runLater);

    public <T> void submit(Callable<T> operation, Consumer<T> success, Consumer<Throwable> failure) {
        backend.submit(operation, success, failure);
    }

    public void shutdown(Runnable cleanup) {
        backend.shutdown(cleanup);
    }

    @Override
    public void close() {
        backend.close();
    }
}
