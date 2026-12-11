package whimkin;

import com.mongodb.ExplainVerbosity;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.*;
import java.lang.reflect.Proxy;
import java.util.*;
import org.bson.*;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import whimkin.app.WhimkinApplication;
import whimkin.exception.*;
import whimkin.model.*;
import whimkin.persistence.mongo.*;
import whimkin.service.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies MongoDB filters, aggregation pipelines, execution statistics, and live seed queries.
 */
class QueryIntegrationTest {
    /**
     * Checks that name search uses a literal, anchored, case-sensitive prefix.
     */
    @Test
    void prefixIsAnchoredCaseSensitiveAndEscapesRegexCharacters() {
        var db = new RecordingMongo(); var repository = new MongoCreatureRepository(db.database);
        var grove = new ObjectId();
        repository.findByNamePrefix(grove, " A.*[ ");
        var conditions = db.filters.getFirst().getArray("$and");
        assertEquals(grove, conditions.get(0).asDocument().getObjectId("villageId").getValue());
        var regex = conditions.get(1).asDocument().getRegularExpression("name");
        assertEquals("^A\\.\\*\\[", regex.getPattern()); assertEquals("", regex.getOptions());
        var pattern = java.util.regex.Pattern.compile(regex.getPattern());
        assertTrue(pattern.matcher("A.*[spirit").find());
        assertFalse(pattern.matcher("Axxxspirit").find()); assertFalse(pattern.matcher("a.*[spirit").find());
        assertThrows(ValidationException.class, () -> repository.findByNamePrefix(grove, " "));
        assertThrows(ValidationException.class, () -> repository.findByNamePrefix(grove, "x".repeat(41)));
    }

    /**
     * Checks that spirit queries constrain the grove and reconstruct the full creature record.
     */
    @Test
    void typeFilterIsScopedToGroveAndMapsFullCreature() {
        var db = new RecordingMongo(); var sample = SeedService.sampleData().getFirst().creatures().getFirst();
        db.rows.put("creatures", List.of(creatureDocument(sample)));
        var result = new MongoCreatureRepository(db.database).findBySpiritType(sample.groveId(), SpiritType.FIRE);
        assertEquals(List.of(sample), result);
        var conditions = db.filters.getFirst().getArray("$and");
        assertEquals(sample.groveId(), conditions.get(0).asDocument().getObjectId("villageId").getValue());
        assertEquals("FIRE", conditions.get(1).asDocument().getString("spiritType").getValue());
    }

    /**
     * Checks that the unassigned-creature lookup uses resident IDs from the same grove.
     */
    @Test
    void unassignedLookupUsesHouseResidentReferencesAndSameGrove() {
        var db = new RecordingMongo(); var grove = new ObjectId();
        new MongoCreatureRepository(db.database).findUnassigned(grove);
        var stages = db.pipelines.getFirst();
        assertEquals(grove, stages.get(0).getDocument("$match").getObjectId("villageId").getValue());
        var lookup = stages.get(1).getDocument("$lookup");
        assertEquals("buildings", lookup.getString("from").getValue());
        assertEquals("_id", lookup.getString("localField").getValue());
        assertEquals("residentIds", lookup.getString("foreignField").getValue());
        assertEquals(grove, lookup.getArray("pipeline").getFirst().asDocument()
                .getDocument("$match").getObjectId("villageId").getValue());
        assertEquals(0, stages.get(2).getDocument("$match").getDocument("homes").getInt32("$size").getValue());
    }

