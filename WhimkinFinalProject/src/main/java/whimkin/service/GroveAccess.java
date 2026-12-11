package whimkin.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import org.bson.types.ObjectId;
import whimkin.exception.ConsistencyException;

/** Holds the lock and status for each grove for the lifetime of the application. */
public final class GroveAccess {
    private final ConcurrentMap<ObjectId, State> groves = new ConcurrentHashMap<>();

    ReentrantLock lock(ObjectId groveId) {
        return state(groveId).lock;
    }

    boolean isRecovering(ObjectId groveId) {
        return state(groveId).recovering;
    }

    void requireReady(ObjectId groveId) {
        if (isRecovering(groveId)) {
            throw new ConsistencyException("Grove " + groveId + " requires recovery before writes.");
        }
    }

    void markCacheDirty(ObjectId groveId) {
        state(groveId).cacheDirty = true;
    }

    boolean isCacheDirty(ObjectId groveId) {
        return state(groveId).cacheDirty;
    }

    void markCacheClean(ObjectId groveId) {
        state(groveId).cacheDirty = false;
    }

    void block(ObjectId groveId) {
        State state = state(groveId);
        state.recovering = true;
        state.cacheDirty = true;
    }

    void markReady(ObjectId groveId) {
        State state = state(groveId);
        state.cacheDirty = false;
        state.recovering = false;
    }

    private State state(ObjectId groveId) {
        return groves.computeIfAbsent(groveId, ignored -> new State());
    }

    private static final class State {
        private final ReentrantLock lock = new ReentrantLock();
        private volatile boolean recovering = true;
        private volatile boolean cacheDirty = true;
    }
}
