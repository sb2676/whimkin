# Testing and evidence

Run `mvn clean verify` for model and management tests. Run `mvn -Pgui clean verify` to also compile the GUI source. Neither build requires a database.

The latest complete GUI/backend live run passed **79 tests, zero failures, zero errors, zero skips**. The GUI profile's ordinary offline run enables 75 checks and skips four opt-in live scenarios. The headless profile enables 72 checks and skips three backend live scenarios. Earlier sections below preserve their original checkpoint evidence.

## Proposal-alignment verification (2026-12-11)

The clean headless build passed (72 executed, three live checks skipped). The full `mvn -B -Pgui verify` run with both live flags enabled passed all 79 tests against MongoDB database `whimkin_proposal_alignment_test` and Redis database 9 on the normal local server ports. The CLI test uses its own derived database. Test data is separate from application data.

New regressions cover definite MongoDB move rejection for both object types, uncertain replies with and without a committed update, failed reservation rollback, failed cache invalidation, and preservation of grid tile nodes through focus, selection and keyboard movement. The real-Redis undo test checks single-entry list replacement, read-only inspection, valid legacy-string migration during recovery, consumption, and malformed list/wrong-type cleanup. The CLI test also asserts the actual undo key's Redis list type and length.

Native desktop verification repeated the previously failing click-then-drag sequence: Ember moved from (0,0) to (4,1). A selected occupied cottage moved from (0,2) to (3,2), retaining both residents. MongoDB records confirmed both moves, and the isolated JavaFX process exited without uncaught errors. An occupied-tile drop was rejected without moving either object. These checks use the production editor against a separate native test grove; they supplement the automated GUI workflow, which does not synthesize an operating-system dragboard.

Preserved results: [verification and reproduction commands](evidence/proposal-alignment/verification.txt), [JUnit totals](evidence/proposal-alignment/junit-summary.txt). The earlier submission-review findings are resolved by this checkpoint.

## Complete GUI verification (2026-12-11)

The full run used JDK 25, MongoDB 8.0, Redis 7.4, and the isolated `whimkin-gui-check` Compose project on ports 27018/6380. MongoDB database `whimkin_gui_final_test` and Redis database 3 were separate from manual sample groves and the normal application. Both `WHIMKIN_LIVE_TESTS=true` and `WHIMKIN_GUI_LIVE_TESTS=true` were enabled for `mvn -B -Pgui clean verify`. A clean headless build also passed.

`EditorViewModelTest` checks undo eligibility, exact grid ownership, cache TTL sentinel handling, and bounded honest operation logs. `InspectionServiceTest` verifies the scoped Redis-loss demo blocks edits before deletion, preserves authoritative objects and other groves, preserves undo/cache, and remains blocked if deletion is uncertain. `GuiFlowTest` opens an actual JavaFX scene and exercises creator fields, keyboard movement, editing, service collision/capacity rejections, newest-house undo, prefix search input, read-only recovery, and exact Redis reconstruction. It also checks reused editor dimensions and a scrollable 50-by-50 grove. It removes only the groves it created after success. The final rerun after these checks passed all 74 tests again.

The native drag/drop routes are checked separately in the desktop app; the automated workflow invokes forms, keyboard events and controller calls rather than synthesizing an operating-system dragboard. GUI screenshots were reviewed at a 1280 by 760 scene size. Full initialization, reproduction commands, and manual acceptance cases are in [GUI.md](GUI.md); preserved screenshots, workflow transcript and test counts are in [evidence/gui](evidence/gui).

## GUI preparation verification (2026-12-11)

`mvn -B -Pgui verify` with the live flag passed all 68 tests using isolated MongoDB/Redis instances. `mvn clean verify` also confirms that the default headless profile builds without JavaFX. New checks cover read-only undo peeking (including occupied/stale/recovering cases and read failures), raw inspection without cache fill or repair, truthful missing-cache status, callback dispatch, ordered single-worker execution, queued cleanup and rejection after shutdown, deleted-status cleanup even after a Redis cleanup failure, stable lock identity after status removal, and statistics totals.