    /**
     * Checks that statistics combine grouped creature counts with residential capacity.
     */
    @Test
    void statisticsCombineMongoGroupCountsWithHouseCapacity() {
        var db = new RecordingMongo(); var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        db.rows.put("creatures", List.of(new Document("_id", "FIRE").append("count", 2L),
                new Document("_id", "AIR").append("count", 1)));
        db.rows.put("buildings", List.of(occupancy(2), occupancy(1), occupancy(0)));
        var service = new QueryService(f.gr, new MongoCreatureRepository(db.database), new MongoHouseRepository(db.database));
        var stats = service.statistics(g.id());
        assertEquals(Map.of(SpiritType.FIRE, 2L, SpiritType.AIR, 1L, SpiritType.EARTH, 0L, SpiritType.WATER, 0L),
                stats.creatureCountsByType());
        assertEquals(3, stats.houseCount()); assertEquals(3, stats.occupiedCapacity()); assertEquals(3, stats.vacantCapacity());
        assertEquals("$spiritType", db.pipelines.get(0).get(1).getDocument("$group").getString("_id").getValue());
        assertEquals("$residentIds", db.pipelines.get(1).get(1).getDocument("$project")
                .getDocument("residentCount").getString("$size").getValue());
        assertThrows(UnsupportedOperationException.class, () -> stats.creatureCountsByType().clear());
        db.rows.clear();
        var empty = service.statistics(g.id());
        assertEquals(0, empty.houseCount()); assertEquals(0, empty.vacantCapacity());
        assertTrue(empty.creatureCountsByType().values().stream().allMatch(count -> count == 0));
        f.grove(); assertEquals(2, service.statisticsAllGroves().size());
        assertThrows(NotFoundException.class, () -> service.statistics(new ObjectId()));
        assertThrows(ValidationException.class, () -> service.filterBySpiritType(g.id(), null));
    }

    /**
     * Checks that explain uses execution statistics and the same filters as the interactive
     * queries.
     */
    @Test
    void explainsUseExecutionStatsAndTheSameFiltersAsQueries() {
        var db = new RecordingMongo(); var f = new CrudIntegrationTest.Fixture(); var g = f.grove();
        var service = new QueryService(f.gr, new MongoCreatureRepository(db.database), new MongoHouseRepository(db.database));
        service.searchByNamePrefix(g.id(), "Em"); service.filterBySpiritType(g.id(), SpiritType.FIRE);
        var report = service.explainIndexedQueries(g.id(), "Em", SpiritType.FIRE);
        assertEquals(db.filters.get(0), db.filters.get(2)); assertEquals(db.filters.get(1), db.filters.get(3));
        assertEquals(List.of(ExplainVerbosity.EXECUTION_STATS, ExplainVerbosity.EXECUTION_STATS), db.verbosity);
        assertTrue(report.get("namePrefix", Document.class).containsKey("executionStats"));
        assertEquals(g.id().toHexString(), report.getString("groveId"));
    }

    /**
     * Runs the seed queries and execution plans against isolated live databases.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "WHIMKIN_LIVE_TESTS", matches = "true")
    void liveSeedQueriesAndExecutionPlans() throws Exception {
        String database = System.getenv("MONGODB_DATABASE");
        assertNotNull(database, "Use an empty, isolated *_test database.");
        assertTrue(database.endsWith("_test"), "Live test requires an isolated *_test database.");
        try (var app = WhimkinApplication.open()) {
            assertTrue(app.groves().listGroves().isEmpty(), "Live test requires an empty database.");
            var groves = app.seed().seed();
            var directory = java.nio.file.Path.of("target", "query-evidence");
            java.nio.file.Files.createDirectories(directory);
            for (int i = 0; i < groves.size(); i++) {
                var id = groves.get(i).id();
                var sample = SeedService.sampleData().get(i);
                var prefix = sample.creatures().getFirst().name().substring(0, 2);
                assertEquals(List.of(sample.creatures().getFirst()), app.queries().searchByNamePrefix(id, prefix));
                assertEquals(List.of(sample.creatures().getFirst()), app.queries().filterBySpiritType(id, SpiritType.FIRE));
                assertTrue(app.queries().searchByNamePrefix(id, ".*").isEmpty());
                assertEquals(List.of(sample.creatures().get(3)), app.queries().unassignedCreatures(id));
                var stats = app.queries().statistics(id);
                assertEquals(3, stats.houseCount()); assertEquals(3, stats.occupiedCapacity()); assertEquals(3, stats.vacantCapacity());
                assertEquals(List.of(2, 1, 0), app.queries().houseOccupancy(id).stream().map(h -> h.residentCount()).toList());
                assertTrue(stats.creatureCountsByType().values().stream().allMatch(count -> count == 1));
                var evidence = app.queries().explainIndexedQueries(id, prefix, SpiritType.FIRE);
                for (String query : List.of("namePrefix", "typeFilter")) {
                    var plan = evidence.get(query, Document.class);
                    assertTrue(plan.containsKey("executionStats"));
                    assertEquals(1, ((Number) plan.get("executionStats", Document.class).get("nReturned")).intValue());
                }
                java.nio.file.Files.writeString(directory.resolve(id.toHexString() + ".json"), evidence.toJson(
                        org.bson.json.JsonWriterSettings.builder().indent(true).build()));
            }
            assertEquals(3, app.queries().statisticsAllGroves().size());
            // Only remove these newly loaded groves after all assertions pass. Failures leave data for inspection.
            for (var grove : groves) app.groves().deleteGrove(grove.id());
        }
    }

    /**
     * Builds a sample MongoDB document for the supplied creature.
     *
     * @param c creature record to use
     * @return the BSON document
     */
    private static Document creatureDocument(Creature c) {
        return new Document("_id", c.id()).append("villageId", c.groveId()).append("name", c.name())
                .append("spiritType", c.spiritType().name())
                .append("appearance", new Document("color", c.appearance().color()).append("shape", c.appearance().shape().name()))
                .append("position", new Document("x", c.position().x()).append("y", c.position().y()));
    }

