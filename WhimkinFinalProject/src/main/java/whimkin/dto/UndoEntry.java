package whimkin.dto;

import org.bson.types.ObjectId;
import whimkin.model.Position;
import whimkin.exception.ValidationException;

/** The last eligible house placement. */
public record UndoEntry(ObjectId houseId, Position position) {
    public UndoEntry {
        if (houseId == null || position == null) {
            throw new ValidationException("An undo entry requires a house id and position.");
        }
    }
}
