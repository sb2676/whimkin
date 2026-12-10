package whimkin.dto;

import org.bson.types.ObjectId;
import whimkin.model.Position;

/** The last eligible house placement. */
public record UndoEntry(ObjectId houseId, Position position) {
    // Validation and defensive copies are intentionally deferred.
}
