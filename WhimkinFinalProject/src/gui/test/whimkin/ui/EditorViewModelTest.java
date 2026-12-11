package whimkin.ui;

import java.time.Instant;
import java.util.*;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.dto.*;
import whimkin.model.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies editor state, undo eligibility, occupancy comparison, and cache status formatting.
 */
class EditorViewModelTest {
    final Grove grove=new Grove(new ObjectId(),"Test",5,5,Instant.EPOCH);
    final Creature creature=new Creature(new ObjectId(),grove.id(),"Ember",SpiritType.FIRE,new Appearance("#A5D8F6",ShapeKind.CIRCLE),new Position(0,0));
    /**
     * Creates a cottage fixture at the given tile with the supplied residents.
     *
     * @param p tile position or collection entry
     * @param residents resident IDs or number of assigned residents
     * @return the saved cottage
     */
    House house(Position p,List<ObjectId> residents) {return new House(new ObjectId(),grove.id(),"Home",p,2,residents);}
    /**
     * Checks that undo requires a ready editor and an empty cottage at the recorded tile.
     */
    @Test void undoRequiresTheActualEmptyHouseAtTheRecordedTileAndAReadyEditor() {
        House h=house(new Position(1,1),List.of());var state=new GroveState(grove,List.of(creature),List.of(h));
        var entry=Optional.of(new UndoEntry(h.id(),h.position()));
        assertTrue(EditorViewModel.eligibleUndo(state,entry));
        assertFalse(EditorViewModel.eligibleUndo(state,Optional.empty()));
        assertFalse(EditorViewModel.eligibleUndo(state,Optional.of(new UndoEntry(h.id(),new Position(2,2)))));
        assertFalse(EditorViewModel.eligibleUndo(state,Optional.of(new UndoEntry(new ObjectId(),h.position()))));
        House occupied=new House(h.id(),grove.id(),"Home",h.position(),2,List.of(creature.id()));
        assertFalse(EditorViewModel.eligibleUndo(new GroveState(grove,List.of(creature),List.of(occupied)),entry));
        EditorViewModel vm=new EditorViewModel();
        vm.snapshot.set(new EditorViewModel.Snapshot(state,new GroveStatistics(Map.of(SpiritType.FIRE,1L),1,0,2),false,entry,null,""));
        assertTrue(vm.undoEnabled());vm.busy.set(true);assertFalse(vm.undoEnabled());vm.busy.set(false);
        vm.snapshot.set(new EditorViewModel.Snapshot(state,vm.snapshot.get().stats(),true,entry,null,""));assertFalse(vm.undoEnabled());
    }
    /**
     * Checks that occupancy comparison detects incorrect owners and extra fields and counts each
     * resident once.
     */
    @Test void gridComparisonChecksExactOwnersAndExtraFieldsAndDoesNotDoubleCountResidents() {
        House h=house(new Position(1,1),List.of(creature.id()));
        var expected=EditorViewModel.expectedGrid(new GroveState(grove,List.of(creature),List.of(h)));
        assertEquals(Map.of("0,0",creature.id().toHexString(),"1,1",h.id().toHexString()),expected);
        var wrong=new HashMap<>(expected);wrong.put("0,0",new ObjectId().toHexString());assertNotEquals(expected,wrong);
        wrong=new HashMap<>(expected);wrong.put("broken",h.id().toHexString());assertNotEquals(expected,wrong);
        assertTrue(EditorViewModel.expectedGrid(new GroveState(grove,List.of(),List.of())).isEmpty());
    }
    /**
     * Checks cache status labels for missing or non-expiring values and verifies the operation log
     * limit.
     */
    @Test void distinguishesMissingAndNonExpiringCacheAndBoundsTheLog() {
        assertEquals("Missing / expired",EditorViewModel.cacheText(new RedisInspection(Map.of(),Optional.empty(),Optional.empty(),-2)));
        assertEquals("Cached · no expiry",EditorViewModel.cacheText(new RedisInspection(Map.of(),Optional.empty(),Optional.of("{}"),-1)));
        assertEquals("Cached · 0s remaining",EditorViewModel.cacheText(new RedisInspection(Map.of(),Optional.empty(),Optional.of("{}"),0)));
        EditorViewModel vm=new EditorViewModel();for(int i=0;i<25;i++)vm.addLog("Action "+i,"MongoDB → Redis");
        assertEquals(20,vm.log.size());assertTrue(vm.log.getFirst().contains("Action 24"));assertTrue(vm.log.getLast().contains("Action 5"));
        assertTrue(vm.log.getFirst().contains("Expected steps:"));
    }
}
