package whimkin.app;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.WriteConcern;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import java.net.URI;
import java.util.concurrent.TimeUnit;
import org.bson.Document;
import redis.clients.jedis.RedisClient;
import whimkin.exception.WhimkinException;
import whimkin.persistence.mongo.MongoCreatureRepository;
import whimkin.persistence.mongo.MongoGroveRepository;
import whimkin.persistence.mongo.MongoHouseRepository;
import whimkin.persistence.redis.JedisStores;
import whimkin.service.CreatureService;
import whimkin.service.GridService;
import whimkin.service.GroveAccess;
import whimkin.service.GroveService;
import whimkin.service.HouseService;
import whimkin.service.RecoveryService;
import whimkin.service.SeedService;
import whimkin.service.QueryService;
import whimkin.service.InspectionService;

/** Owns database clients and wires the headless services. */
public final class WhimkinApplication implements AutoCloseable {
    private final MongoClient mongo;
    private final RedisClient redis;
    private final GroveService groves;
    private final CreatureService creatures;
    private final HouseService houses;
    private final RecoveryService recovery;
    private final SeedService seed;
    private final QueryService queries;
    private final InspectionService inspection;

    private WhimkinApplication(MongoClient mongo, RedisClient redis, MongoDatabase database) {
        this.mongo = mongo;
        this.redis = redis;
        var groveRepository = new MongoGroveRepository(database);
        var creatureRepository = new MongoCreatureRepository(database);
        var houseRepository = new MongoHouseRepository(database);
        try {
            groveRepository.ensureSchema();
            creatureRepository.ensureSchema();
            houseRepository.ensureSchema();
        } catch (RuntimeException cause) {
            throw new WhimkinException("Could not initialize the MongoDB collections and indexes.", cause);
        }

        var access = new GroveAccess();
        var stores = new JedisStores(redis);
        var grid = new GridService(access, stores, creatureRepository, houseRepository);
        groves = new GroveService(access, groveRepository, creatureRepository, houseRepository, stores, stores, stores,
                cacheTtlSeconds());
        creatures = new CreatureService(access, groveRepository, creatureRepository, houseRepository, grid, stores);
        houses = new HouseService(access, groveRepository, houseRepository, creatureRepository, grid, stores, stores);
        recovery = new RecoveryService(access, groveRepository, creatureRepository, houseRepository, stores, stores, stores);
        seed = new SeedService(access, groveRepository, creatureRepository, houseRepository, recovery);
        queries = new QueryService(groveRepository, creatureRepository, houseRepository);
        inspection = new InspectionService(access, groveRepository, stores);
        for (var id : recovery.recoverAll()) {
            System.err.println("Grove " + id + " requires recovery; reads are available, writes are blocked.");
        }
    }

    public static WhimkinApplication open() {
        MongoClient mongo = openMongo();
        try {
            MongoDatabase database = mongo.getDatabase(
                    environment("MONGODB_DATABASE", "whimkin"));
            try {
                database.runCommand(new Document("ping", 1));
            } catch (RuntimeException cause) {
                throw new WhimkinException("Could not reach MongoDB. Check MONGODB_URI and the server.", cause);
            }

            RedisClient redis = openRedis();
            try {
                return new WhimkinApplication(mongo, redis, database);
            } catch (RuntimeException cause) {
                redis.close();
                throw cause;
            }
        } catch (RuntimeException cause) {
            mongo.close();
            throw cause;
        }
    }

    private static MongoClient openMongo() {
        try {
            var settings = MongoClientSettings.builder()
                    .applyConnectionString(new ConnectionString(environment(
                            "MONGODB_URI", "mongodb://localhost:27017")))
                    .applyToClusterSettings(cluster -> cluster.serverSelectionTimeout(5, TimeUnit.SECONDS))
                    .writeConcern(WriteConcern.ACKNOWLEDGED)
                    .retryWrites(false)
                    .build();
            return MongoClients.create(settings);
        } catch (RuntimeException cause) {
            throw new WhimkinException("Could not configure MongoDB. Check MONGODB_URI.", cause);
        }
    }

    private static RedisClient openRedis() {
        try {
            RedisClient redis = RedisClient.create(URI.create(environment(
                    "REDIS_URI", "redis://localhost:6379/0")));
            try {
                redis.ping();
                return redis;
            } catch (RuntimeException cause) {
                redis.close();
                throw cause;
            }
        } catch (RuntimeException cause) {
            throw new WhimkinException("Could not reach Redis. Check REDIS_URI and the server.", cause);
        }
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    public GroveService groves() {
        return groves;
    }

    public CreatureService creatures() {
        return creatures;
    }

    public HouseService houses() {
        return houses;
    }

    public RecoveryService recovery() {
        return recovery;
    }

    public SeedService seed() {
        return seed;
    }

    public QueryService queries() {
        return queries;
    }

    public InspectionService inspection() {
        return inspection;
    }

    private static int cacheTtlSeconds() {
        try {
            int ttl = Integer.parseInt(environment("CACHE_TTL_SECONDS", "30"));
            if (ttl > 0) return ttl;
        } catch (NumberFormatException invalid) {
            // Report the same configuration error for malformed and nonpositive values.
        }
        throw new WhimkinException("CACHE_TTL_SECONDS must be a positive integer.");
    }

    @Override
    public void close() {
        try {
            redis.close();
        } finally {
            mongo.close();
        }
    }
}
