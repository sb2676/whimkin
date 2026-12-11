package whimkin;

import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import redis.clients.jedis.RedisClient;
import whimkin.app.ManagementCli;
import whimkin.dto.GroveState;
import whimkin.model.*;
import whimkin.persistence.mongo.*;
import whimkin.persistence.redis.*;
import whimkin.service.SeedService;
import static org.junit.jupiter.api.Assertions.*;

/** Executes the real CLI; the live scenario is opt-in and uses a separate database. */
class ManagementCliTest {
    /**
     * Checks that a failed connection produces a nonzero process exit status.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    void startupFailureExitsNonzero() throws Exception {
        var command = builder(); command.environment().put("MONGODB_URI", "invalid-mongo-uri");
        Process process = command.start(); process.getOutputStream().close();
        assertTrue(process.waitFor(10, TimeUnit.SECONDS));
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(1, process.exitValue(), output);
        assertTrue(output.contains("Could not configure MongoDB"), output);
    }

    /**
     * Checks that help requires no databases and invalid arguments return a nonzero status.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    void helpWorksWithoutDatabasesAndBadArgumentsExitNonzero() throws Exception {
        for (String argument : List.of("--help", "--unknown")) {
            Process process = builder(argument).start();
            process.getOutputStream().close();
            assertTrue(process.waitFor(10, TimeUnit.SECONDS));
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(argument.equals("--help") ? 0 : 2, process.exitValue(), output);
            assertTrue(output.contains(argument.equals("--help") ? "recover" : "Usage:"), output);
        }
    }

    /**
     * Runs the CLI workflow across process restarts and simulated Redis data loss.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "WHIMKIN_LIVE_TESTS", matches = "true")
    void fullCliDemoAcrossRestartsAndRedisKeyLoss() throws Exception {
        String baseDatabase = System.getenv("MONGODB_DATABASE");
        assertNotNull(baseDatabase, "Use an isolated *_test database and dedicated Redis instance.");
        assertTrue(baseDatabase.endsWith("_test"));
        String databaseName = baseDatabase + "_cli_test";
        String mongoUri = Objects.requireNonNull(System.getenv("MONGODB_URI"));
        String redisUri = Objects.requireNonNull(System.getenv("REDIS_URI"));
        var transcript = new StringBuilder("Full CLI verification: " + Instant.now() + "\nDatabase: " + databaseName + "\n");
        var env = Map.of("MONGODB_DATABASE", databaseName, "CACHE_TTL_SECONDS", "30");
        var samples = SeedService.sampleData();
        var sample = samples.getFirst();
        ObjectId groveId = sample.grove().id();
        ObjectId ember = sample.creatures().get(0).id();
        ObjectId moss = sample.creatures().get(2).id();
        ObjectId zephyr = sample.creatures().get(3).id();
        ObjectId fullHouse = sample.houses().get(0).id();
        ObjectId partialHouse = sample.houses().get(1).id();
        ObjectId emptyHouse = sample.houses().get(2).id();
        String gridKey = "grid:" + groveId;
        String cacheKey = "village:" + groveId + ":state";
        Path evidence = Path.of("target", "cli-evidence", "full-cli-transcript.txt");

        try (var mongo = MongoClients.create(mongoUri); var redis = RedisClient.create(URI.create(redisUri))) {
            MongoDatabase db = mongo.getDatabase(databaseName);
            var groves = new MongoGroveRepository(db);
            var creatures = new MongoCreatureRepository(db);
            var houses = new MongoHouseRepository(db);
            var stores = new JedisStores(redis);
            for (String collection : List.of("villages", "creatures", "buildings")) {
                assertEquals(0, db.getCollection(collection).countDocuments(), "Live CLI database must be empty.");
            }
            for (var state : samples) assertNoKeys(redis, state.grove().id());
            transcript.append("MongoDB: ").append(db.runCommand(new Document("buildInfo", 1)).getString("version")).append('\n');
            transcript.append(redis.info("server").lines().filter(line -> line.startsWith("redis_version:")).findFirst().orElse("")).append('\n');

            GroveState persisted;
            try (var cli = new Cli(env, transcript)) {
                cli.expect("seed", "help");
                cli.expect("Create or select", "show");
                cli.expect("Fern Grove", "seed");
                cli.expect("Seed ids already exist", "seed");
                cli.expect("Mist Grove", "groves");
                cli.expect("Selected", "select", groveId.toHexString());
                assertEquals(3, groves.findAll().size());
                assertEquals(12, db.getCollection("creatures").countDocuments());
                assertEquals(9, db.getCollection("buildings").countDocuments());
                for (var state : samples) assertGrid(db, stores, state.grove().id());
                pass(transcript, "Seed persisted: 3 groves, 12 creatures, 9 houses; seven exact tile owners per grove.");

                cli.expect("occupied", "house-add", "Collision", "0", "0");
                cli.expect("two residents", "assign", fullHouse.toHexString(), zephyr.toHexString());
                cli.expect("already has a house", "assign", emptyHouse.toHexString(), ember.toHexString());
                cli.expect("does not exist in this grove", "assign", emptyHouse.toHexString(), samples.get(1).creatures().get(3).id().toHexString());
                assertEquals(9, db.getCollection("buildings").countDocuments());
                assertEquals(sample.houses().get(0).residentIds(), houses.findById(fullHouse).orElseThrow().residentIds());
                pass(transcript, "Collision, capacity, duplicate assignment, and cross-grove assignment rejected without writes.");

                cli.expect("Zephyr", "show");
                long ttl = redis.ttl(cacheKey);
                assertTrue(ttl > 0 && ttl <= 30, "Expected the default 30-second TTL; got " + ttl);
                String originalCache = redis.get(cacheKey);
                var inspected = stores.inspect(groveId);
                assertEquals(originalCache, inspected.cachedStateJson().orElseThrow());
                assertTrue(inspected.cachePresent());
                assertTrue(inspected.cacheTtlSeconds() > 0 && inspected.cacheTtlSeconds() <= ttl);
                cli.expect("recovering=false", "inspect");
                assertEquals(originalCache, redis.get(cacheKey));
                redis.hset(gridKey, "broken tile", "not an object id");
                redis.set("undo:" + groveId, "malformed undo");
                inspected = stores.inspect(groveId);
                assertEquals("not an object id", inspected.gridHash().get("broken tile"));
                assertEquals("malformed undo", inspected.undoJson().orElseThrow());
                cli.expect("malformed undo", "inspect");
                assertEquals("not an object id", redis.hget(gridKey, "broken tile"));
                redis.hdel(gridKey, "broken tile"); redis.del("undo:" + groveId);
                pass(transcript, "Read-only inspection showed raw malformed Redis values, actual cache JSON/TTL, and local flags without repair or cache refresh.");
                cli.expect("Zephyr Updated", "creature-edit", zephyr.toHexString(), "Zephyr Updated", "AIR", "#D8D0EA", "POLYGON");
                assertFalse(redis.exists(cacheKey));
                var expired = stores.inspect(groveId);
                assertFalse(expired.cachePresent()); assertEquals(-2, expired.cacheTtlSeconds());
                cli.expect("Zephyr Updated", "show");
                assertTrue(stores.readState(groveId).orElseThrow().contains("Zephyr Updated"));
                redis.expire(cacheKey, 1);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (redis.exists(cacheKey) && System.nanoTime() < deadline) Thread.sleep(50);
                assertFalse(redis.exists(cacheKey));
                cli.expect("Zephyr Updated", "show");
                assertTrue(redis.ttl(cacheKey) > 0);
                pass(transcript, "Cache default TTL verified (" + ttl + "s remaining); writes invalidate, show refreshes, accelerated Redis expiry refreshes.");

                cli.expect("x=4, y=0", "creature-move", zephyr.toHexString(), "4", "0");
                assertTrue(stores.ownerAt(groveId, new Position(3, 0)).isEmpty());
                cli.expect("Moss Home", "house-edit", partialHouse.toHexString(), "Moss Home");
                cli.expect("x=3, y=2", "house-move", partialHouse.toHexString(), "3", "2");
                assertEquals(List.of(moss), houses.findById(partialHouse).orElseThrow().residentIds());
                assertEquals(new Position(2, 0), creatures.findById(moss).orElseThrow().position());
                cli.expect("Fern Demo", "rename", "Fern Demo");
                assertGrid(db, stores, groveId);
                pass(transcript, "Creature/house edits and moves persisted; old reservations released and resident creature kept its own tile.");

                cli.expect("Undo Cottage", "house-add", "Undo Cottage", "4", "2");
                var undoHouse = houses.findByGrove(groveId).stream().filter(h -> h.name().equals("Undo Cottage")).findFirst().orElseThrow();
                assertEquals(undoHouse.id(), stores.peekUndo(groveId).orElseThrow().houseId());
                assertEquals("list",redis.type("undo:"+groveId));
                assertEquals(1,redis.llen("undo:"+groveId));
                cli.expect("residentIds=[", "assign", undoHouse.id().toHexString(), zephyr.toHexString());
                cli.expect("while it has residents", "undo");
                assertTrue(houses.findById(undoHouse.id()).isPresent());
                cli.expect("residentIds=[]", "unassign", undoHouse.id().toHexString(), zephyr.toHexString());
                cli.expect("Undid placement", "undo");
                assertTrue(houses.findById(undoHouse.id()).isEmpty());
                assertTrue(stores.ownerAt(groveId, undoHouse.position()).isEmpty());
                assertTrue(stores.peekUndo(groveId).isEmpty());
                cli.expect("No house placement", "undo");
                pass(transcript, "Occupied-house undo rejected; empty-house undo removed only its house/tile and consumed one history entry.");

                cli.expect("Stale Cottage", "house-add", "Stale Cottage", "4", "2");
                var staleHouse = houses.findByGrove(groveId).stream().filter(h -> h.name().equals("Stale Cottage")).findFirst().orElseThrow();
                cli.expect("x=5, y=2", "house-move", staleHouse.id().toHexString(), "5", "2");
                cli.expect("removed or moved", "undo");
                cli.expect("Recovery completed", "recover");
                assertTrue(stores.peekUndo(groveId).isEmpty()); assertFalse(redis.exists(cacheKey));
                cli.command("house-remove", staleHouse.id().toHexString());

                cli.expect("Temporary", "creature-add", "Temporary", "WATER", "#112233", "CIRCLE", "5", "0");
                var temporary = creatures.findByGrove(groveId).stream().filter(c -> c.name().equals("Temporary")).findFirst().orElseThrow();
                cli.command("assign", partialHouse.toHexString(), temporary.id().toHexString());
                cli.command("creature-remove", temporary.id().toHexString());
                assertTrue(creatures.findById(temporary.id()).isEmpty());
                assertEquals(List.of(moss), houses.findById(partialHouse).orElseThrow().residentIds());
                cli.command("house-remove", partialHouse.toHexString());
                assertTrue(creatures.findById(moss).isPresent());
                pass(transcript, "Stale undo cleared by recovery; creature removal cleared references; occupied-house removal preserved creatures.");

                cli.expect("Selected", "create", "Disposable Grove", "3", "3");
                var disposable = groves.findAll().stream().filter(g -> g.name().equals("Disposable Grove")).findFirst().orElseThrow();
                cli.command("creature-add", "Tiny", "FIRE", "#112233", "CIRCLE", "0", "0");
                cli.command("house-add", "Tiny Home", "1", "0");
                var tiny = creatures.findByGrove(disposable.id()).getFirst();
                var tinyHome = houses.findByGrove(disposable.id()).getFirst();
                cli.command("assign", tinyHome.id().toHexString(), tiny.id().toHexString());
                cli.command("delete");
                assertTrue(groves.findById(disposable.id()).isEmpty());
                assertTrue(creatures.findByGrove(disposable.id()).isEmpty()); assertTrue(houses.findByGrove(disposable.id()).isEmpty());
                assertNoKeys(redis, disposable.id());
                pass(transcript, "Grove deletion removed children and all three derived Redis keys.");

                cli.command("select", groveId.toHexString());
                cli.expect("Ember", "search", "Em"); cli.expect("FIRE", "filter", "FIRE");
                cli.expect("Zephyr Updated", "unassigned"); cli.expect("vacantCapacity", "occupancy");
                cli.expect("creatureCountsByType", "stats"); cli.expect("000000000000000000001450", "stats-all");
                cli.expect("Saved executionStats", "explain", "Em", "FIRE");
                cli.expect("Fern Demo", "show");
                persisted = snapshot(db, groveId);
                pass(transcript, "All query commands and execution-plan export ran through the CLI.");
            }

            try (var cli = new Cli(env, transcript)) {
                assertEquals(persisted, snapshot(db, groveId));
                assertGrid(db, stores, groveId); assertFalse(redis.exists(cacheKey));
                cli.expect("Fern Demo", "select", groveId.toHexString());
                cli.expect("Zephyr Updated", "show");
                pass(transcript, "A new JVM retained the renamed grove, edited creatures, moved positions, and resident references.");

                redis.del(gridKey);
                transcript.append("[Redis action] DEL ").append(gridKey).append('\n');
                long before = db.getCollection("buildings").countDocuments();
                cli.expect("Recovery is required", "house-add", "Blocked", "0", "1");
                assertEquals(before, db.getCollection("buildings").countDocuments());
                cli.expect("requires recovery before writes", "rename", "Must Not Save");
                cli.expect("Zephyr Updated", "show");
                cli.expect("Recovery completed", "recover");
                assertGrid(db, stores, groveId); assertFalse(redis.exists(cacheKey));
                cli.expect("x=3, y=0", "creature-move", zephyr.toHexString(), "3", "0");
                cli.expect("x=4, y=0", "creature-move", zephyr.toHexString(), "4", "0");
                pass(transcript, "Redis key loss rejected writes; MongoDB reads stayed available; explicit recovery restored exact owners and enabled movement.");

                redis.hset(gridKey, "0,0", new ObjectId().toHexString());
                cli.expect("Recovery is required", "creature-move", zephyr.toHexString(), "3", "1");
                assertEquals(new Position(4, 0), creatures.findById(zephyr).orElseThrow().position());
                cli.expect("Recovery completed", "recover"); assertGrid(db, stores, groveId);
                pass(transcript, "Wrong tile owner detected before a MongoDB move; recovery repaired the owner.");
            }

            redis.del(gridKey);
            transcript.append("[Redis action after shutdown] DEL ").append(gridKey).append('\n');
            try (var cli = new Cli(env, transcript)) {
                assertEquals(persisted, snapshot(db, groveId)); assertGrid(db, stores, groveId);
                cli.expect("Fern Demo", "select", groveId.toHexString());
                cli.expect("Zephyr Updated", "show");
                pass(transcript, "A third JVM reconstructed the missing Redis hash at startup without changing MongoDB.");
                for (var state : samples) {
                    cli.command("select", state.grove().id().toHexString()); cli.command("delete");
                    assertNoKeys(redis, state.grove().id());
                }
                for (String collection : List.of("villages", "creatures", "buildings")) {
                    assertEquals(0, db.getCollection(collection).countDocuments());
                }
                pass(transcript, "Demo data and derived keys cleaned up through the CLI; no database-wide deletion or Redis flush.");
            }
            pass(transcript, "FULL CLI DEMO PASSED");
        } finally {
            Files.createDirectories(evidence.getParent());
            Files.writeString(evidence, transcript);
        }
    }

    /**
     * Reads a grove snapshot directly through the application services for assertions.
     *
     * @param db MongoDB database
     * @param id MongoDB identifier of the requested record
     * @return the assembled grove snapshot
     */
    private static GroveState snapshot(MongoDatabase db, ObjectId id) {
        return new GroveState(new MongoGroveRepository(db).findById(id).orElseThrow(),
                new MongoCreatureRepository(db).findByGrove(id), new MongoHouseRepository(db).findByGrove(id));
    }

