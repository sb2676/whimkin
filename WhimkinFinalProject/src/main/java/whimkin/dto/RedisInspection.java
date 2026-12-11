package whimkin.dto;

import java.util.Map;
import java.util.Optional;

/** Raw Redis values captured together without refreshing, repairing, or decoding them. */
public record RedisInspection(Map<String, String> gridHash, Optional<String> undoJson,
                              Optional<String> cachedStateJson, long cacheTtlSeconds) {
    public RedisInspection {
        gridHash = Map.copyOf(gridHash);
        java.util.Objects.requireNonNull(undoJson);
        java.util.Objects.requireNonNull(cachedStateJson);
    }

    public boolean cachePresent() {
        return cachedStateJson.isPresent();
    }
}
