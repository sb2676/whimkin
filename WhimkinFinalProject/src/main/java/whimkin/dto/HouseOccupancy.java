package whimkin.dto;

import org.bson.types.ObjectId;

/** Occupancy summary for one house. */
public record HouseOccupancy(ObjectId houseId, String houseName, int residentCount, int capacity) {
    // Validation and defensive copies are intentionally deferred.
}
