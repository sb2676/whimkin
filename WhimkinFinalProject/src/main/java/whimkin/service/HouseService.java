package whimkin.service;

import java.util.List;
import org.bson.types.ObjectId;
import whimkin.exception.NotFoundException;
import whimkin.exception.ConflictException;
import whimkin.exception.ConsistencyException;
import whimkin.dto.UndoEntry;
import whimkin.model.*;
import whimkin.persistence.mongo.*;
import whimkin.persistence.redis.CacheStore;
import whimkin.persistence.redis.UndoStore;
import static whimkin.service.ManagementSupport.*;

/** House lifecycle under the grove lock. */
public final class HouseService {
    private final GroveAccess access;
    private final MongoGroveRepository groves;
    private final MongoHouseRepository houses;
    private final MongoCreatureRepository creatures;
    private final UndoStore undo;
    private final GridService grid;
    private final CacheStore cache;

    public HouseService(GroveAccess access, MongoGroveRepository groves,
            MongoHouseRepository houses, MongoCreatureRepository creatures,
            GridService grid, CacheStore cache, UndoStore undo) {
        this.access = access;
        this.groves = groves;
        this.houses = houses;
        this.creatures = creatures;
        this.undo = undo;
        this.grid = grid;
        this.cache = cache;
    }

    public List<House> listHouses(ObjectId groveId) {
        requireGrove(groves, groveId);
        return houses.findByGrove(groveId);
    }

    /** Read the actual slot without consuming it, clearing stale entries, or changing recovery state. */
    public java.util.Optional<UndoEntry> peekUndo(ObjectId groveId) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            try {
                return undo.peekUndo(groveId);
            } catch (RuntimeException cause) {
                throw new ConsistencyException("Could not read the undo slot.", cause);
            }
        } finally {
            lock.unlock();
        }
    }

    private House requireHouse(ObjectId groveId, ObjectId id) {
        return houses.findById(id).filter(value -> value.groveId().equals(groveId))
                .orElseThrow(() -> new NotFoundException("House " + id + " does not exist in this grove."));
    }

    public House placeHouse(ObjectId groveId, String name, Position position) {
        House value = new House(new ObjectId(), groveId, name, position, 2, List.of());
        var lock = access.lock(groveId);
        lock.lock();
        try {
            var grove = requireGrove(groves, groveId);
            access.requireReady(groveId);
            checkTile(grove, position);
            grid.reserve(groveId, position, value.id());
            write(access, groveId, () -> {
                houses.insert(value);
                undo.replaceUndo(groveId, new UndoEntry(value.id(), position));
            });
            invalidate(access, cache, groveId);
            return value;
        } finally {
            lock.unlock();
        }
    }

    public House renameHouse(ObjectId groveId, ObjectId id, String name) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            House old = requireHouse(groveId, id);
            House edited = new House(id, groveId, name, old.position(), old.capacity(), old.residentIds());
            write(access, groveId, () -> confirmed(houses.rename(id, edited.name())));
            invalidate(access, cache, groveId);
            return edited;
        } finally {
            lock.unlock();
        }
    }

    public House moveHouse(ObjectId groveId, ObjectId id, Position destination) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            var grove = requireGrove(groves, groveId);
            access.requireReady(groveId);
            House old = requireHouse(groveId, id);
            checkTile(grove, destination);
            if (old.position().equals(destination)) {
                grid.verify(groveId);
                return old;
            }
            grid.reserve(groveId, destination, id);
            move(access,groveId,id,destination,grid,cache,() -> houses.move(id,old.position(),destination));
            grid.release(groveId, old.position(), id);
            invalidate(access, cache, groveId);
            return new House(id, groveId, old.name(), destination, old.capacity(), old.residentIds());
        } finally {
            lock.unlock();
        }
    }

    public void removeHouse(ObjectId groveId, ObjectId id) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            House value = requireHouse(groveId, id);
            grid.verify(groveId);
            write(access, groveId, () -> {
                // Resident references live on the house; creatures keep their own tiles.
                confirmed(houses.delete(id));
            });
            grid.release(groveId, value.position(), id);
            invalidate(access, cache, groveId);
        } finally {
            lock.unlock();
        }
    }

    public House assignResident(ObjectId groveId, ObjectId houseId, ObjectId creatureId) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            House house = requireHouse(groveId, houseId);
            requireCreature(groveId, creatureId);
            if (houses.findByGrove(groveId).stream().anyMatch(h -> h.residentIds().contains(creatureId))) {
                throw new ConflictException("Creature already has a house. Unassign it first.");
            }
            if (house.residentIds().size() >= house.capacity()) {
                throw new ConflictException("House already has two residents.");
            }
            var residents = new java.util.ArrayList<>(house.residentIds());
            residents.add(creatureId);
            write(access, groveId, () -> confirmed(houses.replaceResidents(houseId, house.residentIds(), residents)));
            invalidate(access, cache, groveId);
            return new House(house.id(), groveId, house.name(), house.position(), house.capacity(), residents);
        } finally {
            lock.unlock();
        }
    }

    public House unassignResident(ObjectId groveId, ObjectId houseId, ObjectId creatureId) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            House house = requireHouse(groveId, houseId);
            requireCreature(groveId, creatureId);
            if (!house.residentIds().contains(creatureId)) {
                throw new ConflictException("Creature is not a resident of this house.");
            }
            var residents = house.residentIds().stream().filter(id -> !id.equals(creatureId)).toList();
            write(access, groveId, () -> confirmed(houses.replaceResidents(houseId, house.residentIds(), residents)));
            invalidate(access, cache, groveId);
            return new House(house.id(), groveId, house.name(), house.position(), house.capacity(), residents);
        } finally {
            lock.unlock();
        }
    }

    private void requireCreature(ObjectId groveId, ObjectId creatureId) {
        creatures.findById(creatureId).filter(c -> c.groveId().equals(groveId))
                .orElseThrow(() -> new NotFoundException("Creature does not exist in this grove."));
    }

    public House undoLastPlacement(ObjectId groveId) {
        var lock = access.lock(groveId);
        lock.lock();
        try {
            requireGrove(groves, groveId);
            access.requireReady(groveId);
            java.util.Optional<UndoEntry> saved;
            try {
                saved = undo.peekUndo(groveId);
            } catch (RuntimeException cause) {
                access.block(groveId);
                throw new ConsistencyException("Could not read undo entry. Grove recovery is required.", cause);
            }
            UndoEntry entry = saved.orElseThrow(() -> new NotFoundException("No house placement to undo."));
            House house = houses.findById(entry.houseId()).filter(h -> h.groveId().equals(groveId)
                            && h.position().equals(entry.position()))
                    .orElseThrow(() -> new ConflictException("The last placed house was removed or moved."));
            if (!house.residentIds().isEmpty()) {
                throw new ConflictException("Cannot undo a house placement while it has residents.");
            }
            grid.verify(groveId);
            write(access, groveId, () -> confirmed(houses.deleteEmptyAt(house.id(), entry.position())));
            grid.release(groveId, entry.position(), house.id());
            write(access, groveId, () -> undo.clearUndo(groveId));
            invalidate(access, cache, groveId);
            return house;
        } finally {
            lock.unlock();
        }
    }
}
