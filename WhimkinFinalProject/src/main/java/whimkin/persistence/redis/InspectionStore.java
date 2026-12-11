package whimkin.persistence.redis;

import org.bson.types.ObjectId;
import whimkin.dto.RedisInspection;

/** Raw Redis inspection plus the explicitly invoked, grove-scoped grid-loss demo. */
public interface InspectionStore {
    /**
     * Reads occupancy, undo, cache contents, and TTL without modifying them.
     *
     * @param groveId grove's MongoDB identifier
     * @return the raw Redis data and associated inspection metadata
     */
    RedisInspection inspect(ObjectId groveId);

    /** Demo operation: delete only this grove's derived occupancy key. */
    default void simulateGridLoss(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis loss simulation is unavailable for this store.");
    }
}
