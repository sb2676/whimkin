package whimkin;

import org.junit.jupiter.api.Test;
import whimkin.exception.*;
import whimkin.model.*;
import whimkin.persistence.redis.GroveStateJson;
import whimkin.service.GroveService;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests cached snapshots, invalidation, and MongoDB fallback during Redis failures.
 */
class GroveServiceTest {
    /**
     * Checks that cached JSON expires after thirty seconds and is refreshed from MongoDB.
     */
    @Test
    void cachesJsonForThirtySecondsAndRefreshesAfterExpiry() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); f.creature(g.id());
        var state = f.groves.getState(g.id());
        assertEquals(30, f.lastTtl); assertEquals(1, f.cacheWrites);
        int reads = f.mongoReads;
        assertEquals(state, f.groves.getState(g.id()));
        assertEquals(reads, f.mongoReads);
        f.nowSeconds = 29;
        assertEquals(state, f.groves.getState(g.id())); assertEquals(reads, f.mongoReads);
        f.nowSeconds = 30;
        assertEquals(state, f.groves.getState(g.id()));
        assertTrue(f.mongoReads > reads); assertEquals(2, f.cacheWrites);
    }

    /**
     * Checks that a configured cache lifetime must be positive.
     */
    @Test
    void configurableTtlMustBePositive() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var service = new GroveService(f.access, f.gr, f.cr, f.hr, f, f, f, 7);
        service.getState(g.id()); assertEquals(7, f.lastTtl);
        assertThrows(IllegalArgumentException.class, () -> new GroveService(f.access, f.gr, f.cr, f.hr, f, f, f, 0));
    }

    /**
     * Checks that each management write invalidates the affected grove snapshot.
     */
    @Test
    void everyManagementWriteInvalidatesCachedState() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        f.groves.getState(g.id());
        var c = f.creature(g.id()); refreshed(f, g.id());
        f.creatures.editCreature(g.id(), c.id(), "Edited", SpiritType.WATER, c.appearance()); refreshed(f, g.id());
        f.creatures.moveCreature(g.id(), c.id(), new Position(1, 0)); refreshed(f, g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1)); refreshed(f, g.id());
        f.houses.renameHouse(g.id(), h.id(), "Cottage"); refreshed(f, g.id());
        f.houses.moveHouse(g.id(), h.id(), new Position(1, 1)); refreshed(f, g.id());
        f.houses.assignResident(g.id(), h.id(), c.id()); refreshed(f, g.id());
        f.houses.unassignResident(g.id(), h.id(), c.id()); refreshed(f, g.id());
        f.creatures.removeCreature(g.id(), c.id()); refreshed(f, g.id());
        f.houses.removeHouse(g.id(), h.id()); refreshed(f, g.id());
        f.houses.placeHouse(g.id(), "Undoable", new Position(2, 1)); refreshed(f, g.id());
        f.houses.undoLastPlacement(g.id()); refreshed(f, g.id());
        f.groves.renameGrove(g.id(), "Renamed"); refreshed(f, g.id());
        f.groves.deleteGrove(g.id());
        assertFalse(f.cached.containsKey(g.id()));
        assertThrows(NotFoundException.class, () -> f.groves.getState(g.id()));
    }

    /**
     * Checks that a malformed or wrong-grove cache entry is replaced from MongoDB.
     */
    @Test
    void malformedOrForeignCacheIsReplacedFromMongo() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var other = f.grove();
        var expected = f.groves.getState(g.id());
        f.cached.put(g.id(), "{broken");
        assertEquals(expected, f.groves.getState(g.id()));
        assertEquals(expected, GroveStateJson.decode(f.cached.get(g.id())));
        f.cached.put(g.id(), GroveStateJson.encode(f.groves.getState(other.id())));
        assertEquals(expected, f.groves.getState(g.id()));
        assertEquals(expected, GroveStateJson.decode(f.cached.get(g.id())));
    }

    /**
     * Checks that a Redis cache outage falls back to fresh MongoDB reads.
     */
    @Test
    void cacheOutageFallsBackToMongoAndDoesNotReuseStaleData() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.groves.getState(g.id());
        f.failCacheRead = true; f.failCacheWrite = true;
        assertEquals(c, f.groves.getState(g.id()).creatures().getFirst());
        int reads = f.mongoReads;
        f.failCacheRead = false;
        f.cs.put(c.id(), new Creature(c.id(), g.id(), "Authoritative", c.spiritType(), c.appearance(), c.position()));
        assertEquals("Authoritative", f.groves.getState(g.id()).creatures().getFirst().name());
        assertTrue(f.mongoReads > reads);
        f.failCacheWrite = false;
        assertEquals("Authoritative", f.groves.getState(g.id()).creatures().getFirst().name());
        assertEquals("Authoritative", GroveStateJson.decode(f.cached.get(g.id())).creatures().getFirst().name());
    }

    /**
     * Checks that failed invalidation bypasses stale cache data until recovery.
     */
    @Test
    void failedInvalidationBypassesOldCacheUntilRecovery() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.groves.getState(g.id()); var oldJson = f.cached.get(g.id());
        f.failInvalidation = true;
        f.creatures.editCreature(g.id(), c.id(), "New name", c.spiritType(), c.appearance());
        assertTrue(f.groves.isRecovering(g.id()));
        assertEquals(oldJson, f.cached.get(g.id()));
        int cacheReads = f.cacheReads;
        assertEquals("New name", f.groves.getState(g.id()).creatures().getFirst().name());
        assertEquals(cacheReads, f.cacheReads);
        assertThrows(ConsistencyException.class, () -> f.groves.renameGrove(g.id(), "Blocked"));
        f.failInvalidation = false; f.recovery.recover(g.id());
        assertFalse(f.cached.containsKey(g.id()));
        assertEquals("New name", f.groves.getState(g.id()).creatures().getFirst().name());
    }

    /**
     * Checks that a populated grove round-trips through JSON and that its lists are defensively
     * copied.
     */
    @Test
    void richStateRoundTripsJsonWithDefensiveLists() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "A \"quoted\" house", new Position(0, 1));
        f.houses.assignResident(g.id(), h.id(), c.id());
        var state = f.groves.getState(g.id());
        assertEquals(state, GroveStateJson.decode(GroveStateJson.encode(state)));
        assertThrows(UnsupportedOperationException.class, () -> state.houses().clear());
        assertThrows(UnsupportedOperationException.class, () -> state.creatures().clear());
    }

    /**
     * Reads and decodes the refreshed cached snapshot from the fixture.
     *
     * @param f in-memory service fixture
     * @param id MongoDB identifier of the requested record
     */
    private void refreshed(CrudIntegrationTest.Fixture f, org.bson.types.ObjectId id) {
        assertFalse(f.cached.containsKey(id));
        f.groves.getState(id);
        assertTrue(f.cached.containsKey(id));
    }
}
