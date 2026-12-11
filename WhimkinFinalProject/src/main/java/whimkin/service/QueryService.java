package whimkin.service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.bson.types.ObjectId;
import whimkin.dto.GroveStatistics;
import whimkin.dto.HouseOccupancy;
import whimkin.exception.ValidationException;
import whimkin.model.Creature;
import whimkin.model.SpiritType;
import whimkin.persistence.mongo.*;
import static whimkin.service.ManagementSupport.requireGrove;

/** Queries always read MongoDB, including while a grove is recovering. */
public final class QueryService {
    private final MongoGroveRepository groves;
    private final MongoCreatureRepository creatures;
    private final MongoHouseRepository houses;

    /**
     * Binds search and aggregation operations to the authoritative repositories.
     *
     * @param groves repository for saved groves
     * @param creatures repository for saved creatures
     * @param houses repository for saved houses
     */
    public QueryService(MongoGroveRepository groves, MongoCreatureRepository creatures, MongoHouseRepository houses) {
        this.groves = groves;
        this.creatures = creatures;
        this.houses = houses;
    }

    /**
     * Finds a grove's creatures whose names begin with the literal prefix.
     *
     * @param groveId grove's MongoDB identifier
     * @param prefix literal, case-sensitive name prefix
     * @return the matching creatures
     */
    public List<Creature> searchByNamePrefix(ObjectId groveId, String prefix) {
        requireGrove(groves, groveId);
        return creatures.findByNamePrefix(groveId, prefix);
    }

    /**
     * Finds a grove's creatures of the requested spirit type.
     *
     * @param groveId grove's MongoDB identifier
     * @param type spirit type to query or display
     * @return the matching creatures
     */
    public List<Creature> filterBySpiritType(ObjectId groveId, SpiritType type) {
        requireGrove(groves, groveId);
        requireType(type);
        return creatures.findBySpiritType(groveId, type);
    }

    /**
     * Finds creatures in the grove with no recorded home.
     *
     * @param groveId grove's MongoDB identifier
     * @return the matching creatures
     */
    public List<Creature> unassignedCreatures(ObjectId groveId) {
        requireGrove(groves, groveId);
        return creatures.findUnassigned(groveId);
    }

    /**
     * Summarizes resident and vacant capacity for each cottage.
     *
     * @param groveId grove's MongoDB identifier
     * @return occupancy data for the cottages in the grove
     */
    public List<HouseOccupancy> houseOccupancy(ObjectId groveId) {
        requireGrove(groves, groveId);
        return houses.occupancy(groveId);
    }

    /**
     * Combines creature counts by type and resident capacity for one grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return the creature counts and resident capacity totals
     */
    public GroveStatistics statistics(ObjectId groveId) {
        requireGrove(groves, groveId);
        var counts = creatures.countByType(groveId);
        var occupancy = houses.occupancy(groveId);
        return new GroveStatistics(counts, occupancy.size(),
                occupancy.stream().mapToLong(HouseOccupancy::residentCount).sum(),
                occupancy.stream().mapToLong(HouseOccupancy::vacantCapacity).sum());
    }

    /**
     * Computes separate statistics for every saved grove.
     *
     * @return the statistics keyed by grove ID
     */
    public Map<ObjectId, GroveStatistics> statisticsAllGroves() {
        Map<ObjectId, GroveStatistics> result = new LinkedHashMap<>();
        for (var grove : groves.findAll()) result.put(grove.id(), statistics(grove.id()));
        return result;
    }

    /**
     * Collects execution statistics for the grove's two indexed creature queries.
     *
     * @param groveId grove's MongoDB identifier
     * @param prefix literal, case-sensitive name prefix
     * @param type spirit type to query or display
     * @return the BSON document
     */
    public Document explainIndexedQueries(ObjectId groveId, String prefix, SpiritType type) {
        requireGrove(groves, groveId);
        requireType(type);
        return new Document("groveId", groveId.toHexString()).append("capturedAt", Instant.now().toString())
                .append("prefix", prefix).append("spiritType", type.name())
                .append("namePrefix", creatures.explainNamePrefix(groveId, prefix))
                .append("typeFilter", creatures.explainSpiritType(groveId, type));
    }

    /**
     * Validates the required spirit type for a query.
     *
     * @param type spirit type to query or display
     */
    private void requireType(SpiritType type) {
        if (type == null) throw new ValidationException("A spirit type is required.");
    }
}
