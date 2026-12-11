package whimkin.persistence.redis;

import java.time.Instant;
import org.bson.Document;
import org.bson.types.ObjectId;
import whimkin.dto.GroveState;
import whimkin.model.*;

/** Explicit JSON mapping for the derived state cache. */
public final class GroveStateJson {
    /**
     * Prevents instantiation of this utility class.
     */
    private GroveStateJson() { }

    /**
     * Serializes a grove and its occupants as JSON for the cache.
     *
     * @param state grove state to read or render
     * @return the serialized JSON snapshot
     */
    public static String encode(GroveState state) {
        Grove g = state.grove();
        return new Document("grove", new Document("id", g.id().toHexString()).append("name", g.name())
                .append("width", g.width()).append("height", g.height()).append("createdAt", g.createdAt().toString()))
                .append("creatures", state.creatures().stream().map(c -> object(c.id(), c.groveId(), c.name(), c.position())
                        .append("spiritType", c.spiritType().name())
                        .append("appearance", new Document("color", c.appearance().color())
                                .append("shape", c.appearance().shape().name()))).toList())
                .append("houses", state.houses().stream().map(h -> object(h.id(), h.groveId(), h.name(), h.position())
                        .append("capacity", h.capacity())
                        .append("residentIds", h.residentIds().stream().map(ObjectId::toHexString).toList())).toList())
                .toJson();
    }

    /**
     * Parses cached grove JSON and reconstructs validated model records.
     *
     * @param json JSON document to decode or store
     * @return the assembled grove snapshot
     */
    public static GroveState decode(String json) {
        Document root = Document.parse(json);
        Document g = root.get("grove", Document.class);
        Grove grove = new Grove(id(g, "id"), g.getString("name"), g.getInteger("width"),
                g.getInteger("height"), Instant.parse(g.getString("createdAt")));
        var creatures = root.getList("creatures", Document.class).stream().map(c -> {
            Document a = c.get("appearance", Document.class);
            return new Creature(id(c, "id"), id(c, "groveId"), c.getString("name"),
                    SpiritType.valueOf(c.getString("spiritType")),
                    new Appearance(a.getString("color"), ShapeKind.valueOf(a.getString("shape"))), position(c));
        }).toList();
        var houses = root.getList("houses", Document.class).stream().map(h -> new House(id(h, "id"),
                id(h, "groveId"), h.getString("name"), position(h), h.getInteger("capacity"),
                h.getList("residentIds", String.class).stream().map(ObjectId::new).toList())).toList();
        return new GroveState(grove, creatures, houses);
    }

    /**
     * Retrieves a nested object from the cached document.
     *
     * @param id MongoDB identifier of the requested record
     * @param groveId grove's MongoDB identifier
     * @param name name to display, validate, or save
     * @param position zero-based tile position
     * @return the BSON document
     */
    private static Document object(ObjectId id, ObjectId groveId, String name, Position position) {
        return new Document("id", id.toHexString()).append("groveId", groveId.toHexString()).append("name", name)
                .append("position", new Document("x", position.x()).append("y", position.y()));
    }

    /**
     * Reads a MongoDB identifier from a cached document field.
     *
     * @param row MongoDB record or interface row
     * @param key key or field name to read
     * @return the parsed MongoDB identifier
     */
    private static ObjectId id(Document row, String key) {
        return new ObjectId(row.getString(key));
    }

    /**
     * Reconstructs a tile position from its cached coordinates.
     *
     * @param row MongoDB record or interface row
     * @return the parsed position
     */
    private static Position position(Document row) {
        Document p = row.get("position", Document.class);
        return new Position(p.getInteger("x"), p.getInteger("y"));
    }
}
