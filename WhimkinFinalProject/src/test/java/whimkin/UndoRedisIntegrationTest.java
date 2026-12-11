package whimkin;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import redis.clients.jedis.RedisClient;
import whimkin.app.WhimkinApplication;
import whimkin.model.Position;
import static org.junit.jupiter.api.Assertions.*;

/** Real Redis types, atomic slot replacement, read-only inspection and legacy recovery. */
@EnabledIfEnvironmentVariable(named="WHIMKIN_LIVE_TESTS",matches="true")
class UndoRedisIntegrationTest {
    /**
     * Verifies single-entry list replacement, read-only inspection, legacy migration, and recovery
     * of malformed Redis undo entries.
     */
    @Test void keepsOneListEntryAndNormalizesValidLegacyUndoDuringRecovery() {
        String database=System.getenv("MONGODB_DATABASE");
        assertTrue(database!=null&&database.endsWith("_test"),"Use an isolated MongoDB database ending in _test");
        String redisUri=System.getenv("REDIS_URI");assertNotNull(redisUri,"Use an isolated Redis database");
        try(var app=WhimkinApplication.open();var redis=RedisClient.create(URI.create(redisUri))){
            var grove=app.groves().createGrove("Undo list verification",5,5);
            String key="undo:"+grove.id().toHexString();
            var first=app.houses().placeHouse(grove.id(),"First",new Position(0,0));
            assertEquals("list",redis.type(key));assertEquals(1,redis.llen(key));
            assertEquals(first.id(),app.houses().peekUndo(grove.id()).orElseThrow().houseId());
            var newest=app.houses().placeHouse(grove.id(),"Newest",new Position(1,0));
            assertEquals("list",redis.type(key));assertEquals(1,redis.llen(key));
            String json=redis.lindex(key,0);
            assertEquals(newest.id().toHexString(),org.bson.Document.parse(json).getString("houseId"));
            assertEquals(json,app.inspection().inspect(grove.id()).redis().undoJson().orElseThrow());
            assertEquals(1,redis.llen(key)); // Inspection and peeking never consume the entry.

            redis.set(key,json); // Simulate the prior released string representation.
            assertEquals(newest.id(),app.houses().peekUndo(grove.id()).orElseThrow().houseId());
            assertEquals(json,app.inspection().inspect(grove.id()).redis().undoJson().orElseThrow());
            assertEquals("string",redis.type(key));
            app.recovery().recover(grove.id());
            assertEquals("list",redis.type(key));assertEquals(1,redis.llen(key));
            assertEquals(newest.id(),app.houses().peekUndo(grove.id()).orElseThrow().houseId());
            app.houses().undoLastPlacement(grove.id());
            assertFalse(redis.exists(key));assertEquals(1,app.houses().listHouses(grove.id()).size());

            redis.rpush(key,json,json);
            assertThrows(IllegalArgumentException.class,()->new whimkin.persistence.redis.JedisStores(redis).peekUndo(grove.id()));
            assertEquals(2,org.bson.Document.parse("{entries:"+app.inspection().inspect(grove.id()).redis().undoJson().orElseThrow()+"}").getList("entries",String.class).size());
            app.recovery().recover(grove.id());assertFalse(redis.exists(key));
            redis.rpush(key,"malformed undo");
            assertEquals("malformed undo",app.inspection().inspect(grove.id()).redis().undoJson().orElseThrow());
            app.recovery().recover(grove.id());assertFalse(redis.exists(key));
            redis.hset(key,"wrong","type");app.recovery().recover(grove.id());assertFalse(redis.exists(key));
            app.groves().deleteGrove(grove.id());
        }
    }
}
