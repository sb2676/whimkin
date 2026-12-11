package whimkin.service;

import org.bson.types.ObjectId;
import whimkin.exception.ConsistencyException;
import whimkin.exception.NotFoundException;
import whimkin.exception.ValidationException;
import whimkin.model.Grove;
import whimkin.model.Position;
import whimkin.persistence.mongo.MongoGroveRepository;
import whimkin.persistence.redis.CacheStore;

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

    static void invalidate(GroveAccess access, CacheStore cache, ObjectId id) {
        try {
            cache.invalidateState(id);
            access.markCacheClean(id);
        } catch (RuntimeException cause) {
            access.block(id);
        }
    }
}
