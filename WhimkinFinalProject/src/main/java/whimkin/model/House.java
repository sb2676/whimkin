package whimkin.model;

import org.bson.types.ObjectId;
import java.util.List;

/** A house and its resident references. */
public record House(ObjectId id, ObjectId groveId, String name,
                    Position position, int capacity, List<ObjectId> residentIds) {
    // Validation and defensive copies are intentionally deferred.
}