The live CLI scenario now reads actual Redis JSON/TTL, injects malformed grid and undo values, confirms inspection shows them unchanged, and verifies inspection does not refresh the cache. It then restores only those test values and completes the full CLI regression. Both `mvn -Pgui javafx:run -Djavafx.args=--check-runtime` and the documented plain classpath launcher returned `JavaFX runtime ready; backend=whimkin-backend; callbackOnFx=true`. The check does not show a window or open database clients.

Evidence: [JUnit summary](evidence/gui-prep/junit-summary.txt), [live transcript](evidence/gui-prep/full-cli-transcript.txt), and [runtime checks](evidence/gui-prep/runtime-checks.txt). These results supersede the counts in earlier implementation checkpoints. Temporary verification resources were removed after the run.

`CrudIntegrationTest` integrates the services with small in-memory adapters. It covers grove selection/renaming/deletion, creature and house CRUD, shared tile collisions, bounds, wrong-grove ids, invalid edits, no-op movement, expected-position MongoDB filters, failed moves and source release, resident cleanup, cascade ordering, and interrupted cleanup. The MongoDB filter test captures the actual driver calls without a server. These tests do not replace a live database demonstration.

Run the CLI demo against standalone MongoDB and Redis to check schema initialization, creature placement, and collision rejection. Follow [the demo plan](DEMO.md) to compare saved MongoDB records with the Redis reservation.

Tests use JUnit 5, small test-local doubles for failures, driver-call capture, and opt-in isolated databases for live verification. No test framework dependencies were added beyond the existing JUnit dependency.

`RecoveryServiceTest` covers startup with fresh access state, missing/extra/wrong tile ownership, repeated and failed rebuilds, reads and write rejection during recovery, stale/malformed undo cleanup, valid undo retention, cleanup failures, per-grove failure isolation, and invalid MongoDB positions/resident references. `GridServiceTest` covers partial key loss, swapped owners, and verification before removal. `GroveServiceTest` covers JSON round trips, cache hits, expiry using a test clock, custom TTL, every management write's invalidation, malformed/foreign cache data, cache outages, and stale-cache bypass after failed invalidation. Tests use in-memory adapters and do not require database servers or timed sleeps.

`HouseServiceTest` covers capacity, duplicate and cross-house assignment, cross-grove rejection, unassignment, unchanged creature tiles, occupied house movement/deletion, one undo entry per grove, replacement and consumption of history, occupied/moved/deleted/foreign house rejection, MongoDB's conditional undo-delete filter, and failures during residency writes and undo storage/cleanup.

## Final CLI verification (step 6)

Verified on 2026-12-10 with JDK 25, Maven 3.9.15, MongoDB 8.0.40, and Redis 7.4.12. `mvn -Pgui verify` with `WHIMKIN_LIVE_TESTS=true` passed all 58 tests. A preceding `mvn -Pgui clean verify` compiled the application and optional GUI sources and passed the then-current offline suite. The final live suite also passed against the included Compose setup on isolated ports 27018/6380.

`ManagementCliTest` runs real CLI child processes with bounded response timeouts, sends commands through standard input, and checks MongoDB records and Redis values between commands. It exercises three separate JVM sessions. It verifies seed/list/select, editing/movement/removal, ordered reference cleanup, grove cascade deletion, collisions/capacity/same-grove rules, occupied/stale/empty undo, all query commands, the default cache TTL, write invalidation, actual Redis expiry, explicit recovery after lost/wrong tile ownership, and startup reconstruction after shutdown. The expiry check accelerates only the test key's expiry to one second; it separately confirms that the application creates a 30-second TTL. Offline subprocess tests check help and exit codes for invalid arguments and startup failure.

| Evidence | What it shows |
| --- | --- |
| [Full CLI transcript](evidence/step6/full-cli-transcript.txt) | Commands, actual responses, and database assertions marked `[PASS]` |
| [JUnit summary](evidence/step6/junit-summary.txt) | 58 tests across nine test classes, with no failures/errors/skips |
| [Packaged JAR smoke](evidence/step6/packaged-cli-smoke.txt) | `--help`, legacy collision demo, and seed/select/show using the JAR plus copied dependencies |
| [Database restart smoke](evidence/step6/database-restart-smoke.txt) | Seeded and newly created data visible after restarting the Compose MongoDB container |

