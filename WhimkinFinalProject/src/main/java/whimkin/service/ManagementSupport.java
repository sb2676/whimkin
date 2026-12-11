package whimkin.service;

import org.bson.types.ObjectId;
import whimkin.exception.ConsistencyException;
import whimkin.exception.NotFoundException;
import whimkin.exception.ValidationException;
import whimkin.model.Grove;
import whimkin.model.Position;
import whimkin.persistence.mongo.MongoGroveRepository;
import whimkin.persistence.redis.CacheStore;
import java.util.function.BooleanSupplier;
import com.mongodb.MongoWriteException;
import whimkin.exception.ConflictException;

/** Shared write checks; callers hold the grove lock. */
final class ManagementSupport {
    /**
     * Prevents instantiation of this utility class.
     */
    private ManagementSupport() { }

    /**
     * Loads a grove or reports that it no longer exists.
     *
     * @param groves repository for saved groves
     * @param id MongoDB identifier of the requested record
     * @return the saved grove
     */
    static Grove requireGrove(MongoGroveRepository groves, ObjectId id) {
        return groves.findById(id).orElseThrow(() -> new NotFoundException("Grove " + id + " does not exist."));
    }

    /**
     * Checks that a position lies within the grove's dimensions.
     *
     * @param grove grove record
     * @param tile zero-based tile coordinates
     */
    static void checkTile(Grove grove, Position tile) {
        if (tile == null || tile.x() >= grove.width() || tile.y() >= grove.height()) {
            throw new ValidationException("Tile is outside the grove.");
        }
    }

    /**
     * Executes a write while marking the cache dirty and blocks edits on an uncertain result.
     *
     * @param access per-grove readiness and locking
     * @param id MongoDB identifier of the requested record
     * @param operation backend work to perform
     */
    static void write(GroveAccess access, ObjectId id, Runnable operation) {
        access.markCacheDirty(id);
        try {
            operation.run();
        } catch (RuntimeException cause) {
            access.block(id);
            throw new ConsistencyException("Could not confirm write. Grove recovery is required.", cause);
        }
    }

    /**
     * Requires a conditional database write to have matched its target.
     *
     * @param matched whether the database write matched its target
     */
    static void confirmed(boolean matched) {
        if (!matched) throw new ConsistencyException("Object changed or disappeared during the operation.");
    }

    /** A zero match or server write error is a definite rejection; transport failures are uncertain. */
    static void move(GroveAccess access, ObjectId groveId, ObjectId objectId, Position destination,
                     GridService grid, CacheStore cache, BooleanSupplier update) {
        access.markCacheDirty(groveId);
        boolean matched;
        String rejection="Object changed or disappeared during the move.";
        try {
            matched=update.getAsBoolean();
        } catch(MongoWriteException rejected) {
            matched=false;
            rejection="MongoDB rejected the move: "+rejected.getError().getMessage();
        } catch(RuntimeException uncertain) {
            access.block(groveId);
            throw new ConsistencyException("Could not confirm move. Grove recovery is required.",uncertain);
        }
        if(!matched) {
            // Release only our destination. Never release the source of a rejected move.
            grid.release(groveId,destination,objectId);
            invalidate(access,cache,groveId);
            grid.verify(groveId);
            if(access.isRecovering(groveId))throw new ConsistencyException("Move rejected; cache cleanup failed. Grove recovery is required.");
            throw new ConflictException(rejection+" Destination reservation released.");
        }
    }

    /**
     * Invalidates the cached snapshot and blocks writes if cleanup fails.
     *
     * @param access per-grove readiness and locking
     * @param cache Redis cache store
     * @param id MongoDB identifier of the requested record
     */
    static void invalidate(GroveAccess access, CacheStore cache, ObjectId id) {
        try {
            cache.invalidateState(id);
            access.markCacheClean(id);
        } catch (RuntimeException cause) {
            access.block(id);
        }
    }
}
