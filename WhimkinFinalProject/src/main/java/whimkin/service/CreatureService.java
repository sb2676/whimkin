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

    public CreatureService(GroveAccess access, MongoGroveRepository groves,
            MongoCreatureRepository creatures, MongoHouseRepository houses, GridService grid, CacheStore cache) {
        this.access = access;
        this.groves = groves;
        this.creatures = creatures;
        this.houses = houses;
        this.grid = grid;
        this.cache = cache;
    }

    public List<Creature> listCreatures(ObjectId groveId) {
        requireGrove(groves, groveId);
        return creatures.findByGrove(groveId);
    }

    private Creature requireCreature(ObjectId groveId, ObjectId id) {
        return creatures.findById(id).filter(value -> value.groveId().equals(groveId))
                .orElseThrow(() -> new NotFoundException("Creature " + id + " does not exist in this grove."));
    }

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
