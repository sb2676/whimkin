package whimkin.dto;

import java.util.Map;
import whimkin.model.SpiritType;

/** Summary counts for one grove. */
public record GroveStatistics(Map<SpiritType, Long> creatureCountsByType, long houseCount,
                              long occupiedCapacity, long vacantCapacity) {
    // Validation and defensive copies are intentionally deferred.
}
