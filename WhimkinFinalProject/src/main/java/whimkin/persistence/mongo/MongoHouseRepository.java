package whimkin.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import org.bson.types.ObjectId;
import whimkin.model.House;
import whimkin.model.Position;
import java.util.List;
import java.util.Optional;
import whimkin.dto.HouseOccupancy;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Indexes.ascending;

/** MongoDB access to the buildings collection. */
public class MongoHouseRepository {
    private static final String COLLECTION = "buildings";
    private final MongoDatabase database;
    private final MongoCollection<Document> houses;

    /**
     * Binds the repository to the MongoDB buildings collection.
     *
     * @param database MongoDB database
     */
    public MongoHouseRepository(MongoDatabase database) {
        this.database = database;
        houses = database.getCollection(COLLECTION);
    }

    /**
     * Ensures the cottage validator and grove index exist.
     */
    public void ensureSchema() {
        Document properties = Document.parse("""
            {
              _id: {bsonType: 'objectId'},
              villageId: {bsonType: 'objectId'},
              name: {bsonType: 'string'},
              type: {bsonType: 'string', enum: ['HOUSE']},
              capacity: {bsonType: 'int', enum: [2]},
              residentIds: {
                bsonType: 'array', maxItems: 2, uniqueItems: true, items: {bsonType: 'objectId'}
              }
            }
            """).append("position", MongoGroveRepository.positionSchema());
        MongoGroveRepository.ensureCollection(database, COLLECTION, properties);
        houses.createIndex(ascending("villageId"));
    }

    /**
     * Checks whether the grove has any saved cottages.
     *
     * @param groveId grove's MongoDB identifier
     * @return {@code true} if any cottages belong to the grove
     */
    public boolean hasHouses(ObjectId groveId) {
        return houses.find(eq("villageId", groveId)).projection(new Document("_id", 1)).first() != null;
    }

    /**
     * Inserts a cottage with its position, capacity, and resident IDs.
     *
     * @param house cottage record to use
     */
    public void insert(House house) {
        houses.insertOne(new Document("_id", house.id()).append("villageId", house.groveId())
                .append("name", house.name()).append("type", "HOUSE").append("capacity", house.capacity())
                .append("residentIds", house.residentIds()).append("position",
                        new Document("x", house.position().x()).append("y", house.position().y())));
    }

    /**
     * Looks up one cottage by its MongoDB identifier.
     *
     * @param id MongoDB identifier of the requested record
     * @return the matching record or an empty optional when absent
     */
    public Optional<House> findById(ObjectId id) {
        return Optional.ofNullable(houses.find(eq("_id", id)).first()).map(this::fromDocument);
    }

    /**
     * Reads the saved cottages belonging to a grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return the cottages belonging to the grove
     */
    public List<House> findByGrove(ObjectId groveId) {
        return houses.find(eq("villageId", groveId)).map(this::fromDocument).into(new java.util.ArrayList<>());
    }

    /**
     * Aggregates the resident count and capacity of each cottage in the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return the occupancy of each cottage in the grove
     */
    public List<HouseOccupancy> occupancy(ObjectId groveId) {
        var pipeline = List.of(new Document("$match", new Document("villageId", groveId)),
                new Document("$project", new Document("name", 1).append("capacity", 1)
                        .append("residentCount", new Document("$size", "$residentIds"))),
                new Document("$sort", new Document("name", 1)));
        return houses.aggregate(pipeline).map(row -> new HouseOccupancy(row.getObjectId("_id"),
                row.getString("name"), row.getInteger("residentCount"), row.getInteger("capacity")))
                .into(new java.util.ArrayList<>());
    }

    /**
     * Updates the saved name of the given cottage.
     *
     * @param id MongoDB identifier of the requested record
     * @param name name to display, validate, or save
     * @return {@code true} if the database write matched the expected record
     */
    public boolean rename(ObjectId id, String name) {
        return houses.updateOne(eq("_id", id), new Document("$set", new Document("name", name)))
                .getMatchedCount() == 1;
    }

    /**
     * Updates the cottage position only when its saved position matches the expected origin.
     *
     * @param id MongoDB identifier of the requested record
     * @param expected expected original position
     * @param destination tile to move to
     * @return {@code true} if the database write matched the expected record
     */
    public boolean move(ObjectId id, Position expected, Position destination) {
        return houses.updateOne(com.mongodb.client.model.Filters.and(eq("_id", id),
                        eq("position.x", expected.x()), eq("position.y", expected.y())),
                new Document("$set", new Document("position", new Document("x", destination.x())
                        .append("y", destination.y())))).getMatchedCount() == 1;
    }

    /**
     * Pulls the creature ID from resident arrays within the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @param creatureId creature's MongoDB identifier
     */
    public void removeResident(ObjectId groveId, ObjectId creatureId) {
        houses.updateMany(eq("villageId", groveId),
                new Document("$pull", new Document("residentIds", creatureId)));
    }

    /**
     * Deletes one cottage document by identifier.
     *
     * @param id MongoDB identifier of the requested record
     * @return {@code true} if the database write matched the expected record
     */
    public boolean delete(ObjectId id) {
        return houses.deleteOne(eq("_id", id)).getDeletedCount() == 1;
    }

    /**
     * Updates the resident array only if it matches the expected previous array.
     *
     * @param id MongoDB identifier of the requested record
     * @param expected expected value used for comparison
     * @param residents resident IDs or number of assigned residents
     * @return {@code true} if the expected resident array matched
     */
    public boolean replaceResidents(ObjectId id, List<ObjectId> expected, List<ObjectId> residents) {
        return houses.updateOne(com.mongodb.client.model.Filters.and(eq("_id", id), eq("residentIds", expected)),
                new Document("$set", new Document("residentIds", residents))).getMatchedCount() == 1;
    }

    /**
     * Deletes an empty cottage only when its saved position matches the supplied tile.
     *
     * @param id MongoDB identifier of the requested record
     * @param position zero-based tile position
     * @return {@code true} if the database write matched the expected record
     */
    public boolean deleteEmptyAt(ObjectId id, Position position) {
        return houses.deleteOne(com.mongodb.client.model.Filters.and(eq("_id", id),
                eq("position.x", position.x()), eq("position.y", position.y()),
                eq("residentIds", List.of()))).getDeletedCount() == 1;
    }

    /**
     * Deletes the cottage documents for a grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    public void deleteByGrove(ObjectId groveId) {
        houses.deleteMany(eq("villageId", groveId));
    }

    /**
     * Maps a MongoDB building document to the cottage model.
     *
     * @param row MongoDB record or interface row
     * @return the model reconstructed from the database document
     */
    private House fromDocument(Document row) {
        Document position = row.get("position", Document.class);
        return new House(row.getObjectId("_id"), row.getObjectId("villageId"), row.getString("name"),
                new Position(position.getInteger("x"), position.getInteger("y")), row.getInteger("capacity"),
                row.getList("residentIds", ObjectId.class));
    }
}
