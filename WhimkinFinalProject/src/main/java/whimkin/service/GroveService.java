package whimkin.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.bson.types.ObjectId;
import whimkin.exception.ConsistencyException;
import whimkin.model.Grove;
import whimkin.dto.GroveState;
import whimkin.persistence.redis.GroveStateJson;
import whimkin.persistence.mongo.MongoGroveRepository;
import whimkin.persistence.mongo.MongoCreatureRepository;
import whimkin.persistence.mongo.MongoHouseRepository;
import java.util.List;
import static whimkin.service.ManagementSupport.*;
import whimkin.persistence.redis.CacheStore;
import whimkin.persistence.redis.GridStore;
import whimkin.persistence.redis.UndoStore;

/** Grove lifecycle and grove-state reads. */
public final class GroveService {
    private final GroveAccess access;
    private final MongoGroveRepository groves;
    private final GridStore grid;
    private final UndoStore undo;
    private final CacheStore cache;
    private final MongoCreatureRepository creatures;
    private final MongoHouseRepository houses;
    private final int cacheTtlSeconds;

    /**
     * Connects grove management to its repositories, Redis stores, and cache policy.
     *
     * @param access per-grove readiness and locking
     * @param groves repository for saved groves
     * @param creatures repository for saved creatures
     * @param houses repository for saved houses
     * @param grid Redis occupancy store
     * @param undo Redis placement undo store
     * @param cache Redis cache store
     */
    public GroveService(GroveAccess access, MongoGroveRepository groves,
                        MongoCreatureRepository creatures, MongoHouseRepository houses,
                        GridStore grid, UndoStore undo, CacheStore cache) {
        this(access, groves, creatures, houses, grid, undo, cache, 30);
    }

    /**
     * Connects grove management to its repositories, Redis stores, and cache policy.
     *
     * @param access per-grove readiness and locking
     * @param groves repository for saved groves
     * @param creatures repository for saved creatures
     * @param houses repository for saved houses
     * @param grid Redis occupancy store
     * @param undo Redis placement undo store
     * @param cache Redis cache store
     * @param cacheTtlSeconds cache lifetime in seconds
     */
    public GroveService(GroveAccess access, MongoGroveRepository groves,
                        MongoCreatureRepository creatures, MongoHouseRepository houses,
                        GridStore grid, UndoStore undo, CacheStore cache, int cacheTtlSeconds) {
        if (cacheTtlSeconds < 1) throw new IllegalArgumentException("Cache TTL must be positive.");
        this.access = access;
        this.groves = groves;
        this.grid = grid;
        this.undo = undo;
        this.cache = cache;
        this.creatures = creatures;
        this.houses = houses;
        this.cacheTtlSeconds = cacheTtlSeconds;
    }

    /**
     * Saves a new empty grove with the requested dimensions.
     *
     * @param name name to display, validate, or save
     * @param width grove width in tiles
     * @param height grove height in tiles
     * @return the newly saved grove
     */
    public Grove createGrove(String name, int width, int height) {
        ObjectId id = new ObjectId();
        Grove grove = new Grove(id, name, width, height, Instant.now().truncatedTo(ChronoUnit.MILLIS));
        var lock = access.lock(id);
        lock.lock();
        try {
            access.block(id);
            try {
                groves.insert(grove);
            } catch (RuntimeException cause) {
                throw new ConsistencyException("Could not confirm creation of grove " + id + ".", cause);
            }
            try {
                grid.clearGrid(id);
                undo.clearUndo(id);
                cache.invalidateState(id);
                access.markReady(id);
            } catch (RuntimeException cause) {
                // MongoDB confirmed creation. Leave the grove blocked and report the saved result.
                access.block(id);
            }
            return grove;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Checks whether edits are blocked while a grove awaits recovery.
     *
     * @param groveId grove's MongoDB identifier
     * @return {@code true} if grove edits are blocked
     */
    public boolean isRecovering(ObjectId groveId) {
        return access.isRecovering(groveId);
    }

    /**
     * Returns the saved groves from MongoDB.
     *
     * @return the saved groves from MongoDB
     */
    public List<Grove> listGroves() {
        return groves.findAll();
    }

    /**
     * Looks up a saved grove for browsing or editing.
     *
     * @param groveId grove's MongoDB identifier
     * @return the saved grove
     */
    public Grove selectGrove(ObjectId groveId) {
        return requireGrove(groves, groveId);
    }

    /**
     * Reads a valid cached snapshot or assembles one from MongoDB.
     *
     * @param groveId grove's MongoDB identifier
     * @return the loaded grove and its saved occupants
     */
    public GroveState getState(ObjectId groveId) {
        // Recovery changes only Redis; MongoDB reads remain available while it runs.
        if (access.isRecovering(groveId)) return readMongoState(groveId);
        var lock = access.lock(groveId);
        lock.lock();
        try {
            if (access.isRecovering(groveId)) return readMongoState(groveId);
            requireGrove(groves, groveId);
            if (!access.isCacheDirty(groveId)) {
                try {
                    var json = cache.readState(groveId);
                    if (json.isPresent()) {
                        GroveState state = GroveStateJson.decode(json.get());
                        if (!state.grove().id().equals(groveId)) {
                            throw new IllegalArgumentException("Cached state belongs to another grove.");
                        }
                        return state;
                    }
                } catch (RuntimeException unavailableOrMalformed) {
                    access.markCacheDirty(groveId);
                }
            }
            GroveState state = readMongoState(groveId);
            try {
                cache.writeState(groveId, GroveStateJson.encode(state), cacheTtlSeconds);
                access.markCacheClean(groveId);
            } catch (RuntimeException unavailable) {
                // Cache failure must not prevent authoritative reads or allow an old cache hit.
                access.markCacheDirty(groveId);
            }
            return state;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Assembles a grove snapshot from its authoritative records.
     *
     * @param groveId grove's MongoDB identifier
     * @return the assembled grove snapshot
     */
    private GroveState readMongoState(ObjectId groveId) {
        return new GroveState(requireGrove(groves, groveId), creatures.findByGrove(groveId), houses.findByGrove(groveId));
    }

    /**
     * Validates and saves the grove name, then invalidates its cached snapshot.
     *
     * @param groveId grove's MongoDB identifier
     * @param name name to display, validate, or save
     * @return the saved grove
     */
    public Grove renameGrove(ObjectId groveId, String name) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            Grove old = requireGrove(groves, groveId);
            access.requireReady(groveId);
            Grove renamed = new Grove(groveId, name, old.width(), old.height(), old.createdAt());
            write(access, groveId, () -> confirmed(groves.rename(groveId, renamed.name())));
            invalidate(access, cache, groveId);
            return renamed;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Deletes the grove's houses and creatures before removing the grove and Redis state.
     *
     * @param groveId grove's MongoDB identifier
     */
    public void deleteGrove(ObjectId groveId) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            write(access, groveId, () -> {
                // Remove resident references before creatures, and children before their grove.
                houses.deleteByGrove(groveId);
                creatures.deleteByGrove(groveId);
                confirmed(groves.delete(groveId));
            });
            access.forget(groveId);
            try {
                grid.clearGrid(groveId);
                undo.clearUndo(groveId);
                cache.invalidateState(groveId);
            } catch (RuntimeException cause) {
                throw new ConsistencyException("Grove deleted; Redis cleanup could not be completed.", cause);
            }
        } finally {
            lock.unlock();
        }
    }
}
