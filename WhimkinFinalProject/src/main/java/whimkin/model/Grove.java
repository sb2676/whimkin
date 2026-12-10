package whimkin.model;

import org.bson.types.ObjectId;
import java.time.Instant;

/** A fixed-size grove. */
public record Grove(ObjectId id, String name, int width, int height, Instant createdAt) {
    // Validation and defensive copies are intentionally deferred.
}
