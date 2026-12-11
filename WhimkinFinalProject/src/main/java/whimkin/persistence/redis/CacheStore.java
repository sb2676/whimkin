package whimkin.persistence.redis;

import java.util.Optional;
import org.bson.types.ObjectId;

/** Cached grove JSON; never the authoritative state. */
public interface CacheStore {
    /**
     * Looks up the cached JSON snapshot of a grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return the cached JSON, or an empty optional on a cache miss
     */
    Optional<String> readState(ObjectId groveId);

    /**
     * Stores a JSON snapshot with the supplied expiration time.
     *
     * @param groveId grove's MongoDB identifier
     * @param json JSON document to decode or store
     * @param ttlSeconds cache lifetime in seconds
     */
    void writeState(ObjectId groveId, String json, int ttlSeconds);

    /**
     * Removes the cached snapshot for a grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    void invalidateState(ObjectId groveId);
}
