package whimkin.dto;

import org.bson.types.ObjectId;

/** Occupancy summary for one house. */
public record HouseOccupancy(ObjectId houseId, String houseName, int residentCount, int capacity) {
    public HouseOccupancy {
        if (houseId == null || houseName == null || capacity != 2 || residentCount < 0 || residentCount > capacity) {
            throw new whimkin.exception.ValidationException("Invalid house occupancy.");
        }
    }

    public int vacantCapacity() {
        return capacity - residentCount;
    }
}
