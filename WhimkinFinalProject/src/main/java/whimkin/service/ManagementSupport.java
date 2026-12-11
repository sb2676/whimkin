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
    private ManagementSupport() { }

    static Grove requireGrove(MongoGroveRepository groves, ObjectId id) {
        return groves.findById(id).orElseThrow(() -> new NotFoundException("Grove " + id + " does not exist."));
    }

    static void checkTile(Grove grove, Position tile) {
        if (tile == null || tile.x() >= grove.width() || tile.y() >= grove.height()) {
            throw new ValidationException("Tile is outside the grove.");
        }
    }

    static void write(GroveAccess access, ObjectId id, Runnable operation) {
        access.markCacheDirty(id);
        try {
            operation.run();
        } catch (RuntimeException cause) {
            access.block(id);
            throw new ConsistencyException("Could not confirm write. Grove recovery is required.", cause);
        }
    }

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

    static void invalidate(GroveAccess access, CacheStore cache, ObjectId id) {
        try {
            cache.invalidateState(id);
            access.markCacheClean(id);
        } catch (RuntimeException cause) {
            access.block(id);
        }
    }
}
