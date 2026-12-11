# Whimkin

A Java editor for forest-spirit groves, with a JavaFX desktop GUI and a headless CLI. MongoDB persists groves, Whimkins, and houses; Redis provides occupancy, undo, recovery, and caching.

## Start the GUI

See the [complete GUI setup and manual testing guide](docs/GUI.md) for JDK configuration, isolated test databases, keyboard controls, and a detailed acceptance checklist. With JDK 25, Maven 3.9+, and Docker Desktop running:

```powershell
docker compose up -d --wait
mvn -Pgui clean verify
mvn -Pgui javafx:run
```

On this machine, set `$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.5.1'` if Maven reports JDK 17. The GUI provides the Grove Hall, shape-based creature art, drag-and-drop placement/movement, residents, search, statistics, undo, recovery, and a collapsible Under the Hood section with actual Redis keys/TTL and expected operation steps. It starts closed to give the inspector more space. Start with **Load sample groves**, then open Fern Grove. Close the GUI before a clean rebuild or running another writer such as the CLI.

## Build and run

Use JDK 25 and Maven 3.9+. Run `mvn --version` to confirm Maven is using JDK 25. On Windows, set `JAVA_HOME` to your JDK 25 installation if Maven reports an older version.

```powershell
docker compose up -d --wait
mvn clean verify
mvn dependency:copy-dependencies "-DincludeScope=runtime"
java -cp "target/whimkin-0.1.0-SNAPSHOT.jar;target/dependency/*" whimkin.app.ManagementCli
```

Run these commands from the project directory with Docker Desktop running. Compose starts MongoDB and Redis on localhost, checks both are healthy, and keeps MongoDB in a named volume. `docker compose down` stops the services while retaining that MongoDB data. You can also use existing standalone servers and skip Compose.

On Linux and macOS, use `target/whimkin-0.1.0-SNAPSHOT.jar:target/dependency/*` as the classpath. The JAR uses an external `target/dependency` directory; it is not an executable fat JAR. `ManagementCli --help` works without database connections. Inside the editor, enter `help` for commands and `quit` for clean shutdown. Startup failures return exit code 1; invalid launch arguments return 2. Expected editing rejections keep the editor running.

If the default ports are occupied, set `MONGODB_PORT` and `REDIS_PORT` before starting Compose, then set the matching application URIs below. Configuration variables apply to the current shell session.

| Variable | Default |
| --- | --- |
| `MONGODB_URI` | `mongodb://localhost:27017` |
| `MONGODB_DATABASE` | `whimkin` |
| `REDIS_URI` | `redis://localhost:6379/0` |
| `CACHE_TTL_SECONDS` | `30` (positive integer) |

`mvn clean verify` runs offline model, service, and CLI startup checks. `mvn -Pgui clean verify` also compiles JavaFX and runs GUI view-model checks. Four live scenarios are opt-in; see [test instructions](docs/TESTING.md). The complete live GUI/backend verification passed all 79 tests without failures or skips; [proposal-alignment evidence](docs/evidence/proposal-alignment/verification.txt) includes native drag checks. Earlier evidence preserves its original checkpoints.

For the original placement smoke test, run `java -cp "target/whimkin-0.1.0-SNAPSHOT.jar;target/dependency/*" whimkin.app.DemoCli demo`. It creates a new 5-by-5 Fern Grove, saves Ember at `(1,1)`, and reports a rejected collision. For the complete presentation, follow [the demo walkthrough](docs/DEMO.md).

`ManagementCli` accepts one command per line and prompts for each field (names may contain spaces):

| Commands | Action |
| --- | --- |
| `help` | Display all commands |
| `groves`, `create`, `select` | List groves, create and select a grove, or select by id |
| `rename`, `delete`, `show` | Rename/delete the selected grove or display its objects |
| `creature-add`, `creature-edit`, `creature-move`, `creature-remove` | Manage creatures in the selected grove |
| `house-add`, `house-edit`, `house-move`, `house-remove` | Manage houses in the selected grove |
| `assign`, `unassign` | Add/remove a house resident (prompts for house id, then creature id) |
| `undo` | Reverse the latest house placement in the selected grove if still eligible |
| `recover` | Rebuild the selected grove's Redis grid from MongoDB and clear stale derived state |
| `seed` | Validate and load three sample groves (does not require a selection) |
| `search`, `filter` | Search creature names by literal, case-sensitive prefix or filter by spirit type |
| `unassigned`, `occupancy` | List creatures without a house, or each house's residents count and vacant capacity |
| `stats`, `stats-all` | Counts by spirit type and house capacity for the selected grove or every grove |
| `explain` | Prompt for prefix/type and save both indexed queries' `executionStats` reports |
| `inspect` | Read the real Redis grid hash, undo/cache JSON, cache TTL, and local recovery/cache flags without refreshing or repairing them |
| `quit` | Close the editor and database clients |

