package whimkin.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.ValidationOptions;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.bson.Document;
import org.bson.types.ObjectId;
import whimkin.model.Grove;

import static com.mongodb.client.model.Filters.eq;

/** MongoDB access to the villages collection. */
public class MongoGroveRepository {
    private static final String COLLECTION = "villages";
    private final MongoDatabase database;
    private final MongoCollection<Document> groves;

    /**
     * Binds the repository to the MongoDB villages collection.
     *
     * @param database MongoDB database
     */
    public MongoGroveRepository(MongoDatabase database) {
        this.database = database;
        groves = database.getCollection(COLLECTION);
    }

    /**
     * Ensures the collection validator for saved grove records exists.
     */
    public void ensureSchema() {
        Document dimension = Document.parse("{bsonType: 'int', minimum: 1, maximum: 50}");
        Document properties = Document.parse("{_id: {bsonType: 'objectId'}, "
                + "name: {bsonType: 'string'}, createdAt: {bsonType: 'date'}}")
                .append("width", dimension)
                .append("height", dimension);
        ensureCollection(database, COLLECTION, properties);
    }

    /**
     * Inserts a grove with its dimensions and creation time.
     *
     * @param grove grove record
     */
    public void insert(Grove grove) {
        groves.insertOne(new Document("_id", grove.id())
                .append("name", grove.name())
                .append("width", grove.width())
                .append("height", grove.height())
                .append("createdAt", Date.from(grove.createdAt())));
    }

    /**
     * Looks up one grove by its MongoDB identifier.
     *
     * @param id MongoDB identifier of the requested record
     * @return the matching record or an empty optional when absent
     */
    public Optional<Grove> findById(ObjectId id) {
        Document document = groves.find(eq("_id", id)).first();
        return Optional.ofNullable(document).map(row -> new Grove(row.getObjectId("_id"),
                row.getString("name"), row.getInteger("width"), row.getInteger("height"),
                row.getDate("createdAt").toInstant()));
    }

    /**
     * Reads all saved groves.
     *
     * @return the saved groves
     */
    public List<Grove> findAll() {
        return groves.find().sort(new Document("name", 1).append("_id", 1))
                .map(row -> new Grove(row.getObjectId("_id"), row.getString("name"),
                        row.getInteger("width"), row.getInteger("height"),
                        row.getDate("createdAt").toInstant())).into(new java.util.ArrayList<>());
    }

    /**
     * Updates the saved name of the given grove.
     *
     * @param id MongoDB identifier of the requested record
     * @param name name to display, validate, or save
     * @return {@code true} if the database write matched the expected record
     */
    public boolean rename(ObjectId id, String name) {
        return groves.updateOne(eq("_id", id), new Document("$set", new Document("name", name)))
                .getMatchedCount() == 1;
    }

    /**
     * Deletes one grove document by identifier.
     *
     * @param id MongoDB identifier of the requested record
     * @return {@code true} if the database write matched the expected record
     */
    public boolean delete(ObjectId id) {
        return groves.deleteOne(eq("_id", id)).getDeletedCount() == 1;
    }

    /**
     * Creates a missing collection with the supplied validation rules.
     *
     * @param database MongoDB database
     * @param name name to display, validate, or save
     * @param properties field validation rules
     */
    static void ensureCollection(MongoDatabase database, String name, Document properties) {
        Document schema = new Document("bsonType", "object")
                .append("required", List.copyOf(properties.keySet()))
                .append("properties", properties);
        Document validator = new Document("$jsonSchema", schema);
        if (database.listCollections().filter(eq("name", name)).first() == null) {
            database.createCollection(name, new CreateCollectionOptions()
                    .validationOptions(new ValidationOptions().validator(validator)));
        } else {
            database.runCommand(new Document("collMod", name).append("validator", validator)
                    .append("validationLevel", "strict").append("validationAction", "error"));
        }
    }

    /**
     * Builds the shared validation schema for nonnegative tile coordinates.
     *
     * @return the BSON document
     */
    static Document positionSchema() {
        return Document.parse("{bsonType: 'object', required: ['x', 'y'], properties: "
                + "{x: {bsonType: 'int', minimum: 0}, y: {bsonType: 'int', minimum: 0}}}");
    }
}
