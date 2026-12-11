package whimkin.persistence.redis;

import java.util.Optional;
import org.bson.types.ObjectId;
import whimkin.dto.UndoEntry;

/** One derived last-house-placement entry per grove, persisted as a single-element Redis list. */
public interface UndoStore {
    /**
     * Reads the latest recorded placement without consuming it.
     *
     * @param groveId grove's MongoDB identifier
     * @return the latest placement entry, or an empty optional if absent
     */
    Optional<UndoEntry> peekUndo(ObjectId groveId);

    /**
     * Replaces the grove's previous undo entry with the successful placement.
     *
     * @param groveId grove's MongoDB identifier
     * @param entry recorded house placement
     */
    void replaceUndo(ObjectId groveId, UndoEntry entry);

    /**
     * Removes the recorded placement for the grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    void clearUndo(ObjectId groveId);
}