Creature editing changes name, spirit type, color, and shape. House editing changes its name; capacity stays at two. Movement uses zero-based coordinates and rejects occupied or out-of-bounds tiles. Deleting a house leaves creatures on their tiles. Deleting a creature removes its resident references first. Deleting a grove removes houses, creatures, then the grove.

Each house accepts two residents. A creature can belong to one house in its own grove and keeps its own tile. Use `unassign` before assigning it to another house. Moving a house preserves its residents; removing it leaves those creatures in the grove.

Each successful house placement atomically replaces the Redis list `undo:<groveId>` with one JSON entry containing that house's id and placement coordinates. Creature placement and other edits do not replace this entry. `undo` removes the recorded house only if it still exists in the same grove at that tile and has no residents. A rejected undo retains the entry; unassign residents to retry. Successful undo clears the list without restoring an older entry. Recovery clears malformed entries and entries for moved or removed houses, while preserving entries for houses still at their recorded tiles (including occupied houses). Valid undo strings from earlier builds are converted to single-entry lists during startup recovery; read-only peeking and inspection never migrate keys.

Startup automatically recovers every saved grove before the CLI begins. Recovery validates MongoDB positions and resident references, replaces the Redis grid, verifies exact tile ownership, and clears cached state. A failed grove stays readable from MongoDB and blocked for writes; other groves can still recover. Use `recover` to retry after fixing the cause. Recovery never modifies MongoDB. Writes assume one running application instance.

Before placements, moves, removals, and undo, grid checks detect missing fields, wrong owners, and extra reservations. Any mismatch or uncertain write blocks that grove until recovery succeeds. To demonstrate Redis key loss, delete only `grid:<groveId>` with `redis-cli DEL`, then run `recover` or restart the application. An empty grove needs no Redis hash.

A move rejected definitively by MongoDB (zero matched records or a server write error) releases only its destination reservation and invalidates the cache. Editing can continue if grid verification and cleanup succeed. Uncertain replies, mismatched ownership, or failed cleanup keep the grove blocked until recovery; the source reservation is never released for a rejected move.

`show` uses `GroveService.getState`: a JSON snapshot at `village:<groveId>:state` with a 30-second default TTL. Cache misses refresh from MongoDB; successful writes invalidate the snapshot. Recovery and blocked groves bypass the cache. Malformed or unavailable cache data also falls back to MongoDB. Cache read/refresh failures do not prevent reads; failed write invalidation blocks writes until recovery clears stale data.

## Seed and query demo

Run `ManagementCli`, enter `seed`, then `groves` and `select` a printed id. Each sample grove has four creatures (one of each spirit type), three houses (two, one, and zero residents), one unassigned creature, and three vacant resident slots. Creatures occupy `(0..3,0)` and houses occupy `(0..2,2)` in a 6-by-5 grid.

| Grove | Fixed id | Unassigned creature |
| --- | --- | --- |
| Fern Grove | `000000000000000000001388` | Zephyr |
| Mist Grove | `0000000000000000000013ec` | Wisp |
| Ember Grove | `000000000000000000001450` | Gust |

The seed validates the entire batch before writing: ids, bounds, collisions, capacity, same-grove resident references, and one house per creature. It never replaces existing data. Re-running `seed` rejects the batch if any seed id already exists. An interrupted load may leave a partially populated grove; parent and creature records are written before houses, and incomplete groves remain blocked until recovery. Recovery restores their saved contents; it does not fill in missing seed records. To reseed, recover and delete only the three sample groves through the CLI, then run `seed` again. Seeding itself does not create placement undo entries.

For Fern Grove, `search` with `Em` returns Ember, `filter` with `FIRE` returns Ember, and `unassigned` returns Zephyr. `stats` reports one creature per type, three houses, three occupied slots, and three vacant slots. `stats-all` reports those counts separately for each grove. Queries always read MongoDB, including while a grove is recovering; name prefixes are literal text, so `.*` is not a wildcard.

