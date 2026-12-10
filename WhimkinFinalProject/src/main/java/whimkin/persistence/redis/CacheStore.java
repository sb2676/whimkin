package whimkin.persistence.redis;

import java.util.Optional;
import org.bson.types.ObjectId;

/** Cached grove JSON; never the authoritative state. */
public interface CacheStore {
    Optional<String> readState(ObjectId groveId);

    void writeState(ObjectId groveId, String json, int ttlSeconds);

    void invalidateState(ObjectId groveId);
}
