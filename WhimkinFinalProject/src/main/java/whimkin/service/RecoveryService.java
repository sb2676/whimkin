package whimkin.service;

import org.bson.types.ObjectId;
import java.util.Set;
import java.util.HashSet;
import java.util.Optional;
import whimkin.dto.UndoEntry;
import whimkin.exception.ConsistencyException;
import whimkin.model.*;
import whimkin.persistence.mongo.*;
import whimkin.persistence.redis.*;
import static whimkin.service.ManagementSupport.*;

/** Rebuild derived Redis state from MongoDB. */
public final class RecoveryService {
    private final GroveAccess access;
    private final MongoGroveRepository groves;
    private final MongoCreatureRepository creatures;
    private final MongoHouseRepository houses;
    private final GridStore grid;
    private final UndoStore undo;
    private final CacheStore cache;

    /**
     * Connects recovery to the authoritative repositories and derived Redis stores.
     *
     * @param access per-grove readiness and locking
     * @param groves repository for saved groves
     * @param creatures repository for saved creatures
     * @param houses repository for saved houses
     * @param grid Redis occupancy store
     * @param undo Redis placement undo store
     * @param cache Redis cache store
     */
    public RecoveryService(GroveAccess access, MongoGroveRepository groves, MongoCreatureRepository creatures,
                           MongoHouseRepository houses, GridStore grid, UndoStore undo, CacheStore cache) {
        this.access = access;
        this.groves = groves;
        this.creatures = creatures;
        this.houses = houses;
        this.grid = grid;
        this.undo = undo;
        this.cache = cache;
    }

    /**
     * Validates a grove in MongoDB, repairs its Redis data, and re-enables editing after verification.
     *
     * @param groveId grove's MongoDB identifier
     */
    public void recover(ObjectId groveId) {
        var lock = access.lock(groveId);
        lock.lock();
        boolean found = false;
        try {
            Grove grove = requireGrove(groves, groveId);
            found = true;
            access.block(groveId);
            var savedCreatures = creatures.findByGrove(groveId);
            var savedHouses = houses.findByGrove(groveId);
            Set<ObjectId> creatureIds = new HashSet<>();
            for (Creature creature : savedCreatures) {
                checkTile(grove, creature.position());
                if (!creature.groveId().equals(groveId) || !creatureIds.add(creature.id())) {
                    throw new ConsistencyException("Invalid creature grove or duplicate creature id.");
                }
            }
            Set<ObjectId> assigned = new HashSet<>();
            for (House house : savedHouses) {
                checkTile(grove, house.position());
                if (!house.groveId().equals(groveId)) throw new ConsistencyException("Invalid house grove.");
                for (ObjectId resident : house.residentIds()) {
                    if (!creatureIds.contains(resident) || !assigned.add(resident)) {
                        throw new ConsistencyException("Missing, foreign, or multiply assigned resident.");
                    }
                }
            }
            var expected = GridService.occupancy(savedCreatures, savedHouses);
            cache.invalidateState(groveId);
            Optional<UndoEntry> entry;
            try {
                entry = undo.peekUndo(groveId);
            } catch (IllegalArgumentException malformed) {
                undo.clearUndo(groveId);
                entry = Optional.empty();
            }
            if (entry.isPresent()) {
                UndoEntry saved = entry.get();
                boolean existsAtTile = savedHouses.stream().anyMatch(h -> h.id().equals(saved.houseId())
                        && h.position().equals(saved.position()));
                if (!existsAtTile) undo.clearUndo(groveId);
                else undo.replaceUndo(groveId,saved); // Normalize valid legacy strings to the single-entry list.
            }
            grid.clearGrid(groveId);
            grid.writeGrid(groveId, expected);
            if (!grid.readGrid(groveId).equals(expected)) {
                throw new ConsistencyException("Rebuilt grid does not match MongoDB tile ownership.");
            }
            access.markReady(groveId);
        } catch (RuntimeException cause) {
            if (found) access.block(groveId);
            else access.forget(groveId);
            throw new ConsistencyException("Recovery failed for grove " + groveId + ". Writes remain blocked.", cause);
        } finally {
            lock.unlock();
        }
    }

    /** Recover each saved grove independently, returning ids that remain blocked. */
    public Set<ObjectId> recoverAll() {
        Set<ObjectId> blocked = new HashSet<>();
        for (Grove grove : groves.findAll()) {
            try {
                recover(grove.id());
            } catch (ConsistencyException failure) {
                blocked.add(grove.id());
            }
        }
        return Set.copyOf(blocked);
    }
}