`explain` with `Em` and `FIRE` saves `target/query-evidence/<groveId>.json`. It runs the same filters and sorts as the regular queries with `ExplainVerbosity.EXECUTION_STATS`; it does not force an index. The existing indexes are `{villageId:1,name:1}` and `{villageId:1,spiritType:1}`. Captured live reports for all three groves are preserved in [docs/evidence/step5](docs/evidence/step5); see [testing evidence](docs/TESTING.md) for the observed plans and reproduction commands.

## Project map

- `src/main/java/whimkin` contains the models, persistence adapters, services, and headless entry point.
- `src/gui/java/whimkin/ui` contains the JavaFX editor, its controller, view model, and shape-built artwork; `src/gui/resources` contains the stylesheet and licensed Nunito fonts.
- `src/gui/test` contains GUI view-model checks and an opt-in live JavaFX workflow test.
- `src/test/java/whimkin` contains completed model/service tests, driver query checks, and opt-in live query and CLI verification.
- `docs` contains the [architecture](docs/ARCHITECTURE.md), [demo plan](docs/DEMO.md), and [testing plan](docs/TESTING.md).

## Submission evidence

The preserved [full CLI transcript](docs/evidence/step6/full-cli-transcript.txt) demonstrates rejection rules, editing, movement, undo, cache invalidation/expiry, three JVM sessions, explicit recovery, and startup Redis reconstruction. [JUnit results](docs/evidence/step6/junit-summary.txt), [packaged JAR smoke output](docs/evidence/step6/packaged-cli-smoke.txt), and [MongoDB container restart output](docs/evidence/step6/database-restart-smoke.txt) are included alongside the [indexed-query plans](docs/evidence/step5).

Submit the source, tests, `pom.xml`, `compose.yaml`, README, and `docs` including evidence. The build reproduces the JAR and runtime dependencies; generated `target` and IDE settings are ignored. The architecture assumes one application writer and standalone MongoDB; Redis recovery resolves interrupted cross-database operations without rewriting authoritative MongoDB records.

## GUI backend preparation

`HouseService.peekUndo(groveId)` returns the actual optional undo slot without consuming it or changing recovery state. Slot presence alone does not establish eligibility: the GUI should also check that the grove is ready, the recorded house still exists at the recorded tile, and it has no residents. `undoLastPlacement` remains the authoritative check.

`WhimkinApplication.inspection().inspect(groveId)` reads raw Redis values, including malformed grid fields or JSON. Cache TTL follows Redis: `-2` means missing or expired (those cases cannot be distinguished), `-1` means present without expiry, and nonnegative values are remaining seconds. `cacheDirty` and `recovering` are the real local safety flags. Inspection neither fills the cache nor repairs stale data. `GroveStatistics.creatureTotal()` and `emptyTileCount(width, height)` provide UI totals; residents stay on their own creature tiles and are not counted twice.

All GUI backend calls, including application open, state/undo/inspection reads, writes, recovery, and close, go through `EditorController.submit`. Its single `BackendExecutor` runs calls in order on `whimkin-backend` and delivers callbacks through `Platform.runLater`. Callbacks update views only. Shutdown queues resource cleanup behind accepted work without waiting on the JavaFX thread; do not call `get`, `join`, or synchronous services on that thread.

The GUI profile uses a plain `WhimkinLauncher` and the [OpenJFX Maven plugin](https://github.com/openjfx/javafx-maven-plugin). These checks start JavaFX, verify the worker/callback threads, and exit without showing a window:

```powershell
mvn -Pgui javafx:run "-Djavafx.args=--check-runtime"
mvn -Pgui compile dependency:copy-dependencies "-DincludeScope=runtime"
java --enable-native-access=ALL-UNNAMED -cp "target/classes;target/dependency/*" whimkin.ui.WhimkinLauncher --check-runtime
```

Both launch paths were verified. The classpath variant emits JavaFX's unnamed-module configuration warning; the Maven launch uses its module-path configuration. The [runtime results](docs/evidence/gui-prep/runtime-checks.txt), [68-test summary](docs/evidence/gui-prep/junit-summary.txt), and [inspection/CLI transcript](docs/evidence/gui-prep/full-cli-transcript.txt) are preserved separately from step 6 evidence.

The full implementation evidence is under [docs/evidence/gui](docs/evidence/gui). `InspectionService.simulateRedisLoss` deletes only the selected grove's grid key under its lock, marks that grove read-only before deletion, and leaves MongoDB/undo/cache contents intact. Recovery rebuilds derived state. The operation log explicitly describes expected steps; the raw inspection panel contains actual database observations. Inspection polling once per second does not refill an expired cache.
