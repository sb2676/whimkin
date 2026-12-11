package whimkin.persistence.redis;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.params.SetParams;
import whimkin.dto.UndoEntry;
import whimkin.dto.RedisInspection;
import java.util.List;
import whimkin.model.Position;

/** Redis access through a shared pooled client. */
public final class JedisStores implements GridStore, UndoStore, CacheStore, InspectionStore {
    private final RedisClient redis;

    /**
     * Creates Redis persistence adapters around a shared client.
     *
     * @param redis Redis client or inspection data
     */
    public JedisStores(RedisClient redis) {
        this.redis = redis;
    }

    /**
     * Checks whether an occupancy record exists for the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return {@code true} if the grove has a grid key
     */
    @Override
    public boolean gridExists(ObjectId groveId) {
        return redis.exists(gridKey(groveId));
    }

    /**
     * Claims a tile only when it has no existing owner.
     *
     * @param groveId grove's MongoDB identifier
     * @param position zero-based tile position
     * @param objectId MongoDB identifier of the tile owner
     * @return {@code true} if the previously empty tile was reserved
     */
    @Override
    public boolean reserve(ObjectId groveId, Position position, ObjectId objectId) {
        return redis.hsetnx(gridKey(groveId), tileField(position), objectId.toHexString()) == 1;
    }

    /**
     * Looks up the recorded owner of a tile.
     *
     * @param groveId grove's MongoDB identifier
     * @param position zero-based tile position
     * @return the tile owner's ID, or an empty optional if the tile is free
     */
    @Override
    public Optional<ObjectId> ownerAt(ObjectId groveId, Position position) {
        return Optional.ofNullable(redis.hget(gridKey(groveId), tileField(position))).map(ObjectId::new);
    }

    /**
     * Removes the tile's entry from the grove's occupancy data.
     *
     * @param groveId grove's MongoDB identifier
     * @param position zero-based tile position
     */
    @Override
    public void removeTile(ObjectId groveId, Position position) {
        redis.hdel(gridKey(groveId), tileField(position));
    }

    /**
     * Reads the current tile-to-owner mapping.
     *
     * @param groveId grove's MongoDB identifier
     * @return the recorded tile owners
     */
    @Override
    public Map<Position, ObjectId> readGrid(ObjectId groveId) {
        Map<Position, ObjectId> occupancy = new HashMap<>();
        redis.hgetAll(gridKey(groveId)).forEach((field, id) -> {
            String[] coordinates = field.split(",", -1);
            if (coordinates.length != 2) {
                throw new IllegalStateException("Invalid Redis tile field: " + field);
            }
            var tile = new Position(Integer.parseInt(coordinates[0]), Integer.parseInt(coordinates[1]));
            if (!tileField(tile).equals(field)) {
                throw new IllegalStateException("Invalid Redis tile field: " + field);
            }
            occupancy.put(tile, new ObjectId(id));
        });
        return occupancy;
    }

    /**
     * Writes the supplied tile-to-owner mappings for the grove.
     *
     * @param groveId grove's MongoDB identifier
     * @param occupancy tile-to-owner mapping
     */
    @Override
    public void writeGrid(ObjectId groveId, Map<Position, ObjectId> occupancy) {
        if (!occupancy.isEmpty()) {
            Map<String, String> fields = new HashMap<>();
            occupancy.forEach((tile, id) -> fields.put(tileField(tile), id.toHexString()));
            redis.hset(gridKey(groveId), fields);
        }
    }

    /**
     * Clears all recorded tile owners in the grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    @Override
    public void clearGrid(ObjectId groveId) {
        redis.del(gridKey(groveId));
    }

    /**
     * Reads the single placement entry from Redis, accepting the legacy JSON format during recovery.
     *
     * @param groveId grove's MongoDB identifier
     * @return the latest placement entry, or an empty optional if absent
     */
    @Override
    public Optional<UndoEntry> peekUndo(ObjectId groveId) {
        var saved=(List<?>)redis.eval("""
                local kind=redis.call('TYPE',KEYS[1]).ok
                if kind=='none' then return {kind,0,false} end
                if kind=='string' then return {kind,1,redis.call('GET',KEYS[1])} end
                if kind=='list' then return {kind,redis.call('LLEN',KEYS[1]),redis.call('LINDEX',KEYS[1],0) or false} end
                return {kind,-1,false}
                """,List.of("undo:"+groveId.toHexString()),List.of());
        if("none".equals(saved.get(0)))return Optional.empty();
        if(((Number)saved.get(1)).longValue()!=1)throw new IllegalArgumentException("Undo must contain exactly one placement.");
        // Legacy JSON strings are read without mutation and converted by startup recovery.
        return Optional.ofNullable((String)saved.get(2)).map(json -> {
            try {
                var entry = org.bson.Document.parse(json);
                return new UndoEntry(new ObjectId(entry.getString("houseId")),
                        new Position(entry.getInteger("x"), entry.getInteger("y")));
            } catch (RuntimeException cause) {
                throw new IllegalArgumentException("Malformed undo entry.", cause);
            }
        });
    }

