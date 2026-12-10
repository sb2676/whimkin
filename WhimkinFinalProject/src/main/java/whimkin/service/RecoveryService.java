package whimkin.service;

import org.bson.types.ObjectId;
import java.util.Set;

/** Rebuild derived Redis state from MongoDB. */
public final class RecoveryService {
    public void recover(ObjectId groveId) {
        throw new UnsupportedOperationException("Grove recovery is not implemented in the skeleton.");
    }

    /** Eventually returns the ids that remain blocked. */
    public Set<ObjectId> recoverAll() {
        throw new UnsupportedOperationException("Startup recovery is not implemented in the skeleton.");
    }
}
