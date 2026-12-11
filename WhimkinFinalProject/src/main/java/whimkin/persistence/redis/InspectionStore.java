package whimkin.persistence.redis;

import org.bson.types.ObjectId;
import whimkin.dto.RedisInspection;

/** Read-only access to the actual Redis keys, separate from cached application state. */
public interface InspectionStore {
    RedisInspection inspect(ObjectId groveId);
}
