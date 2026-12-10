package whimkin.persistence.redis;

import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import whimkin.dto.UndoEntry;
import whimkin.model.Position;

/** Placeholder adapter for the three Redis store contracts. */
public final class JedisStores implements GridStore, UndoStore, CacheStore {
    @Override
    public boolean gridExists(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public boolean reserve(ObjectId groveId, Position position, ObjectId objectId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public Optional<ObjectId> ownerAt(ObjectId groveId, Position position) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public void removeTile(ObjectId groveId, Position position) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public Map<Position, ObjectId> readGrid(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public void writeGrid(ObjectId groveId, Map<Position, ObjectId> occupancy) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public void clearGrid(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public Optional<UndoEntry> peekUndo(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public void replaceUndo(ObjectId groveId, UndoEntry entry) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public void clearUndo(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public Optional<String> readState(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public void writeState(ObjectId groveId, String json, int ttlSeconds) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }

    @Override
    public void invalidateState(ObjectId groveId) {
        throw new UnsupportedOperationException("Redis access is not implemented in the skeleton.");
    }
}
