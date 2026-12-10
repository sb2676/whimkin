package whimkin.persistence.redis;

import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import whimkin.model.Position;

/** Derived tile ownership, shared by creatures and houses. */
public interface GridStore {
    boolean gridExists(ObjectId groveId);

    boolean reserve(ObjectId groveId, Position position, ObjectId objectId);

    Optional<ObjectId> ownerAt(ObjectId groveId, Position position);

    void removeTile(ObjectId groveId, Position position);

    Map<Position, ObjectId> readGrid(ObjectId groveId);

    void writeGrid(ObjectId groveId, Map<Position, ObjectId> occupancy);

    void clearGrid(ObjectId groveId);
}