    /**
     * Builds a sample MongoDB aggregation result for house occupancy.
     *
     * @param residents resident IDs or number of assigned residents
     * @return a sample house occupancy aggregation document
     */
    private static Document occupancy(int residents) {
        return new Document("_id", new ObjectId()).append("name", "Home").append("capacity", 2).append("residentCount", residents);
    }

    /** Captures real driver filters/pipelines and supplies fixed rows; does not emulate MongoDB. */
    private static final class RecordingMongo {
        final Map<String, List<Document>> rows = new HashMap<>();
        final List<BsonDocument> filters = new ArrayList<>();
        final List<List<BsonDocument>> pipelines = new ArrayList<>();
        final List<ExplainVerbosity> verbosity = new ArrayList<>();
        final MongoDatabase database = (MongoDatabase) Proxy.newProxyInstance(MongoDatabase.class.getClassLoader(),
                new Class<?>[]{MongoDatabase.class}, (proxy, method, args) -> collection((String) args[0]));

        /**
         * Creates a MongoDB collection double that captures calls and arguments.
         *
         * @param name name to display, validate, or save
         * @return the test double or recorded result
         */
        private Object collection(String name) {
            return Proxy.newProxyInstance(MongoCollection.class.getClassLoader(), new Class<?>[]{MongoCollection.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "find" -> {
                            filters.add(bson((Bson) args[0]));
                            yield iterable(FindIterable.class, rows.getOrDefault(name, List.of()));
                        }
                        case "aggregate" -> {
                            @SuppressWarnings("unchecked") var pipeline = (List<Bson>) args[0];
                            pipelines.add(pipeline.stream().map(this::bson).toList());
                            yield iterable(AggregateIterable.class, rows.getOrDefault(name, List.of()));
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        /**
         * Creates an iterable double for the configured MongoDB results.
         *
         * @param type expected value type
         * @param values collection of recorded values
         * @return the test double or recorded result
         */
        @SuppressWarnings("unchecked")
        private Object iterable(Class<?> type, List<?> values) {
            return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> switch (method.getName()) {
                case "sort" -> proxy;
                case "map" -> {
                    var mapper = (com.mongodb.Function<Object, Object>) args[0];
                    yield iterable(MongoIterable.class, values.stream().map(value -> mapper.apply(value)).toList());
                }
                case "into" -> { ((Collection<Object>) args[0]).addAll(values); yield args[0]; }
                case "explain" -> {
                    verbosity.add((ExplainVerbosity) args[0]);
                    yield new Document("executionStats", new Document("nReturned", 1)); // Test stub only.
                }
                case "iterator" -> cursor(values.iterator());
                default -> throw new UnsupportedOperationException(method.getName());
            });
        }

        /**
         * Exposes test documents through a MongoDB cursor double.
         *
         * @param iterator iterator over test results
         * @return test documents through a MongoDB cursor double
         */
        private Object cursor(Iterator<?> iterator) {
            return Proxy.newProxyInstance(MongoCursor.class.getClassLoader(), new Class<?>[]{MongoCursor.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "hasNext" -> iterator.hasNext();
                        case "next" -> iterator.next();
                        case "close" -> null;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        /**
         * Converts a query argument to a BSON document for assertions.
         *
         * @param value value to use
         * @return the converted BSON document
         */
        private BsonDocument bson(Bson value) {
            return value.toBsonDocument(Document.class, MongoClientSettings.getDefaultCodecRegistry());
        }
    }
}
