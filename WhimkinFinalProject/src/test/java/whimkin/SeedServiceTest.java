package whimkin;

import java.util.ArrayList;
import java.util.List;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.dto.GroveState;
import whimkin.exception.*;
import whimkin.model.*;
import whimkin.service.SeedService;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests seed validation, valid sample data, and interruptions during loading.
 */
class SeedServiceTest {
    /**
     * Checks that the three samples cover all spirit types and full, partial, and empty cottages.
     */
    @Test
    void loadsThreeGrovesWithEveryTypeAndFullPartialEmptyHouses() {
        var f = new CrudIntegrationTest.Fixture();
        var loaded = seed(f).seed();
        assertEquals(3, loaded.size()); assertEquals(3, f.gs.size());
        assertEquals(12, f.cs.size()); assertEquals(9, f.hs.size());
        for (GroveState state : SeedService.sampleData()) {
            assertFalse(f.groves.isRecovering(state.grove().id()));
            assertEquals(7, f.readGrid(state.grove().id()).size());
            assertEquals(List.of(2, 1, 0), state.houses().stream().map(h -> h.residentIds().size()).toList());
            assertEquals(4, state.creatures().stream().map(Creature::spiritType).distinct().count());
            for (Creature c : state.creatures()) assertEquals(c, f.cs.get(c.id()));
            for (House h : state.houses()) assertEquals(h, f.hs.get(h.id()));
            assertFalse(f.undos.containsKey(state.grove().id()));
        }
        assertEquals(SeedService.sampleData(), SeedService.sampleData());
    }

    /**
     * Checks that repeated seeding and existing child IDs reject the entire batch before
     * overwriting records.
     */
    @Test
    void rerunAndExistingChildIdRejectWholeBatchWithoutOverwriting() {
        var f = new CrudIntegrationTest.Fixture(); seed(f).seed();
        var before = java.util.Map.copyOf(f.gs);
        assertThrows(ConflictException.class, () -> seed(f).seed());
        assertEquals(before, f.gs); assertEquals(12, f.cs.size()); assertEquals(9, f.hs.size());

        var other = new CrudIntegrationTest.Fixture();
        var conflict = SeedService.sampleData().get(2).creatures().getFirst();
        other.cs.put(conflict.id(), conflict);
        assertThrows(ConflictException.class, () -> seed(other).seed());
        assertTrue(other.gs.isEmpty()); assertEquals(1, other.cs.size()); assertTrue(other.hs.isEmpty());
    }

    /**
     * Checks that an invalid final grove causes the batch to fail before the first write.
     */
    @Test
    void invalidLastGroveIsRejectedBeforeFirstWrite() {
        var f = new CrudIntegrationTest.Fixture();
        var data = new ArrayList<>(SeedService.sampleData());
        var last = data.get(2); var creature = last.creatures().getFirst();
        var houses = new ArrayList<>(last.houses()); var house = houses.getFirst();
        houses.set(0, new House(house.id(), house.groveId(), house.name(), creature.position(), 2, house.residentIds()));
        data.set(2, new GroveState(last.grove(), last.creatures(), houses));
        assertThrows(ValidationException.class, () -> seed(f).seed(data));
        assertTrue(f.gs.isEmpty()); assertTrue(f.cs.isEmpty()); assertTrue(f.hs.isEmpty());
    }

    /**
     * Checks rejection of out-of-bounds tiles, duplicate IDs, missing residents, and duplicate
     * assignments.
     */
    @Test
    void rejectsBoundsDuplicateIdsMissingResidentsAndDoubleAssignment() {
        var samples = SeedService.sampleData(); var state = samples.getFirst();
        var creatures = new ArrayList<>(state.creatures()); var c = creatures.getFirst();
        creatures.set(0, new Creature(c.id(), c.groveId(), c.name(), c.spiritType(), c.appearance(), new Position(6, 0)));
        assertInvalid(new GroveState(state.grove(), creatures, state.houses()));
        creatures = new ArrayList<>(state.creatures()); creatures.add(c);
        assertInvalid(new GroveState(state.grove(), creatures, state.houses()));
        var houses = new ArrayList<>(state.houses()); var h = houses.get(2);
        houses.set(2, new House(h.id(), h.groveId(), h.name(), h.position(), 2, List.of(new ObjectId())));
        assertInvalid(new GroveState(state.grove(), state.creatures(), houses));
        houses.set(2, new House(h.id(), h.groveId(), h.name(), h.position(), 2, List.of(c.id())));
        assertInvalid(new GroveState(state.grove(), state.creatures(), houses));
        assertThrows(ValidationException.class, () -> SeedService.validate(List.of(state)));
        assertThrows(ValidationException.class, () -> SeedService.validate(null));
    }

    /**
     * Checks that an interrupted seed leaves valid parents and blocks editing of the incomplete
     * grove.
     */
    @Test
    void interruptedLoadLeavesValidParentsAndBlocksIncompleteGrove() {
        var f = new CrudIntegrationTest.Fixture(); f.failHouseInsert = true;
        assertThrows(ConsistencyException.class, () -> seed(f).seed());
        assertEquals(1, f.gs.size()); assertEquals(4, f.cs.size()); assertTrue(f.hs.isEmpty());
        var grove = SeedService.sampleData().getFirst().grove();
        assertTrue(f.groves.isRecovering(grove.id()));
        for (Creature c : f.cs.values()) assertTrue(f.gs.containsKey(c.groveId()));
        f.failHouseInsert = false; f.recovery.recover(grove.id());
        assertEquals(4, f.readGrid(grove.id()).size());
    }

    /**
     * Checks that seed loading does not affect an unrelated grove.
     */
    @Test
    void leavesUnrelatedExistingGroveUntouched() {
        var f = new CrudIntegrationTest.Fixture(); var existing = f.grove(); var c = f.creature(existing.id());
        seed(f).seed();
        assertEquals(existing, f.gs.get(existing.id())); assertEquals(c, f.cs.get(c.id()));
        assertEquals(c.id(), f.readGrid(existing.id()).get(c.position()));
        assertEquals(4, f.gs.size());
    }

    /**
     * Creates a seed loader using the in-memory test repositories.
     *
     * @param f in-memory service fixture
     * @return the seed loader
     */
    private SeedService seed(CrudIntegrationTest.Fixture f) {
        return new SeedService(f.access, f.gr, f.cr, f.hr, f.recovery);
    }

    /**
     * Checks that invalid seed input is rejected before the fixture is modified.
     *
     * @param first first candidate value
     */
    private void assertInvalid(GroveState first) {
        var data = new ArrayList<>(SeedService.sampleData()); data.set(0, first);
        assertThrows(ValidationException.class, () -> SeedService.validate(data));
    }
}
