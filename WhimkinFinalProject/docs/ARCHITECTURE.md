# Architecture

Source: Whimkin Architecture and Class Design (Revision 3), with project scope from the revised proposal. Steps 1–6 complete and verify the headless management, residency, undo, recovery, caching, seeding, and query implementation.

- `model` and `dto` describe the data. Model records validate local invariants. House records defensively copy the resident list.
- `persistence.mongo` owns schema, indexes, and document mapping for the implemented operations. The collections are `villages`, `creatures`, and `buildings`. Java's `groveId` maps to MongoDB's `villageId`.
- `persistence.redis` separates tile occupancy, undo, and state caching behind three interfaces. MongoDB remains authoritative; Redis holds derived data only.
- `service` enforces per-grove locking, placement rules, recovery, and cache reads. The CLI and optional UI go through services, not directly to persistence.
- `app` owns resource wiring and lifecycle. `DemoCli` exercises placement and collision; `ManagementCli` provides interactive management, residency, and undo.

Connection defaults: `MONGODB_URI=mongodb://localhost:27017`, `MONGODB_DATABASE=whimkin`, `REDIS_URI=redis://localhost:6379/0`, `CACHE_TTL_SECONDS=30`.

The Redis keys are `grid:<villageId>`, `undo:<villageId>`, and `village:<villageId>:state`. The design assumes a single writer and standalone MongoDB; cascading deletes are ordered, not transactional.

Step 3 keeps residency in each house's `residentIds` array. Assignment checks both objects belong to the selected grove, the creature is unassigned, and capacity is available. Updates match the expected resident array. All checks and writes hold the grove lock. Residency never changes creature positions or Redis occupancy.

House placement records one JSON undo entry via Redis `SET` after MongoDB confirms insertion. Undo checks the recorded id, grove, position, and empty resident list, then conditionally deletes the empty house at that tile, releases the tile, and clears the entry. It never falls back to older placements. Failed eligibility checks keep the entry; uncertain writes or undo-store errors block the grove for recovery.

Step 2 adds explicit lifecycle methods to `GroveService`, `CreatureService`, and `HouseService`. `ManagementCli` holds the selected grove id for its session. Writes hold the grove lock and require a ready grove. Moves reserve the destination, update MongoDB with an `_id` and expected-position filter, then verify ownership and release the source. Same-tile moves are harmless no-ops. Uncertain writes retain reservations and block the grove for recovery.

`RecoveryService` runs at startup and for the selected grove's `recover` command. It holds the grove lock, blocks writes, validates all saved positions and resident references, and builds one occupancy map from both collections. It invalidates cache state, removes stale undo entries, clears/rebuilds the grid, and compares the entire Redis ownership map with MongoDB before marking the grove ready. It preserves valid undo entries, including occupied houses that may become empty later. Failure leaves the grove blocked; `recoverAll` continues with other groves. Empty groves need no Redis hash. MongoDB data is never rewritten by recovery.

`GridService` compares full ownership maps before reservation or object removal, detecting partial key loss and swapped owners as well as a missing hash. This remains a single-writer design; the lock coordinates services inside one application instance.

`GroveService.getState` caches the assembled `GroveState` as explicit JSON, with atomic Redis `SET ... EX` expiry (default 30 seconds). Ready grove reads and writes share the grove lock, preventing cache-fill/write races. Recovering or blocked groves read directly from MongoDB without touching the cache. Cache hits must decode to the requested grove. Missing, malformed, or unavailable cache data falls back to MongoDB; failed refreshes mark the cache dirty so an old entry cannot be reused. All existing write paths invalidate the cache; failed invalidation blocks the grove until recovery. The CLI's `show` uses this read path; individual list methods still read MongoDB.

Resident ids are stored only in houses. Creature removal pulls those references before deleting the creature. House deletion never deletes creatures. Grove deletion removes houses before creatures, then deletes the grove, and finally clears Redis. Interruption can leave extra Redis reservations or a partially emptied grove, but no child pointing to a deleted grove or house referencing a deleted creature. These guarantees assume the single application writer uses the services.

`SeedService` constructs three deterministic `GroveState` samples, validates the whole batch, then checks every sample id for existing data before any write. Each grove is saved under its lock: parent, creatures, then houses with resident references. The grove stays blocked until recovery rebuilds and verifies its derived Redis data. Seeding does not overwrite existing records or attempt a transactional rollback. A failed insert leaves valid reference ordering and a recoverable partial grove.

`QueryService` provides authoritative MongoDB reads without the state cache. Name-prefix search uses a case-sensitive anchored regex with metacharacters escaped; spirit filtering uses equality. These use the existing compound grove/name and grove/type indexes. Unassigned creatures use `$match`, `$lookup` against same-grove buildings' `residentIds`, and an empty-join filter. Type counts use `$match` and `$group`; absent types are returned as zero. House occupancy uses `$project` with `$size`, with vacant capacity derived from capacity minus residents. All-grove statistics compose those per-grove queries, including empty groves. This keeps the implementation small for the three-grove dataset.

The CLI's `explain` captures the actual indexed find queries with `EXECUTION_STATS`, including sorting and without hints, to JSON under `target/query-evidence`. Preserved live evidence lives under `docs/evidence/step5`. `HouseOccupancy` exposes vacant capacity and `GroveStatistics` copies its count map.

The submission includes a two-service `compose.yaml`: MongoDB has a named data volume, Redis remains derived state, and both publish only on localhost and expose healthchecks. Maven produces a thin JAR; the pinned dependency plugin copies its runtime dependencies for an explicit Java classpath launch. `ManagementCli` has a visible command prompt and help; fatal startup errors return a nonzero exit status. The opt-in `ManagementCliTest` drives real child JVMs rather than a second implementation of editor behavior, and checks persisted records and Redis state directly. Step 6 transcripts and summaries are preserved under `docs/evidence/step6`. JavaFX is an optional unimplemented scaffold and is not required for the demonstrated database workflow.
