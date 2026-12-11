package whimkin.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import org.bson.types.ObjectId;
import whimkin.exception.ConsistencyException;

/** Holds the lock and status for each grove for the lifetime of the application. */
public final class GroveAccess {
    private final ConcurrentMap<ObjectId, State> groves = new ConcurrentHashMap<>();
    // Fixed locks survive status removal, including threads already waiting for a deleted grove.
    private final ReentrantLock[] locks = new ReentrantLock[64];

    public GroveAccess() {
        java.util.Arrays.setAll(locks, ignored -> new ReentrantLock());
    }

    ReentrantLock lock(ObjectId groveId) {
        return locks[Math.floorMod(groveId.hashCode(), locks.length)];
    }

    boolean isRecovering(ObjectId groveId) {
        State state = groves.get(groveId);
        return state == null || state.recovering;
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
        State state = groves.get(groveId);
        return state == null || state.cacheDirty;
    }

    void forget(ObjectId groveId) {
        groves.remove(groveId);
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
        private volatile boolean recovering = true;
        private volatile boolean cacheDirty = true;
    }
}
