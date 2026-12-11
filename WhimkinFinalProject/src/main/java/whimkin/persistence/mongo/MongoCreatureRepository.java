package whimkin.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.EnumMap;
import java.util.ArrayList;
import java.util.regex.Pattern;
import com.mongodb.ExplainVerbosity;
import org.bson.conversions.Bson;
import whimkin.exception.ValidationException;
import org.bson.Document;
import org.bson.types.ObjectId;
import whimkin.model.Appearance;
import whimkin.model.Creature;
import whimkin.model.Position;
import whimkin.model.ShapeKind;
import whimkin.model.SpiritType;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.regex;
import static com.mongodb.client.model.Indexes.ascending;

/** MongoDB access to the creatures collection. */
public class MongoCreatureRepository {
    private static final String COLLECTION = "creatures";
    private final MongoDatabase database;
    private final MongoCollection<Document> creatures;

    /**
     * Binds the repository to the MongoDB creatures collection.
     *
     * @param database MongoDB database
     */
    public MongoCreatureRepository(MongoDatabase database) {
        this.database = database;
        creatures = database.getCollection(COLLECTION);
    }

    /**
     * Ensures the collection validator and compound search indexes exist.
     */
    public void ensureSchema() {
        Document properties = Document.parse("""
            {
              _id: {bsonType: 'objectId'},
              villageId: {bsonType: 'objectId'},
              name: {bsonType: 'string'},
              spiritType: {bsonType: 'string', enum: ['FIRE', 'WATER', 'EARTH', 'AIR']},
              appearance: {
                bsonType: 'object',
                required: ['color', 'shape'],
                properties: {
                  color: {bsonType: 'string'},
                  shape: {bsonType: 'string', enum: ['CIRCLE', 'ELLIPSE', 'RECTANGLE', 'POLYGON']}
                }
              }
            }
            """).append("position", MongoGroveRepository.positionSchema());
        MongoGroveRepository.ensureCollection(database, COLLECTION, properties);
        creatures.createIndex(ascending("villageId", "spiritType"));
        creatures.createIndex(ascending("villageId", "name"));
    }

    /**
     * Checks whether the grove has any saved Whimkins.
     *
     * @param groveId grove's MongoDB identifier
     * @return {@code true} if any creatures belong to the grove
     */
    public boolean hasCreatures(ObjectId groveId) {
        return creatures.find(eq("villageId", groveId)).projection(new Document("_id", 1)).first() != null;
    }

    /**
     * Inserts the creature and its nested appearance and coordinates.
     *
     * @param creature creature record to use
     */
    public void insert(Creature creature) {
        var appearance = new Document("color", creature.appearance().color())
                .append("shape", creature.appearance().shape().name());
        var position = new Document("x", creature.position().x()).append("y", creature.position().y());
        creatures.insertOne(new Document("_id", creature.id())
                .append("villageId", creature.groveId())
                .append("name", creature.name())
                .append("spiritType", creature.spiritType().name())
                .append("appearance", appearance)
                .append("position", position));
    }

    /**
     * Looks up one creature by its MongoDB identifier.
     *
     * @param id MongoDB identifier of the requested record
     * @return the matching record or an empty optional when absent
     */
    public Optional<Creature> findById(ObjectId id) {
        return Optional.ofNullable(creatures.find(eq("_id", id)).first()).map(this::fromDocument);
    }

    /**
     * Reads the saved creatures belonging to a grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return the saved creatures
     */
    public java.util.List<Creature> findByGrove(ObjectId groveId) {
        return creatures.find(eq("villageId", groveId)).map(this::fromDocument)
                .into(new java.util.ArrayList<>());
    }

    /**
     * Finds creatures with a literal, case-sensitive name prefix within the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @param prefix literal, case-sensitive name prefix
     * @return the matching creatures
     */
    public List<Creature> findByNamePrefix(ObjectId groveId, String prefix) {
        return creatures.find(prefixFilter(groveId, prefix)).sort(new Document("name", 1))
                .map(this::fromDocument).into(new ArrayList<>());
    }

    /**
     * Finds creatures of the requested spirit type within the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @param type spirit type to query or display
     * @return the matching creatures
     */
    public List<Creature> findBySpiritType(ObjectId groveId, SpiritType type) {
        return creatures.find(and(eq("villageId", groveId), eq("spiritType", type.name())))
                .sort(new Document("name", 1)).map(this::fromDocument).into(new ArrayList<>());
    }

    /**
     * Uses a scoped house lookup to find creatures without a resident reference.
     *
     * @param groveId grove's MongoDB identifier
     * @return the matching creatures
     */
    public List<Creature> findUnassigned(ObjectId groveId) {
        var pipeline = List.of(new Document("$match", new Document("villageId", groveId)),
                new Document("$lookup", new Document("from", "buildings")
                        .append("localField", "_id").append("foreignField", "residentIds")
                        .append("pipeline", List.of(new Document("$match", new Document("villageId", groveId))))
                        .append("as", "homes")),
                new Document("$match", new Document("homes", new Document("$size", 0))),
                new Document("$sort", new Document("name", 1)));
        return creatures.aggregate(pipeline).map(this::fromDocument).into(new ArrayList<>());
    }

