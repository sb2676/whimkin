package whimkin.service;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that grove lock identity survives removal of tracked status.
 */
class GroveAccessTest {
    /**
     * Checks that forgetting grove status preserves the lock and that status reads allocate no
     * entries.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    void forgettingStatusKeepsTheSameLockAndStatusReadsDoNotRecreateEntries() throws Exception {
        var access = new GroveAccess(); var id = new ObjectId();
        var lock = access.lock(id); access.markReady(id);
        access.forget(id);
        assertSame(lock, access.lock(id)); assertTrue(access.isRecovering(id)); assertTrue(access.isCacheDirty(id));
        var field = GroveAccess.class.getDeclaredField("groves"); field.setAccessible(true);
        assertTrue(((java.util.Map<?, ?>) field.get(access)).isEmpty());
    }
}