    /**
     * Atomically replaces the grove's undo list with a single placement entry.
     *
     * @param groveId grove's MongoDB identifier
     * @param entry recorded house placement
     */
    @Override
    public void replaceUndo(ObjectId groveId, UndoEntry entry) {
        var document = new org.bson.Document("houseId", entry.houseId().toHexString())
                .append("x", entry.position().x()).append("y", entry.position().y());
        redis.eval("redis.call('DEL',KEYS[1]); return redis.call('RPUSH',KEYS[1],ARGV[1])",
                List.of("undo:"+groveId.toHexString()),List.of(document.toJson()));
    }

    /**
     * Deletes the grove's undo list.
     *
     * @param groveId grove's MongoDB identifier
     */
    @Override
    public void clearUndo(ObjectId groveId) {
        redis.del("undo:" + groveId.toHexString());
    }

    /**
     * Looks up the cached JSON snapshot of a grove.
     *
     * @param groveId grove's MongoDB identifier
     * @return the cached JSON, or an empty optional on a cache miss
     */
    @Override
    public Optional<String> readState(ObjectId groveId) {
        return Optional.ofNullable(redis.get("village:" + groveId.toHexString() + ":state"));
    }

    /**
     * Stores a JSON snapshot with the supplied expiration time.
     *
     * @param groveId grove's MongoDB identifier
     * @param json JSON document to decode or store
     * @param ttlSeconds cache lifetime in seconds
     */
    @Override
    public void writeState(ObjectId groveId, String json, int ttlSeconds) {
        if (ttlSeconds < 1) throw new IllegalArgumentException("Cache TTL must be positive.");
        redis.set("village:" + groveId.toHexString() + ":state", json,
                SetParams.setParams().ex(ttlSeconds));
    }

    /**
     * Removes the cached snapshot for a grove.
     *
     * @param groveId grove's MongoDB identifier
     */
    @Override
    public void invalidateState(ObjectId groveId) {
        redis.del("village:" + groveId.toHexString() + ":state");
    }

    /**
     * Reads grid, undo, cache, and TTL together through a read-only Redis script.
     *
     * @param groveId grove's MongoDB identifier
     * @return the raw Redis data and associated inspection metadata
     */
    @Override
    public RedisInspection inspect(ObjectId groveId) {
        // A read-only script keeps GET and TTL consistent when the cache expires during inspection.
        var values = (List<?>) redis.eval("""
                local kind=redis.call('TYPE',KEYS[2]).ok
                local undo=false
                if kind=='string' then undo=redis.call('GET',KEYS[2])
                elseif kind=='list' then
                    local entries=redis.call('LRANGE',KEYS[2],0,-1)
                    if #entries==1 then undo=entries[1] else undo=cjson.encode(entries) end
                elseif kind~='none' then undo='Unexpected Redis undo type: '..kind end
                return {redis.call('HGETALL', KEYS[1]),
                        undo,
                        redis.call('GET', KEYS[3]) or false,
                        redis.call('TTL', KEYS[3])}
                """, List.of(gridKey(groveId), "undo:" + groveId.toHexString(),
                        "village:" + groveId.toHexString() + ":state"), List.of());
        var fields = (List<?>) values.get(0);
        Map<String, String> hash = new HashMap<>();
        for (int i = 0; i < fields.size(); i += 2) hash.put((String) fields.get(i), (String) fields.get(i + 1));
        return new RedisInspection(hash, Optional.ofNullable((String) values.get(1)),
                Optional.ofNullable((String) values.get(2)), ((Number) values.get(3)).longValue());
    }

    /**
     * Deletes the grove's derived occupancy key for the recovery demonstration.
     *
     * @param groveId grove's MongoDB identifier
     */
    @Override
    public void simulateGridLoss(ObjectId groveId) {
        clearGrid(groveId);
    }

    /**
     * Formats the Redis key for a grove's occupancy hash.
     *
     * @param groveId grove's MongoDB identifier
     * @return the Redis grid key
     */
    private static String gridKey(ObjectId groveId) {
        return "grid:" + groveId.toHexString();
    }

    /**
     * Formats a tile's coordinates as its Redis hash field.
     *
     * @param position zero-based tile position
     * @return the comma-separated Redis hash field
     */
    private static String tileField(Position position) {
        return position.x() + "," + position.y();
    }
}
