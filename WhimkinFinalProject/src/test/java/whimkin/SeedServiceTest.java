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

class SeedServiceTest {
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

    @Test
    void leavesUnrelatedExistingGroveUntouched() {
        var f = new CrudIntegrationTest.Fixture(); var existing = f.grove(); var c = f.creature(existing.id());
        seed(f).seed();
        assertEquals(existing, f.gs.get(existing.id())); assertEquals(c, f.cs.get(c.id()));
        assertEquals(c.id(), f.readGrid(existing.id()).get(c.position()));
        assertEquals(4, f.gs.size());
    }

    private SeedService seed(CrudIntegrationTest.Fixture f) {
        return new SeedService(f.access, f.gr, f.cr, f.hr, f.recovery);
    }

    private void assertInvalid(GroveState first) {
        var data = new ArrayList<>(SeedService.sampleData()); data.set(0, first);
        assertThrows(ValidationException.class, () -> SeedService.validate(data));
    }
}
