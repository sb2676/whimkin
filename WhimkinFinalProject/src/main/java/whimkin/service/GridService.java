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

    /**
     * Binds occupancy checks to the authoritative repositories and Redis store.
     *
     * @param access per-grove readiness and locking
     * @param grid Redis occupancy store
     * @param creatures repository for saved creatures
     * @param houses repository for saved houses
     */
    public GridService(GroveAccess access, GridStore grid,
                       MongoCreatureRepository creatures, MongoHouseRepository houses) {
        this.access = access;
        this.grid = grid;
        this.creatures = creatures;
        this.houses = houses;
    }

    // Call while holding the grove lock.
    /**
     * Compares Redis occupancy with MongoDB and blocks writes if they disagree.
     *
     * @param groveId grove's MongoDB identifier
     */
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

    /**
     * Builds expected ownership from both creatures and cottages and rejects duplicate tiles.
     *
     * @param creatures creature records or repository
     * @param houses cottage records or repository
     * @return the expected tile-to-owner mapping
     */
    static Map<Position, ObjectId> occupancy(List<Creature> creatures, List<House> houses) {
        Map<Position, ObjectId> result = new HashMap<>();
        for (Creature c : creatures) addTile(result, c.position(), c.id());
        for (House h : houses) addTile(result, h.position(), h.id());
        return result;
    }

    /**
     * Adds a unique tile owner to the expected occupancy map.
     *
     * @param tiles tile positions already used in the grove
     * @param position zero-based tile position
     * @param id MongoDB identifier of the requested record
     */
    private static void addTile(Map<Position, ObjectId> tiles, Position position, ObjectId id) {
        if (tiles.putIfAbsent(position, id) != null) {
            throw new ConsistencyException("MongoDB contains multiple objects on tile " + position + ".");
        }
    }

    /**
     * Verifies tile ownership before removing the reservation.
     *
     * @param groveId grove's MongoDB identifier
     * @param tile zero-based tile coordinates
     * @param objectId MongoDB identifier of the tile owner
     */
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

    /**
     * Verifies the grove's current occupancy before reserving an empty destination.
     *
     * @param groveId grove's MongoDB identifier
     * @param tile zero-based tile coordinates
     * @param objectId MongoDB identifier of the tile owner
     */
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
