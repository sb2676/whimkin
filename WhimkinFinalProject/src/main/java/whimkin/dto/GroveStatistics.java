package whimkin.dto;

import java.util.Map;
import whimkin.model.SpiritType;

/** Summary counts for one grove. */
public record GroveStatistics(Map<SpiritType, Long> creatureCountsByType, long houseCount,
                              long occupiedCapacity, long vacantCapacity) {
    public GroveStatistics {
        creatureCountsByType = Map.copyOf(creatureCountsByType);
        if (houseCount < 0 || occupiedCapacity < 0 || vacantCapacity < 0
                || creatureCountsByType.values().stream().anyMatch(count -> count < 0)) {
            throw new whimkin.exception.ValidationException("Statistics cannot contain negative counts.");
        }
    }
}