    /**
     * Asserts that Redis contains the expected tile owners for the test grove.
     *
     * @param db MongoDB database
     * @param stores shared Redis persistence adapters
     * @param id MongoDB identifier of the requested record
     */
    private static void assertGrid(MongoDatabase db, JedisStores stores, ObjectId id) {
        var state = snapshot(db, id); var expected = new HashMap<Position, ObjectId>();
        for (var c : state.creatures()) assertNull(expected.put(c.position(), c.id()));
        for (var h : state.houses()) assertNull(expected.put(h.position(), h.id()));
        assertEquals(expected, stores.readGrid(id));
    }

    /**
     * Asserts that the deleted grove has no remaining Redis keys.
     *
     * @param redis Redis client or inspection data
     * @param id MongoDB identifier of the requested record
     */
    private static void assertNoKeys(RedisClient redis, ObjectId id) {
        for (String key : List.of("grid:" + id, "undo:" + id, "village:" + id + ":state")) assertFalse(redis.exists(key), key);
    }

    /**
     * Appends a completed CLI check to the test evidence.
     *
     * @param transcript captured CLI dialogue
     * @param message description of the error or operation
     */
    private static void pass(StringBuilder transcript, String message) {
        transcript.append("[PASS] ").append(message).append('\n');
    }

    /**
     * Creates a CLI process configured for the test environment.
     *
     * @param args command-line arguments
     * @return the configured process builder
     */
    private static ProcessBuilder builder(String... args) {
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")), ManagementCli.class.getName()));
        command.addAll(List.of(args));
        return new ProcessBuilder(command).redirectErrorStream(true);
    }

