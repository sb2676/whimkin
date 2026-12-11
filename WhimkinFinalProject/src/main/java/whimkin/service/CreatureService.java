package whimkin.service;

import java.util.List;
import org.bson.types.ObjectId;
import whimkin.exception.NotFoundException;
import whimkin.model.*;
import whimkin.persistence.mongo.*;
import whimkin.persistence.redis.CacheStore;
import static whimkin.service.ManagementSupport.*;

/** Creature lifecycle under the grove lock. */
public final class CreatureService {
    private final GroveAccess access;
    private final MongoGroveRepository groves;
    private final MongoCreatureRepository creatures;
    private final MongoHouseRepository houses;
    private final GridService grid;
    private final CacheStore cache;

    /**
     * Connects Whimkin management to persistence, occupancy, and per-grove access control.
     *
     * @param access per-grove readiness and locking
     * @param groves repository for saved groves
     * @param creatures repository for saved creatures
     * @param houses repository for saved houses
     * @param grid service that verifies and updates tile occupancy
     * @param cache Redis cache store
     */
    public CreatureService(GroveAccess access, MongoGroveRepository groves,
            MongoCreatureRepository creatures, MongoHouseRepository houses, GridService grid, CacheStore cache) {
        this.access = access;
        this.groves = groves;
        this.creatures = creatures;
        this.houses = houses;
        this.grid = grid;
        this.cache = cache;
    }

    /**
     * Returns creatures saved in the selected grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return creatures saved in the selected grove
     */
    public List<Creature> listCreatures(ObjectId groveId) {
        requireGrove(groves, groveId);
        return creatures.findByGrove(groveId);
    }

    /**
     * Finds a saved creature and verifies that it belongs to the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @param id MongoDB identifier of the requested record
     * @return the saved creature
     */
    private Creature requireCreature(ObjectId groveId, ObjectId id) {
        return creatures.findById(id).filter(value -> value.groveId().equals(groveId))
                .orElseThrow(() -> new NotFoundException("Creature " + id + " does not exist in this grove."));
    }

    /**
     * Reserves a tile, inserts a new creature, and invalidates the grove cache.
     *
     * @param groveId grove's MongoDB identifier
     * @param name name to display, validate, or save
     * @param type spirit type to query or display
     * @param appearance body color and shape
     * @param position zero-based tile position
     * @return the saved creature
     */
    public Creature placeCreature(ObjectId groveId, String name, SpiritType type, Appearance appearance, Position position) {
        Creature value = new Creature(new ObjectId(), groveId, name, type, appearance, position);
        var lock = access.lock(groveId);
        lock.lock();
        try {
            var grove = requireGrove(groves, groveId);
            access.requireReady(groveId);
            checkTile(grove, position);
            grid.reserve(groveId, position, value.id());
            write(access, groveId, () -> creatures.insert(value));
            invalidate(access, cache, groveId);
            return value;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Updates a creature's editable fields while preserving its tile.
     *
     * @param groveId grove's MongoDB identifier
     * @param id MongoDB identifier of the requested record
     * @param name name to display, validate, or save
     * @param type spirit type to query or display
     * @param appearance body color and shape
     * @return the saved creature
     */
    public Creature editCreature(ObjectId groveId, ObjectId id, String name, SpiritType type, Appearance appearance) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            Creature old = requireCreature(groveId, id);
            Creature edited = new Creature(id, groveId, name, type, appearance, old.position());
            write(access, groveId, () -> confirmed(creatures.edit(edited)));
            invalidate(access, cache, groveId);
            return edited;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Reserves the destination, confirms the MongoDB move, and releases the source tile.
     *
     * @param groveId grove's MongoDB identifier
     * @param id MongoDB identifier of the requested record
     * @param destination tile to move to
     * @return the saved creature
     */
    public Creature moveCreature(ObjectId groveId, ObjectId id, Position destination) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            var grove = requireGrove(groves, groveId);
            access.requireReady(groveId);
            Creature old = requireCreature(groveId, id);
            checkTile(grove, destination);
            if (old.position().equals(destination)) {
                grid.verify(groveId);
                return old;
            }
            grid.reserve(groveId, destination, id);
            move(access,groveId,id,destination,grid,cache,() -> creatures.move(id,old.position(),destination));
            grid.release(groveId, old.position(), id);
            invalidate(access, cache, groveId);
            return new Creature(id, groveId, old.name(), old.spiritType(), old.appearance(), destination);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes residency references before deleting the creature and releasing its tile.
     *
     * @param groveId grove's MongoDB identifier
     * @param id MongoDB identifier of the requested record
     */
    public void removeCreature(ObjectId groveId, ObjectId id) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            Creature value = requireCreature(groveId, id);
            grid.verify(groveId);
            write(access, groveId, () -> {
                houses.removeResident(groveId, id);
                confirmed(creatures.delete(id));
            });
            grid.release(groveId, value.position(), id);
            invalidate(access, cache, groveId);
        } finally {
            lock.unlock();
        }
    }
}
