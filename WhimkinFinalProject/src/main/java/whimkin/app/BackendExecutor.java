package whimkin.app;

import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One ordered backend queue. GUI callers supply Platform::runLater for callbacks. */
public final class BackendExecutor implements AutoCloseable {
    private final Executor callbacks;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "whimkin-backend");
        thread.setDaemon(false);
        return thread;
    });
    private boolean closed;

    public BackendExecutor(Executor callbacks) {
        this.callbacks = Objects.requireNonNull(callbacks);
    }

    public synchronized <T> void submit(Callable<T> operation, Consumer<T> success, Consumer<Throwable> failure) {
        Objects.requireNonNull(operation);
        Objects.requireNonNull(success);
        Objects.requireNonNull(failure);
        if (closed) throw new RejectedExecutionException("Backend executor is closed.");
        worker.execute(() -> {
            T value;
            try {
                value = operation.call();
            } catch (Exception cause) {
                callbacks.execute(() -> failure.accept(cause));
                return;
            }
            callbacks.execute(() -> success.accept(value));
        });
    }

    /** Queue resource cleanup after accepted calls; never wait on the JavaFX thread. */
    public synchronized void shutdown(Runnable cleanup) {
        Objects.requireNonNull(cleanup);
        if (closed) return;
        closed = true;
        worker.execute(cleanup);
        worker.shutdown();
    }

    @Override
    public void close() {
        shutdown(() -> { });
    }
}
