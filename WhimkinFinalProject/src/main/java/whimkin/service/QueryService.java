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

    public QueryService(MongoGroveRepository groves, MongoCreatureRepository creatures, MongoHouseRepository houses) {
        this.groves = groves;
        this.creatures = creatures;
        this.houses = houses;
    }

    public List<Creature> searchByNamePrefix(ObjectId groveId, String prefix) {
        requireGrove(groves, groveId);
        return creatures.findByNamePrefix(groveId, prefix);
    }

    public List<Creature> filterBySpiritType(ObjectId groveId, SpiritType type) {
        requireGrove(groves, groveId);
        requireType(type);
        return creatures.findBySpiritType(groveId, type);
    }

    public List<Creature> unassignedCreatures(ObjectId groveId) {
        requireGrove(groves, groveId);
        return creatures.findUnassigned(groveId);
    }

    public List<HouseOccupancy> houseOccupancy(ObjectId groveId) {
        requireGrove(groves, groveId);
        return houses.occupancy(groveId);
    }

    public GroveStatistics statistics(ObjectId groveId) {
        requireGrove(groves, groveId);
        var counts = creatures.countByType(groveId);
        var occupancy = houses.occupancy(groveId);
        return new GroveStatistics(counts, occupancy.size(),
                occupancy.stream().mapToLong(HouseOccupancy::residentCount).sum(),
                occupancy.stream().mapToLong(HouseOccupancy::vacantCapacity).sum());
    }

    public Map<ObjectId, GroveStatistics> statisticsAllGroves() {
        Map<ObjectId, GroveStatistics> result = new LinkedHashMap<>();
        for (var grove : groves.findAll()) result.put(grove.id(), statistics(grove.id()));
        return result;
    }

    public Document explainIndexedQueries(ObjectId groveId, String prefix, SpiritType type) {
        requireGrove(groves, groveId);
        requireType(type);
        return new Document("groveId", groveId.toHexString()).append("capturedAt", Instant.now().toString())
                .append("prefix", prefix).append("spiritType", type.name())
                .append("namePrefix", creatures.explainNamePrefix(groveId, prefix))
                .append("typeFilter", creatures.explainSpiritType(groveId, type));
    }

    private void requireType(SpiritType type) {
        if (type == null) throw new ValidationException("A spirit type is required.");
    }
}