Compose healthchecks passed, and the named MongoDB volume retained data through the database-container restart. Verification used `whimkin_step6_test`, a separate `whimkin_step6_test_cli_test` database for the CLI, and `whimkin_step6_smoke_test` for the packaged launch. The regular project database was untouched. Test groves were deleted through the CLI; temporary containers and their dedicated test volume were removed afterward. Existing unrelated Docker containers were left running.

To reproduce, use a separate PowerShell terminal and a dedicated Compose project so these tests do not share the presentation Redis instance:

```powershell
$env:MONGODB_PORT = '27018'
$env:REDIS_PORT = '6380'
docker compose -p whimkin-check up -d --wait
$env:MONGODB_URI = 'mongodb://127.0.0.1:27018'
$env:MONGODB_DATABASE = 'whimkin_check_test'
$env:REDIS_URI = 'redis://127.0.0.1:6380/0'
$env:WHIMKIN_LIVE_TESTS = 'true'
mvn -Pgui clean verify
docker compose -p whimkin-check down
```

The base database must be empty and end in `_test`. The CLI test uses a second database derived from that name, which must also be empty; its seed Redis keys must be absent. Both live scenarios clean their own new records on success. A failure leaves data and a partial transcript for inspection. No test uses `FLUSHDB`, `dropDatabase`, or a database-wide deletion. Fresh output is under `target/cli-evidence` and `target/query-evidence`; `clean` removes those generated directories, while `docs/evidence` is preserved.

The step 5 report below is the original indexed-query checkpoint; the final CLI verification above completes all planned live checks.

## Step 5 verification

On 2026-12-10, `mvn -Pgui verify` with `WHIMKIN_LIVE_TESTS=true` passed all 55 tests, with zero failures, errors, or skips. This used JDK 25, MongoDB 8.0.40, and Redis 7.4 in isolated temporary containers on localhost ports 27018 and 6380. The test database was `whimkin_step5_test`; the regular project database was untouched. Both temporary containers were removed after verification. A preceding clean build compiled all application and optional GUI sources.

`SeedServiceTest` verifies complete prevalidation, all three sample groves, capacity/occupancy distribution, duplicate ids, bounds/collisions, invalid resident references, interrupted loads, repeat-run rejection, and preservation of unrelated data. Query tests capture real driver filters and pipelines for literal prefix escaping, grove scoping, unassigned joins, aggregation mapping, capacity totals, and `EXECUTION_STATS` verbosity. The opt-in live test seeds all three groves, verifies every query against MongoDB, captures the actual plans, and removes only its newly seeded groves after all checks pass. Default offline builds pass 54 tests and skip that one live test.

Preserved full reports:

- [Fern Grove](evidence/step5/000000000000000000001388.json)
- [Mist Grove](evidence/step5/0000000000000000000013ec.json)
- [Ember Grove](evidence/step5/000000000000000000001450.json)

| Query / grove | Winning index | Returned | Keys examined | Documents examined |
| --- | --- | --- | --- | --- |
| Prefix `Em` / Fern | `villageId_1_name_1` | 1 | 3 | 1 |
| Prefix `Sp` / Mist | `villageId_1_name_1` | 1 | 3 | 1 |
| Prefix `Fl` / Ember | `villageId_1_name_1` | 1 | 2 | 1 |
| Type `FIRE` / each grove | `villageId_1_spiritType_1` | 1 | 1 | 1 |

Type filtering includes a separate name sort. These observations describe the small seeded dataset; no hint forces index selection and they are not a performance benchmark.

To reproduce with your own isolated MongoDB/Redis instances (use an empty database ending in `_test` and a dedicated Redis instance):

```powershell
$env:MONGODB_URI = 'mongodb://127.0.0.1:27018'
$env:MONGODB_DATABASE = 'whimkin_step5_test'
$env:REDIS_URI = 'redis://127.0.0.1:6380/0'
$env:WHIMKIN_LIVE_TESTS = 'true'
mvn -Pgui clean verify
```

Fresh reports appear in `target/query-evidence`; `clean` removes that directory, while the preserved reports above remain. A failed live assertion leaves the test data for inspection rather than deleting it. The CLI's `explain` command can also capture reports from a selected populated grove. Full restart/key-loss/TTL CLI evidence is linked in the final verification section above.
