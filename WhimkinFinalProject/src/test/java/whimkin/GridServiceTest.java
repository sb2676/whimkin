package whimkin;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.exception.ConsistencyException;
import whimkin.model.Position;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests detection of missing, incorrect, and unexpected Redis occupancy entries.
 */
class GridServiceTest {
    /**
     * Checks that partial Redis key loss cannot permit placement on a tile occupied in MongoDB.
     */
    @Test
    void partialKeyLossCannotAllowAPlacementOnMongoOccupiedTile() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.tiles.remove(c.position());
        assertThrows(ConsistencyException.class, () -> f.houses.placeHouse(g.id(), "Collision", c.position()));
        assertEquals(1, f.hs.size()); assertTrue(f.groves.isRecovering(g.id()));
        f.recovery.recover(g.id());
        assertEquals(c.id(), f.tiles.get(c.position()));
    }

    /**
     * Checks that validation detects swapped owners and extra fields even when the Redis grid
     * exists.
     */
    @Test
    void swappedOwnersAndExtraTilesAreDetectedEvenWithExistingGrid() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.tiles.put(c.position(), h.id()); f.tiles.put(h.position(), c.id());
        assertThrows(ConsistencyException.class, () -> f.creatures.moveCreature(g.id(), c.id(), new Position(2, 0)));
        assertEquals(c, f.cs.get(c.id()));
        f.recovery.recover(g.id());
        f.tiles.put(new Position(4, 4), new ObjectId());
        assertThrows(ConsistencyException.class, () -> f.houses.placeHouse(g.id(), "Other", new Position(2, 0)));
    }

    /**
     * Checks that missing ownership blocks removal before the MongoDB document is deleted.
     */
    @Test
    void missingSourceOwnershipRejectsRemovalBeforeMongoDeletion() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.tiles.put(c.position(), new ObjectId());
        assertThrows(ConsistencyException.class, () -> f.creatures.removeCreature(g.id(), c.id()));
        assertTrue(f.cs.containsKey(c.id())); assertTrue(f.groves.isRecovering(g.id()));
        f.recovery.recover(g.id());
        f.creatures.removeCreature(g.id(), c.id());
        assertTrue(f.tiles.isEmpty());
    }
}
