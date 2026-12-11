package whimkin.service;

import org.bson.types.ObjectId;
import whimkin.exception.ConflictException;
import whimkin.exception.ConsistencyException;
import whimkin.model.Position;
import whimkin.persistence.mongo.MongoCreatureRepository;
import whimkin.persistence.mongo.MongoHouseRepository;
import whimkin.persistence.redis.GridStore;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import whimkin.model.Creature;
import whimkin.model.House;

/** Tile reservations shared by creatures and houses. */
public final class GridService {
    private final GroveAccess access;
    private final GridStore grid;
    private final MongoCreatureRepository creatures;
    private final MongoHouseRepository houses;

    public GridService(GroveAccess access, GridStore grid,
                       MongoCreatureRepository creatures, MongoHouseRepository houses) {
        this.access = access;
        this.grid = grid;
        this.creatures = creatures;
        this.houses = houses;
    }

    // Call while holding the grove lock.
    void verify(ObjectId groveId) {
        try {
            var expected = occupancy(creatures.findByGrove(groveId), houses.findByGrove(groveId));
            if (!expected.equals(grid.readGrid(groveId))) {
                throw new ConsistencyException("Redis tile ownership differs from MongoDB. Recovery is required.");
            }
        } catch (RuntimeException cause) {
            access.block(groveId);
            throw new ConsistencyException("Could not verify grove occupancy. Recovery is required.", cause);
        }
    }

    static Map<Position, ObjectId> occupancy(List<Creature> creatures, List<House> houses) {
        Map<Position, ObjectId> result = new HashMap<>();
        for (Creature c : creatures) addTile(result, c.position(), c.id());
        for (House h : houses) addTile(result, h.position(), h.id());
        return result;
    }

    private static void addTile(Map<Position, ObjectId> tiles, Position position, ObjectId id) {
        if (tiles.putIfAbsent(position, id) != null) {
            throw new ConsistencyException("MongoDB contains multiple objects on tile " + position + ".");
        }
    }

    void release(ObjectId groveId, Position tile, ObjectId objectId) {
        try {
            if (!grid.ownerAt(groveId, tile).filter(objectId::equals).isPresent()) {
                throw new ConsistencyException("Tile ownership differs from MongoDB. Recovery is required.");
            }
            grid.removeTile(groveId, tile);
        } catch (RuntimeException cause) {
            access.block(groveId);
            throw new ConsistencyException("Could not release tile. Recovery is required.", cause);
        }
    }

    void reserve(ObjectId groveId, Position tile, ObjectId objectId) {
        boolean reserved;
        try {
            verify(groveId);
            reserved = grid.reserve(groveId, tile, objectId);
        } catch (ConsistencyException failure) {
            throw failure;
        } catch (RuntimeException cause) {
            // A reservation whose reply was lost may already be present in Redis.
            access.block(groveId);
            throw new ConsistencyException("Tile reservation could not be completed for grove "
                    + groveId + ". Recovery is required.", cause);
        }
        if (!reserved) {
            throw new ConflictException("Tile (" + tile.x() + ", " + tile.y() + ") is occupied.");
        }
    }
}
