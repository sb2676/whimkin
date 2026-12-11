package whimkin.persistence.redis;

import org.bson.types.ObjectId;
import whimkin.dto.RedisInspection;

/** Raw Redis inspection plus the explicitly invoked, grove-scoped grid-loss demo. */
public interface InspectionStore {
    RedisInspection inspect(ObjectId groveId);

    /** Demo operation: delete only this grove's derived occupancy key. */
    default void simulateGridLoss(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis loss simulation is unavailable for this store.");
    }
}