    /**
     * Aggregates creature counts by spirit type for the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return the creature count for each spirit type present
     */
    public Map<SpiritType, Long> countByType(ObjectId groveId) {
        var pipeline = List.of(new Document("$match", new Document("villageId", groveId)),
                new Document("$group", new Document("_id", "$spiritType")
                        .append("count", new Document("$sum", 1))));
        Map<SpiritType, Long> counts = new EnumMap<>(SpiritType.class);
        for (SpiritType type : SpiritType.values()) counts.put(type, 0L);
        for (Document row : creatures.aggregate(pipeline)) {
            counts.put(SpiritType.valueOf(row.getString("_id")), ((Number) row.get("count")).longValue());
        }
        return counts;
    }

    /**
     * Collects execution statistics for the actual name-prefix query.
     *
     * @param groveId grove's MongoDB identifier
     * @param prefix literal, case-sensitive name prefix
     * @return the BSON document
     */
    public Document explainNamePrefix(ObjectId groveId, String prefix) {
        return creatures.find(prefixFilter(groveId, prefix)).sort(new Document("name", 1))
                .explain(ExplainVerbosity.EXECUTION_STATS);
    }

    /**
     * Collects execution statistics for the actual spirit-type query.
     *
     * @param groveId grove's MongoDB identifier
     * @param type spirit type to query or display
     * @return the BSON document
     */
    public Document explainSpiritType(ObjectId groveId, SpiritType type) {
        return creatures.find(and(eq("villageId", groveId), eq("spiritType", type.name())))
                .sort(new Document("name", 1)).explain(ExplainVerbosity.EXECUTION_STATS);
    }

    /**
     * Builds the grove-scoped query with an anchored, quoted name prefix.
     *
     * @param groveId grove's MongoDB identifier
     * @param prefix literal, case-sensitive name prefix
     * @return the query filter
     */
    private Bson prefixFilter(ObjectId groveId, String prefix) {
        if (prefix == null || prefix.isBlank() || prefix.strip().length() > 40) {
            throw new ValidationException("Name prefix must contain 1 to 40 characters.");
        }
        StringBuilder escaped = new StringBuilder("^");
        for (char character : prefix.strip().toCharArray()) {
            if ("\\.^$|?*+()[]{}".indexOf(character) >= 0) escaped.append('\\');
            escaped.append(character);
        }
        return and(eq("villageId", groveId), regex("name", Pattern.compile(escaped.toString())));
    }

    /**
     * Updates the editable appearance and identity fields of a creature.
     *
     * @param creature creature record to use
     * @return {@code true} if the database write matched the expected record
     */
    public boolean edit(Creature creature) {
        var fields = new Document("name", creature.name()).append("spiritType", creature.spiritType().name())
                .append("appearance", new Document("color", creature.appearance().color())
                        .append("shape", creature.appearance().shape().name()));
        return creatures.updateOne(eq("_id", creature.id()), new Document("$set", fields)).getMatchedCount() == 1;
    }

    /**
     * Updates the creature position only when its saved position matches the expected origin.
     *
     * @param id MongoDB identifier of the requested record
     * @param expected expected original position
     * @param destination tile to move to
     * @return {@code true} if the database write matched the expected record
     */
    public boolean move(ObjectId id, Position expected, Position destination) {
        return creatures.updateOne(com.mongodb.client.model.Filters.and(eq("_id", id),
                        eq("position.x", expected.x()), eq("position.y", expected.y())),
                new Document("$set", new Document("position", new Document("x", destination.x())
                        .append("y", destination.y())))).getMatchedCount() == 1;
    }

    /**
     * Deletes one creature by identifier.
     *
     * @param id MongoDB identifier of the requested record
     * @return {@code true} if the database write matched the expected record
     */
    public boolean delete(ObjectId id) {
        return creatures.deleteOne(eq("_id", id)).getDeletedCount() == 1;
    }

    /**
     * Deletes the creature documents for a grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    public void deleteByGrove(ObjectId groveId) {
        creatures.deleteMany(eq("villageId", groveId));
    }

    /**
     * Maps a MongoDB creature document and its nested fields to a model.
     *
     * @param row MongoDB record or interface row
     * @return the model reconstructed from the database document
     */
    private Creature fromDocument(Document row) {
            Document appearance = row.get("appearance", Document.class);
            Document position = row.get("position", Document.class);
            return new Creature(row.getObjectId("_id"), row.getObjectId("villageId"), row.getString("name"),
                    SpiritType.valueOf(row.getString("spiritType")),
                    new Appearance(appearance.getString("color"), ShapeKind.valueOf(appearance.getString("shape"))),
                    new Position(position.getInteger("x"), position.getInteger("y")));
    }
}
