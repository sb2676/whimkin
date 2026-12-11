package whimkin;

import java.util.List;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.dto.UndoEntry;
import whimkin.exception.*;
import whimkin.model.*;
import static org.junit.jupiter.api.Assertions.*;

class HouseServiceTest {
    @Test
    void peekingUndoIsReadOnlyEvenForStaleOccupiedAndRecoveringGroves() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        assertTrue(f.houses.peekUndo(g.id()).isEmpty());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.houses.assignResident(g.id(), h.id(), c.id());
        var original = f.houses.peekUndo(g.id()).orElseThrow();
        assertEquals(h.id(), original.houseId());
        f.houses.moveHouse(g.id(), h.id(), new Position(1, 1));
        assertEquals(original, f.houses.peekUndo(g.id()).orElseThrow());
        f.failInvalidation = true;
        assertThrows(ConsistencyException.class, () -> f.recovery.recover(g.id()));
        assertEquals(original, f.houses.peekUndo(g.id()).orElseThrow());
        assertEquals(original, f.undos.get(g.id())); assertTrue(f.groves.isRecovering(g.id()));
        assertThrows(NotFoundException.class, () -> f.houses.peekUndo(new ObjectId()));
    }

    @Test
    void failedUndoPeekDoesNotBlockWritesOrConsumeTheSlot() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.failUndoRead = true;
        assertThrows(ConsistencyException.class, () -> f.houses.peekUndo(g.id()));
        assertFalse(f.groves.isRecovering(g.id())); assertEquals(h.id(), f.undos.get(g.id()).houseId());
    }

    @Test
    void mongoUndoDeletionRequiresEmptyResidentsAndRecordedPosition() {
        var captured = new java.util.ArrayList<org.bson.BsonDocument>();
        var collection = java.lang.reflect.Proxy.newProxyInstance(com.mongodb.client.MongoCollection.class.getClassLoader(),
                new Class<?>[]{com.mongodb.client.MongoCollection.class}, (proxy, method, args) -> {
                    captured.add(((org.bson.conversions.Bson) args[0]).toBsonDocument(org.bson.Document.class,
                            com.mongodb.MongoClientSettings.getDefaultCodecRegistry()));
                    return com.mongodb.client.result.DeleteResult.acknowledged(1);
                });
        var db = (com.mongodb.client.MongoDatabase) java.lang.reflect.Proxy.newProxyInstance(
                com.mongodb.client.MongoDatabase.class.getClassLoader(),
                new Class<?>[]{com.mongodb.client.MongoDatabase.class}, (proxy, method, args) -> collection);
        var houseId = new ObjectId();
        assertTrue(new whimkin.persistence.mongo.MongoHouseRepository(db).deleteEmptyAt(houseId, new Position(1, 2)));
        var conditions = captured.getFirst().getArray("$and");
        assertEquals(4, conditions.size());
        assertEquals(houseId, conditions.get(0).asDocument().getObjectId("_id").getValue());
        assertEquals(1, conditions.get(1).asDocument().getInt32("position.x").getValue());
        assertEquals(2, conditions.get(2).asDocument().getInt32("position.y").getValue());
        assertTrue(conditions.get(3).asDocument().getArray("residentIds").isEmpty());
    }

    @Test
    void enforcesCapacityAndOneHouseWithoutMovingCreatures() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var a = f.creature(g.id()); var b = creature(f, g.id(), 1); var c = creature(f, g.id(), 2);
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        var other = f.houses.placeHouse(g.id(), "Other", new Position(1, 1));
        var tiles = java.util.Map.copyOf(f.tiles);
        f.houses.assignResident(g.id(), h.id(), a.id());
        assertThrows(ConflictException.class, () -> f.houses.assignResident(g.id(), h.id(), a.id()));
        assertThrows(ConflictException.class, () -> f.houses.assignResident(g.id(), other.id(), a.id()));
        f.houses.assignResident(g.id(), h.id(), b.id());
        assertThrows(ConflictException.class, () -> f.houses.assignResident(g.id(), h.id(), c.id()));
        assertEquals(List.of(a.id(), b.id()), f.hs.get(h.id()).residentIds());
        assertEquals(tiles, f.tiles);
        assertEquals(a, f.cs.get(a.id())); assertEquals(b, f.cs.get(b.id()));
        f.houses.unassignResident(g.id(), h.id(), a.id());
        f.houses.assignResident(g.id(), other.id(), a.id());
        assertEquals(List.of(b.id()), f.hs.get(h.id()).residentIds());
        assertEquals(List.of(a.id()), f.hs.get(other.id()).residentIds());
        assertFalse(f.groves.isRecovering(g.id()));
    }

    @Test
    void rejectsMissingAndCrossGroveAssignmentsAndInvalidUnassignment() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var other = f.grove();
        var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        var foreign = f.houses.placeHouse(other.id(), "Foreign", new Position(1, 1));
        assertThrows(NotFoundException.class, () -> f.houses.assignResident(other.id(), foreign.id(), c.id()));
        assertThrows(NotFoundException.class, () -> f.houses.assignResident(g.id(), foreign.id(), c.id()));
        assertThrows(NotFoundException.class, () -> f.houses.assignResident(g.id(), h.id(), new ObjectId()));
        assertThrows(ConflictException.class, () -> f.houses.unassignResident(g.id(), h.id(), c.id()));
        assertTrue(f.hs.get(h.id()).residentIds().isEmpty());
        assertFalse(f.groves.isRecovering(g.id()));
    }

    @Test
    void movingAndDeletingOccupiedHousePreservesCreaturesAndTheirTiles() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.houses.assignResident(g.id(), h.id(), c.id());
        assertEquals(List.of(c.id()), f.houses.moveHouse(g.id(), h.id(), new Position(1, 1)).residentIds());
        f.houses.removeHouse(g.id(), h.id());
        assertEquals(c, f.cs.get(c.id())); assertEquals(c.id(), f.tiles.get(c.position()));
        var replacement = f.houses.placeHouse(g.id(), "Replacement", new Position(0, 1));
        f.houses.assignResident(g.id(), replacement.id(), c.id());
        f.creatures.removeCreature(g.id(), c.id());
        assertTrue(f.hs.get(replacement.id()).residentIds().isEmpty());
    }

    @Test
    void undoRemovesOnlyLatestHouseAndDoesNotRestoreOlderHistory() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var first = f.houses.placeHouse(g.id(), "First", new Position(0, 1));
        var last = f.houses.placeHouse(g.id(), "Last", new Position(1, 1));
        var c = f.creature(g.id()); // Creature placement does not replace house undo.
        f.houses.renameHouse(g.id(), last.id(), "Renamed");
        assertEquals(last.id(), f.houses.undoLastPlacement(g.id()).id());
        assertTrue(f.hs.containsKey(first.id())); assertFalse(f.hs.containsKey(last.id()));
        assertFalse(f.tiles.containsKey(last.position()));
        assertEquals(c, f.cs.get(c.id()));
        assertFalse(f.undos.containsKey(g.id()));
        assertThrows(NotFoundException.class, () -> f.houses.undoLastPlacement(g.id()));
    }

    @Test
    void undoRequiresEmptyHouseAndCanBeRetriedAfterUnassignment() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.houses.assignResident(g.id(), h.id(), c.id());
        assertThrows(ConflictException.class, () -> f.houses.undoLastPlacement(g.id()));
        assertTrue(f.hs.containsKey(h.id())); assertTrue(f.undos.containsKey(g.id()));
        f.houses.unassignResident(g.id(), h.id(), c.id());
        f.houses.undoLastPlacement(g.id());
        assertEquals(c, f.cs.get(c.id())); assertEquals(c.id(), f.tiles.get(c.position()));
    }

    @Test
    void rejectsMovedDeletedOrForeignHouseUndoWithoutDeletingReplacement() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var other = f.grove();
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.houses.moveHouse(g.id(), h.id(), new Position(1, 1));
        assertThrows(ConflictException.class, () -> f.houses.undoLastPlacement(g.id()));
        f.houses.removeHouse(g.id(), h.id());
        assertThrows(ConflictException.class, () -> f.houses.undoLastPlacement(g.id()));
        var replacement = f.houses.placeHouse(g.id(), "New", new Position(0, 1));
        f.undos.put(g.id(), new UndoEntry(h.id(), h.position()));
        assertThrows(ConflictException.class, () -> f.houses.undoLastPlacement(g.id()));
        assertTrue(f.hs.containsKey(replacement.id()));
        f.undos.put(other.id(), new UndoEntry(replacement.id(), replacement.position()));
        assertThrows(ConflictException.class, () -> f.houses.undoLastPlacement(other.id()));
        assertTrue(f.hs.containsKey(replacement.id()));
    }

    @Test
    void undoIsPerGroveAndFailedPlacementKeepsPreviousEntry() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var other = f.grove();
        var a = f.houses.placeHouse(g.id(), "A", new Position(0, 1));
        var b = f.houses.placeHouse(other.id(), "B", new Position(1, 1));
        assertThrows(ConflictException.class, () -> f.houses.placeHouse(g.id(), "Collision", a.position()));
        assertEquals(a.id(), f.undos.get(g.id()).houseId());
        f.houses.undoLastPlacement(other.id());
        assertTrue(f.hs.containsKey(a.id())); assertFalse(f.hs.containsKey(b.id()));
        f.houses.undoLastPlacement(g.id());
        assertTrue(f.hs.isEmpty());
    }

    @Test
    void uncertainResidencyWriteBlocksTheGrove() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.failResidents = true;
        assertThrows(ConsistencyException.class, () -> f.houses.assignResident(g.id(), h.id(), c.id()));
        assertTrue(f.groves.isRecovering(g.id()));
        assertThrows(ConsistencyException.class, () -> f.houses.undoLastPlacement(g.id()));
        assertEquals(c, f.cs.get(c.id()));
    }

    @Test
    void undoStoreFailureAfterPlacementLeavesSavedHouseAndBlocksWrites() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); f.failUndoWrite = true;
        assertThrows(ConsistencyException.class, () -> f.houses.placeHouse(g.id(), "Home", new Position(0, 1)));
        assertEquals(1, f.hs.size()); assertEquals(1, f.tiles.size());
        assertTrue(f.groves.isRecovering(g.id()));
    }

    @Test
    void failedUndoDeletePreservesReservationAndFailedClearBlocksAfterDeletion() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.failUndoDelete = true;
        assertThrows(ConsistencyException.class, () -> f.houses.undoLastPlacement(g.id()));
        assertTrue(f.hs.containsKey(h.id())); assertEquals(h.id(), f.tiles.get(h.position()));
        assertTrue(f.groves.isRecovering(g.id()));

        var second = new CrudIntegrationTest.Fixture(); var grove = second.grove();
        second.houses.placeHouse(grove.id(), "Home", new Position(0, 1));
        second.failUndoClear = true;
        assertThrows(ConsistencyException.class, () -> second.houses.undoLastPlacement(grove.id()));
        assertTrue(second.hs.isEmpty()); assertTrue(second.tiles.isEmpty());
        assertTrue(second.groves.isRecovering(grove.id()));
    }

    @Test
    void failedUndoReadBlocksWritesWithoutRemovingAnything() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var h = f.houses.placeHouse(g.id(), "Home", new Position(0, 1));
        f.failUndoRead = true;
        assertThrows(ConsistencyException.class, () -> f.houses.undoLastPlacement(g.id()));
        assertTrue(f.hs.containsKey(h.id())); assertTrue(f.groves.isRecovering(g.id()));
    }

    private Creature creature(CrudIntegrationTest.Fixture f, ObjectId groveId, int x) {
        return f.creatures.placeCreature(groveId, "Spirit", SpiritType.WATER,
                new Appearance("#112233", ShapeKind.CIRCLE), new Position(x, 0));
    }
}
