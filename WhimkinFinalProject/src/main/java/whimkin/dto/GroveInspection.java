package whimkin.dto;

import org.bson.types.ObjectId;

/** Real Redis data plus the application's current local safety flags. */
public record GroveInspection(ObjectId groveId, RedisInspection redis, boolean recovering, boolean cacheDirty) {
}
