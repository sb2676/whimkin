package whimkin.model;

import org.bson.types.ObjectId;
import whimkin.exception.ValidationException;

/** A forest spirit on its own tile. */
public record Creature(ObjectId id, ObjectId groveId, String name,
                       SpiritType spiritType, Appearance appearance, Position position) {
    public Creature {
        name = Grove.validatedName(name);
        if (id == null || groveId == null || spiritType == null
                || appearance == null || position == null) {
            throw new ValidationException("A creature requires ids, a type, appearance, and position.");
        }
    }
}
