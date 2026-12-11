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

    public MongoGroveRepository(MongoDatabase database) {
        this.database = database;
        groves = database.getCollection(COLLECTION);
    }

    public void ensureSchema() {
        Document dimension = Document.parse("{bsonType: 'int', minimum: 1, maximum: 50}");
        Document properties = Document.parse("{_id: {bsonType: 'objectId'}, "
                + "name: {bsonType: 'string'}, createdAt: {bsonType: 'date'}}")
                .append("width", dimension)
                .append("height", dimension);
        ensureCollection(database, COLLECTION, properties);
    }

    public void insert(Grove grove) {
        groves.insertOne(new Document("_id", grove.id())
                .append("name", grove.name())
                .append("width", grove.width())
                .append("height", grove.height())
                .append("createdAt", Date.from(grove.createdAt())));
    }

    public Optional<Grove> findById(ObjectId id) {
        Document document = groves.find(eq("_id", id)).first();
        return Optional.ofNullable(document).map(row -> new Grove(row.getObjectId("_id"),
                row.getString("name"), row.getInteger("width"), row.getInteger("height"),
                row.getDate("createdAt").toInstant()));
    }

    public List<Grove> findAll() {
        return groves.find().sort(new Document("name", 1).append("_id", 1))
                .map(row -> new Grove(row.getObjectId("_id"), row.getString("name"),
                        row.getInteger("width"), row.getInteger("height"),
                        row.getDate("createdAt").toInstant())).into(new java.util.ArrayList<>());
    }

    public boolean rename(ObjectId id, String name) {
        return groves.updateOne(eq("_id", id), new Document("$set", new Document("name", name)))
                .getMatchedCount() == 1;
    }

    public boolean delete(ObjectId id) {
        return groves.deleteOne(eq("_id", id)).getDeletedCount() == 1;
    }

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

    static Document positionSchema() {
        return Document.parse("{bsonType: 'object', required: ['x', 'y'], properties: "
                + "{x: {bsonType: 'int', minimum: 0}, y: {bsonType: 'int', minimum: 0}}}");
    }
}
