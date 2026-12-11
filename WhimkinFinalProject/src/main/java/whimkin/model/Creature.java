package whimkin.model;

import org.bson.types.ObjectId;
import whimkin.exception.ValidationException;

/** A forest spirit on its own tile. */
public record Creature(ObjectId id, ObjectId groveId, String name,
                       SpiritType spiritType, Appearance appearance, Position position) {
    /**
     * Creates a Whimkin record with validated identity, name, spirit, appearance, and position.
     *
     * @param id MongoDB identifier of the requested record
     * @param groveId grove's MongoDB identifier
     * @param name name to display, validate, or save
     * @param spiritType Whimkin's spirit type
     * @param appearance body color and shape
     * @param position zero-based tile position
     */
    public Creature {
        name = Grove.validatedName(name);
        if (id == null || groveId == null || spiritType == null
                || appearance == null || position == null) {
            throw new ValidationException("A creature requires ids, a type, appearance, and position.");
        }
    }
}
