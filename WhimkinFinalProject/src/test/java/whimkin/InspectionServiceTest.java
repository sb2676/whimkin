package whimkin;

import java.util.*;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.dto.RedisInspection;
import whimkin.exception.*;
import whimkin.service.InspectionService;
import static org.junit.jupiter.api.Assertions.*;

class InspectionServiceTest {
    @Test
    void demoLossIsScopedBlocksBeforeDeletionAndPreservesAuthoritativeDataUndoAndCache() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove(); var c=f.creature(g.id());
        var other=f.grove(); f.creature(other.id()); var h=f.houses.placeHouse(g.id(),"Home",new whimkin.model.Position(1,0));
        f.groves.getState(g.id()); var cache=f.cached.get(g.id()); var undo=f.undos.get(g.id());
        var service=new InspectionService(f.access,f.gr,new whimkin.persistence.redis.InspectionStore() {
            public RedisInspection inspect(ObjectId id) { throw new UnsupportedOperationException(); }
            public void simulateGridLoss(ObjectId id) { assertEquals(g.id(),id);assertTrue(f.groves.isRecovering(id));f.clearGrid(id); }
        });
        service.simulateRedisLoss(g.id());
        assertTrue(f.readGrid(g.id()).isEmpty());assertFalse(f.readGrid(other.id()).isEmpty());
        assertEquals(c,f.cs.get(c.id()));assertEquals(h,f.hs.get(h.id()));assertEquals(cache,f.cached.get(g.id()));assertEquals(undo,f.undos.get(g.id()));
        assertFalse(f.groves.isRecovering(other.id()));
        assertThrows(ConsistencyException.class,()->f.houses.renameHouse(g.id(),h.id(),"Blocked"));
        assertThrows(NotFoundException.class,()->service.simulateRedisLoss(new ObjectId()));
        f.recovery.recover(g.id());assertFalse(f.groves.isRecovering(g.id()));assertEquals(2,f.readGrid(g.id()).size());
    }

    @Test
    void uncertainDemoDeletionLeavesWritesBlocked() {
        var f=new CrudIntegrationTest.Fixture();var g=f.grove();
        var service=new InspectionService(f.access,f.gr,id->new RedisInspection(Map.of(),Optional.empty(),Optional.empty(),-2));
        assertThrows(UnsupportedOperationException.class,()->service.simulateRedisLoss(g.id()));
        assertTrue(f.groves.isRecovering(g.id()));
    }
    @Test
    void reportsRawValuesWithoutFillingCacheRepairingKeysOrChangingFlags() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var fields = new HashMap<>(Map.of("broken tile", "not an object id"));
        var raw = new RedisInspection(fields, Optional.of("malformed undo"), Optional.of("raw cache"), 17);
        var service = new InspectionService(f.access, f.gr, id -> raw);
        var snapshot = service.inspect(g.id());
        assertEquals(g.id(), snapshot.groveId()); assertEquals(raw, snapshot.redis());
        assertFalse(snapshot.recovering()); assertFalse(snapshot.cacheDirty());
        assertEquals(0, f.cacheWrites); assertEquals(0, f.cacheReads);
        fields.clear(); assertEquals(Map.of("broken tile", "not an object id"), snapshot.redis().gridHash());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.redis().gridHash().clear());
        assertTrue(snapshot.redis().cachePresent()); assertEquals(17, snapshot.redis().cacheTtlSeconds());
    }

    @Test
    void remainsAvailableDuringRecoveryAndDoesNotMaskMissingCacheAsAHit() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var service = new InspectionService(f.access, f.gr,
                id -> new RedisInspection(Map.of(), Optional.empty(), Optional.empty(), -2));
        f.onGridWrite = () -> {
            var snapshot = service.inspect(g.id());
            assertTrue(snapshot.recovering()); assertTrue(snapshot.cacheDirty());
            assertFalse(snapshot.redis().cachePresent()); assertEquals(-2, snapshot.redis().cacheTtlSeconds());
        };
        f.recovery.recover(g.id());
        assertFalse(service.inspect(g.id()).recovering());
        assertEquals(0, f.cacheWrites);
    }

    @Test
    void failedInspectionDoesNotChangeReadinessAndMissingGroveDoesNotReadRedis() {
        var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var service = new InspectionService(f.access, f.gr, id -> {
            calls.incrementAndGet(); throw new IllegalStateException("Redis unavailable");
        });
        assertThrows(NotFoundException.class, () -> service.inspect(new ObjectId())); assertEquals(0, calls.get());
        assertThrows(IllegalStateException.class, () -> service.inspect(g.id()));
        assertFalse(f.groves.isRecovering(g.id())); assertEquals(0, f.cacheWrites);
    }
}
