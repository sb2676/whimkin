package whimkin.persistence.redis;

import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import whimkin.model.Position;

/** Derived tile ownership, shared by creatures and houses. */
public interface GridStore {
    /**
     * Checks whether an occupancy record exists for the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return {@code true} if the grove has a grid key
     */
    boolean gridExists(ObjectId groveId);

    /**
     * Claims a tile only when it has no existing owner.
     *
     * @param groveId grove's MongoDB identifier
     * @param position zero-based tile position
     * @param objectId MongoDB identifier of the tile owner
     * @return {@code true} if the previously empty tile was reserved
     */
    boolean reserve(ObjectId groveId, Position position, ObjectId objectId);

    /**
     * Looks up the recorded owner of a tile.
     *
     * @param groveId grove's MongoDB identifier
     * @param position zero-based tile position
     * @return the tile owner's ID, or an empty optional if the tile is free
     */
    Optional<ObjectId> ownerAt(ObjectId groveId, Position position);

    /**
     * Removes the tile's entry from the grove's occupancy data.
     *
     * @param groveId grove's MongoDB identifier
     * @param position zero-based tile position
     */
    void removeTile(ObjectId groveId, Position position);

    /**
     * Reads the current tile-to-owner mapping.
     *
     * @param groveId grove's MongoDB identifier
     * @return the recorded tile owners
     */
    Map<Position, ObjectId> readGrid(ObjectId groveId);

    /**
     * Writes the supplied tile-to-owner mappings for the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @param occupancy tile-to-owner mapping
     */
    void writeGrid(ObjectId groveId, Map<Position, ObjectId> occupancy);

    /**
     * Clears all recorded tile owners in the grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    void clearGrid(ObjectId groveId);
}
