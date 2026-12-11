package whimkin.dto;

import java.util.Map;
import whimkin.model.SpiritType;

/** Summary counts for one grove. */
public record GroveStatistics(Map<SpiritType, Long> creatureCountsByType, long houseCount,
                              long occupiedCapacity, long vacantCapacity) {
    /**
     * Creates immutable grove statistics from creature counts and house capacity totals.
     *
     * @param creatureCountsByType saved creature counts by spirit type
     * @param houseCount number of cottages in the grove
     * @param occupiedCapacity total number of assigned resident slots
     * @param vacantCapacity total number of available resident slots
     */
    public GroveStatistics {
        creatureCountsByType = Map.copyOf(creatureCountsByType);
        if (houseCount < 0 || occupiedCapacity < 0 || vacantCapacity < 0
                || creatureCountsByType.values().stream().anyMatch(count -> count < 0)) {
            throw new whimkin.exception.ValidationException("Statistics cannot contain negative counts.");
        }
    }

    /**
     * Sums the counts across all spirit types.
     *
     * @return the number of saved creatures
     */
    public long creatureTotal() {
        return creatureCountsByType.values().stream().mapToLong(Long::longValue).sum();
    }

    /**
     * Subtracts the saved creatures and houses from the grove's tile count.
     *
     * @param width grove width in tiles
     * @param height grove height in tiles
     * @return the number of tiles with no creature or cottage
     */
    public long emptyTileCount(int width, int height) {
        long empty = (long) width * height - creatureTotal() - houseCount;
        if (width < 1 || width > 50 || height < 1 || height > 50 || empty < 0) {
            throw new whimkin.exception.ValidationException("Invalid dimensions or object counts for this grove.");
        }
        return empty;
    }
}
