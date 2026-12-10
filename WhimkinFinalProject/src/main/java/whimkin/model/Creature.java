package whimkin.model;

import org.bson.types.ObjectId;

/** A forest spirit on its own tile. */
public record Creature(ObjectId id, ObjectId groveId, String name,
                       SpiritType spiritType, Appearance appearance, Position position) {
    // Validation and defensive copies are intentionally deferred.
}
