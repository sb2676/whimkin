package whimkin;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.dto.UndoEntry;
import whimkin.exception.*;
import whimkin.model.*;
import whimkin.service.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests reconstruction of Redis data from MongoDB and isolation of a blocked grove.
 */
class RecoveryServiceTest {
    /**
     * Checks that startup rebuilds missing occupancy and re-enables editing.
     */
    @Test
    void restartRebuildsMissingGridAndEnablesWrites() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.clearGrid(g.id());
        var freshAccess = new GroveAccess();
        var freshGrid = new GridService(freshAccess, f, f.cr, f.hr);
        var writer = new CreatureService(freshAccess, f.gr, f.cr, f.hr, freshGrid, f);
        assertThrows(ConsistencyException.class, () -> writer.moveCreature(g.id(), c.id(), new Position(2, 0)));
        var recovery = new RecoveryService(freshAccess, f.gr, f.cr, f.hr, f, f, f);
        assertTrue(recovery.recoverAll().isEmpty());
        assertEquals(Map.of(c.position(), c.id(), h.position(), h.id()), f.readGrid(g.id()));
        writer.moveCreature(g.id(), c.id(), new Position(2, 0));
        assertEquals(c.id(), f.readGrid(g.id()).get(new Position(2, 0)));
    }

    /**
     * Checks that repeatable recovery replaces extra fields and incorrect tile owners.
     */
    @Test
    void replacesExtraTilesAndWrongOwnersExactlyAndCanRepeat() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.tiles.put(c.position(), new ObjectId());
        f.tiles.put(new Position(4, 4), new ObjectId());
        f.recovery.recover(g.id());
        assertEquals(Map.of(c.position(), c.id()), f.readGrid(g.id()));
        f.recovery.recover(g.id());
        assertEquals(Map.of(c.position(), c.id()), f.readGrid(g.id()));
        assertFalse(f.groves.isRecovering(g.id()));
    }

    /**
     * Checks that a failed or incomplete rebuild leaves writes blocked until a successful retry.
     */
    @Test
    void failedOrIncorrectRebuildKeepsWritesBlockedUntilRetry() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.failGridWrite = true;
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        assertTrue(f.groves.isRecovering(g.id()));
        assertThrows(ConsistencyException.class, () -> f.groves.renameGrove(g.id(), "Blocked"));
        f.failGridWrite = false; f.corruptGridWrite = true;
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        assertTrue(f.groves.isRecovering(g.id()));
        f.corruptGridWrite = false;
        f.recovery.recover(g.id());
        assertEquals(Map.of(c.position(), c.id()), f.readGrid(g.id()));
        assertFalse(f.groves.isRecovering(g.id()));
    }

    /**
     * Checks that a recovering grove allows MongoDB reads and rejects edits.
     */
    @Test
    void readsMongoAndRejectsWritesDuringRecovery() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.groves.getState(g.id());
        int cacheReads = f.cacheReads; int cacheWrites = f.cacheWrites;
        f.onGridWrite = () -> {
            assertTrue(f.groves.isRecovering(g.id()));
            assertEquals(List.of(c), f.groves.getState(g.id()).creatures());
            assertThrows(ConsistencyException.class, () -> f.creatures.removeCreature(g.id(), c.id()));
            assertEquals(cacheReads, f.cacheReads); assertEquals(cacheWrites, f.cacheWrites);
        };
        f.recovery.recover(g.id());
        assertFalse(f.cached.containsKey(g.id()));
    }

    /**
     * Checks that recovery clears stale undo and cache entries and retains a valid undo entry for
     * an occupied cottage.
     */
    @Test
    void clearsStaleUndoAndCacheButRetainsValidOccupiedHouseEntry() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.houses.assignResident(g.id(), h.id(), c.id());
        f.groves.getState(g.id());
        f.recovery.recover(g.id());
        assertEquals(h.id(), f.undos.get(g.id()).houseId());
        assertFalse(f.cached.containsKey(g.id()));
        f.houses.moveHouse(g.id(), h.id(), new Position(2, 0));
        f.recovery.recover(g.id());
        assertFalse(f.undos.containsKey(g.id()));
        f.undos.put(g.id(), new UndoEntry(new ObjectId(), new Position(4, 4)));
        f.recovery.recover(g.id());
        assertFalse(f.undos.containsKey(g.id()));
        f.malformedUndo = true;
        f.recovery.recover(g.id());
        assertFalse(f.groves.isRecovering(g.id()));
    }

    /**
     * Checks that failed undo or cache cleanup prevents the grove from becoming writable.
     */
    @Test
    void undoAndCacheCleanupFailuresPreventReadyStatus() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        f.failInvalidation = true;
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        assertTrue(f.groves.isRecovering(g.id()));
        f.failInvalidation = false; f.failUndoRead = true;
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        assertTrue(f.groves.isRecovering(g.id()));
        f.failUndoRead = false;
        f.recovery.recover(g.id());
        assertTrue(f.readGrid(g.id()).isEmpty());
        assertFalse(f.groves.isRecovering(g.id()));
    }

    /**
     * Checks that one inconsistent grove does not prevent other groves from recovering.
     */
    @Test
    void badGroveDoesNotPreventOtherGrovesFromRecovering() {
        var f = new CrudIntegrationTest.Fixture(); var bad = f.grove(); var good = f.grove();
        var a = f.creature(bad.id());
        f.houses.placeHouse(good.id(), "Home", new Position(0, 0));
        var duplicate = new Creature(new ObjectId(), bad.id(), "Duplicate", a.spiritType(), a.appearance(), a.position());
        f.cs.put(duplicate.id(), duplicate);
        f.clearGrid(good.id());
        assertEquals(Set.of(bad.id()), f.recovery.recoverAll());
        assertTrue(f.groves.isRecovering(bad.id())); assertFalse(f.groves.isRecovering(good.id()));
        assertEquals(1, f.readGrid(good.id()).size());
    }

    /**
     * Checks that invalid saved tiles and resident references block recovery without changes to
     * MongoDB.
     */
    @Test
    void rejectsOutOfBoundsAndInvalidResidentReferencesWithoutChangingMongo() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.cs.put(c.id(), new Creature(c.id(), g.id(), c.name(), c.spiritType(), c.appearance(), new Position(5, 0)));
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        assertEquals(new Position(5, 0), f.cs.get(c.id()).position());
        f.cs.put(c.id(), c);
        var id = new ObjectId();
        f.hs.put(id, new House(id, g.id(), "Invalid", new Position(1, 0), 2, List.of(new ObjectId())));
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        f.hs.put(id, new House(id, g.id(), "First", new Position(1, 0), 2, List.of(c.id())));
        var secondId = new ObjectId();
        f.hs.put(secondId, new House(secondId, g.id(), "Second", new Position(2, 0), 2, List.of(c.id())));
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        assertTrue(f.groves.isRecovering(g.id()));
    }
}
