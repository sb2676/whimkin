package whimkin.dto;

import java.util.Map;
import java.util.Optional;

/** Raw Redis values captured together without refreshing, repairing, or decoding them. */
public record RedisInspection(Map<String, String> gridHash, Optional<String> undoJson,
                              Optional<String> cachedStateJson, long cacheTtlSeconds) {
    /**
     * Creates an inspection snapshot with a defensive copy of the occupancy fields.
     *
     * @param gridHash raw tile fields mapped to owner IDs
     * @param undoJson raw undo JSON, when present
     * @param cachedStateJson raw cached grove JSON, when present
     * @param cacheTtlSeconds cache lifetime in seconds
     */
    public RedisInspection {
        gridHash = Map.copyOf(gridHash);
        java.util.Objects.requireNonNull(undoJson);
        java.util.Objects.requireNonNull(cachedStateJson);
    }

    /**
     * Checks whether Redis reported a cached grove snapshot.
     *
     * @return {@code true} when a cached value is present
     */
    public boolean cachePresent() {
        return cachedStateJson.isPresent();
    }
}
