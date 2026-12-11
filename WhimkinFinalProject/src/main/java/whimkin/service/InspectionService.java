package whimkin.service;

import org.bson.types.ObjectId;
import whimkin.dto.GroveInspection;
import whimkin.persistence.mongo.MongoGroveRepository;
import whimkin.persistence.redis.InspectionStore;
import static whimkin.service.ManagementSupport.requireGrove;

/** Inspection never fills the cache, repairs Redis, or changes the grove's status. */
public final class InspectionService {
    private final GroveAccess access;
    private final MongoGroveRepository groves;
    private final InspectionStore redis;

    public InspectionService(GroveAccess access, MongoGroveRepository groves, InspectionStore redis) {
        this.access = access;
        this.groves = groves;
        this.redis = redis;
    }

    public GroveInspection inspect(ObjectId groveId) {
        requireGrove(groves, groveId);
        var snapshot = redis.inspect(groveId);
        return new GroveInspection(groveId, snapshot, access.isRecovering(groveId), access.isCacheDirty(groveId));
    }
}
