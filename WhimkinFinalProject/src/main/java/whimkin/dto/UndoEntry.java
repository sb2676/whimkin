package whimkin.dto;

import org.bson.types.ObjectId;
import whimkin.model.Position;
import whimkin.exception.ValidationException;

/** The last eligible house placement. */
public record UndoEntry(ObjectId houseId, Position position) {
    /**
     * Creates a placement record for the given cottage and its original tile.
     *
     * @param houseId cottage's MongoDB identifier
     * @param position zero-based tile position
     */
    public UndoEntry {
        if (houseId == null || position == null) {
            throw new ValidationException("An undo entry requires a house id and position.");
        }
    }
}
