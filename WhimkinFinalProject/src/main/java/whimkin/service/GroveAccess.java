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

    /**
     * Initializes the stable lock pool used to serialize edits by grove.
     */
    public GroveAccess() {
        java.util.Arrays.setAll(locks, ignored -> new ReentrantLock());
    }

    /**
     * Selects the stable lock for operations on a grove ID.
     *
     * @param groveId grove's MongoDB identifier
     * @return the stable lock associated with the grove ID
     */
    ReentrantLock lock(ObjectId groveId) {
        return locks[Math.floorMod(groveId.hashCode(), locks.length)];
    }

    /**
     * Checks whether the grove is blocked pending recovery.
     *
     * @param groveId grove's MongoDB identifier
     * @return {@code true} if grove edits are blocked
     */
    boolean isRecovering(ObjectId groveId) {
        State state = groves.get(groveId);
        return state == null || state.recovering;
    }

    /**
     * Rejects an edit when the grove has not been marked ready.
     *
     * @param groveId grove's MongoDB identifier
     */
    void requireReady(ObjectId groveId) {
        if (isRecovering(groveId)) {
            throw new ConsistencyException("Grove " + groveId + " requires recovery before writes.");
        }
    }

    /**
     * Marks the grove snapshot unsafe for cached reads.
     *
     * @param groveId grove's MongoDB identifier
     */
    void markCacheDirty(ObjectId groveId) {
        state(groveId).cacheDirty = true;
    }

    /**
     * Checks whether cached reads must bypass the grove snapshot.
     *
     * @param groveId grove's MongoDB identifier
     * @return {@code true} if cached reads must be bypassed
     */
    boolean isCacheDirty(ObjectId groveId) {
        State state = groves.get(groveId);
        return state == null || state.cacheDirty;
    }

    /**
     * Removes tracked readiness and cache status for a deleted grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    void forget(ObjectId groveId) {
        groves.remove(groveId);
    }

    /**
     * Marks the grove cache safe to use again.
     *
     * @param groveId grove's MongoDB identifier
     */
    void markCacheClean(ObjectId groveId) {
        state(groveId).cacheDirty = false;
    }

    /**
     * Blocks edits and marks the cache dirty until reconciliation succeeds.
     *
     * @param groveId grove's MongoDB identifier
     */
    void block(ObjectId groveId) {
        State state = state(groveId);
        state.recovering = true;
        state.cacheDirty = true;
    }

    /**
     * Re-enables grove writes after successful reconciliation.
     *
     * @param groveId grove's MongoDB identifier
     */
    void markReady(ObjectId groveId) {
        State state = state(groveId);
        state.cacheDirty = false;
        state.recovering = false;
    }

    /**
     * Gets or initializes the grove's mutable status.
     *
     * @param groveId grove's MongoDB identifier
     * @return the mutable status for the grove
     */
    private State state(ObjectId groveId) {
        return groves.computeIfAbsent(groveId, ignored -> new State());
    }

    /**
     * Mutable readiness and cache flags associated with a grove.
     */
    private static final class State {
        private volatile boolean recovering = true;
        private volatile boolean cacheDirty = true;
    }
}
