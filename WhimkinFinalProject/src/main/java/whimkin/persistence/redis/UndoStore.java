package whimkin.persistence.redis;

import java.util.Optional;
import org.bson.types.ObjectId;
import whimkin.dto.UndoEntry;

/** One derived last-house-placement entry per grove, persisted as a single-element Redis list. */
public interface UndoStore {
    Optional<UndoEntry> peekUndo(ObjectId groveId);

    void replaceUndo(ObjectId groveId, UndoEntry entry);

    void clearUndo(ObjectId groveId);
}
