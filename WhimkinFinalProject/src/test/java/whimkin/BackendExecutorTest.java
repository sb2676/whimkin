package whimkin;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import whimkin.app.BackendExecutor;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests worker ordering, callback dispatch, and orderly backend shutdown.
 */
class BackendExecutorTest {
    /**
     * Checks that one worker executes tasks in order and dispatches success and failure callbacks.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    void runsInOrderOnOneWorkerAndMarshalsSuccessAndFailureCallbacks() throws Exception {
        Thread caller = Thread.currentThread();
        var callbackQueue = new LinkedBlockingQueue<Runnable>();
        var workerThreads = ConcurrentHashMap.<Thread>newKeySet();
        var order = Collections.synchronizedList(new ArrayList<Integer>());
        var outcomes = new ArrayList<String>();
        try (var backend = new BackendExecutor(callbackQueue::add)) {
            backend.submit(() -> { workerThreads.add(Thread.currentThread()); order.add(1); return "first"; },
                    result -> { assertSame(caller, Thread.currentThread()); outcomes.add(result); }, cause -> fail(cause));
            backend.submit(() -> { workerThreads.add(Thread.currentThread()); order.add(2); throw new IllegalStateException("expected"); },
                    result -> fail("Unexpected success"), cause -> { assertSame(caller, Thread.currentThread()); outcomes.add(cause.getMessage()); });
            backend.submit(() -> { workerThreads.add(Thread.currentThread()); order.add(3); return "last"; },
                    outcomes::add, cause -> fail(cause));
            for (int i = 0; i < 3; i++) {
                Runnable callback = callbackQueue.poll(5, TimeUnit.SECONDS); assertNotNull(callback); callback.run();
            }
        }
        assertEquals(List.of(1, 2, 3), order); assertEquals(List.of("first", "expected", "last"), outcomes);
        assertEquals(1, workerThreads.size()); assertFalse(workerThreads.contains(caller));
    }

    /**
     * Checks that shutdown queues cleanup without blocking the caller and rejects later
     * submissions.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    void shutdownQueuesCleanupWithoutBlockingTheCallerAndRejectsNewWork() throws Exception {
        var release = new CountDownLatch(1); var started = new CountDownLatch(1); var cleaned = new CountDownLatch(1);
        var order = Collections.synchronizedList(new ArrayList<String>());
        var backend = new BackendExecutor(callback -> { });
        try {
            backend.submit(() -> { started.countDown(); release.await(); order.add("operation"); return 1; }, value -> { }, cause -> fail(cause));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            backend.shutdown(() -> { order.add("cleanup"); cleaned.countDown(); });
            assertEquals(1, cleaned.getCount());
            assertThrows(RejectedExecutionException.class, () -> backend.submit(() -> 2, value -> { }, cause -> { }));
            release.countDown(); assertTrue(cleaned.await(5, TimeUnit.SECONDS));
            assertEquals(List.of("operation", "cleanup"), order);
        } finally { release.countDown(); backend.close(); }
    }
}
