package whimkin;

import com.mongodb.client.MongoDatabase;
import java.lang.reflect.Proxy;
import java.util.*;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.dto.UndoEntry;
import whimkin.exception.*;
import whimkin.model.*;
import whimkin.persistence.mongo.*;
import whimkin.persistence.redis.*;
import whimkin.service.*;
import static org.junit.jupiter.api.Assertions.*;

/** Service integration with in-memory adapters, including interrupted writes. */
class CrudIntegrationTest {
    /**
     * Checks that a deleted grove's status is discarded even when Redis cleanup fails.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    void deletedGroveStatusIsRemovedEvenIfRedisCleanupFails() throws Exception {
        var f = new Fixture(); var g = f.grove();
        f.failInvalidation = true;
        assertThrows(ConsistencyException.class, () -> f.groves.deleteGrove(g.id()));
        assertTrue(f.gs.isEmpty()); assertTrue(f.groves.isRecovering(g.id()));
        var field = GroveAccess.class.getDeclaredField("groves"); field.setAccessible(true);
        assertTrue(((Map<?, ?>) field.get(f.access)).isEmpty());
    }

    /**
     * Checks that both MongoDB move queries match the expected source coordinates.
     */
    @Test
    void mongoMovesMatchExpectedCoordinatesForBothCollections() {
        var filters = new ArrayList<org.bson.BsonDocument>();
        var updates = new ArrayList<org.bson.BsonDocument>();
        var collection = Proxy.newProxyInstance(com.mongodb.client.MongoCollection.class.getClassLoader(),
                new Class<?>[]{com.mongodb.client.MongoCollection.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("updateOne")) throw new UnsupportedOperationException();
                    var codecs = com.mongodb.MongoClientSettings.getDefaultCodecRegistry();
                    filters.add(((org.bson.conversions.Bson) args[0]).toBsonDocument(org.bson.Document.class, codecs));
                    updates.add(((org.bson.conversions.Bson) args[1]).toBsonDocument(org.bson.Document.class, codecs));
                    return com.mongodb.client.result.UpdateResult.acknowledged(1, 1L, null);
                });
        var database = (MongoDatabase) Proxy.newProxyInstance(MongoDatabase.class.getClassLoader(),
                new Class<?>[]{MongoDatabase.class}, (proxy, method, args) -> collection);
        var id = new ObjectId(); var old = new Position(1, 2); var destination = new Position(3, 4);
        assertTrue(new MongoCreatureRepository(database).move(id, old, destination));
        assertTrue(new MongoHouseRepository(database).move(id, old, destination));
        for (var filter : filters) {
            var conditions = filter.getArray("$and");
            assertEquals(3, conditions.size());
            assertEquals(id, conditions.get(0).asDocument().getObjectId("_id").getValue());
            assertEquals(1, conditions.get(1).asDocument().getInt32("position.x").getValue());
            assertEquals(2, conditions.get(2).asDocument().getInt32("position.y").getValue());
        }
        for (var update : updates) {
            var position = update.getDocument("$set").getDocument("position");
            assertEquals(3, position.getInt32("x").getValue());
            assertEquals(4, position.getInt32("y").getValue());
        }
    }

    /**
     * Checks that a rejected cottage move releases the destination and an uncertain source cleanup
     * blocks edits.
     */
    @Test
    void rejectedHouseMoveReleasesDestinationWhileSourceReleaseFailureBlocksWrites() {
        var f = new Fixture(); var g = f.grove();
        var house = f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.failMove = true;
        assertThrows(ConflictException.class, () -> f.houses.moveHouse(g.id(), house.id(), new Position(2, 0)));
        assertEquals(house.position(), f.hs.get(house.id()).position());
        assertEquals(house.id(), f.tiles.get(house.position()));
        assertFalse(f.tiles.containsKey(new Position(2,0)));
        assertFalse(f.groves.isRecovering(g.id()));
        f.failMove=false;
        assertEquals(new Position(2,0),f.houses.moveHouse(g.id(),house.id(),new Position(2,0)).position());

        var other = new Fixture(); var grove = other.grove(); var creature = other.creature(grove.id());
        other.failRelease = true;
        assertThrows(ConsistencyException.class, () -> other.creatures.moveCreature(grove.id(), creature.id(), new Position(2, 0)));
        assertEquals(new Position(2, 0), other.cs.get(creature.id()).position());
        assertEquals(creature.id(), other.tiles.get(creature.position()));
        assertTrue(other.groves.isRecovering(grove.id()));
    }

    /**
     * Checks that a failed residency cleanup prevents creature deletion.
     */
    @Test
    void failedUnassignmentDoesNotDeleteCreature() {
        var f = new Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.failUnassign = true;
        assertThrows(ConsistencyException.class, () -> f.creatures.removeCreature(g.id(), c.id()));
        assertTrue(f.cs.containsKey(c.id()));
        assertEquals(c.id(), f.tiles.get(c.position()));
    }

    /**
     * Exercises creation, editing, movement, and removal of groves and their occupants.
     */
    @Test
    void managesGrovesAndBothObjectTypes() {
        var f = new Fixture();
        var grove = f.grove();
        assertEquals(List.of(grove), f.groves.listGroves());
        assertEquals(grove, f.groves.selectGrove(grove.id()));
        assertEquals("Renamed", f.groves.renameGrove(grove.id(), " Renamed ").name());
        var creature = f.creature(grove.id());
        var house = f.houses.placeHouse(grove.id(), "Home", new Position(1, 0));
        assertEquals("Ripple", f.creatures.editCreature(grove.id(), creature.id(), "Ripple", SpiritType.WATER,
                new Appearance("#112233", ShapeKind.ELLIPSE)).name());
        assertEquals("Cottage", f.houses.renameHouse(grove.id(), house.id(), "Cottage").name());
        f.creatures.moveCreature(grove.id(), creature.id(), new Position(2, 0));
        f.houses.moveHouse(grove.id(), house.id(), new Position(3, 0));
        assertFalse(f.tiles.containsKey(new Position(0, 0)));
        assertFalse(f.tiles.containsKey(new Position(1, 0)));
        assertEquals(creature.id(), f.tiles.get(new Position(2, 0)));
        assertEquals(house.id(), f.tiles.get(new Position(3, 0)));
        f.houses.removeHouse(grove.id(), house.id());
        f.creatures.removeCreature(grove.id(), creature.id());
        assertTrue(f.tiles.isEmpty());
        f.groves.deleteGrove(grove.id());
        assertTrue(f.groves.listGroves().isEmpty());
        assertThrows(NotFoundException.class, () -> f.groves.selectGrove(grove.id()));
    }

    /**
     * Checks that collisions, out-of-bounds tiles, wrong-grove IDs, and invalid edits are rejected
     * without blocking a healthy grove.
     */
    @Test
    void rejectsCollisionsBoundsWrongGroveAndInvalidEditsWithoutBlocking() {
        var f = new Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        assertThrows(ConflictException.class, () -> f.creatures.moveCreature(g.id(), c.id(), h.position()));
        assertThrows(ConflictException.class, () -> f.houses.moveHouse(g.id(), h.id(), c.position()));
        assertThrows(ConflictException.class, () -> f.houses.placeHouse(g.id(), "Other", c.position()));
        assertThrows(ValidationException.class, () -> f.houses.moveHouse(g.id(), h.id(), new Position(5, 0)));
        assertThrows(ValidationException.class, () -> f.houses.renameHouse(g.id(), h.id(), " "));
        var other = f.grove();
        assertThrows(NotFoundException.class, () -> f.creatures.removeCreature(other.id(), c.id()));
        assertEquals(c, f.creatures.moveCreature(g.id(), c.id(), c.position()));
        assertFalse(f.groves.isRecovering(g.id()));
        assertEquals(2, f.tiles.size());
    }

    /**
     * Checks that a rejected creature move releases the destination, invalidates the cache, and
     * permits a retry.
     */
    @Test
    void rejectedCreatureMoveReleasesDestinationInvalidatesCacheAndAllowsRetry() {
        var f = new Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.groves.getState(g.id());assertTrue(f.cached.containsKey(g.id()));
        f.failMove = true;
        assertThrows(ConflictException.class, () -> f.creatures.moveCreature(g.id(), c.id(), new Position(2, 0)));
        assertEquals(c.position(), f.cs.get(c.id()).position());
        assertEquals(c.id(), f.tiles.get(c.position()));
        assertFalse(f.tiles.containsKey(new Position(2,0)));
        assertFalse(f.cached.containsKey(g.id()));
        assertFalse(f.groves.isRecovering(g.id()));
        f.failMove=false;
        assertEquals(new Position(2,0),f.creatures.moveCreature(g.id(),c.id(),new Position(2,0)).position());
    }

    /**
     * Checks that an explicit MongoDB write rejection releases the destination for either object
     * type.
     */
    @Test
    void explicitMongoWriteRejectionsReleaseBothKindsOfDestination() {
        for(boolean house:List.of(false,true)){
            var f=new Fixture();var g=f.grove();
            var c=f.creature(g.id());var h=f.houses.placeHouse(g.id(),"Home",new Position(1,0));
            f.moveFailure=new com.mongodb.MongoWriteException(new com.mongodb.WriteError(121,"Document validation failed",new org.bson.BsonDocument()),new com.mongodb.ServerAddress());
            assertThrows(ConflictException.class,()->{if(house)f.houses.moveHouse(g.id(),h.id(),new Position(2,0));else f.creatures.moveCreature(g.id(),c.id(),new Position(2,0));});
            assertFalse(f.tiles.containsKey(new Position(2,0)));assertFalse(f.groves.isRecovering(g.id()));
            assertEquals(c.id(),f.tiles.get(c.position()));assertEquals(h.id(),f.tiles.get(h.position()));
        }
    }

    /**
     * Checks that uncertain move replies preserve reservations for recovery, including when MongoDB
     * applied the move.
     */
    @Test
    void uncertainMoveRepliesRetainReservationsEvenIfMongoAlreadyAppliedTheMove() {
        for(boolean house:List.of(false,true))for(boolean applied:List.of(false,true)){
            var f=new Fixture();var g=f.grove();var c=f.creature(g.id());var h=f.houses.placeHouse(g.id(),"Home",new Position(1,0));
            f.moveFailure=new IllegalStateException("Connection lost");f.applyMoveThenFail=applied;
            assertThrows(ConsistencyException.class,()->{if(house)f.houses.moveHouse(g.id(),h.id(),new Position(2,0));else f.creatures.moveCreature(g.id(),c.id(),new Position(2,0));});
            ObjectId id=house?h.id():c.id();Position old=house?h.position():c.position();
            assertEquals(id,f.tiles.get(old));assertEquals(id,f.tiles.get(new Position(2,0)));assertTrue(f.groves.isRecovering(g.id()));
            assertEquals(applied?new Position(2,0):old,house?f.hs.get(id).position():f.cs.get(id).position());
            f.recovery.recover(g.id());assertFalse(f.groves.isRecovering(g.id()));assertEquals(2,f.tiles.size());
        }
    }

    /**
     * Checks that an unconfirmed destination cleanup after rejection leaves the grove blocked.
     */
    @Test
    void rejectedMoveWithUncertainDestinationCleanupRemainsBlocked() {
        var f=new Fixture();var g=f.grove();var c=f.creature(g.id());f.failMove=true;f.failRelease=true;
        assertThrows(ConsistencyException.class,()->f.creatures.moveCreature(g.id(),c.id(),new Position(2,0)));
        assertEquals(c.id(),f.tiles.get(c.position()));assertEquals(c.id(),f.tiles.get(new Position(2,0)));
        assertTrue(f.groves.isRecovering(g.id()));
        assertThrows(ConsistencyException.class, () -> f.creatures.removeCreature(g.id(), c.id()));
    }

    /**
     * Checks that failed cache invalidation blocks the grove after the destination is released.
     */
    @Test
    void rejectedMoveWithFailedCacheInvalidationRemainsBlockedAfterReleasingDestination() {
        var f=new Fixture();var g=f.grove();var c=f.creature(g.id());f.failMove=true;f.failInvalidation=true;
        assertThrows(ConsistencyException.class,()->f.creatures.moveCreature(g.id(),c.id(),new Position(2,0)));
        assertFalse(f.tiles.containsKey(new Position(2,0)));assertTrue(f.groves.isRecovering(g.id()));
    }

    /**
     * Checks that creature deletion first removes resident references.
     */
    @Test
    void creatureRemovalClearsResidentReferencesFirst() {
        var f = new Fixture(); var g = f.grove(); var c = f.creature(g.id());
        var h = f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.hs.put(h.id(), new House(h.id(), g.id(), h.name(), h.position(), 2, List.of(c.id())));
        f.creatures.removeCreature(g.id(), c.id());
        assertEquals(List.of("unassign", "creature-delete"), f.events);
        assertTrue(f.hs.get(h.id()).residentIds().isEmpty());
    }

    /**
     * Checks that cascading deletion removes cottages and creatures before the grove.
     */
    @Test
    void cascadeDeletesHousesThenCreaturesThenGrove() {
        var f = new Fixture(); var g = f.grove(); f.creature(g.id());
        f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.groves.deleteGrove(g.id());
        assertEquals(List.of("houses-delete", "creatures-delete", "grove-delete"), f.events);
        assertTrue(f.cs.isEmpty()); assertTrue(f.hs.isEmpty()); assertTrue(f.tiles.isEmpty());
    }

    /**
     * Checks that an interrupted cascade preserves the parent grove and remaining creatures.
     */
    @Test
    void interruptedCascadeLeavesParentAndCreaturesIntact() {
        var f = new Fixture(); var g = f.grove(); var c = f.creature(g.id());
        f.houses.placeHouse(g.id(), "Home", new Position(1, 0));
        f.failCascade = true;
        assertThrows(ConsistencyException.class, () -> f.groves.deleteGrove(g.id()));
        assertTrue(f.gs.containsKey(g.id())); assertTrue(f.cs.containsKey(c.id()));
        assertTrue(f.hs.isEmpty()); assertTrue(f.groves.isRecovering(g.id()));
    }

    /**
     * In-memory repository and Redis doubles with controllable failure points for service tests.
     */
    static final class Fixture implements GridStore, CacheStore, UndoStore {
        final Map<ObjectId, Grove> gs = new LinkedHashMap<>();
        final Map<ObjectId, Creature> cs = new HashMap<>();
        final Map<ObjectId, House> hs = new HashMap<>();
        final Map<Position, ObjectId> tiles = new HashMap<>();
        final Map<ObjectId, Map<Position, ObjectId>> grids = new HashMap<>();
        final Map<ObjectId, UndoEntry> undos = new HashMap<>();
        final Map<ObjectId, String> cached = new HashMap<>();
        final Map<ObjectId, Long> expires = new HashMap<>();
        final List<String> events = new ArrayList<>();
        boolean failMove, failCascade, failRelease, failUnassign;
        boolean failResidents, failUndoRead, failUndoWrite, failUndoClear, failUndoDelete;
        boolean malformedUndo, failGridWrite, corruptGridWrite, failCacheRead, failCacheWrite, failInvalidation;
        boolean failHouseInsert;
        RuntimeException moveFailure;
        boolean applyMoveThenFail;
        int cacheReads, cacheWrites, mongoReads, lastTtl;
        long nowSeconds;
        Runnable onGridWrite = () -> { };
        // Constructors only request a collection; all adapter operations below use the maps.
        final MongoDatabase db = (MongoDatabase) Proxy.newProxyInstance(MongoDatabase.class.getClassLoader(),
                new Class<?>[]{MongoDatabase.class}, (proxy, method, args) -> null);
        final MongoGroveRepository gr = new MongoGroveRepository(db) {
            /**
             * Stores the supplied record in the in-memory repository.
             *
             * @param g grove used by the test
             */
            public void insert(Grove g) {
                grids.put(g.id(), gs.isEmpty() ? tiles : new HashMap<>());
                gs.put(g.id(), g);
            }
            /**
             * Looks up the requested record in the in-memory repository.
             *
             * @param id MongoDB identifier of the requested record
             * @return the matching record or an empty optional when absent
             */
            public Optional<Grove> findById(ObjectId id) { return Optional.ofNullable(gs.get(id)); }
            /**
             * Returns a snapshot of the stored grove records.
             *
             * @return the saved groves
             */
            public List<Grove> findAll() { return List.copyOf(gs.values()); }
            /**
             * Replaces the saved name when the record exists.
             *
             * @param id MongoDB identifier of the requested record
             * @param name name to display, validate, or save
             * @return {@code true} if the database write matched the expected record
             */
            public boolean rename(ObjectId id, String name) {
                Grove g = gs.get(id); gs.put(id, new Grove(id, name, g.width(), g.height(), g.createdAt())); return true;
            }
            /**
             * Removes the requested record from the in-memory repository.
             *
             * @param id MongoDB identifier of the requested record
             * @return {@code true} if the database write matched the expected record
             */
            public boolean delete(ObjectId id) { events.add("grove-delete"); return gs.remove(id) != null; }
        };
        final MongoCreatureRepository cr = new MongoCreatureRepository(db) {
            /**
             * Stores the supplied record in the in-memory repository.
             *
             * @param c creature record to use
             */
            public void insert(Creature c) { cs.put(c.id(), c); }
            /**
             * Looks up the requested record in the in-memory repository.
             *
             * @param id MongoDB identifier of the requested record
             * @return the matching record or an empty optional when absent
             */
            public Optional<Creature> findById(ObjectId id) { return Optional.ofNullable(cs.get(id)); }
            /**
             * Returns the stored records belonging to the grove.
             *
             * @param id MongoDB identifier of the requested record
             * @return the stored records belonging to the grove
             */
            public List<Creature> findByGrove(ObjectId id) {
                mongoReads++;
                return cs.values().stream().filter(c -> c.groveId().equals(id)).toList();
            }
            /**
             * Checks for test creatures in the grove.
             *
             * @param id MongoDB identifier of the requested record
             * @return {@code true} if any creatures belong to the grove
             */
            public boolean hasCreatures(ObjectId id) { return !findByGrove(id).isEmpty(); }
            /**
             * Applies editable creature changes to the in-memory record.
             *
             * @param c creature record to use
             * @return {@code true} if the database write matched the expected record
             */
            public boolean edit(Creature c) { cs.put(c.id(), c); return true; }
            /**
             * Simulates a conditional position update and can inject a write failure.
             *
             * @param id MongoDB identifier of the requested record
             * @param old previous position or grove snapshot
             * @param dest destination tile
             * @return {@code true} if the database write matched the expected record
             */
            public boolean move(ObjectId id, Position old, Position dest) {
                if(moveFailure!=null&&!applyMoveThenFail)throw moveFailure;
                if (failMove) return false;
                Creature c = cs.get(id); assertEquals(old, c.position());
                assertEquals(id, readGrid(c.groveId()).get(old)); assertEquals(id, readGrid(c.groveId()).get(dest));
                cs.put(id, new Creature(id, c.groveId(), c.name(), c.spiritType(), c.appearance(), dest));
                if(moveFailure!=null)throw moveFailure;return true;
            }
            /**
             * Removes the requested record from the in-memory repository.
             *
             * @param id MongoDB identifier of the requested record
             * @return {@code true} if the database write matched the expected record
             */
            public boolean delete(ObjectId id) { events.add("creature-delete"); return cs.remove(id) != null; }
            /**
             * Removes the in-memory records belonging to the grove.
             *
             * @param id MongoDB identifier of the requested record
             */
            public void deleteByGrove(ObjectId id) {
                if (failCascade) throw new IllegalStateException("interrupted");
                events.add("creatures-delete"); cs.values().removeIf(c -> c.groveId().equals(id));
            }
        };
        final MongoHouseRepository hr = new MongoHouseRepository(db) {
            /**
             * Stores the supplied record in the in-memory repository.
             *
             * @param h cottage record to use
             */
            public void insert(House h) {
                if (failHouseInsert) throw new IllegalStateException("interrupted");
                hs.put(h.id(), h);
            }
            /**
             * Looks up the requested record in the in-memory repository.
             *
             * @param id MongoDB identifier of the requested record
             * @return the matching record or an empty optional when absent
             */
            public Optional<House> findById(ObjectId id) { return Optional.ofNullable(hs.get(id)); }
            /**
             * Returns the stored records belonging to the grove.
             *
             * @param id MongoDB identifier of the requested record
             * @return the stored records belonging to the grove
             */
            public List<House> findByGrove(ObjectId id) {
                mongoReads++;
                return hs.values().stream().filter(h -> h.groveId().equals(id)).toList();
            }
            /**
             * Checks for test cottages in the grove.
             *
             * @param id MongoDB identifier of the requested record
             * @return {@code true} if any cottages belong to the grove
             */
            public boolean hasHouses(ObjectId id) { return !findByGrove(id).isEmpty(); }
            /**
             * Replaces the saved name when the record exists.
             *
             * @param id MongoDB identifier of the requested record
             * @param name name to display, validate, or save
             * @return {@code true} if the database write matched the expected record
             */
            public boolean rename(ObjectId id, String name) {
                House h = hs.get(id); hs.put(id, new House(id, h.groveId(), name, h.position(), 2, h.residentIds())); return true;
            }
            /**
             * Simulates a conditional position update and can inject a write failure.
             *
             * @param id MongoDB identifier of the requested record
             * @param old previous position or grove snapshot
             * @param dest destination tile
             * @return {@code true} if the database write matched the expected record
             */
            public boolean move(ObjectId id, Position old, Position dest) {
                if(moveFailure!=null&&!applyMoveThenFail)throw moveFailure;
                if (failMove) return false;
                House h = hs.get(id); assertEquals(old, h.position());
                assertEquals(id, readGrid(h.groveId()).get(old)); assertEquals(id, readGrid(h.groveId()).get(dest));
                hs.put(id, new House(id, h.groveId(), h.name(), dest, 2, h.residentIds()));
                if(moveFailure!=null)throw moveFailure;return true;
            }
            /**
             * Clears the creature's residency in the in-memory cottage records.
             *
             * @param groveId grove's MongoDB identifier
             * @param id MongoDB identifier of the requested record
             */
            public void removeResident(ObjectId groveId, ObjectId id) {
                if (failUnassign) throw new IllegalStateException("interrupted");
                events.add("unassign");
                hs.replaceAll((key, h) -> h.groveId().equals(groveId)
                        ? new House(h.id(), h.groveId(), h.name(), h.position(), 2,
                            h.residentIds().stream().filter(r -> !r.equals(id)).toList()) : h);
            }
            /**
             * Removes the requested record from the in-memory repository.
             *
             * @param id MongoDB identifier of the requested record
             * @return {@code true} if the database write matched the expected record
             */
            public boolean delete(ObjectId id) { return hs.remove(id) != null; }
            /**
             * Simulates a conditional replacement of the resident array.
             *
             * @param id MongoDB identifier of the requested record
             * @param expected expected value used for comparison
             * @param residents resident IDs or number of assigned residents
             * @return {@code true} if the expected resident array matched
             */
            public boolean replaceResidents(ObjectId id, List<ObjectId> expected, List<ObjectId> residents) {
                House h = hs.get(id);
                if (failResidents || h == null || !h.residentIds().equals(expected)) return false;
                hs.put(id, new House(id, h.groveId(), h.name(), h.position(), 2, residents)); return true;
            }
            /**
             * Simulates conditional deletion of a cottage at the position with no residents.
             *
             * @param id MongoDB identifier of the requested record
             * @param position zero-based tile position
             * @return {@code true} if the database write matched the expected record
             */
            public boolean deleteEmptyAt(ObjectId id, Position position) {
                House h = hs.get(id);
                if (failUndoDelete || h == null || !h.position().equals(position) || !h.residentIds().isEmpty()) return false;
                return hs.remove(id) != null;
            }
            /**
             * Removes the in-memory records belonging to the grove.
             *
             * @param id MongoDB identifier of the requested record
             */
            public void deleteByGrove(ObjectId id) { events.add("houses-delete"); hs.values().removeIf(h -> h.groveId().equals(id)); }
        };
        final GroveAccess access = new GroveAccess();
        final GridService grid = new GridService(access, this, cr, hr);
        final GroveService groves = new GroveService(access, gr, cr, hr, this, this, this);
        final CreatureService creatures = new CreatureService(access, gr, cr, hr, grid, this);
        final HouseService houses = new HouseService(access, gr, hr, cr, grid, this, this);
        final RecoveryService recovery = new RecoveryService(access, gr, cr, hr, this, this, this);
        /**
         * Creates a small grove for the test.
         *
         * @return the saved grove
         */
        Grove grove() { return groves.createGrove("Fern", 5, 5); }
        /**
         * Places a sample creature in the test grove.
         *
         * @param id MongoDB identifier of the requested record
         * @return the saved creature
         */
        Creature creature(ObjectId id) { return creatures.placeCreature(id, "Ember", SpiritType.FIRE,
                new Appearance("#112233", ShapeKind.CIRCLE), new Position(0, 0)); }
        /**
         * Checks whether an occupancy record exists for the grove.
         *
         * @param id MongoDB identifier of the requested record
         * @return {@code true} if the grove has a grid key
         */
        public boolean gridExists(ObjectId id) { return !readGrid(id).isEmpty(); }
        /**
         * Claims a tile only when it has no existing owner.
         *
         * @param id MongoDB identifier of the requested record
         * @param p tile position or collection entry
         * @param owner expected owner of the tile
         * @return {@code true} if the previously empty tile was reserved
         */
        public boolean reserve(ObjectId id, Position p, ObjectId owner) {
            return grids.computeIfAbsent(id, key -> new HashMap<>()).putIfAbsent(p, owner) == null;
        }
        /**
         * Looks up the recorded owner of a tile.
         *
         * @param id MongoDB identifier of the requested record
         * @param p tile position or collection entry
         * @return the tile owner's ID, or an empty optional if the tile is free
         */
        public Optional<ObjectId> ownerAt(ObjectId id, Position p) { return Optional.ofNullable(readGrid(id).get(p)); }
        /**
         * Removes the tile's entry from the grove's occupancy data.
         *
         * @param id MongoDB identifier of the requested record
         * @param p tile position or collection entry
         */
        public void removeTile(ObjectId id, Position p) {
            if (failRelease) throw new IllegalStateException("interrupted");
            grids.get(id).remove(p);
        }
        /**
         * Reads the current tile-to-owner mapping.
         *
         * @param id MongoDB identifier of the requested record
         * @return the recorded tile owners
         */
        public Map<Position, ObjectId> readGrid(ObjectId id) { return Map.copyOf(grids.getOrDefault(id, Map.of())); }
        /**
         * Writes the supplied tile-to-owner mappings for the grove.
         *
         * @param id MongoDB identifier of the requested record
         * @param values collection of recorded values
         */
        public void writeGrid(ObjectId id, Map<Position, ObjectId> values) {
            onGridWrite.run();
            if (failGridWrite) throw new IllegalStateException("interrupted");
            grids.computeIfAbsent(id, key -> new HashMap<>()).putAll(values);
            if (corruptGridWrite) grids.get(id).replaceAll((p, owner) -> new ObjectId());
        }
        /**
         * Clears all recorded tile owners in the grove.
         *
         * @param id MongoDB identifier of the requested record
         */
        public void clearGrid(ObjectId id) {
            if (grids.containsKey(id)) grids.get(id).clear();
        }
        /**
         * Removes the recorded placement for the grove.
         *
         * @param id MongoDB identifier of the requested record
         */
        public void clearUndo(ObjectId id) {
            if (failUndoClear) throw new IllegalStateException("interrupted");
            undos.remove(id);
        }
        /**
         * Reads the latest recorded placement without consuming it.
         *
         * @param id MongoDB identifier of the requested record
         * @return the latest placement entry, or an empty optional if absent
         */
        public Optional<UndoEntry> peekUndo(ObjectId id) {
            if (malformedUndo) throw new IllegalArgumentException("malformed JSON");
            if (failUndoRead) throw new IllegalStateException("interrupted");
            return Optional.ofNullable(undos.get(id));
        }
        /**
         * Replaces the grove's previous undo entry with the successful placement.
         *
         * @param id MongoDB identifier of the requested record
         * @param entry recorded house placement
         */
        public void replaceUndo(ObjectId id, UndoEntry entry) {
            if (failUndoWrite) throw new IllegalStateException("interrupted");
            undos.put(id, entry);
        }
        /**
         * Looks up the cached JSON snapshot of a grove.
         *
         * @param id MongoDB identifier of the requested record
         * @return the cached JSON, or an empty optional on a cache miss
         */
        public Optional<String> readState(ObjectId id) {
            cacheReads++;
            if (failCacheRead) throw new IllegalStateException("unavailable");
            if (nowSeconds >= expires.getOrDefault(id, 0L)) cached.remove(id);
            return Optional.ofNullable(cached.get(id));
        }
        /**
         * Stores a JSON snapshot with the supplied expiration time.
         *
         * @param id MongoDB identifier of the requested record
         * @param json JSON document to decode or store
         * @param ttl cache lifetime in seconds
         */
        public void writeState(ObjectId id, String json, int ttl) {
            cacheWrites++;
            if (failCacheWrite) throw new IllegalStateException("unavailable");
            lastTtl = ttl; cached.put(id, json); expires.put(id, nowSeconds + ttl);
        }
        /**
         * Removes the cached snapshot for a grove.
         *
         * @param id MongoDB identifier of the requested record
         */
        public void invalidateState(ObjectId id) {
            if (failInvalidation) throw new IllegalStateException("unavailable");
            cached.remove(id); expires.remove(id);
        }
    }
}