    /**
     * Test driver for an interactive CLI subprocess.
     */
    private static final class Cli implements AutoCloseable {
        private final Process process;
        private final BufferedWriter input;
        private final Reader output;
        private final StringBuilder transcript;
        private final ExecutorService reader = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "cli-output"); thread.setDaemon(true); return thread;
        });

        /**
         * Starts the configured CLI subprocess and sets up command input and output capture.
         *
         * @param env environment settings for the subprocess
         * @param transcript captured CLI dialogue
         * @throws Exception if the test operation cannot complete
         */
        Cli(Map<String, String> env, StringBuilder transcript) throws Exception {
            this.transcript = transcript;
            var builder = builder(); builder.environment().putAll(env);
            process = builder.start();
            input = process.outputWriter(StandardCharsets.UTF_8); output = process.inputReader(StandardCharsets.UTF_8);
            transcript.append("\n[New CLI JVM]\n");
            try { awaitPrompt(); } catch (Exception | AssertionError failure) {
                process.destroyForcibly(); reader.shutdownNow(); throw failure;
            }
        }

        /**
         * Sends a line to the CLI and waits for the next command prompt.
         *
         * @param lines lines of test output
         * @throws Exception if the test operation cannot complete
         * @return the formatted text
         */
        String command(String... lines) throws Exception {
            transcript.append("\n[Input]\n").append(String.join("\n", lines)).append('\n');
            input.write(String.join("\n", lines)); input.newLine(); input.flush();
            return awaitPrompt();
        }

        /**
         * Checks that the indicated text appears in the CLI output.
         *
         * @param expected expected value used for comparison
         * @param lines lines of test output
         * @throws Exception if the test operation cannot complete
         */
        void expect(String expected, String... lines) throws Exception {
            String actual = command(lines); assertTrue(actual.contains(expected), actual);
        }

        /**
         * Reads output until the command prompt appears or the process exits.
         *
         * @throws Exception if the test operation cannot complete
         * @return the formatted text
         */
        private String awaitPrompt() throws Exception {
            var text = new StringBuilder();
            Future<String> response = reader.submit(() -> {
                int character;
                while ((character = output.read()) != -1) {
                    text.append((char) character);
                    if (text.toString().endsWith("whimkin> ")) return text.toString();
                }
                throw new EOFException("CLI exited before prompt: " + text);
            });
            try { return response.get(15, TimeUnit.SECONDS); }
            finally { transcript.append("[Output]\n").append(text).append('\n'); }
        }

        /**
         * Closes the test subprocess and its command streams.
         *
         * @throws Exception if the test operation cannot complete
         */
        @Override
        public void close() throws Exception {
            try {
                input.write("quit\n"); input.flush();
                assertTrue(process.waitFor(10, TimeUnit.SECONDS), "CLI did not exit after quit.");
                assertEquals(0, process.exitValue());
                transcript.append("[CLI exited 0]\n");
            } finally {
                if (process.isAlive()) process.destroyForcibly();
                reader.shutdownNow(); input.close(); output.close();
            }
        }
    }
}
