package whimkin.dto;

import org.bson.types.ObjectId;

/** Occupancy summary for one house. */
public record HouseOccupancy(ObjectId houseId, String houseName, int residentCount, int capacity) {
    /**
     * Creates occupancy data for a cottage and validates its resident count and capacity.
     *
     * @param houseId cottage's MongoDB identifier
     * @param houseName name of the cottage
     * @param residentCount number of residents assigned to the cottage
     * @param capacity number of resident slots
     */
    public HouseOccupancy {
        if (houseId == null || houseName == null || capacity != 2 || residentCount < 0 || residentCount > capacity) {
            throw new whimkin.exception.ValidationException("Invalid house occupancy.");
        }
    }

    /**
     * Calculates the number of unfilled resident slots.
     *
     * @return the number of unfilled resident slots
     */
    public int vacantCapacity() {
        return capacity - residentCount;
    }
}
