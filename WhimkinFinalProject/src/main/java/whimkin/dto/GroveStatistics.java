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

    public long creatureTotal() {
        return creatureCountsByType.values().stream().mapToLong(Long::longValue).sum();
    }

    public long emptyTileCount(int width, int height) {
        long empty = (long) width * height - creatureTotal() - houseCount;
        if (width < 1 || width > 50 || height < 1 || height > 50 || empty < 0) {
            throw new whimkin.exception.ValidationException("Invalid dimensions or object counts for this grove.");
        }
        return empty;
    }
}
