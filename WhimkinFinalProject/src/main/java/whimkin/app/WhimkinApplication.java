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

    /**
     * Wires the services and repositories to the open database clients.
     *
     * @param mongo MongoDB client
     * @param redis Redis client or inspection data
     * @param database MongoDB database
     */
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

    /**
     * Opens the databases, initializes services, and recovers saved groves.
     *
     * @return the initialized application and its live database clients
     */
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

    /**
     * Creates a MongoDB client configured for the application's connection and write policy.
     *
     * @return the configured MongoDB client
     */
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

    /**
     * Connects to Redis and verifies that the server responds.
     *
     * @return the connected Redis client
     */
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

    /**
     * Reads an environment setting, using its fallback when the setting is absent or blank.
     *
     * @param name name to display, validate, or save
     * @param fallback value to use when the setting is unavailable
     * @return the formatted text
     */
    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    /**
     * Exposes grove management and cached state operations.
     *
     * @return grove management and cached state operations
     */
    public GroveService groves() {
        return groves;
    }

    /**
     * Exposes Whimkin management operations.
     *
     * @return Whimkin management operations
     */
    public CreatureService creatures() {
        return creatures;
    }

    /**
     * Exposes cottage and residency operations.
     *
     * @return cottage and residency operations
     */
    public HouseService houses() {
        return houses;
    }

    /**
     * Exposes Redis reconstruction operations.
     *
     * @return Redis reconstruction operations
     */
    public RecoveryService recovery() {
        return recovery;
    }

    /**
     * Exposes the sample grove loader.
     *
     * @return the sample grove loader
     */
    public SeedService seed() {
        return seed;
    }

    /**
     * Exposes MongoDB search and aggregation operations.
     *
     * @return MongoDB search and aggregation operations
     */
    public QueryService queries() {
        return queries;
    }

    /**
     * Exposes Redis inspection and the scoped grid-loss demonstration.
     *
     * @return Redis inspection and the scoped grid-loss demonstration
     */
    public InspectionService inspection() {
        return inspection;
    }

    /**
     * Returns the configured lifetime of cached grove snapshots.
     *
     * @return the cache lifetime in seconds
     */
    private static int cacheTtlSeconds() {
        try {
            int ttl = Integer.parseInt(environment("CACHE_TTL_SECONDS", "30"));
            if (ttl > 0) return ttl;
        } catch (NumberFormatException invalid) {
            // Report the same configuration error for malformed and nonpositive values.
        }
        throw new WhimkinException("CACHE_TTL_SECONDS must be a positive integer.");
    }

    /**
     * Closes both database clients owned by the application.
     */
    @Override
    public void close() {
        try {
            redis.close();
        } finally {
            mongo.close();
        }
    }
}
